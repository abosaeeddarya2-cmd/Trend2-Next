package com.trend2.app

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.view.WindowManager
import android.content.Context
import android.content.ContextWrapper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebResourceRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject
import java.net.URI
import kotlin.math.roundToInt

private val Navy = Color(0xFF0B1220)
private val Panel = Color(0xFF142237)
private val Orange = Color(0xFFFF8A36)
private val Muted = Color(0xFFACB9C9)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Trend2Browser() }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Trend2Browser() {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var webViewGeneration by remember { mutableIntStateOf(0) }
    val browserPrefs = remember(context) { context.getSharedPreferences("trend2_browser_state", 0) }
    var address by remember { mutableStateOf(browserPrefs.getString("last_url", "https://www.trendyol.com/") ?: "https://www.trendyol.com/") }
    var pageTitle by remember { mutableStateOf("Trend2 Browser") }
    var currentUrl by remember { mutableStateOf(address) }
    var loading by remember { mutableStateOf(false) }
    var navigationError by remember { mutableStateOf("") }
    val panelPrefs = remember(context) { context.getSharedPreferences("trend2_panel_state", 0) }
    var expanded by remember { mutableStateOf(panelPrefs.getBoolean("expanded", true)) }
    var showSettings by remember { mutableStateOf(false) }
    var selectedStoreId by remember { mutableStateOf("trendyol") }
    var panelOffset by remember { mutableStateOf(Offset(panelPrefs.getFloat("x", 0f), panelPrefs.getFloat("y", 0f))) }
    // Older builds persisted a narrow 260dp width. Migrate it to a usable default.
    var panelWidth by remember {
        mutableFloatStateOf(panelPrefs.getFloat("widthDp", 320f).let { if (it < 280f) 320f else it.coerceIn(260f, 420f) })
    }
    var keepScreenOn by remember { mutableStateOf(browserPrefs.getBoolean("keep_screen_on", false)) }
    var desktopMode by remember { mutableStateOf(browserPrefs.getBoolean("desktop_mode", false)) }
    var pageZoomPercent by remember { mutableFloatStateOf(browserPrefs.getFloat("page_zoom", 100f).coerceIn(50f, 200f)) }
    var selectedPanelTab by remember { mutableStateOf(panelPrefs.getString("activeTab", "control") ?: "control") }
    var bulkLinkUrls by remember { mutableStateOf("") }
    var bulkLinkLabels by remember { mutableStateOf("") }
    var linksMessage by remember { mutableStateOf("اختر المتجر ثم أضف روابط البحث، رابطًا في كل سطر.") }
    var remoteLinks by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var remoteListings by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var dashboardSummary by remember { mutableStateOf<JSONObject?>(null) }
    var serverEvents by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var backupPassword by remember { mutableStateOf("") }
    var backupStatus by remember { mutableStateOf("النسخ مشفر بكلمة مرور ويُحفظ على الجهاز.") }
    var pendingBackupEnvelope by remember { mutableStateOf("") }
    var showStoresSheet by remember { mutableStateOf(false) }
    var showImagesSheet by remember { mutableStateOf(false) }
    var showLogsSheet by remember { mutableStateOf(false) }
    var browserLogs by remember { mutableStateOf(loadBrowserLogs(context)) }
    val density = LocalDensity.current
    var stores by remember { mutableStateOf(loadStoreProfiles(context)) }
    var syncConflictIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showPairing by remember { mutableStateOf(false) }
    var serverBase by remember { mutableStateOf(context.getSharedPreferences("trend2_server", 0).getString("base", "") ?: "") }
    var deviceToken by remember { mutableStateOf(DeviceTokenVault(context).load()) }
    var syncMessage by remember { mutableStateOf(if (deviceToken.isNullOrBlank()) "غير مربوط بالخادم" else "جارٍ التحقق من جلسة الجهاز") }
    var updateManifest by remember { mutableStateOf<AppUpdateManifest?>(null) }
    var downloadedUpdatePath by remember { mutableStateOf("") }
    var updateBusy by remember { mutableStateOf(false) }
    var updateMessage by remember { mutableStateOf("تحقق من وجود تحديث جديد") }
    val scope = rememberCoroutineScope()
    fun recordBrowserEvent(message: String) {
        browserLogs = saveBrowserLog(context, browserLogs, message)
    }
    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.trend2.backup")
    ) { uri ->
        val envelope = pendingBackupEnvelope
        if (uri != null && envelope.isNotBlank()) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(envelope.toByteArray(Charsets.UTF_8)) }
                        ?: error("BACKUP_DESTINATION_UNAVAILABLE")
                }
                backupStatus = "تم حفظ النسخة المشفرة. احتفظ بكلمة المرور لاستعادتها."
                recordBrowserEvent("تم إنشاء نسخة إعدادات مشفرة")
            } catch (error: Exception) { backupStatus = "فشل حفظ النسخة: ${error.message}" }
        }
    }
    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) scope.launch {
            try {
                if (backupPassword.length < 12) error("استخدم كلمة مرور لا تقل عن 12 حرفًا.")
                backupStatus = "جارٍ قراءة الملف وفك التشفير…"
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("BACKUP_FILE_UNAVAILABLE")
                }
                val plaintext = withContext(Dispatchers.IO) { decryptBackupEnvelope(raw, backupPassword) }
                val backup = JSONObject(plaintext)
                if (serverBase.isBlank() || deviceToken.isNullOrBlank()) error("اربط الجهاز بالخادم أولًا.")
                val result = withContext(Dispatchers.IO) {
                    apiRequest(serverBase, "/api/v1/backup/restore", "POST", deviceToken, JSONObject().put("backup", backup))
                }
                backupStatus = "تمت الاستعادة: ${result.optJSONObject("restored")?.optInt("stores", 0) ?: 0} متجرًا. الفحص لا يزال متوقفًا."
                val remote = withContext(Dispatchers.IO) { fetchRemoteStores(serverBase, deviceToken!!) }
                val synced = withContext(Dispatchers.IO) { syncPendingStoreProfiles(context, serverBase, deviceToken!!, remote) }
                stores = synced.profiles
                syncConflictIds = synced.conflicts
                recordBrowserEvent("اكتملت استعادة النسخة الاحتياطية")
            } catch (error: Exception) { backupStatus = "تعذرت الاستعادة: ${error.message ?: "خطأ"}" }
        }
    }
    val selectedStore = stores.firstOrNull { it.id == selectedStoreId } ?: stores.firstOrNull() ?: StoreProfile(
        id = "trendyol", name = "Trendyol", readiness = "FIXTURES_REQUIRED",
        origins = listOf("https://www.trendyol.com"),
        settingsJson = """{"enabled":false,"monitorMode":"advertised_discount","imageAfterMatch":true}""",
        settingsFields = emptyList(), configurationModes = listOf("advertised_discount", "price_history_drop"),
        supportedModes = emptyList()
    )

    BackHandler(enabled = webView?.canGoBack() == true) {
        webView?.goBack()
    }

    DisposableEffect(webView) {
        val activeView = webView
        onDispose {
            activeView?.stopLoading()
            activeView?.destroy()
        }
    }

    DisposableEffect(keepScreenOn) {
        val window = context.findActivity()?.window
        if (keepScreenOn) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    LaunchedEffect(keepScreenOn, desktopMode, pageZoomPercent) {
        browserPrefs.edit()
            .putBoolean("keep_screen_on", keepScreenOn)
            .putBoolean("desktop_mode", desktopMode)
            .putFloat("page_zoom", pageZoomPercent)
            .apply()
    }
    LaunchedEffect(pageZoomPercent, webView) {
        webView?.settings?.textZoom = pageZoomPercent.toInt().coerceIn(50, 200)
    }

    LaunchedEffect(desktopMode, webView) {
        val view = webView ?: return@LaunchedEffect
        view.settings.userAgentString = if (desktopMode) desktopUserAgent(context) else WebSettings.getDefaultUserAgent(context)
        view.settings.useWideViewPort = true
        view.settings.loadWithOverviewMode = desktopMode
        view.reload()
    }

    LaunchedEffect(panelOffset, panelWidth, expanded, selectedPanelTab) {
        panelPrefs.edit().putFloat("x", panelOffset.x).putFloat("y", panelOffset.y)
            .putFloat("widthDp", panelWidth).putBoolean("expanded", expanded)
            .putString("activeTab", selectedPanelTab).apply()
    }

    LaunchedEffect(serverBase, deviceToken) {
        if (!serverBase.isBlank() && !deviceToken.isNullOrBlank()) {
            try {
                val remote = withContext(Dispatchers.IO) { fetchRemoteStores(serverBase, deviceToken!!) }
                val synced = withContext(Dispatchers.IO) { syncPendingStoreProfiles(context, serverBase, deviceToken!!, remote) }
                stores = synced.profiles
                syncConflictIds = synced.conflicts
                if (stores.none { it.id == selectedStoreId }) selectedStoreId = stores.firstOrNull()?.id ?: "trendyol"
                syncMessage = when {
                    synced.conflicts.isNotEmpty() -> "توجد تعارضات إعدادات تحتاج اختيارًا صريحًا: ${synced.conflicts.size}"
                    synced.failedCount == 0 -> "تمت مزامنة ملفات المتاجر من الخادم"
                    else -> "بقيت ${synced.failedCount} إعدادات محلية لم تتزامن؛ تحقق من الاتصال"
                }
            } catch (error: Exception) {
                syncMessage = "تعذر التزامن: ${error.message ?: "خطأ اتصال"}"
            }
        }
    }

    LaunchedEffect(selectedPanelTab, selectedStoreId, serverBase, deviceToken) {
        if (serverBase.isBlank() || deviceToken.isNullOrBlank()) return@LaunchedEffect
        try {
            when (selectedPanelTab) {
                "links" -> remoteLinks = withContext(Dispatchers.IO) { fetchRemoteLinks(serverBase, deviceToken!!, selectedStoreId) }
                "offers" -> remoteListings = withContext(Dispatchers.IO) { fetchRemoteListings(serverBase, deviceToken!!, selectedStoreId) }
                "monitor" -> {
                    val data = withContext(Dispatchers.IO) { fetchDashboardSummary(serverBase, deviceToken!!) }
                    dashboardSummary = data.getJSONObject("summary")
                    serverEvents = withContext(Dispatchers.IO) { fetchServerEvents(serverBase, deviceToken!!, 30) }
                }
                "more" -> serverEvents = withContext(Dispatchers.IO) { fetchServerEvents(serverBase, deviceToken!!, 100) }
            }
        } catch (error: Exception) {
            val message = "تعذر تحميل بيانات القسم: ${error.message ?: "خطأ اتصال"}"
            if (selectedPanelTab == "links") linksMessage = message
            else if (selectedPanelTab == "more") syncMessage = message
            else updateMessage = message
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Orange, background = Navy, surface = Panel, onSurface = Color.White,
        onBackground = Color.White, secondary = Muted
    )) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Navy)) {
            val viewportWidth = maxWidth
            val viewportHeight = maxHeight
            val effectivePanelWidth = minOf(panelWidth.dp, (viewportWidth - 24.dp).coerceAtLeast(260.dp))
            val panelMaxHeight = (viewportHeight - 180.dp).coerceAtLeast(260.dp)
            key(webViewGeneration) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        settings.setSupportMultipleWindows(false)
                        settings.safeBrowsingEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = desktopMode
                        settings.userAgentString = if (desktopMode) desktopUserAgent(ctx) else WebSettings.getDefaultUserAgent(ctx)
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                loading = true
                                navigationError = ""
                                if (!url.isNullOrBlank()) {
                                    currentUrl = url; address = url
                                    selectedStoreId = storeIdFor(url, stores) ?: selectedStoreId
                                    recordBrowserEvent("بدأ تحميل ${safeHostLabel(url)}")
                                }
                            }
                            override fun onPageFinished(view: WebView?, url: String?) {
                                loading = false
                                if (!url.isNullOrBlank()) {
                                    currentUrl = url; address = url; pageTitle = view?.title ?: url
                                    browserPrefs.edit().putString("last_url", url).apply()
                                    recordBrowserEvent("اكتمل التحميل ${safeHostLabel(url)}")
                                }
                            }
                            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: android.webkit.WebResourceError?) {
                                if (request?.isForMainFrame == true) {
                                    loading = false
                                    navigationError = "تعذر تحميل الصفحة: ${error?.description ?: "خطأ اتصال"}"
                                    recordBrowserEvent(navigationError)
                                }
                            }
                            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                if (view != null && webView === view) {
                                    loading = false
                                    navigationError = "توقفت عملية عرض الصفحة؛ أُعيد إنشاء المتصفح لاستعادة العمل."
                                    webView = null
                                    webViewGeneration += 1
                                }
                                // The keyed AndroidView and DisposableEffect release the dead renderer.
                                return true
                            }
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val uri = request?.url ?: return true
                                // Only HTTPS is handled inside this browser. External schemes never receive app privileges.
                                return uri.scheme != "https"
                            }
                        }
                        webChromeClient = WebChromeClient()
                        loadUrl(currentUrl)
                        webView = this
                    }
                }, update = { if (webView !== it) webView = it }
            )
            }

            // Compose-owned panel: mounted in the very first composition, independently from WebView/DOM.
            Card(
                modifier = Modifier
                    .offset { IntOffset(panelOffset.x.roundToInt(), panelOffset.y.roundToInt()) }
                    .align(Alignment.TopStart)
                    .padding(top = 12.dp, start = 12.dp)
                    .width(effectivePanelWidth)
                    .heightIn(max = panelMaxHeight),
                colors = CardDefaults.cardColors(containerColor = Panel.copy(alpha = 0.97f)),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 10.dp)
            ) {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "⠿",
                            color = Orange,
                            modifier = Modifier
                                .background(Navy, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                                .pointerInput(viewportWidth, viewportHeight, panelWidth) {
                                    detectDragGestures { change, drag ->
                                        change.consume()
                                        val maxX = with(density) { (viewportWidth - effectivePanelWidth - 24.dp).toPx() }.coerceAtLeast(0f)
                                        val maxY = with(density) { (viewportHeight - panelMaxHeight - 150.dp).toPx() }.coerceAtLeast(0f)
                                        panelOffset = Offset(
                                            (panelOffset.x + drag.x).coerceIn(0f, maxX),
                                            (panelOffset.y + drag.y).coerceIn(0f, maxY)
                                        )
                                    }
                                }
                        )
                        Column(Modifier.weight(1f)) {
                            Text("TREND2 NEXT", color = Orange, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            Text(selectedStore.name, color = Color.White, fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "طي" else "فتح") }
                    }
                    if (expanded) {
                        Text(if (loading) "تحميل الصفحة…" else "${readinessArabic(selectedStore.readiness)} · الفحص الآلي غير متاح قبل الاعتماد", color = Muted, style = MaterialTheme.typography.labelSmall)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            stores.forEach { item ->
                                FilterChip(selected = selectedStoreId == item.id, onClick = { selectedStoreId = item.id }, label = { Text(item.name, maxLines = 1) })
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { showSettings = true }, modifier = Modifier.weight(1f)) {
                                Text("إعدادات المتجر", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(onClick = { showPairing = true }, modifier = Modifier.weight(1f)) {
                                Text(if (deviceToken.isNullOrBlank()) "ربط الخادم" else "حالة الربط", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Button(
                            onClick = { /* no active adapter has passed release gates */ },
                            enabled = false,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("بدء الفحص غير متاح قبل اعتماد محرك المتجر") }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { showStoresSheet = true }, modifier = Modifier.weight(1f)) { Text("القوائم", maxLines = 1) }
                            OutlinedButton(onClick = { showImagesSheet = true }, modifier = Modifier.weight(1f)) { Text("الصور", maxLines = 1) }
                            OutlinedButton(onClick = { showLogsSheet = true }, modifier = Modifier.weight(1f)) { Text("السجلات", maxLines = 1) }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Text("إبقاء الشاشة مضاءة", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                Text("يظل الهاتف مستيقظًا أثناء بقاء التطبيق ظاهرًا", color = Muted, style = MaterialTheme.typography.labelSmall)
                            }
                            Switch(checked = keepScreenOn, onCheckedChange = {
                                keepScreenOn = it
                                recordBrowserEvent(if (it) "تم تفعيل إبقاء الشاشة مضاءة" else "تم إيقاف إبقاء الشاشة مضاءة")
                            })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Text("وضع سطح المكتب", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                Text("يغيّر هوية المتصفح وعرض الصفحة؛ قد تتطلب بعض المواقع إعادة تسجيل الدخول", color = Muted, style = MaterialTheme.typography.labelSmall)
                            }
                            Switch(checked = desktopMode, onCheckedChange = {
                                desktopMode = it
                                recordBrowserEvent(if (it) "تم تفعيل وضع سطح المكتب" else "تم إيقاف وضع سطح المكتب")
                            })
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    if (serverBase.isBlank() || deviceToken.isNullOrBlank()) {
                                        syncMessage = "اربط الجهاز بالخادم أولًا لتحديث قائمة المتاجر."
                                    } else {
                                        syncMessage = "جارٍ تحديث المتاجر والإعدادات…"
                                        try {
                                            val remote = withContext(Dispatchers.IO) { fetchRemoteStores(serverBase, deviceToken!!) }
                                            val synced = withContext(Dispatchers.IO) { syncPendingStoreProfiles(context, serverBase, deviceToken!!, remote) }
                                            stores = synced.profiles
                                            syncConflictIds = synced.conflicts
                                            if (stores.none { it.id == selectedStoreId }) selectedStoreId = stores.firstOrNull()?.id ?: "trendyol"
                                            syncMessage = when {
                                                synced.conflicts.isNotEmpty() -> "تم التحديث؛ توجد ${synced.conflicts.size} تعارضات تحتاج قرارك."
                                                synced.failedCount == 0 -> "تم تحديث قائمة المتاجر والإعدادات من الخادم."
                                                else -> "تم التحديث مع بقاء ${synced.failedCount} إعدادات محلية غير متزامنة."
                                            }
                                        } catch (error: Exception) {
                                            syncMessage = "فشل تحديث المتاجر: ${error.message ?: "خطأ اتصال"}"
                                        }
                                    }
                                }
                            },
                            enabled = !deviceToken.isNullOrBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("تحديث قائمة المتاجر والإعدادات") }
                        Text(syncMessage, color = Muted, style = MaterialTheme.typography.labelSmall)
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    if (serverBase.isBlank()) {
                                        updateMessage = "اربط التطبيق بعنوان خادم التحديثات أولًا."
                                    } else {
                                        updateBusy = true
                                        updateMessage = "جارٍ التحقق من الإصدار…"
                                        try {
                                            val installedVersionCode = AppUpdater.installedVersionCode(context)
                                            val manifest = withContext(Dispatchers.IO) { AppUpdater.check(serverBase, context.packageName, installedVersionCode) }
                                            updateManifest = manifest
                                            downloadedUpdatePath = ""
                                            updateMessage = if (manifest == null) "لا يوجد إصدار أحدث منشور حاليًا." else "${if (manifest.mandatory || installedVersionCode < manifest.minSupportedVersionCode) "تحديث مطلوب" else "يتوفر تحديث"}: ${manifest.versionName} (بناء ${manifest.versionCode}). ${manifest.releaseNotes}"
                                        } catch (error: Exception) {
                                            updateMessage = "تعذر التحقق من التحديث: ${error.message ?: "خطأ اتصال"}"
                                        } finally { updateBusy = false }
                                    }
                                }
                            }, enabled = !updateBusy, modifier = Modifier.fillMaxWidth()
                        ) { Text(if (updateBusy) "جارٍ التحقق…" else "التحقق من تحديث التطبيق") }
                        if (updateManifest != null) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        updateBusy = true
                                        updateMessage = "جارٍ تنزيل حزمة التحديث والتحقق من بصمتها…"
                                        try {
                                            val apk = withContext(Dispatchers.IO) { AppUpdater.download(context, updateManifest!!) }
                                            downloadedUpdatePath = apk.absolutePath
                                            updateMessage = "اكتمل التنزيل والتحقق من SHA-256. اضغط تثبيت، ثم وافق من مثبت Android."
                                        } catch (error: Exception) {
                                            updateMessage = "فشل تنزيل التحديث أو التحقق منه: ${error.message ?: "خطأ"}"
                                        } finally { updateBusy = false }
                                    }
                                }, enabled = !updateBusy, modifier = Modifier.fillMaxWidth()
                            ) { Text("تنزيل التحديث ${updateManifest!!.versionName}") }
                        }
                        if (downloadedUpdatePath.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    try {
                                        AppUpdater.install(context, java.io.File(downloadedUpdatePath))
                                        updateMessage = "فتح مثبت Android؛ أكمل الموافقة لتثبيت التحديث."
                                    } catch (error: Exception) {
                                        updateMessage = if (error.message == "INSTALL_PERMISSION_REQUIRED") "امنح Trend2 إذن تثبيت التطبيقات من هذا المصدر، ثم اضغط تثبيت مجددًا." else "تعذر فتح مثبت Android: ${error.message}"
                                    }
                                }, modifier = Modifier.fillMaxWidth()
                            ) { Text("تثبيت التحديث") }
                        }
                        Text(updateMessage, color = Muted, style = MaterialTheme.typography.labelSmall)
                        if (navigationError.isNotBlank()) Text(navigationError, color = Orange, style = MaterialTheme.typography.labelSmall)
                        Text("عرض اللوحة", color = Muted, style = MaterialTheme.typography.labelSmall)
                        Slider(value = panelWidth.coerceIn(260f, 420f), onValueChange = { panelWidth = it }, valueRange = 260f..420f, steps = 7)
                        Text("يمكن تمرير محتوى اللوحة رأسيًا. اسحب من مقبض ⠿ لتحريكها، ويُحفظ العرض والموضع والحالة.", color = Muted, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            Surface(color = Panel.copy(alpha = .98f), modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(), shadowElevation = 12.dp) {
                Column(Modifier.navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp),
                        placeholder = { Text("عنوان HTTPS", fontSize = 12.sp, maxLines = 1) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        trailingIcon = {
                            TextButton(onClick = { loadAddress(webView, address) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                                Text("فتح", fontSize = 12.sp)
                            }
                        }
                    )
                    Row(horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        IconButton(onClick = { if (webView?.canGoBack() == true) webView?.goBack() }, modifier = Modifier.size(38.dp)) { Icon(Icons.Default.ArrowBack, contentDescription = "رجوع", tint = Color.White, modifier = Modifier.size(20.dp)) }
                        IconButton(onClick = { if (webView?.canGoForward() == true) webView?.goForward() }, modifier = Modifier.size(38.dp)) { Icon(Icons.Default.ArrowForward, contentDescription = "تقدم", tint = Color.White, modifier = Modifier.size(20.dp)) }
                        IconButton(onClick = { webView?.reload() }, modifier = Modifier.size(38.dp)) { Icon(Icons.Default.Refresh, contentDescription = "إعادة تحميل", tint = Color.White, modifier = Modifier.size(20.dp)) }
                        IconButton(onClick = { webView?.stopLoading(); loading = false }, modifier = Modifier.size(38.dp)) { Icon(Icons.Default.Stop, contentDescription = "إيقاف التحميل", tint = Color.White, modifier = Modifier.size(20.dp)) }
                    }
                }
            }
        }

        if (showSettings) {
            ModalBottomSheet(onDismissRequest = { showSettings = false }, containerColor = Panel) {
                StoreSettingsSheet(
                    store = selectedStore,
                    hasSyncConflict = selectedStore.id in syncConflictIds,
                    onSave = { updated ->
                        saveStoreProfile(context, updated, pendingSync = true)
                        stores = stores.map { if (it.id == updated.id) updated else it }
                        showSettings = false
                        if (updated.id in syncConflictIds) {
                            syncMessage = "حُفظ التعديل محليًا. اختر نسخة الخادم أو استبدلها بنسخة الهاتف صراحةً."
                        } else if (!serverBase.isBlank() && !deviceToken.isNullOrBlank()) {
                            scope.launch {
                                try {
                                    val saved = withContext(Dispatchers.IO) { updateRemoteStoreSettings(serverBase, deviceToken!!, updated) }
                                    withContext(Dispatchers.IO) { saveStoreProfile(context, saved, pendingSync = false) }
                                    stores = stores.map { if (it.id == saved.id) saved else it }
                                    syncConflictIds = syncConflictIds - saved.id
                                    syncMessage = "تم حفظ ${saved.name} في الخادم وتأكيد الإصدار ${saved.settingsVersion}"
                                } catch (error: Exception) {
                                    if (error.message?.contains("VERSION_CONFLICT") == true) syncConflictIds = syncConflictIds + updated.id
                                    syncMessage = if (updated.id in syncConflictIds || error.message?.contains("VERSION_CONFLICT") == true)
                                        "اكتُشف تعارض إصدار. لم تُستبدل إعدادات الخادم؛ افتح الإعدادات واختر طريقة الحل."
                                    else "حُفظ محليًا فقط؛ فشل مزامنة الخادم: ${error.message}"
                                }
                            }
                        } else syncMessage = "حُفظت التغييرات محليًا فقط؛ اربط الجهاز لمزامنتها مع Telegram"
                    },
                    onUseServer = {
                        scope.launch {
                            try {
                                val latest = withContext(Dispatchers.IO) { fetchRemoteStores(serverBase, deviceToken!!) }.firstOrNull { it.id == selectedStore.id }
                                    ?: error("STORE_NOT_FOUND")
                                withContext(Dispatchers.IO) { saveStoreProfile(context, latest, pendingSync = false) }
                                stores = stores.map { if (it.id == latest.id) latest else it }
                                syncConflictIds = syncConflictIds - latest.id
                                syncMessage = "اعتمدت إعدادات ${latest.name} من الخادم."
                                showSettings = false
                            } catch (error: Exception) { syncMessage = "تعذر اعتماد نسخة الخادم: ${error.message}" }
                        }
                    },
                    onForceLocal = { localCopy ->
                        scope.launch {
                            try {
                                val latest = withContext(Dispatchers.IO) { fetchRemoteStores(serverBase, deviceToken!!) }.firstOrNull { it.id == localCopy.id }
                                    ?: error("STORE_NOT_FOUND")
                                val saved = withContext(Dispatchers.IO) { updateRemoteStoreSettings(serverBase, deviceToken!!, latest.copy(settingsJson = localCopy.settingsJson)) }
                                withContext(Dispatchers.IO) { saveStoreProfile(context, saved, pendingSync = false) }
                                stores = stores.map { if (it.id == saved.id) saved else it }
                                syncConflictIds = syncConflictIds - saved.id
                                syncMessage = "استُبدلت إعدادات الخادم بنسخة الهاتف بعد تأكيدك. الإصدار ${saved.settingsVersion}."
                                showSettings = false
                            } catch (error: Exception) { syncMessage = "تعذر إرسال نسخة الهاتف: ${error.message}" }
                        }
                    },
                    onDismiss = { showSettings = false }
                )
            }
        }
        if (showStoresSheet) {
            ModalBottomSheet(onDismissRequest = { showStoresSheet = false }, containerColor = Panel) {
                StoreListSheet(
                    stores = stores,
                    selectedStoreId = selectedStoreId,
                    onSelect = { selectedStoreId = it; showStoresSheet = false },
                    onDismiss = { showStoresSheet = false }
                )
            }
        }
        if (showImagesSheet) {
            ModalBottomSheet(onDismissRequest = { showImagesSheet = false }, containerColor = Panel) {
                ImagesGallerySheet(onDismiss = { showImagesSheet = false })
            }
        }
        if (showLogsSheet) {
            ModalBottomSheet(onDismissRequest = { showLogsSheet = false }, containerColor = Panel) {
                BrowserLogsSheet(
                    logs = browserLogs,
                    onClear = {
                        browserLogs = emptyList()
                        saveBrowserLog(context, emptyList(), null)
                    },
                    onDismiss = { showLogsSheet = false }
                )
            }
        }
        if (showPairing) {
            ModalBottomSheet(onDismissRequest = { showPairing = false }, containerColor = Panel) {
                PairingSheet(serverBase = serverBase, tokenExists = !deviceToken.isNullOrBlank(), onPair = { base, code ->
                    scope.launch {
                        syncMessage = "جارٍ إقران الجهاز…"
                        try {
                            val token = withContext(Dispatchers.IO) { enrollDevice(base, code) }
                            DeviceTokenVault(context).save(token)
                            context.getSharedPreferences("trend2_server", 0).edit().putString("base", base.trimEnd('/')).apply()
                            serverBase = base.trimEnd('/'); deviceToken = token
                            val remote = withContext(Dispatchers.IO) { fetchRemoteStores(serverBase, token) }
                            val synced = withContext(Dispatchers.IO) { syncPendingStoreProfiles(context, serverBase, token, remote) }
                            stores = synced.profiles
                            syncConflictIds = synced.conflicts
                            syncMessage = when {
                                synced.conflicts.isNotEmpty() -> "تم الربط؛ توجد ${synced.conflicts.size} تعارضات تحتاج اختيارًا صريحًا"
                                synced.failedCount == 0 -> "تم ربط الجهاز ومزامنة المتاجر"
                                else -> "تم الربط؛ توجد ${synced.failedCount} إعدادات محلية لم تتزامن بعد"
                            }
                            showPairing = false
                        } catch (error: Exception) { syncMessage = "فشل الاقتران: ${error.message}" }
                    }
                }, onUnpair = {
                    DeviceTokenVault(context).clear(); deviceToken = null; syncMessage = "تم فصل جلسة الجهاز محليًا"; showPairing = false
                })
            }
        }
    }
}


