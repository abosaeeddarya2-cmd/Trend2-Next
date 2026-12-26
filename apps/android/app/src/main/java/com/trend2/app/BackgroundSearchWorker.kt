package com.trend2.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Scans one saved Trendyol search URL in a separate app-owned WebView.
 * Reuses the production DOM parser and the same durable Room outbox as manual scanning.
 * Site challenges are stopped, never solved or bypassed.
 */
internal class BackgroundSearchWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    private val app = appContext.applicationContext

    override suspend fun doWork(): Result {
        if (!BackgroundSearchScheduler.isEnabled(app)) {
            BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_DISABLED, null)
            return Result.success()
        }
        if (!BackgroundSearchScheduler.hasApprovedSource(app)) {
            BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_FAILED, "BACKGROUND_RUNNER_ASSET_MISSING")
            return Result.failure()
        }
        if (BackgroundSearchScheduler.isChallengeCooldownActive(app)) {
            BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_FAILED, "SITE_CHALLENGE_COOLDOWN_ACTIVE")
            reportStatus()
            return Result.success()
        }
        val workId = id
        if (!BackgroundSearchScheduler.acquireRunLease(app, workId)) return Result.retry()

        val leaseHeartbeatScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val leaseHeartbeat = leaseHeartbeatScope.launch {
            while (isActive) {
                delay(60_000L)
                BackgroundSearchScheduler.renewRunLease(app, workId)
            }
        }
        var target = ""
        var sessionId = ""
        var currentLinkId = ""
        var cycleLinkCount = 1
        return try {
            val local = LocalFirstStore(app)
            val links = withContext(Dispatchers.IO) {
                local.listLinks("trendyol").filter { it.optBoolean("enabled", true) }
            }
            if (links.isEmpty()) {
                BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_FAILED, "NO_ENABLED_TRENDYOL_SEARCH_LINKS")
                reportStatus()
                return Result.success()
            }
            cycleLinkCount = links.size
            val selected = selectNextLink(links)
            target = selected.optString("url")
            require(isAllowedUrl(target)) { "BACKGROUND_SEARCH_URL_NOT_ALLOWED" }
            val linkId = selected.optString("localId")
            currentLinkId = linkId
            sessionId = BackgroundSearchScheduler.beginOrResumeSession(app, linkId)
            val continuationDelay = BackgroundScanSessionPolicy.continuationDelaySeconds(
                BackgroundSearchScheduler.intervalMinutes(app), links.size
            )
            val options = buildOptions(linkId, sessionId)

            BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_RUNNING, null)
            BackgroundSearchScheduler.recordProgress(app, JSONObject()
                .put("type", "started").put("background", true).put("pageUrl", target)
                .put("sessionId", sessionId).put("startedAt", System.currentTimeMillis()))
            // The periodic scan remains deferrable WorkManager work. Its persistent
            // status notification is posted independently and is never swapped/cancelled.
            reportStatus()

            val result = scanInWebView(target, options)
            val reason = result.optString("reason", "BACKGROUND_SCAN_UNKNOWN")
            val failedBatches = result.optInt("uploadFailed", 0)
            val challenge = reason == "CHALLENGE_DETECTED" || reason.contains("CAPTCHA", true) ||
                reason == "BACKGROUND_HTTP_403" || reason == "BACKGROUND_HTTP_429"
            val pageComplete = BackgroundScanSessionPolicy.isPageComplete(reason)
            val partialBudget = BackgroundScanSessionPolicy.needsContinuation(reason)

            when {
                challenge -> {
                    BackgroundSearchScheduler.recordInterruptedResult(app, target, result)
                    BackgroundSearchScheduler.blockAfterChallenge(app, reason)
                    reportStatus()
                    Result.success()
                }
                failedBatches > 0 || reason == "BATCH_UPLOAD_FAILED" -> {
                    BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_FAILED, "BACKGROUND_BATCH_PERSISTENCE_FAILED")
                    reportStatus()
                    Result.retry()
                }
                pageComplete -> {
                    BackgroundSearchScheduler.completeSession(app, linkId)
                    val moreLinksInCycle = BackgroundSearchScheduler.recordPageComplete(
                        app, linkId, links.map { it.optString("localId") }.filter { it.isNotBlank() }.toSet()
                    )
                    BackgroundSearchScheduler.updateResult(app, target, result)
                    if (moreLinksInCycle) {
                        BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_CONTINUING, "SAVED_LINK_CYCLE_ADVANCING")
                        BackgroundSearchScheduler.enqueueContinuation(app, continuationDelay)
                    } else {
                        BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_COMPLETED, null)
                    }
                    reportStatus()
                    Result.success()
                }
                partialBudget -> {
                    // Save this URL's cursor, then let the next enabled URL take a bounded slice.
                    BackgroundSearchScheduler.markSliceYielded(app, linkId)
                    BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_CONTINUING, reason)
                    BackgroundSearchScheduler.enqueueContinuation(app, continuationDelay)
                    reportStatus()
                    Result.success()
                }
                else -> {
                    BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_FAILED, reason)
                    reportStatus()
                    Result.retry()
                }
            }
        } catch (cancelled: CancellationException) {
            if (!BackgroundSearchScheduler.isEnabled(app)) {
                BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_DISABLED, null)
                throw cancelled
            }
            if (isStopped) {
                if (currentLinkId.isNotBlank()) BackgroundSearchScheduler.markSliceYielded(app, currentLinkId)
                BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_CONTINUING, "BACKGROUND_WORK_INTERRUPTED_BY_ANDROID")
                BackgroundSearchScheduler.enqueueContinuation(
                    app, BackgroundScanSessionPolicy.continuationDelaySeconds(BackgroundSearchScheduler.intervalMinutes(app), cycleLinkCount)
                )
                throw cancelled
            }
            if (currentLinkId.isNotBlank()) BackgroundSearchScheduler.markSliceYielded(app, currentLinkId)
            BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_CONTINUING, "BACKGROUND_SCAN_WATCHDOG")
            BackgroundSearchScheduler.enqueueContinuation(
                app, BackgroundScanSessionPolicy.continuationDelaySeconds(BackgroundSearchScheduler.intervalMinutes(app), cycleLinkCount)
            )
            Result.success()
        } catch (error: Exception) {
            val message = (error.message ?: error.javaClass.simpleName).take(400)
            val protected = message.contains("403") || message.contains("429") ||
                message.contains("CAPTCHA", true) || message.contains("CHALLENGE", true)
            if (protected) BackgroundSearchScheduler.blockAfterChallenge(app, message)
            else BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_FAILED, message)
            reportStatus()
            if (protected || message.contains("401") || message.contains("BACKGROUND_SEARCH_URL_NOT_ALLOWED")) Result.success()
            else Result.retry()
        } finally {
            leaseHeartbeat.cancel()
            leaseHeartbeatScope.cancel()
            BackgroundSearchScheduler.releaseRunLease(app, workId)
        }
    }

    private fun selectNextLink(links: List<JSONObject>): JSONObject {
        require(links.isNotEmpty()) { "NO_ENABLED_TRENDYOL_SEARCH_LINKS" }
        val prefs = app.getSharedPreferences(BackgroundSearchScheduler.PREFS, Context.MODE_PRIVATE)
        val previousId = prefs.getString(BackgroundSearchScheduler.KEY_BACKGROUND_LAST_LINK_ID, "").orEmpty()
        val ids = links.map { it.optString("localId") }
        val completed = BackgroundSearchScheduler.completedLinksInCycle(app, ids.filter { it.isNotBlank() }.toSet())
        var index = BackgroundScanSessionPolicy.nextLinkIndex(ids, previousId, completed)
        if (index < 0) {
            // Preferences can outlive link deletion. Start a clean pass for current links.
            prefs.edit().remove(BackgroundSearchScheduler.KEY_CYCLE_COMPLETED_LINK_IDS).commit()
            index = BackgroundScanSessionPolicy.nextLinkIndex(ids, previousId)
        }
        return JSONObject(links[index.coerceAtLeast(0)].toString())
    }

    private fun isAllowedUrl(raw: String): Boolean = runCatching {
        val uri = URI(raw)
        uri.scheme.equals("https", true) && uri.host?.lowercase() in setOf("www.trendyol.com", "trendyol.com") &&
            uri.userInfo == null && uri.fragment == null
    }.getOrDefault(false)

    private fun isTrendyolOwnedHost(rawUrl: String): Boolean = runCatching {
        val host = URI(rawUrl).host?.lowercase().orEmpty()
        host == "trendyol.com" || host.endsWith(".trendyol.com")
    }.getOrDefault(false)

    private fun buildOptions(linkId: String, sessionId: String): JSONObject {
        val raw = app.getSharedPreferences("trend2_store_settings", Context.MODE_PRIVATE)
            .getString("trendyol.settings", null)
        val settings = runCatching {
            if (!raw.isNullOrBlank()) JSONObject(raw) else {
                val catalog = JSONObject(app.assets.open("store-catalog.json").bufferedReader().use { it.readText() })
                val stores = catalog.optJSONArray("stores") ?: JSONArray()
                var found = JSONObject()
                for (i in 0 until stores.length()) {
                    val row = stores.optJSONObject(i) ?: continue
                    if (row.optString("storeId", row.optString("id")) == "trendyol") {
                        found = row.optJSONObject("settings") ?: JSONObject()
                        break
                    }
                }
                found
            }
        }.getOrDefault(JSONObject())
        val threshold = settings.optDouble("minimumDiscountPercent", 70.0).let {
            if (it.isFinite() && it in 0.0..100.0) it else 70.0
        }
        return JSONObject()
            .put("backgroundMode", true)
            .put("backgroundIntervalMinutes", BackgroundSearchScheduler.intervalMinutes(app))
            .put("speedLevel", settings.optInt("speedLevel", BackgroundScanSessionPolicy.MAX_BACKGROUND_SPEED_LEVEL)
                .coerceIn(1, BackgroundScanSessionPolicy.MAX_BACKGROUND_SPEED_LEVEL))
            .put("maxScrollSteps", BackgroundScanSessionPolicy.MAX_BACKGROUND_SLICE_SCROLL_STEPS)
            .put("maxDurationMs", BackgroundScanSessionPolicy.MAX_BACKGROUND_SLICE_DURATION_MS)
            .put("checkpointKey", linkId)
            .put("sessionId", sessionId)
            .put("initialContentGraceMs", 18_000)
            .put("minimumDiscountPercent", threshold)
            .put("applyDiscountThreshold", settings.optString("monitorMode", "advertised_discount") == "advertised_discount")
    }

    private suspend fun scanInWebView(url: String, options: JSONObject): JSONObject {
        val script = withContext(Dispatchers.IO) {
            app.assets.open("scanner/trendyol-runner.js").bufferedReader().use { it.readText() }
        }
        val done = CompletableDeferred<JSONObject>()
        val main = Handler(Looper.getMainLooper())
        val web = AtomicReference<WebView?>(null)
        val bridgeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val batchBusy = AtomicBoolean(false)
        val injected = AtomicBoolean(false)

        val bridge = BackgroundSearchJavascriptBridge(
            onBatch = { raw ->
                if (!batchBusy.compareAndSet(false, true)) false else {
                    bridgeScope.launch {
                        var batchId = ""
                        val ack = try {
                            val payload = JSONObject(raw)
                            batchId = payload.optString("batchId")
                            require(isAllowedUrl(payload.optString("pageUrl"))) { "BACKGROUND_BATCH_URL_INVALID" }
                            val stored = LocalFirstStore(app).enqueueScanBatch(raw)
                            Trend2NewProductNotifications.notifyDiscovered(app, stored.optJSONArray("newProducts"))
                            ScanOutboxScheduler.enqueueNow(app)
                            val newCount = stored.optJSONArray("newProducts")?.length() ?: 0
                            JSONObject().put("ok", true).put("stored", stored.optInt("stored"))
                                .put("qualified", payload.optJSONArray("items")?.length() ?: 0)
                                .put("newlyDiscovered", newCount)
                                .put("enqueued", newCount)
                                .put("serverStored", 0).put("queuedLocal", true)
                        } catch (error: Exception) {
                            JSONObject().put("ok", false).put("error", error.message ?: "BACKGROUND_BATCH_SAVE_FAILED")
                        } finally {
                            batchBusy.set(false)
                        }
                        if (batchId.isNotBlank()) {
                            val js = "window.Trend2TrendyolScanner && window.Trend2TrendyolScanner.ackBatch(" +
                                JSONObject.quote(batchId) + ",JSON.parse(" + JSONObject.quote(ack.toString()) + "));"
                            withContext(Dispatchers.Main.immediate) { web.get()?.evaluateJavascript(js, null) }
                        }
                    }
                    true
                }
            },
            onEvent = { raw ->
                runCatching {
                    val event = JSONObject(raw)
                    BackgroundSearchScheduler.recordProgress(app, event)
                    if (event.optString("type") == "finished") done.complete(event)
                    if (event.optString("type") == "fatal-error" && !done.isCompleted) {
                        done.complete(JSONObject().put("reason", event.optString("message", "SCANNER_FATAL_ERROR"))
                            .put("uploadFailed", event.optInt("uploadFailed", 0)))
                    }
                }
            }
        )

        try {
            val accepted = main.post {
                if (done.isCompleted || isStopped) return@post
                try {
                    val dm: DisplayMetrics = app.resources.displayMetrics
                    val w = (360f * dm.density).toInt().coerceAtLeast(320)
                    val h = (720f * dm.density).toInt().coerceAtLeast(640)
                    val view = WebView(app)
                    web.set(view)
                    view.layoutParams = ViewGroup.LayoutParams(w, h)
                    view.measure(
                        android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
                        android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY)
                    )
                    view.layout(0, 0, w, h)
                    view.settings.javaScriptEnabled = true
                    view.settings.domStorageEnabled = true
                    view.settings.databaseEnabled = true
                    view.settings.loadsImagesAutomatically = true
                    view.settings.javaScriptCanOpenWindowsAutomatically = false
                    view.settings.setSupportMultipleWindows(false)
                    view.webChromeClient = WebChromeClient()
                    view.addJavascriptInterface(bridge, "Trend2NativeScanner")
                    view.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, loaded: String?) {
                            super.onPageFinished(view, loaded)
                            val active = view ?: return
                            if (done.isCompleted || !injected.compareAndSet(false, true)) return
                            if (!isAllowedUrl(loaded.orEmpty())) {
                                done.complete(JSONObject().put("reason", "BACKGROUND_REDIRECT_NOT_ALLOWED"))
                                return
                            }
                            active.evaluateJavascript(script) {
                                if (done.isCompleted) return@evaluateJavascript
                                val start = "window.Trend2TrendyolScanner ? window.Trend2TrendyolScanner.start(JSON.parse(" +
                                    JSONObject.quote(options.toString()) + ")) : {ok:false,error:'BACKGROUND_RUNNER_INJECTION_FAILED'}"
                                active.evaluateJavascript(start) { rawResult ->
                                    val answer = runCatching { JSONObject(rawResult ?: "{}") }.getOrDefault(JSONObject())
                                    if (!answer.optBoolean("ok", false) && !done.isCompleted) {
                                        done.complete(JSONObject().put("reason", answer.optString("error", "BACKGROUND_SCANNER_START_FAILED")))
                                    }
                                }
                            }
                        }
                        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                            super.onReceivedError(view, request, error)
                            if (request?.isForMainFrame == true && !done.isCompleted) {
                                done.complete(JSONObject().put("reason", "BACKGROUND_WEBVIEW_LOAD_ERROR")
                                    .put("error", error?.description?.toString() ?: "MAIN_FRAME_LOAD_FAILED"))
                            }
                        }
                        override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, response: android.webkit.WebResourceResponse?) {
                            super.onReceivedHttpError(view, request, response)
                            val statusCode = response?.statusCode ?: 0
                            val mainFrame = request?.isForMainFrame == true
                            // Ignore unrelated CDN failures, but stop on 403/429 from Trendyol-owned APIs.
                            val protectedTrendyolResource = statusCode in setOf(403, 429) &&
                                isTrendyolOwnedHost(request?.url?.toString().orEmpty())
                            if (!done.isCompleted && (mainFrame || protectedTrendyolResource)) {
                                done.complete(JSONObject().put("reason", "BACKGROUND_HTTP_$statusCode")
                                    .put("resourceHost", request?.url?.host.orEmpty())
                                    .put("mainFrame", mainFrame))
                            }
                        }
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            if (request?.isForMainFrame != true || isAllowedUrl(request.url.toString())) return false
                            if (!done.isCompleted) done.complete(JSONObject().put("reason", "BACKGROUND_REDIRECT_NOT_ALLOWED"))
                            return true
                        }
                        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                            if (!done.isCompleted) done.complete(JSONObject().put("reason", "BACKGROUND_WEBVIEW_RENDERER_GONE"))
                            return true
                        }
                    }
                    CookieManager.getInstance().setAcceptCookie(true)
                    view.loadUrl(url, mapOf("Accept-Language" to "tr-TR,tr;q=0.9,en-US;q=0.8"))
                } catch (error: Exception) {
                    done.complete(JSONObject().put("reason", "BACKGROUND_WEBVIEW_CREATE_FAILED")
                        .put("error", error.message ?: "WEBVIEW_CREATE_FAILED"))
                }
            }
            if (!accepted) done.complete(JSONObject().put("reason", "BACKGROUND_MAIN_THREAD_UNAVAILABLE"))
            return withTimeout(540_000L) { done.await() }
        } finally {
            bridgeScope.cancel()
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                web.getAndSet(null)?.let { view ->
                    runCatching { view.stopLoading() }
                    runCatching { view.removeJavascriptInterface("Trend2NativeScanner") }
                    runCatching { view.loadUrl("about:blank") }
                    runCatching { view.destroy() }
                }
            }
        }
    }

    private suspend fun reportStatus() {
        val base = app.getSharedPreferences("trend2_server", Context.MODE_PRIVATE).getString("base", "").orEmpty()
        val token = DeviceTokenVault(app).load()
        if (base.isBlank() || token.isNullOrBlank()) return
        val prefs = app.getSharedPreferences(BackgroundSearchScheduler.PREFS, Context.MODE_PRIVATE)
        runCatching {
            withContext(Dispatchers.IO) {
                apiRequest(base, "/api/v1/device/background/status", "POST", token,
                    JSONObject().put("enabled", BackgroundSearchScheduler.isEnabled(app))
                        .put("intervalMinutes", BackgroundSearchScheduler.intervalMinutes(app))
                        .put("state", BackgroundSearchScheduler.lastState(app))
                        .put("lastError", prefs.getString(BackgroundSearchScheduler.KEY_LAST_ERROR, null) ?: JSONObject.NULL))
            }
        }
    }

}

private class BackgroundSearchJavascriptBridge(
    private val onBatch: (String) -> Boolean,
    private val onEvent: (String) -> Unit
) {
    @android.webkit.JavascriptInterface
    fun onBatch(payload: String): Boolean = if (payload.length > 72 * 1024) false
        else runCatching { onBatch.invoke(payload) }.getOrDefault(false)

    @android.webkit.JavascriptInterface
    fun onEvent(payload: String) {
        if (payload.length <= 16 * 1024) runCatching { onEvent.invoke(payload) }
    }
}
