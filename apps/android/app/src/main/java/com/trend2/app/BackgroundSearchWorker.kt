package com.trend2.app

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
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
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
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
        if (!BackgroundSearchScheduler.acquireRunLease(app)) return Result.success()

        val leaseHeartbeatScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val leaseHeartbeat = leaseHeartbeatScope.launch {
            while (isActive) {
                delay(60_000L)
                BackgroundSearchScheduler.renewRunLease(app)
            }
        }
        var target = ""
        var sessionId = ""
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
            val selected = selectNextLink(links)
            target = selected.optString("url")
            require(isAllowedUrl(target)) { "BACKGROUND_SEARCH_URL_NOT_ALLOWED" }
            val linkId = selected.optString("localId")
            sessionId = BackgroundSearchScheduler.beginOrResumeSession(app, linkId)
            val options = buildOptions(linkId, sessionId)

            BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_RUNNING, null)
            BackgroundSearchScheduler.recordProgress(app, JSONObject()
                .put("type", "started").put("background", true).put("pageUrl", target)
                .put("sessionId", sessionId).put("startedAt", System.currentTimeMillis()))
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else 0
            setForeground(ForegroundInfo(
                BackgroundSearchStatusNotification.FOREGROUND_NOTIFICATION_ID,
                BackgroundSearchStatusNotification.buildForeground(app),
                fgsType
            ))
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
                    BackgroundSearchScheduler.updateResult(app, target, result)
                    BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_COMPLETED, null)
                    reportStatus()
                    Result.success()
                }
                partialBudget -> {
                    // The logical link session remains active. A new worker picks up the
                    // WebView localStorage checkpoint and the same active link/session ID.
                    BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_CONTINUING, reason)
                    BackgroundSearchScheduler.enqueueContinuation(app)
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
                BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_CONTINUING, "BACKGROUND_WORK_INTERRUPTED_BY_ANDROID")
                BackgroundSearchScheduler.enqueueContinuation(app, 12L)
                throw cancelled
            }
            BackgroundSearchScheduler.updateState(app, BackgroundSearchScheduler.STATE_CONTINUING, "BACKGROUND_SCAN_WATCHDOG")
            BackgroundSearchScheduler.enqueueContinuation(app, 8L)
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
            BackgroundSearchScheduler.releaseRunLease(app)
        }
    }

    private fun selectNextLink(links: List<JSONObject>): JSONObject {
        val prefs = app.getSharedPreferences(BackgroundSearchScheduler.PREFS, Context.MODE_PRIVATE)
        val activeId = BackgroundSearchScheduler.activeLinkId(app)
        if (activeId.isNotBlank()) {
            val active = links.firstOrNull { it.optString("localId") == activeId }
            if (active != null) return JSONObject(active.toString())
            // A user deleted or disabled the active link; abandon only that session.
            prefs.edit().remove(BackgroundSearchScheduler.KEY_ACTIVE_LINK_ID)
                .remove(BackgroundSearchScheduler.KEY_ACTIVE_SESSION_ID).commit()
        }
        val previousId = prefs.getString(BackgroundSearchScheduler.KEY_BACKGROUND_LAST_LINK_ID, "").orEmpty()
        val previous = links.indexOfFirst { it.optString("localId") == previousId }
        return JSONObject(links[if (previous < 0) 0 else (previous + 1) % links.size].toString())
    }

    private fun isAllowedUrl(raw: String): Boolean = runCatching {
        val uri = URI(raw)
        uri.scheme.equals("https", true) && uri.host?.lowercase() in setOf("www.trendyol.com", "trendyol.com") &&
            uri.userInfo == null && uri.fragment == null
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
            .put("speedLevel", settings.optInt("speedLevel", 8).coerceIn(1, 10))
            .put("maxScrollSteps", 2500)
            .put("maxDurationMs", 720_000)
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
                            if (request?.isForMainFrame == true && !done.isCompleted) {
                                done.complete(JSONObject().put("reason", "BACKGROUND_HTTP_${response?.statusCode ?: 0}"))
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
            return withTimeout(760_000L) { done.await() }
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