private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun desktopUserAgent(context: Context): String {
    val defaultAgent = WebSettings.getDefaultUserAgent(context)
    val chromeVersion = Regex("Chrome/([0-9.]+)").find(defaultAgent)?.groupValues?.getOrNull(1) ?: "120.0.0.0"
    return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromeVersion Safari/537.36"
}

private fun safeHostLabel(url: String): String = try {
    URI(url).host?.lowercase() ?: "صفحة"
} catch (_: Exception) { "صفحة" }

private fun loadBrowserLogs(context: Context): List<String> = try {
    val raw = context.getSharedPreferences("trend2_browser_state", 0).getString("browser_events", "[]") ?: "[]"
    val array = org.json.JSONArray(raw)
    (0 until array.length()).mapNotNull { array.optString(it).takeIf { value -> value.isNotBlank() } }
} catch (_: Exception) { emptyList() }

private fun saveBrowserLog(context: Context, current: List<String>, message: String?): List<String> {
    val next = if (message == null) current else {
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        (current + "$time · $message").takeLast(100)
    }
    context.getSharedPreferences("trend2_browser_state", 0).edit()
        .putString("browser_events", org.json.JSONArray(next).toString())
        .apply()
    return next
}

@Composable
private fun StoreListSheet(
    stores: List<StoreProfile>,
    selectedStoreId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("قائمة المتاجر", color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("هذه قائمة المتاجر المعرّفة في التطبيق. قوائم المنتجات المحفوظة لم تُنفّذ بعد.", color = Muted, style = MaterialTheme.typography.bodySmall)
        stores.forEach { store ->
            OutlinedButton(onClick = { onSelect(store.id) }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
                    Text(store.name, color = Color.White, maxLines = 1)
                    Text(
                        "${readinessArabic(store.readiness)}${if (store.id == selectedStoreId) " · محدد" else ""}",
                        color = Muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("إغلاق") }
    }
}

@Composable
private fun ImagesGallerySheet(onDismiss: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(20.dp).padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("صور المنتجات", color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(
            "لا توجد صور منتجات محفوظة بعد. عامل جلب الصور وربطها بنتائج الفحص لم يُنفّذ في هذا الإصدار؛ لن نعرض صورًا تجريبية على أنها نتائج حقيقية.",
            color = Muted,
            style = MaterialTheme.typography.bodyMedium
        )
        OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("إغلاق") }
    }
}

@Composable
private fun BrowserLogsSheet(logs: List<String>, onClear: () -> Unit, onDismiss: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("سجل المتصفح", color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("هذا سجل محلي لتحميل الصفحات وأخطاء التنقل وتغييرات وضع العرض، وليس سجل فحص المنتجات.", color = Muted, style = MaterialTheme.typography.bodySmall)
        if (logs.isEmpty()) {
            Text("لا توجد أحداث مسجلة حتى الآن.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        } else {
            logs.asReversed().forEach { line ->
                Text(line, color = Color.White, style = MaterialTheme.typography.bodySmall)
                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onClear, modifier = Modifier.weight(1f)) { Text("مسح السجل") }
            Button(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("إغلاق") }
        }
    }
}

private data class StoreSettingField(
    val key: String, val label: String, val type: String,
    val options: List<String> = emptyList(), val min: Double? = null,
    val max: Double? = null, val step: Double? = null,
    val defaultValue: String = "", val locked: Boolean = false,
    val visibleWhen: Map<String, String> = emptyMap()
)

private data class StoreProfile(
    val id: String,
    val name: String,
    val readiness: String,
    val origins: List<String>,
    val settingsJson: String,
    val settingsFields: List<StoreSettingField>,
    val configurationModes: List<String>,
    val supportedModes: List<String>,
    val settingsVersion: Int = 1,
    val description: String = ""
) {
    fun settings(): JSONObject = JSONObject(settingsJson)
    fun enabled(): Boolean = settings().optBoolean("enabled", false)
    fun mode(): String = settings().optString("monitorMode", "price_history_drop")
}

private fun jsonStringList(array: org.json.JSONArray?): List<String> =
    if (array == null) emptyList() else (0 until array.length()).mapNotNull { i -> array.optString(i).takeIf { it.isNotBlank() } }

private fun parseSettingFields(array: org.json.JSONArray?): List<StoreSettingField> {
    if (array == null) return emptyList()
    return (0 until array.length()).mapNotNull { i ->
        val item = array.optJSONObject(i) ?: return@mapNotNull null
        val visible = item.optJSONObject("visibleWhen")
        val visibleMap = mutableMapOf<String, String>()
        if (visible != null) {
            val keys = visible.keys()
            while (keys.hasNext()) { val key = keys.next(); visibleMap[key] = visible.opt(key).toString() }
        }
        val min = if (item.has("min") && !item.isNull("min")) item.optDouble("min") else null
        val max = if (item.has("max") && !item.isNull("max")) item.optDouble("max") else null
        val step = if (item.has("step") && !item.isNull("step")) item.optDouble("step") else null
        StoreSettingField(
            key = item.optString("key"), label = item.optString("label", item.optString("key")),
            type = item.optString("type", "text"), options = jsonStringList(item.optJSONArray("options")),
            min = min, max = max, step = step, defaultValue = item.opt("default")?.toString() ?: "",
            locked = item.optBoolean("locked", item.optString("type") == "readonly_boolean"), visibleWhen = visibleMap
        )
    }.filter { it.key.isNotBlank() }
}

private fun profileFromJson(item: JSONObject, context: Context? = null): StoreProfile {
    val id = item.optString("storeId", item.optString("id"))
    val settingsObject = item.optJSONObject("settings") ?: JSONObject()
    val localSettings = context?.getSharedPreferences("trend2_store_settings", 0)?.getString("$id.settings", null)
    val settingsJson = localSettings ?: settingsObject.toString()
    val schema = item.optJSONObject("settingsSchema")
    return StoreProfile(
        id = id,
        name = item.optString("name", id),
        readiness = item.optString("readiness", "BROWSE_ONLY"),
        origins = jsonStringList(item.optJSONArray("origins")),
        settingsJson = settingsJson,
        settingsFields = parseSettingFields(schema?.optJSONArray("fields")),
        configurationModes = jsonStringList(item.optJSONArray("configurationModes") ?: schema?.optJSONArray("configurationModes")),
        supportedModes = jsonStringList(item.optJSONArray("supportedModes") ?: schema?.optJSONArray("supportedModes")),
        settingsVersion = item.optInt("settingsVersion", 1),
        description = item.optString("description", "")
    )
}

private fun loadStoreProfiles(context: Context): List<StoreProfile> {
    return try {
        val root = JSONObject(context.assets.open("store-catalog.json").bufferedReader().use { it.readText() })
        val array = root.getJSONArray("stores")
        (0 until array.length()).map { i -> profileFromJson(array.getJSONObject(i), context) }
    } catch (_: Exception) { emptyList() }
}

private fun saveStoreProfile(context: Context, store: StoreProfile, pendingSync: Boolean) {
    val prefs = context.getSharedPreferences("trend2_store_settings", 0)
    val edit = prefs.edit()
        .putString("${store.id}.settings", store.settingsJson)
        .putBoolean("${store.id}.pendingSync", pendingSync)
    if (pendingSync) {
        // Preserve the original base version across repeated offline edits.
        if (!prefs.contains("${store.id}.pendingBaseVersion")) {
            edit.putInt("${store.id}.pendingBaseVersion", store.settingsVersion)
        }
    } else {
        edit.remove("${store.id}.pendingBaseVersion")
    }
    edit.apply()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StoreSettingsSheet(
    store: StoreProfile,
    hasSyncConflict: Boolean,
    onSave: (StoreProfile) -> Unit,
    onUseServer: () -> Unit,
    onForceLocal: (StoreProfile) -> Unit,
    onDismiss: () -> Unit
) {
    var settingsJson by remember(store.id, store.settingsVersion, store.settingsJson) { mutableStateOf(store.settingsJson) }
    val settings = remember(settingsJson) { JSONObject(settingsJson) }
    fun update(key: String, value: Any) {
        val copy = JSONObject(settingsJson)
        copy.put(key, value)
        settingsJson = copy.toString()
    }
    fun visible(field: StoreSettingField): Boolean = field.visibleWhen.all { (key, expected) -> settings.opt(key)?.toString() == expected }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 36.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("إعدادات ${store.name}", style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold)
        Text("${readinessArabic(store.readiness)} — لكل متجر ملف إعدادات مستقل. الإعدادات المتقدمة تُقرأ من مخطط الخادم نفسه.", color = Muted, style = MaterialTheme.typography.bodySmall)
        if (hasSyncConflict) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF4A2E1B))) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("تعارض في إصدار الإعدادات", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("تغيرت إعدادات هذا المتجر على الخادم بعد آخر نسخة محلية. لم نكتب فوق أي نسخة. اختر اعتماد الخادم أو إرسال نسخة الهاتف بعد مراجعتها.", color = Color.White, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = onUseServer, modifier = Modifier.fillMaxWidth()) { Text("اعتماد إعدادات الخادم") }
                    Button(onClick = { onForceLocal(store.copy(settingsJson = settingsJson)) }, modifier = Modifier.fillMaxWidth()) { Text("استبدال إعدادات الخادم بنسخة الهاتف") }
                }
            }
        }
        store.settingsFields.filter(::visible).forEach { field ->
            val value = settings.opt(field.key)
            when (field.type) {
                "boolean" -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(field.label, color = Color.White, modifier = Modifier.weight(1f))
                    Switch(checked = settings.optBoolean(field.key, false), onCheckedChange = { next -> update(field.key, next) }, enabled = !(field.key == "enabled" && store.readiness != "SCAN_READY"))
                }
                "readonly_boolean" -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(field.label, color = Color.White, modifier = Modifier.weight(1f))
                    Checkbox(checked = true, onCheckedChange = null, enabled = false)
                }
                "select" -> {
                    var menuOpen by remember(store.id, field.key) { mutableStateOf(false) }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(field.label, color = Color.White)
                        Box {
                            OutlinedButton(onClick = { menuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(settings.optString(field.key, field.defaultValue).let { selected ->
                                    when (selected) {
                                        "advertised_discount" -> "الخصم المعلن"
                                        "price_history_drop" -> "هبوط السعر التاريخي"
                                        "same_seller" -> "نفس البائع"
                                        "any_confirmed_seller" -> "أي بائع مؤكد"
                                        "official_only" -> "البائع الرسمي فقط"
                                        "new_only" -> "جديد فقط"
                                        "same_condition" -> "نفس الحالة"
                                        "all_separate" -> "كل حالة منفصلة"
                                        "highest_confirmed_in_window" -> "أعلى سعر مؤكد ضمن المدة"
                                        "previous_confirmed" -> "آخر سعر مؤكد"
                                        "keep_conditions_separate" -> "فصل الحالات"
                                        "price_pair_and_badge" -> "السعر مع شارة الخصم"
                                        "price_pair_only" -> "زوج السعر فقط"
                                        else -> selected
                                    }
                                }) }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                field.options.forEach { option ->
                                    DropdownMenuItem(text = { Text(option) }, onClick = { update(field.key, option); menuOpen = false })
                                }
                            }
                        }
                    }
                }
                "number", "integer", "time" -> SettingInput(field.label, value?.toString() ?: field.defaultValue, { raw ->
                    val typed: Any = when (field.type) {
                        "integer" -> raw.toIntOrNull() ?: raw
                        "number" -> raw.toDoubleOrNull() ?: raw
                        else -> raw
                    }
                    update(field.key, typed)
                }, field.min, field.max, field.step, field.type == "time")
            }
            if (field.locked) Text("قيد ثابت لحماية دقة التنبيهات والموارد.", color = Muted, style = MaterialTheme.typography.labelSmall)
        }
        if (store.readiness != "SCAN_READY") Text("لن يبدأ الفحص الآلي قبل اعتماد مصدر البيانات والمحرك والمسارات والاختبارات.", color = Orange, style = MaterialTheme.typography.bodySmall)
        Button(onClick = { onSave(store.copy(settingsJson = settingsJson)) }, modifier = Modifier.fillMaxWidth()) { Text("حفظ إعدادات المتجر") }
        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("إغلاق") }
    }
}

@Composable
private fun SettingInput(label: String, value: String, onValue: (String) -> Unit, min: Double? = null, max: Double? = null, step: Double? = null, time: Boolean = false) {
    OutlinedTextField(
        value = value, onValueChange = onValue, label = { Text(label) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (time) KeyboardType.Text else KeyboardType.Decimal),
        placeholder = { if (min != null || max != null) Text("${min ?: "—"} إلى ${max ?: "—"}") }
    )
}

private fun loadAddress(webView: WebView?, raw: String) {
    try {
        val uri = URI(raw.trim())
        if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) return
        webView?.loadUrl(uri.toASCIIString())
    } catch (_: Exception) { }
}

private fun storeIdFor(url: String, stores: List<StoreProfile>): String? {
    return try {
        val host = URI(url).host?.lowercase() ?: return null
        stores.firstOrNull { store -> store.origins.any { origin ->
            try { URI(origin).host?.lowercase() == host } catch (_: Exception) { false }
        } }?.id
    } catch (_: Exception) { null }
}

private fun validateApiBase(base: String): String {
    val uri = URI(base.trim().trimEnd('/'))
    require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null &&
        (uri.port == -1 || uri.port == 443) && (uri.path.isNullOrBlank() || uri.path == "/") &&
        uri.query == null && uri.fragment == null) { "استخدم عنوان خادم HTTPS أساسيًا دون مسار أو بيانات إضافية" }
    return uri.toString().trimEnd('/')
}

private fun apiRequest(base: String, path: String, method: String, token: String? = null, body: JSONObject? = null, ifMatch: Int? = null): JSONObject {
    val normalized = validateApiBase(base)
    val connection = (URI("$normalized$path").toURL().openConnection() as java.net.HttpURLConnection).apply {
        instanceFollowRedirects = false
        requestMethod = method; connectTimeout = 12_000; readTimeout = 12_000
        setRequestProperty("Accept", "application/json")
        if (token != null) setRequestProperty("Authorization", "Bearer $token")
        if (ifMatch != null) setRequestProperty("If-Match", ifMatch.toString())
        if (body != null) { doOutput = true; setRequestProperty("Content-Type", "application/json; charset=utf-8") }
    }
    try {
        if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        if (code in 300..399) throw IllegalStateException("API_REDIRECT_BLOCKED")
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: "{}"
        val json = JSONObject(text)
        if (code !in 200..299) throw IllegalStateException(json.optString("error", "HTTP_$code"))
        return json
    } finally { connection.disconnect() }
}

private fun enrollDevice(base: String, code: String): String {
    val body = JSONObject().put("code", code.trim().uppercase()).put("deviceName", android.os.Build.MODEL ?: "Android")
    val response = apiRequest(base, "/api/v1/devices/enroll", "POST", body = body)
    return response.getString("token")
}

private fun fetchRemoteStores(base: String, token: String): List<StoreProfile> {
    val response = apiRequest(base, "/api/v1/stores", "GET", token)
    val array = response.getJSONArray("stores")
    // Remote settings are authoritative. Local settings are applied only by the
    // explicit pending-sync branch, never while parsing the server response.
    return (0 until array.length()).map { i -> profileFromJson(array.getJSONObject(i), null) }
}

private data class StoreSyncResult(
    val profiles: List<StoreProfile>,
    val failedCount: Int,
    val conflicts: Set<String>
)

private fun syncPendingStoreProfiles(context: Context, base: String, token: String, remote: List<StoreProfile>): StoreSyncResult {
    val prefs = context.getSharedPreferences("trend2_store_settings", 0)
    var failed = 0
    val conflicts = linkedSetOf<String>()
    val profiles = remote.map { serverProfile ->
        if (!prefs.getBoolean("${serverProfile.id}.pendingSync", false)) {
            saveStoreProfile(context, serverProfile, pendingSync = false)
            serverProfile
        } else {
            val localJson = prefs.getString("${serverProfile.id}.settings", null)
            val baseVersionKnown = prefs.contains("${serverProfile.id}.pendingBaseVersion")
            val baseVersion = if (baseVersionKnown) prefs.getInt("${serverProfile.id}.pendingBaseVersion", -1) else -1
            if (localJson == null) {
                saveStoreProfile(context, serverProfile, pendingSync = false)
                serverProfile
            } else if (!baseVersionKnown || baseVersion != serverProfile.settingsVersion) {
                // An unknown or stale base is a conflict: never overwrite remote settings silently.
                conflicts += serverProfile.id
                serverProfile.copy(settingsJson = localJson)
            } else {
                val localProfile = serverProfile.copy(settingsJson = localJson)
                try {
                    val saved = updateRemoteStoreSettings(base, token, localProfile)
                    saveStoreProfile(context, saved, pendingSync = false)
                    saved
                } catch (error: Exception) {
                    if (error.message?.contains("VERSION_CONFLICT") == true) conflicts += serverProfile.id else failed += 1
                    localProfile
                }
            }
        }
    }
    return StoreSyncResult(profiles, failed, conflicts)
}

private fun updateRemoteStoreSettings(base: String, token: String, store: StoreProfile): StoreProfile {
    val body = JSONObject().put("expectedVersion", store.settingsVersion).put("settings", JSONObject(store.settingsJson))
    val response = apiRequest(base, "/api/v1/stores/${store.id}/settings", "PUT", token, body, store.settingsVersion)
    val saved = response.getJSONObject("profile")
    val settings = saved.optJSONObject("settings") ?: JSONObject(store.settingsJson)
    return store.copy(settingsJson = settings.toString(), settingsVersion = saved.optInt("settingsVersion", store.settingsVersion + 1))
}

private class DeviceTokenVault(private val context: Context) {
    private val alias = "trend2-next-device-token-key"
    private val prefs = context.getSharedPreferences("trend2_secure_session", Context.MODE_PRIVATE)
    private fun key(): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).setUserAuthenticationRequired(false).build())
        return generator.generateKey()
    }
    fun save(token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val combined = cipher.iv + encrypted
        prefs.edit().putString("token", Base64.encodeToString(combined, Base64.NO_WRAP)).apply()
    }
    fun load(): String? {
        return try {
            val raw = prefs.getString("token", null) ?: return null
            val combined = Base64.decode(raw, Base64.NO_WRAP)
            if (combined.size <= 12) return null
            val iv = combined.copyOfRange(0, 12); val encrypted = combined.copyOfRange(12, combined.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (_: Exception) { null }
    }
    fun clear() { prefs.edit().remove("token").apply() }
}

@Composable
private fun PairingSheet(serverBase: String, tokenExists: Boolean, onPair: (String, String) -> Unit, onUnpair: () -> Unit) {
    var base by remember { mutableStateOf(serverBase) }
    var code by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("ربط Trend2 بالخادم", color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("افتح Telegram Mini App واضغط «إنشاء رمز اقتران»، ثم أدخل الرمز هنا. لا تضع أي Bot Token أو API Secret داخل التطبيق.", color = Muted, style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = base, onValueChange = { base = it }, modifier = Modifier.fillMaxWidth(), label = { Text("عنوان Worker API HTTPS") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        OutlinedTextField(value = code, onValueChange = { code = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(14) }, modifier = Modifier.fillMaxWidth(), label = { Text("رمز الاقتران") }, singleLine = true)
        Button(onClick = { onPair(base, code) }, enabled = base.isNotBlank() && code.length == 14, modifier = Modifier.fillMaxWidth()) { Text("إقران الجهاز ومزامنة المتاجر") }
        if (tokenExists) OutlinedButton(onClick = onUnpair, modifier = Modifier.fillMaxWidth()) { Text("فصل هذا الجهاز") }
        Text("يُحفظ رمز الجهاز مشفرًا باستخدام Android Keystore. يمكن إلغاء الجلسة من Telegram.", color = Muted, style = MaterialTheme.typography.labelSmall)
    }
}

private fun readinessArabic(status: String): String = when (status) {
    "SCAN_READY" -> "جاهز للفحص"
    "FIXTURES_REQUIRED" -> "يحتاج عينات واختبارات"
    "SOURCE_APPROVAL_REQUIRED" -> "يحتاج اعتماد مصدر البيانات"
    "ROUTE_REVIEW_REQUIRED" -> "يحتاج مراجعة المسارات"
    else -> "تصفح فقط"
}
