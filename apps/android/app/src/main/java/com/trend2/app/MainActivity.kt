package com.trend2.app

import android.annotation.SuppressLint
import android.Manifest
import android.content.pm.PackageManager
import android.app.Activity
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.net.Uri
import android.provider.Settings
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.util.JsonWriter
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import android.os.Bundle
import android.os.Build
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationManagerCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.HttpURLConnection
import java.net.URL
import java.io.ByteArrayOutputStream
import java.io.BufferedInputStream
import java.io.OutputStreamWriter
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.concurrent.atomic.AtomicInteger

private class Trend2NativeScannerBridge(
    private val onBatch: (String) -> Boolean,
    private val onEvent: (String) -> Unit
) {
    @JavascriptInterface
    fun onBatch(payload: String): Boolean {
        if (payload.length > 72 * 1024) return false
        return try { onBatch.invoke(payload) } catch (_: Exception) { false }
    }
    @JavascriptInterface
    fun onEvent(payload: String) {
        if (payload.length > 8192) return
        try { onEvent.invoke(payload) } catch (_: Exception) { }
    }
}

private class Trend2NativeStoreScannerBridge(
    private val onBatch: (String) -> Boolean,
    private val onEvent: (String) -> Unit
) {
    @JavascriptInterface
    fun onBatch(payload: String): Boolean {
        if (payload.length > 32 * 1024) return false
        return try { onBatch.invoke(payload) } catch (_: Exception) { false }
    }

    @JavascriptInterface
    fun onEvent(payload: String) {
        if (payload.length > 8192) return
        try { onEvent.invoke(payload) } catch (_: Exception) { }
    }
}

private val Navy = Color(0xFF0B1220)
private val Panel = Color(0xFF142237)
private val Orange = Color(0xFFFF8A36)
private val Muted = Color(0xFFACB9C9)

private data class PersonalListingsPage(val rows: List<JSONObject>, val nextCursor: String?)
private data class PersonalHistoryPage(val rows: List<JSONObject>, val nextCursor: String?)


internal fun JSONObject.productImageUrls(): List<String> {
    val candidates = linkedSetOf<String>()
    val scalarKeys = listOf("imageUrl", "image_url", "imageURL", "image", "thumbnailUrl", "thumbnail",
        "mainImageUrl", "pictureUrl", "productImageUrl", "originalImageUrl", "zoomImageUrl")
    val nestedUrlKeys = listOf("url", "src", "imageUrl", "image_url", "org", "original", "zoom", "main_image", "preview")

    fun add(value: String?) {
        ProductImageSourcePolicy.normalize(value)?.let(candidates::add)
    }

    fun collect(source: JSONObject?) {
        if (source == null) return
        scalarKeys.forEach { key ->
            val raw = source.opt(key)
            when (raw) {
                is String -> add(raw)
                is JSONObject -> nestedUrlKeys.forEach { nested -> add(raw.optString(nested)) }
            }
        }
        listOf("imageUrls", "images", "productImages", "image_candidates").forEach { key ->
            val array = source.optJSONArray(key) ?: return@forEach
            for (index in 0 until array.length()) {
                when (val candidate = array.opt(index)) {
                    is String -> add(candidate)
                    is JSONObject -> nestedUrlKeys.forEach { nested -> add(candidate.optString(nested)) }
                }
            }
        }
    }

    collect(this)
    val rawProduct = optJSONObject("rawProduct")
    collect(rawProduct)
    listOf("evidence", "metadata", "product", "details", "listing").forEach { key ->
        collect(optJSONObject(key))
        collect(rawProduct?.optJSONObject(key))
    }
    return ProductImageSourcePolicy.prioritize(candidates.toList())
}

@Composable
private fun ProductThumbnail(
    url: String?,
    size: androidx.compose.ui.unit.Dp = 112.dp,
    onLoadFailure: ((String) -> Unit)? = null
) = ProductThumbnail(listOfNotNull(url), size, onLoadFailure)

@Composable
private fun ProductThumbnail(
    urls: List<String>,
    size: androidx.compose.ui.unit.Dp = 112.dp,
    onLoadFailure: ((String) -> Unit)? = null,
    width: androidx.compose.ui.unit.Dp = size,
    height: androidx.compose.ui.unit.Dp = size
) {
    val normalizedUrls = ProductImageSourcePolicy.prioritize(urls)
    val imageKey = normalizedUrls.joinToString("|")
    val loadResult by produceState(
        initialValue = ProductImageLoadResult(null, "IMAGE_NOT_STARTED"),
        key1 = imageKey
    ) {
        value = withContext(Dispatchers.IO) { Trend2ProductImages.loadFirstWithDiagnostics(normalizedUrls) }
        if (value.bitmap == null) {
            val detail = listOfNotNull(
                value.code,
                value.sourceHost,
                "sources=" + normalizedUrls.size,
                "attempted=" + value.attemptedSources
            ).joinToString(" · ")
            onLoadFailure?.invoke(detail)
        }
    }
    val bitmap = loadResult.bitmap
    if (bitmap != null) {
        Image(bitmap = bitmap.asImageBitmap(), contentDescription = "صورة المنتج",
            modifier = Modifier.size(width = width, height = height).clip(RoundedCornerShape(12.dp)).background(Color.White),
            contentScale = ContentScale.Fit)
    } else {
        Box(modifier = Modifier.size(width = width, height = height).clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF243448)), contentAlignment = Alignment.Center) {
            Text(
                when {
                    normalizedUrls.isEmpty() -> "لا توجد صورة"
                    loadResult.code == "IMAGE_NOT_STARTED" -> "جارٍ تحميل الصورة"
                    else -> "تعذر تحميل الصورة"
                },
                color = Muted, style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

private data class StoreBrandVisual(val label: String, val mark: String, val color: Color)

private fun storeBrandVisual(storeId: String): StoreBrandVisual = when (storeId.lowercase()) {
    "trendyol" -> StoreBrandVisual("Trendyol", "T", Color(0xFFF97316))
    "amazon_tr" -> StoreBrandVisual("Amazon Türkiye", "a", Color(0xFF60A5FA))
    "hepsiburada" -> StoreBrandVisual("Hepsiburada", "hb", Color(0xFFFB923C))
    "teknosa" -> StoreBrandVisual("Teknosa", "T", Color(0xFFEF4444))
    "mediamarkt_tr" -> StoreBrandVisual("MediaMarkt Türkiye", "MM", Color(0xFFEC4899))
    else -> StoreBrandVisual("متجر آخر", "🛒", Color(0xFF94A3B8))
}

@Composable
private fun StoreBrandBadge(storeId: String, compact: Boolean = false) {
    val brand = storeBrandVisual(storeId)
    Surface(
        color = brand.color.copy(alpha = 0.15f),
        shape = RoundedCornerShape(if (compact) 6.dp else 9.dp)
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 4.dp else 7.dp,
                vertical = if (compact) 2.dp else 4.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(color = brand.color, shape = RoundedCornerShape(if (compact) 4.dp else 6.dp)) {
                Text(
                    brand.mark,
                    modifier = Modifier.padding(
                        horizontal = if (compact) 3.dp else 5.dp,
                        vertical = if (compact) 1.dp else 2.dp
                    ),
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = if (compact) 7.sp else 12.sp)
                )
            }
            Text(
                brand.label,
                color = brand.color,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = if (compact) 8.sp else 12.sp),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PersonalProductActivityEvent(event: JSONObject, onImageLoadFailure: ((String) -> Unit)? = null) {
    val details = event.optJSONObject("details") ?: JSONObject()
    val products = details.optJSONArray("products")
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0E1A29)), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(event.optString("createdAt").replace('T', ' ').take(16) + " · " +
                event.optString("eventType") + " · " + event.optString("severity"),
                color = Muted, style = MaterialTheme.typography.labelSmall)
            if (products != null && products.length() > 0) {
                for (index in 0 until minOf(products.length(), 4)) {
                    val item = products.optJSONObject(index) ?: continue
                    val current = item.optLong("currentPriceMinor", 0L)
                    val old = personalProductPreviousPriceMinor(item, current)
                    val discount = personalProductDiscountPercent(item, current)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ProductThumbnail(item.productImageUrls(), size = 128.dp, onLoadFailure = onImageLoadFailure)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(item.optString("title", "منتج").take(72), color = Color.White,
                                fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                            if (discount in 1.0..100.0) {
                                Surface(color = Color(0xFF14532D), shape = RoundedCornerShape(7.dp)) {
                                    Text("🏷 خصم ${String.format(java.util.Locale.US, "%.0f", discount)}%",
                                        color = Color(0xFFBBF7D0), fontWeight = FontWeight.ExtraBold,
                                        style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                }
                            }
                            if (current > 0L) Text(
                                String.format(java.util.Locale.US, "%s %.2f %s", if (item.optString("priceBasis") == "CART_CONDITIONAL") "سعر السلة (مشروط)" else "السعر الجديد", current / 100.0, item.optString("currency", "TRY")),
                                color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                            if (old > current && current > 0L) Text(
                                String.format(java.util.Locale.US, "السابق %.2f %s", old / 100.0, item.optString("currency", "TRY")),
                                color = Muted, style = MaterialTheme.typography.labelSmall,
                                textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough)
                        }
                    }
                }
            } else {
                Text("لا توجد تفاصيل منتجات مرفقة بهذا الحدث.", color = Muted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private const val PERSONAL_PRODUCT_NEW_WINDOW_MILLIS = 24L * 60L * 60L * 1000L


private enum class PanelResizeCorner(val left: Boolean, val top: Boolean) {
    TOP_START(true, true),
    TOP_END(false, true),
    BOTTOM_START(true, false),
    BOTTOM_END(false, false)
}

@Composable
private fun PanelResizeGrip(
    corner: PanelResizeCorner,
    symbol: String,
    modifier: Modifier = Modifier,
    onResize: (PanelResizeCorner, Float, Float) -> Unit
) {
    val currentOnResize by rememberUpdatedState(onResize)
    Box(
        modifier = modifier
            .size(24.dp)
            .background(Navy.copy(alpha = 0.92f), RoundedCornerShape(7.dp))
            .pointerInput(corner) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    currentOnResize(corner, dragAmount.x, dragAmount.y)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(symbol, color = Orange, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

private fun normalizeDiscountPercent(raw: Double): Double {
    val normalized = if (raw > 100.0 && raw <= 1000.0) raw / 10.0 else raw
    return normalized.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0) ?: 70.0
}

class MainActivity : ComponentActivity() {
    private var savedLinksScanRequest by mutableIntStateOf(0)
    private var notificationProductUrl by mutableStateOf<String?>(null)
    private var notificationProductRequestId by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Trend2LauncherIcons.ensureDefault(this)
        ScanOutboxScheduler.ensurePeriodic(this)
        ScanOutboxScheduler.ensureNotificationChecks(this)
        BackgroundSearchScheduler.ensureCommandPolling(this)
        BackgroundSearchScheduler.updateSearchSchedule(this)
        WebViewCacheMaintenance.maybeClear(this)
        BackgroundSearchStatusNotification.refresh(this, force = true)
        Trend2NewProductNotifications.flushPending(this)
        val savedServerBase = getSharedPreferences("trend2_server", Context.MODE_PRIVATE).getString("base", "").orEmpty()
        if (savedServerBase.isNotBlank() && !DeviceTokenVault(this).load().isNullOrBlank()) {
            ScanOutboxScheduler.enqueueNow(this)
        }
        Trend2HomeActions.publishSavedLinksShortcut(this)
        if (intent?.action == Trend2HomeActions.ACTION_START_SAVED_LINK_SCAN) savedLinksScanRequest += 1
        consumeProductNotificationIntent(intent)
        setContent {
            val baseDensity = LocalDensity.current
            val compactDensity = Density(baseDensity.density, fontScale = (baseDensity.fontScale * 0.92f).coerceAtLeast(0.85f))
            CompositionLocalProvider(LocalDensity provides compactDensity) {
                Trend2Browser(
                    startSavedLinksRequest = savedLinksScanRequest,
                    notificationProductUrl = notificationProductUrl,
                    notificationProductRequestId = notificationProductRequestId
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Trend2HomeActions.ACTION_START_SAVED_LINK_SCAN) savedLinksScanRequest += 1
        consumeProductNotificationIntent(intent)
    }

    private fun consumeProductNotificationIntent(source: Intent?) {
        if (source?.action != ACTION_OPEN_PRODUCT_FROM_NOTIFICATION) return
        val rawUrl = source.getStringExtra(EXTRA_OPEN_PRODUCT_URL).orEmpty()
        val allowedOrigins = runCatching {
            val root = org.json.JSONObject(assets.open("store-catalog.json").bufferedReader().use { it.readText() })
            val stores = root.optJSONArray("stores") ?: org.json.JSONArray()
            buildList {
                for (index in 0 until stores.length()) {
                    val origins = stores.optJSONObject(index)?.optJSONArray("origins") ?: continue
                    for (originIndex in 0 until origins.length()) {
                        origins.optString(originIndex).takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }
        }.getOrDefault(emptyList())
        val safeUrl = resolveNotificationProductUrl(rawUrl, allowedOrigins)
        if (safeUrl != null) {
            notificationProductUrl = safeUrl
            notificationProductRequestId += 1
        }
        source.removeExtra(EXTRA_OPEN_PRODUCT_URL)
    }

    companion object {
        const val ACTION_OPEN_PRODUCT_FROM_NOTIFICATION = "com.trend2.app.action.OPEN_PRODUCT_FROM_NOTIFICATION"
        const val EXTRA_OPEN_PRODUCT_URL = "com.trend2.app.extra.NOTIFICATION_PRODUCT_URL"
    }
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Trend2Browser(startSavedLinksRequest: Int, notificationProductUrl: String?, notificationProductRequestId: Int) {
    val context = LocalContext.current
    val notificationPrefs = remember(context) { context.getSharedPreferences("trend2_notification_state", Context.MODE_PRIVATE) }
    var backgroundIntervalMinutes by remember(context) { mutableIntStateOf(BackgroundSearchScheduler.intervalMinutes(context)) }
    var backgroundSearchEnabled by remember(context) { mutableStateOf(BackgroundSearchScheduler.isEnabled(context)) }
    var backgroundIntervalMenuExpanded by remember { mutableStateOf(false) }
    var backgroundSearchMessage by remember {
        mutableStateOf(
            if (BackgroundSearchScheduler.hasApprovedSource(context)) "محرك Trendyol الخلفي جاهز."
            else "ملف محرك Trendyol الخلفي غير موجود."
        )
    }
    var notificationChecksEnabled by remember { mutableStateOf(notificationPrefs.getBoolean("enabled", true)) }
    var notificationPermissionMessage by remember { mutableStateOf("إشعارات الهاتف تعتمد على صلاحية Android وجدولة الخلفية.") }
    var localDiagnostics by remember { mutableStateOf<JSONObject?>(null) }
    var localDiagnosticsBusy by remember { mutableStateOf(false) }
    var localDiagnosticsMessage by remember { mutableStateOf("لم يتم تحديث التشخيص بعد.") }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationPermissionMessage = if (granted) {
            Trend2NewProductNotifications.flushPending(context)
            BackgroundSearchStatusNotification.refresh(context, force = true)
            "تم السماح بإشعارات Trend2 على الهاتف؛ سيظهر إشعار حالة البحث والمنتجات الجديدة."
        } else "لم تُمنح صلاحية الإشعارات؛ يمكنك تفعيلها من إعدادات Android."
    }
    val localFirstStore = remember(context) { LocalFirstStore(context) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var webViewGeneration by remember { mutableIntStateOf(0) }
    val browserPrefs = remember(context) { context.getSharedPreferences("trend2_browser_state", 0) }
    var address by remember { mutableStateOf(browserPrefs.getString("last_url", "https://www.trendyol.com/") ?: "https://www.trendyol.com/") }
    var pageTitle by remember { mutableStateOf("Trend2 Browser") }
    var currentUrl by remember { mutableStateOf(address) }
    var loading by remember { mutableStateOf(false) }
    var navigationError by remember { mutableStateOf("") }

    LaunchedEffect(notificationProductRequestId, webView) {
        if (notificationProductRequestId <= 0) return@LaunchedEffect
        val target = notificationProductUrl ?: return@LaunchedEffect
        address = target
        currentUrl = target
        pageTitle = "فتح المنتج من الإشعار…"
        navigationError = ""
        webView?.post { webView?.loadUrl(target) }
    }
    val panelPrefs = remember(context) { context.getSharedPreferences("trend2_panel_state", 0) }
    var expanded by remember { mutableStateOf(panelPrefs.getBoolean("expanded", true)) }
    var showSettings by remember { mutableStateOf(false) }
    var selectedStoreId by remember { mutableStateOf(panelPrefs.getString("selectedStoreId", "trendyol") ?: "trendyol") }
    // The panel stays fixed; resizing a top/left corner moves its anchor only to keep the opposite corner in place.
    var panelLeftDp by remember { mutableFloatStateOf(panelPrefs.getFloat("leftDp", 12f).coerceIn(12f, 420f)) }
    var panelTopDp by remember { mutableFloatStateOf(panelPrefs.getFloat("topDp", 82f).coerceIn(72f, 900f)) }
    var panelWidth by remember { mutableFloatStateOf(panelPrefs.getFloat("widthDp", 320f).coerceIn(190f, 420f)) }
    var panelHeightDp by remember { mutableFloatStateOf(panelPrefs.getFloat("heightDp", 560f).coerceIn(220f, 900f)) }
    var panelUiScalePercent by remember { mutableFloatStateOf(panelPrefs.getFloat("uiScalePercent", 85f).coerceIn(65f, 100f)) }
    var panelDimensionsCustomized by remember {
        mutableStateOf(panelPrefs.getBoolean("dimensionsCustomized", panelPrefs.contains("widthDp")))
    }
    var keepScreenOn by remember { mutableStateOf(browserPrefs.getBoolean("keep_screen_on", false)) }
    var desktopMode by remember { mutableStateOf(browserPrefs.getBoolean("desktop_mode", true)) }
    var pageZoomPercent by remember { mutableFloatStateOf(browserPrefs.getFloat("page_zoom", 100f).coerceIn(50f, 200f)) }
    var cardScalePercent by remember { mutableFloatStateOf(browserPrefs.getFloat("card_scale", 100f).coerceIn(80f, 140f)) }
    var websiteNightMode by remember { mutableStateOf(browserPrefs.getBoolean("website_night_mode", false)) }
    var devicePreferencesRevision by remember { mutableIntStateOf(0) }
    var devicePreferencesMessage by remember { mutableStateOf("إعدادات هذا الجهاز محفوظة محليًا حتى تتم مزامنتها.") }
    var selectedPanelTab by remember { mutableStateOf(panelPrefs.getString("activeTab", "control") ?: "control") }
    var selectedLauncherIconId by remember(context) { mutableStateOf(Trend2LauncherIcons.selectedId(context)) }
    var launcherIconMessage by remember { mutableStateOf("اختر أيقونة التطبيق التي تريد ظهورها في الشاشة الرئيسية.") }
    var bulkLinkUrls by remember { mutableStateOf("") }
    var bulkLinkLabels by remember { mutableStateOf("") }
    var linksMessage by remember { mutableStateOf("اختر المتجر ثم أضف روابط البحث، رابطًا في كل سطر.") }
    var linksBusy by remember { mutableStateOf(false) }
    var remoteLinks by remember(context) { mutableStateOf(localFirstStore.listLinks("trendyol")) }
    var remoteListings by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    val offersUiPrefs = remember(context) { context.getSharedPreferences("trend2_offers_ui", Context.MODE_PRIVATE) }
    val personalProductModeOptions = listOf(
        "active" to "النشطة",
        "new" to "الجديدة",
        "favorites" to "المفضلة",
        "all" to "الكل",
        "archived" to "المؤرشفة"
    )
    var personalProductsMode by remember(context) {
        mutableStateOf(
            offersUiPrefs.getString("list_mode", "active")
                ?.takeIf { saved -> personalProductModeOptions.any { it.first == saved } } ?: "active"
        )
    }
    val personalProductModeCache = remember(context) {
        mutableStateMapOf<String, List<JSONObject>>()
    }
    var productModeMenuExpanded by remember { mutableStateOf(false) }
    var discountBandMenuExpanded by remember { mutableStateOf(false) }
    var offersListZoom by remember(context) {
        mutableFloatStateOf(offersUiPrefs.getFloat("list_zoom", 1f).coerceIn(0.75f, 1.50f))
    }
    var selectedDiscountBand by remember(context) {
        mutableStateOf(offersUiPrefs.getString("discount_band", "ALL")
            ?.takeIf { saved -> PERSONAL_PRODUCT_DISCOUNT_BANDS.any { it.id == saved } } ?: "ALL")
    }
    var selectedProductSort by remember(context) {
        mutableStateOf(offersUiPrefs.getString("sort_order", "TIME_DESC")
            ?.takeIf { saved -> PERSONAL_PRODUCT_SORT_OPTIONS.any { it.id == saved } } ?: "TIME_DESC")
    }
    var productSortMenuExpanded by remember { mutableStateOf(false) }
    // Offers grid owns scrolling so sort/filter actions can return to its first product.
    val offersGridState = rememberLazyGridState()
    var offersGridColumns by remember(context) {
        mutableIntStateOf(offersUiPrefs.getInt("grid_columns", 1).let { saved -> if (saved == 1 || saved == 2 || saved == 4) saved else 1 })
    }
    var offersLayoutMenuExpanded by remember { mutableStateOf(false) }
    var displayedPersonalListingsCount by remember { mutableStateOf(0) }
    var filteredPersonalListings by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var productLibraryNewSinceMillis by remember {
        mutableStateOf(context.getSharedPreferences("trend2_product_library", Context.MODE_PRIVATE)
            .getLong("new_since_millis", 0L))
    }
    var productHistoryListing by remember { mutableStateOf<JSONObject?>(null) }
    var productHistoryRows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var productHistoryNextCursor by remember { mutableStateOf<String?>(null) }
    var productHistoryBusy by remember { mutableStateOf(false) }
    var productLibraryMessage by remember { mutableStateOf("قائمة المنتجات الشخصية وسجل الأسعار.") }
    var productLibraryBusy by remember { mutableStateOf(false) }
    var productLibraryNextCursor by remember { mutableStateOf<String?>(null) }
    var productLibraryLocalOffset by remember { mutableIntStateOf(100) }
    var productLibraryHasMoreLocal by remember { mutableStateOf(false) }
    fun ensureNewProductEpoch(): Long {
        val preferences = context.getSharedPreferences("trend2_product_library", Context.MODE_PRIVATE)
        val persistedEpoch = preferences.getLong("new_since_millis", 0L)
        val schemaVersion = preferences.getInt("new_window_schema_version", 0)
        val resolvedEpoch = resolveNewProductWindowEpoch(
            productLibraryNewSinceMillis, persistedEpoch, schemaVersion, System.currentTimeMillis()
        )
        productLibraryNewSinceMillis = resolvedEpoch
        if (schemaVersion < NEW_PRODUCT_WINDOW_SCHEMA_VERSION || persistedEpoch != resolvedEpoch) {
            check(preferences.edit()
                .putLong("new_since_millis", resolvedEpoch)
                .putInt("new_window_schema_version", NEW_PRODUCT_WINDOW_SCHEMA_VERSION)
                .commit()) { "NEW_PRODUCTS_WINDOW_MIGRATION_SAVE_FAILED" }
            // The old cache was limited to the previous per-search epoch. Rebuild it from
            // active Room/server rows using the migrated all-history cutoff.
            personalProductModeCache.remove("new")
        }
        return resolvedEpoch
    }

    /** A search never clears the New list; it only ensures the user's current window exists. */
    fun beginNewProductScanEpoch() {
        ensureNewProductEpoch()
    }

    /** Move the New-list cutoff only after the user explicitly presses a refresh button. */
    fun advanceNewProductEpochForUserRefresh(): Long {
        val currentEpoch = ensureNewProductEpoch()
        val nextEpoch = maxOf(System.currentTimeMillis(), currentEpoch + 1L)
        val preferences = context.getSharedPreferences("trend2_product_library", Context.MODE_PRIVATE)
        check(preferences.edit()
            .putLong("new_since_millis", nextEpoch)
            .putInt("new_window_schema_version", NEW_PRODUCT_WINDOW_SCHEMA_VERSION)
            .commit()) { "NEW_PRODUCTS_REFRESH_WINDOW_SAVE_FAILED" }
        productLibraryNewSinceMillis = nextEpoch
        liveDiscoveredNewRows = emptyList()
        personalProductModeCache.remove("new")
        productLibraryNextCursor = null
        productLibraryLocalOffset = 0
        productLibraryHasMoreLocal = false
        remoteListings = emptyList()
        filteredPersonalListings = emptyList()
        displayedPersonalListingsCount = 0
        return nextEpoch
    }
    var dashboardSummary by remember { mutableStateOf<JSONObject?>(null) }
    var serverEvents by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var backupPassword by remember { mutableStateOf("") }
    var backupStatus by remember { mutableStateOf("النسخ مشفر بكلمة مرور ويُحفظ على الجهاز.") }
    var backupBusy by remember { mutableStateOf(false) }
    var scannerMessage by remember { mutableStateOf("افتح صفحة بحث Trendyol، فعّل المتجر، ثم ابدأ فحص الصفحة الظاهرة.") }
    var scannerBusy by remember { mutableStateOf(false) }
    var scannerPaused by remember { mutableStateOf(false) }
    var lastStoreEngineInjectionKey by remember { mutableStateOf("") }
    var scannerSessionId by remember { mutableStateOf("") }
    var autoScanAfterNavigation by remember { mutableStateOf(false) }
    var autoScanStartInFlight by remember { mutableStateOf(false) }
    var autoStartLocalEngineAfterNavigation by remember { mutableStateOf(false) }
    var autoAdvanceLocalEngineCycle by remember { mutableStateOf(false) }
    var autoScanGeneration by remember { mutableIntStateOf(0) }
    var linkCursorMessage by remember { mutableStateOf("مؤشر الروابط المحفوظة: لم يبدأ بعد.") }
    var linkCursorBusy by remember { mutableStateOf(false) }
    var pendingBackupMetadata by remember { mutableStateOf<JSONObject?>(null) }
    var pendingBackupPassword by remember { mutableStateOf("") }
    var showStoresSheet by remember { mutableStateOf(false) }
    var showImagesSheet by remember { mutableStateOf(false) }
    var showLogsSheet by remember { mutableStateOf(false) }
    var showAppStepsSheet by remember { mutableStateOf(false) }
    var browserLogs by remember { mutableStateOf(loadBrowserLogs(context)) }
    var scannerDiagnosticLogs by remember { mutableStateOf(loadScannerDiagnosticLogs(context)) }
    var imageLoadLogs by remember { mutableStateOf(loadImageLoadDiagnostics(context)) }
    val density = LocalDensity.current
    var stores by remember { mutableStateOf(loadStoreProfiles(context)) }
    var syncConflictIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showPairing by remember { mutableStateOf(false) }
    var pairingBusy by remember { mutableStateOf(false) }
    var pairingMessage by remember { mutableStateOf("أدخل عنوان Worker ورمزًا صالحًا من Telegram.") }
    var serverBase by remember { mutableStateOf(context.getSharedPreferences("trend2_server", 0).getString("base", "") ?: "") }
    var deviceToken by remember { mutableStateOf(DeviceTokenVault(context).load()) }
    // Prevent startup sync effects from racing the explicit sync performed by pairing.
    var pairingSyncToken by remember { mutableStateOf("") }
    var syncMessage by remember { mutableStateOf(if (deviceToken.isNullOrBlank()) "غير مربوط بالخادم" else "جارٍ التحقق من جلسة الجهاز") }
    var updateManifest by remember { mutableStateOf<AppUpdateManifest?>(null) }
    var downloadedUpdatePath by remember { mutableStateOf("") }
    var updateBusy by remember { mutableStateOf(false) }
    var updateMessage by remember { mutableStateOf("تحقق من وجود تحديث جديد") }
    val scope = rememberCoroutineScope()
    var liveDiscoveredNewRows by remember(context) { mutableStateOf<List<JSONObject>>(emptyList()) }
    val receiveDiscoveredRows by rememberUpdatedState<(String) -> Unit> { payload ->
        runCatching {
            val rows = JSONArray(payload)
            val cutoff = productLibraryNewSinceMillis.takeIf { it > 0L } ?: 1L
            val incoming = buildList {
                for (index in 0 until rows.length()) {
                    val row = rows.optJSONObject(index) ?: continue
                    if (isNewPersonalProductRow(row, cutoff)) add(JSONObject(row.toString()))
                }
            }
            if (incoming.isNotEmpty()) {
                val merged = LinkedHashMap<String, JSONObject>()
                (liveDiscoveredNewRows + incoming).forEach { row ->
                    val key = row.optString("listingKey").ifBlank {
                        row.optString("storeId") + ":" + row.optString("listingId")
                    }
                    if (key.isNotBlank()) merged[key] = row
                }
                liveDiscoveredNewRows = merged.values.toList()
                if (personalProductsMode == "new") {
                    productLibraryMessage = "ظهرت منتجات جديدة من الفحص الخلفي؛ تم تحديث القائمة مباشرة."
                }
            }
        }
    }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                if (intent?.action == Trend2ProductLibraryEvents.ACTION_PRODUCTS_DISCOVERED) {
                    receiveDiscoveredRows(intent.getStringExtra(Trend2ProductLibraryEvents.EXTRA_ROWS_JSON).orEmpty())
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(Trend2ProductLibraryEvents.ACTION_PRODUCTS_DISCOVERED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    fun selectPersonalProductsMode(mode: String) {
        val label = personalProductModeOptions.firstOrNull { it.first == mode }?.second ?: "المنتجات"
        val cutoffMillis = if (mode == "new") ensureNewProductEpoch() else 0L
        personalProductsMode = mode
        offersUiPrefs.edit().putString("list_mode", mode).apply()
        productLibraryNextCursor = null
        productLibraryLocalOffset = 0
        productLibraryHasMoreLocal = false

        // Show a previously loaded list immediately. Switching tabs should not trigger
        // another network round-trip or flash the "updating results" state.
        val cached = personalProductModeCache[mode]
        // "New" is a live window spanning every search since the user's last refresh.
        // Always rebuild it from all Room/server pages when entering the tab; a stale
        // per-mode cache may predate scans performed while another tab was selected.
        if (cached != null && mode != "new") {
            remoteListings = cached
            productLibraryMessage = "عرض النتائج المحفوظة لقائمة $label. استخدم زر التحديث عند الحاجة لجلب أحدث البيانات."
            return
        }

        remoteListings = emptyList()
        productLibraryMessage = "تحميل قائمة $label لأول مرة…"
        scope.launch {
            productLibraryBusy = true
            try {
                val loaded = loadAllStorePersonalListings(
                    context, stores, mode, cutoffMillis, serverBase, deviceToken
                )
                remoteListings = loaded
                personalProductModeCache[mode] = loaded
                productLibraryNextCursor = null
                productLibraryLocalOffset = 0
                productLibraryHasMoreLocal = false
                if (mode == "active") {
                    savePersonalWidgetSnapshot(context, loaded)
                    refreshTrend2ProductsWidget(context)
                }
                productLibraryMessage = "تم تحميل قائمة $label لجميع المتاجر."
            } catch (error: Exception) {
                productLibraryMessage = "تعذر تحميل القائمة؛ تحقق من الاتصال أو استخدم النتائج المحلية. " +
                    (error.message ?: "خطأ")
            } finally {
                productLibraryBusy = false
            }
        }
    }

    fun refreshCurrentPersonalProducts() {
        if (productLibraryBusy) return
        scope.launch {
            productLibraryBusy = true
            try {
                val cacheMode = personalProductsMode
                // Refreshing the New list is the user's explicit action to clear its
                // previous window. Ordinary scan starts never move this cutoff.
                val cutoffMillis = if (cacheMode == "new") advanceNewProductEpochForUserRefresh() else 0L
                val refreshed = loadAllStorePersonalListings(
                    context, stores, cacheMode, cutoffMillis, serverBase, deviceToken
                )
                remoteListings = refreshed
                personalProductModeCache[cacheMode] = refreshed
                productLibraryNextCursor = null
                productLibraryLocalOffset = 0
                productLibraryHasMoreLocal = false
                if (cacheMode == "active") {
                    savePersonalWidgetSnapshot(context, refreshed)
                    refreshTrend2ProductsWidget(context)
                }
                productLibraryMessage = if (cacheMode == "new" && refreshed.isEmpty()) {
                    "تمت إزالة المنتجات السابقة؛ ستظهر هنا المنتجات التي تُكتشف بعد هذا التحديث."
                } else if (cacheMode == "new") {
                    "تم بدء نافذة جديدة؛ هذه المنتجات اكتُشفت بعد آخر تحديث للقائمة."
                } else {
                    "تم تحديث النتائج المحلية والخادم."
                }
            } catch (error: Exception) {
                productLibraryMessage = "تعذر التحديث: " + (error.message ?: "خطأ اتصال")
            } finally {
                productLibraryBusy = false
            }
        }
    }

    fun refreshNewPersonalProductsFromLastSearch() {
        if (productLibraryBusy) return
        personalProductsMode = "new"
        offersUiPrefs.edit().putString("list_mode", "new").apply()
        productLibraryNextCursor = null
        productLibraryLocalOffset = 0
        productLibraryHasMoreLocal = false
        remoteListings = emptyList()
        productLibraryMessage = "جارٍ تصفير الاكتشافات السابقة وبدء نافذة جديدة…"
        scope.launch {
            productLibraryBusy = true
            try {
                val cutoffMillis = advanceNewProductEpochForUserRefresh()
                val refreshed = loadAllStorePersonalListings(
                    context, stores, "new", cutoffMillis, serverBase, deviceToken
                )
                productLibraryNextCursor = null
                productLibraryLocalOffset = 0
                productLibraryHasMoreLocal = false
                remoteListings = refreshed
                personalProductModeCache["new"] = refreshed
                productLibraryMessage = when {
                    refreshed.isEmpty() && deviceToken.isNullOrBlank() ->
                        "تم مسح الاكتشافات السابقة؛ ستظهر المنتجات الجديدة بعد عمليات البحث القادمة."
                    refreshed.isEmpty() ->
                        "لا توجد اكتشافات بعد هذا التحديث؛ ستتجمع نتائج عمليات البحث التالية هنا."
                    deviceToken.isNullOrBlank() ->
                        "بدأت نافذة الجديدة من نتائج الهاتف المحلية."
                    else ->
                        "بدأت نافذة جديدة؛ ستظهر فيها اكتشافات جميع عمليات البحث القادمة."
                }
            } catch (error: Exception) {
                productLibraryMessage = "تعذر تحديث قائمة الجديدة: " + (error.message ?: "خطأ")
            } finally {
                productLibraryBusy = false
            }
        }
    }
    val scannerScript = remember(context) {
        runCatching { context.assets.open("scanner/trendyol-runner.js").bufferedReader().use { it.readText() } }.getOrDefault("")
    }
    val storeEngineRuntimeScript = remember(context) {
        runCatching { context.assets.open("scanner/store-engine-runtime.js").bufferedReader().use { it.readText() } }.getOrDefault("")
    }
    val storeEngineScripts = remember(context, storeEngineRuntimeScript) {
        StoreEngineRegistry.localCaptureStoreIds().mapNotNull { storeId ->
            val definition = StoreEngineRegistry.definition(storeId) ?: return@mapNotNull null
            val adapter = runCatching { context.assets.open(definition.assetPath).bufferedReader().use { it.readText() } }.getOrDefault("")
            if (storeEngineRuntimeScript.isBlank() || adapter.isBlank()) null
            else storeId to (storeEngineRuntimeScript + "\n" + adapter)
        }.toMap()
    }
    val pendingStoreScannerUploads = remember { AtomicInteger(0) }
    val browserConsoleDeduper = remember { BrowserConsoleDeduper() }
    val pendingScannerUploads = remember { AtomicInteger(0) }
    fun recordBrowserEvent(message: String) {
        browserLogs = saveBrowserLog(context, browserLogs, message)
    }
    fun recordImageLoadFailure(detail: String) {
        val safeDetail = detail.take(240)
        imageLoadLogs = saveImageLoadDiagnostic(context, imageLoadLogs, safeDetail)
        recordBrowserEvent("فشل تحميل صورة المنتج: " + safeDetail)
    }
    fun recordScannerDiagnostic(event: JSONObject) {
        scannerDiagnosticLogs = saveScannerDiagnosticLog(context, scannerDiagnosticLogs, event, webView?.url ?: currentUrl)
    }
    fun armAutoScanWatchdog() {
        autoScanGeneration += 1
        val generation = autoScanGeneration
        scope.launch {
            delay(20_000L)
            if (autoScanGeneration == generation && (autoScanAfterNavigation || autoScanStartInFlight)) {
                autoScanAfterNavigation = false
                autoScanStartInFlight = false
                scannerBusy = false
                scannerMessage = "لم يبدأ الفحص خلال 20 ثانية من فتح رابط البحث. تحقق من اكتمال تحميل Trendyol أو من صفحة تحقق/حماية."
                linkCursorMessage = scannerMessage
                recordBrowserEvent(scannerMessage)
            }
        }
    }
    suspend fun advanceSavedSearchLink(storeId: String, currentPageUrl: String): JSONObject {
        return withContext(Dispatchers.IO) {
            if (!serverBase.isBlank() && !deviceToken.isNullOrBlank()) {
                val profile = stores.firstOrNull { it.id == storeId } ?: error("STORE_NOT_FOUND")
                syncLocalSavedLinks(context, serverBase, deviceToken!!, profile)
                val response = apiRequest(serverBase, "/api/v1/device/link-cursor/advance", "POST", deviceToken,
                    JSONObject().put("storeId", storeId).put("currentUrl", currentPageUrl))
                val cursor = response.getJSONObject("cursor")
                localFirstStore.alignCursorToRemoteLink(storeId, cursor.optString("linkId"), cursor.optLong("cycleCount"))
                cursor
            } else {
                localFirstStore.advanceLink(storeId, currentPageUrl) ?: error("NO_ENABLED_LINKS")
            }
        }
    }
    fun applyRemoteDevicePreferences(remote: JSONObject, forcePanelDimensions: Boolean = false) {
        val preferences = remote.optJSONObject("preferences") ?: JSONObject()
        devicePreferencesRevision = remote.optInt("revision", 0)
        expanded = preferences.optBoolean("panelExpanded", expanded)
        selectedPanelTab = preferences.optString("activePanelTab", selectedPanelTab).takeIf {
            it in setOf("control","links","offers","monitor","more","backup","stores")
        } ?: selectedPanelTab
        if (forcePanelDimensions || !panelDimensionsCustomized) {
            panelWidth = preferences.optDouble("panelWidthDp", panelWidth.toDouble()).toFloat().coerceIn(190f, 420f)
            panelHeightDp = preferences.optDouble("panelHeightDp", panelHeightDp.toDouble()).toFloat().coerceIn(220f, 900f)
            if (forcePanelDimensions) {
                panelDimensionsCustomized = true
                panelPrefs.edit().putBoolean("dimensionsCustomized", true).apply()
            }
        }
        keepScreenOn = preferences.optBoolean("keepScreenOn", keepScreenOn)
        desktopMode = preferences.optBoolean("desktopMode", desktopMode)
        websiteNightMode = preferences.optBoolean("websiteNightMode", websiteNightMode)
        panelUiScalePercent = preferences.optDouble("panelUiScalePercent", panelUiScalePercent.toDouble()).toFloat().coerceIn(65f, 100f)
        panelPrefs.edit().putFloat("uiScalePercent", panelUiScalePercent).apply()
        pageZoomPercent = preferences.optDouble("pageZoomPercent", pageZoomPercent.toDouble()).toFloat().coerceIn(50f, 200f)
        cardScalePercent = preferences.optDouble("cardScalePercent", cardScalePercent.toDouble()).toFloat().coerceIn(80f, 140f)
        val remoteResetAt = preferences.optLong("resetPanelPositionAt", 0L)
        val appliedResetAt = panelPrefs.getLong("lastRemotePanelResetAt", 0L)
        if (remoteResetAt > appliedResetAt) {
            panelLeftDp = 12f
            panelTopDp = 82f
            panelPrefs.edit()
                .putFloat("leftDp", 12f)
                .putFloat("topDp", 82f)
                .putLong("lastRemotePanelResetAt", remoteResetAt)
                .apply()
        }
        devicePreferencesMessage = "تمت مزامنة إعدادات الجهاز من Telegram (الإصدار $devicePreferencesRevision)."
        recordBrowserEvent("تمت مزامنة تفضيلات الجهاز من Telegram")
    }
    fun currentDevicePreferencesPayload(): JSONObject = JSONObject()
        .put("panelExpanded", expanded)
        .put("activePanelTab", selectedPanelTab)
        .put("panelWidthDp", panelWidth.toInt().coerceIn(190, 420))
        .put("panelHeightDp", panelHeightDp.toInt().coerceIn(220, 900))
        .put("panelUiScalePercent", panelUiScalePercent.toInt().coerceIn(65, 100))
        .put("keepScreenOn", keepScreenOn)
        .put("desktopMode", desktopMode)
        .put("websiteNightMode", websiteNightMode)
        .put("pageZoomPercent", pageZoomPercent.toInt().coerceIn(50, 200))
        .put("cardScalePercent", cardScalePercent.toInt().coerceIn(80, 140))
        .put("resetPanelPositionAt", panelPrefs.getLong("lastRemotePanelResetAt", 0L))
    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.trend2.backup")
    ) { uri ->
        val metadata = pendingBackupMetadata
        val exportPassword = pendingBackupPassword
        if (uri == null) {
            if (metadata != null) backupStatus = "تم إلغاء اختيار مكان حفظ النسخة؛ لم يتم إنشاء ملف."
            pendingBackupMetadata = null
            pendingBackupPassword = ""
        } else if (metadata != null && exportPassword.length >= 12) scope.launch {
            if (backupBusy) return@launch
            backupBusy = true
            backupStatus = "جارٍ كتابة النسخة المشفرة إلى الملف…"
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        BackupCrypto.encryptStream(output, exportPassword.toCharArray()) { encrypted ->
                            GZIPOutputStream(encrypted).use { compressed ->
                                OutputStreamWriter(compressed, Charsets.UTF_8).use { textWriter ->
                                    val writer = JsonWriter(textWriter)
                                    writer.beginObject()
                                    val keys = metadata.keys()
                                    while (keys.hasNext()) {
                                        val key = keys.next()
                                        writer.name(key)
                                        writeBackupJsonValue(writer, metadata.opt(key))
                                    }
                                    writer.name("localFirst")
                                    localFirstStore.writeSnapshotJson(writer)
                                    writer.endObject()
                                    writer.flush()
                                }
                            }
                        }
                    } ?: error("BACKUP_DESTINATION_UNAVAILABLE")
                }
                pendingBackupMetadata = null
                pendingBackupPassword = ""
                backupPassword = ""
                backupStatus = "تم حفظ النسخة المشفرة المتدفقة بنجاح. احتفظ بكلمة المرور لاستعادتها."
                recordBrowserEvent("تم إنشاء نسخة إعدادات مشفرة متدفقة")
            } catch (error: Exception) {
                pendingBackupMetadata = null
                pendingBackupPassword = ""
                backupStatus = "فشل حفظ النسخة: " + (error.message ?: "خطأ")
            } finally {
                backupBusy = false
            }
        }
    }
    val diagnosticExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) {
            recordBrowserEvent("أُلغي تنزيل تقرير التشخيص؛ لم يُنشأ ملف.")
        } else scope.launch {
            try {
                val report = buildDiagnosticExport(context, browserLogs, scannerDiagnosticLogs, webView?.url ?: currentUrl, imageLoadLogs)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(report.toByteArray(Charsets.UTF_8)) }
                        ?: error("DIAGNOSTIC_EXPORT_DESTINATION_UNAVAILABLE")
                }
                recordBrowserEvent("تم تنزيل تقرير التشخيص الكامل.")
            } catch (error: Exception) {
                recordBrowserEvent("فشل تنزيل تقرير التشخيص: " + (error.message ?: "خطأ غير معروف"))
            }
        }
    }
    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) scope.launch {
            try {
                if (backupPassword.length < 12) error("استخدم كلمة مرور لا تقل عن 12 حرفًا.")
                backupStatus = "جارٍ قراءة الملف وفك التشفير…"
                val plaintext = decryptBackupFile(context, uri, backupPassword)
                val backup = JSONObject(plaintext)
                val localSnapshot = backup.optJSONObject("localFirst")
                if (localSnapshot != null) {
                    withContext(Dispatchers.IO) { localFirstStore.restoreSnapshot(localSnapshot) }
                    remoteLinks = withContext(Dispatchers.IO) { localFirstStore.listLinks(selectedStoreId) }
                }
                val settingsRows = backup.optJSONArray("storeSettings") ?: JSONArray()
                val restoredProfiles = stores.map { profile ->
                    val saved = (0 until settingsRows.length()).mapNotNull { settingsRows.optJSONObject(it) }
                        .firstOrNull { it.optString("storeId") == profile.id }
                    if (saved == null) profile else profile.copy(settingsJson = saved.optString("settingsJson", profile.settingsJson))
                        .also { saveStoreProfile(context, it, pendingSync = true) }
                }
                stores = restoredProfiles
                val panelSnapshot = backup.optJSONObject("panelPreferences")
                if (panelSnapshot != null) {
                    val edit = panelPrefs.edit()
                    val keys = panelSnapshot.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        when (val value = panelSnapshot.opt(key)) {
                            is Boolean -> edit.putBoolean(key, value)
                            is Int -> edit.putInt(key, value)
                            is Long -> edit.putLong(key, value)
                            is Float -> edit.putFloat(key, value)
                            is Double -> edit.putFloat(key, value.toFloat())
                            is String -> edit.putString(key, value)
                        }
                    }
                    check(edit.commit()) { "BACKUP_PANEL_SETTINGS_RESTORE_FAILED" }
                    expanded = panelSnapshot.optBoolean("expanded", expanded)
                    selectedPanelTab = panelSnapshot.optString("activeTab", selectedPanelTab)
                        .takeIf { it in setOf("control","links","offers","monitor","more","backup","stores") } ?: selectedPanelTab
                    panelLeftDp = panelSnapshot.optDouble("leftDp", panelLeftDp.toDouble()).toFloat().coerceIn(12f, 420f)
                    panelTopDp = panelSnapshot.optDouble("topDp", panelTopDp.toDouble()).toFloat().coerceIn(72f, 900f)
                    panelWidth = panelSnapshot.optDouble("widthDp", panelWidth.toDouble()).toFloat().coerceIn(190f, 420f)
                    panelHeightDp = panelSnapshot.optDouble("heightDp", panelHeightDp.toDouble()).toFloat().coerceIn(220f, 900f)
                    panelDimensionsCustomized = panelSnapshot.optBoolean("dimensionsCustomized", panelDimensionsCustomized)
                    panelUiScalePercent = panelSnapshot.optDouble("uiScalePercent", panelUiScalePercent.toDouble()).toFloat().coerceIn(65f, 100f)
                    val panelStoreId = panelSnapshot.optString("selectedStoreId", selectedStoreId)
                    if (stores.any { it.id == panelStoreId }) selectedStoreId = panelStoreId
                }
                val browserSnapshot = backup.optJSONObject("browserPreferences")
                if (browserSnapshot != null) {
                    val edit = browserPrefs.edit()
                    val keys = browserSnapshot.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        when (val value = browserSnapshot.opt(key)) {
                            is Boolean -> edit.putBoolean(key, value)
                            is Int -> edit.putInt(key, value)
                            is Long -> edit.putLong(key, value)
                            is Float -> edit.putFloat(key, value)
                            is Double -> edit.putFloat(key, value.toFloat())
                            is String -> edit.putString(key, value)
                        }
                    }
                    check(edit.commit()) { "BACKUP_BROWSER_SETTINGS_RESTORE_FAILED" }
                    keepScreenOn = browserPrefs.getBoolean("keep_screen_on", keepScreenOn)
                    desktopMode = browserPrefs.getBoolean("desktop_mode", desktopMode)
                    pageZoomPercent = browserPrefs.getFloat("page_zoom", pageZoomPercent).coerceIn(50f, 200f)
                    cardScalePercent = browserPrefs.getFloat("card_scale", cardScalePercent).coerceIn(80f, 140f)
                    websiteNightMode = browserPrefs.getBoolean("website_night_mode", websiteNightMode)
                    val restoredUrl = browserPrefs.getString("last_url", null)
                    if (!restoredUrl.isNullOrBlank() && restoredUrl.startsWith("https://")) {
                        address = restoredUrl
                        currentUrl = restoredUrl
                        webView?.post { webView?.loadUrl(restoredUrl) }
                    }
                }
                val restoredStoreId = backup.optString("selectedStoreId", selectedStoreId)
                if (stores.any { it.id == restoredStoreId }) selectedStoreId = restoredStoreId
                remoteLinks = withContext(Dispatchers.IO) { localFirstStore.listLinks(selectedStoreId) }
                val savedLogs = backup.optJSONArray("browserLogs")
                if (savedLogs != null) browserLogs = (0 until savedLogs.length()).mapNotNull { savedLogs.optString(it).takeIf(String::isNotBlank) }.takeLast(200)
                val remoteBackup = backup.optJSONObject("remoteBackup")
                var remoteRestorePending = remoteBackup != null
                if (remoteBackup != null && !serverBase.isBlank() && !deviceToken.isNullOrBlank()) {
                    try {
                        withContext(Dispatchers.IO) {
                            apiRequest(serverBase, "/api/v1/backup/restore", "POST", deviceToken, JSONObject().put("backup", remoteBackup))
                        }
                        remoteRestorePending = false
                    } catch (_: Exception) { remoteRestorePending = true }
                }
                backupPassword = ""
                backupStatus = when {
                    remoteBackup == null -> "تمت استعادة النسخة المحلية المشفرة. الفحص ما زال متوقفًا حتى تبدأه يدويًا."
                    remoteRestorePending -> "تمت استعادة النسخة المحلية؛ نسخة D1 المرفقة تنتظر اتصالًا صالحًا بالخادم وإعادة المزامنة."
                    else -> "تمت استعادة النسخة المحلية وبيانات D1 المرفقة. الفحص ما زال متوقفًا حتى تبدأه يدويًا."
                }
                recordBrowserEvent("اكتملت استعادة النسخة الاحتياطية المحلية")
            } catch (error: Exception) { backupStatus = "تعذرت الاستعادة: ${error.message ?: "خطأ"}" }
        }
    }
    val selectedStore = stores.firstOrNull { it.id == selectedStoreId } ?: stores.firstOrNull() ?: StoreProfile(
        id = "trendyol", name = "Trendyol", readiness = "FIXTURES_REQUIRED",
        origins = listOf("https://www.trendyol.com"),
        settingsJson = """{"enabled":false,"monitorMode":"advertised_discount"}""",
        settingsFields = emptyList(), configurationModes = listOf("advertised_discount", "price_history_drop"),
        supportedModes = emptyList()
    )

    fun startOtherStoreLocalEngine() {
        if (scannerBusy || pendingStoreScannerUploads.get() > 0) return
        val view = webView
        if (view == null) {
            scannerMessage = "المتصفح غير جاهز بعد."
            return
        }
        val pageUrl = view.url ?: currentUrl
        val detectedStoreId = storeIdFor(pageUrl, stores)
        if (detectedStoreId != selectedStore.id || !StoreEngineRegistry.isLocalCaptureOnly(selectedStore.id)) {
            scannerMessage = "افتح رابطًا تابعًا للمتجر المحدد أولًا؛ لم يطابق الرابط هذا المحرك."
            return
        }
        val script = storeEngineScripts[selectedStore.id]
        if (script.isNullOrBlank()) {
            scannerMessage = "ملف محرك هذا المتجر غير موجود في النسخة الحالية."
            return
        }
        // Keep the user's New-list refresh window stable across retailers and scan cycles.
        // Only an explicit New-list refresh advances its persisted cutoff.
        ensureNewProductEpoch()
        val options = JSONObject().put("maxScrollSteps", 120).put("maxDurationMs", 600000).put("initialContentGraceMs", 15000)
        val safeOptions = JSONObject.quote(options.toString())
        scannerBusy = true
        scannerPaused = false
        autoAdvanceLocalEngineCycle = false
        scannerMessage = "جارٍ بدء محرك ${selectedStore.name}؛ يحفظ النتائج على الهاتف فقط."
        view.evaluateJavascript(script) {
            view.post {
                view.evaluateJavascript(
                    "window.Trend2StoreEngine ? window.Trend2StoreEngine.start(JSON.parse(" + safeOptions + ")) : {ok:false,error:'STORE_ENGINE_NOT_INJECTED'}"
                ) { raw ->
                    val started = runCatching { JSONObject(raw ?: "{}") }.getOrDefault(JSONObject())
                    if (!started.optBoolean("ok", false)) {
                        scannerBusy = false
                        scannerMessage = "تعذر بدء محرك ${selectedStore.name}: " + started.optString("error", "STORE_ENGINE_NOT_READY")
                        recordBrowserEvent(scannerMessage)
                    } else {
                        scannerMessage = "بدأ محرك ${selectedStore.name} المستقل؛ النتائج محلية فقط ولا تُرسل للخادم قبل اعتماد المصدر."
                        recordBrowserEvent(scannerMessage)
                    }
                }
            }
        }
    }

    fun startSavedLinkCycle() {
        if (linkCursorBusy || scannerBusy || autoScanAfterNavigation || autoScanStartInFlight) return
        val targetStoreId = selectedStore.id
        val isTrendyol = targetStoreId == "trendyol"
        val isLocalEngine = StoreEngineRegistry.isLocalCaptureOnly(targetStoreId)
        if (!isTrendyol && !isLocalEngine) {
            scannerMessage = "لا يوجد محرك فحص معتمد لهذا المتجر حتى الآن."
            return
        }
        if (isTrendyol) beginNewProductScanEpoch()
        scope.launch {
            linkCursorBusy = true
            try {
                require(isTrendyol || storeEngineScripts[targetStoreId].isNullOrBlank().not()) {
                    "STORE_ENGINE_SCRIPT_NOT_READY"
                }
                val cursor = advanceSavedSearchLink(targetStoreId, "")
                val target = cursor.optString("url")
                require(target.startsWith("https://")) { "NEXT_SAVED_LINK_INVALID" }
                autoScanAfterNavigation = isTrendyol
                autoStartLocalEngineAfterNavigation = isLocalEngine
                autoAdvanceLocalEngineCycle = isLocalEngine
                autoScanStartInFlight = false
                scannerMessage = "جارٍ فتح الرابط المحفوظ " + cursor.optInt("position") +
                    " من " + cursor.optInt("total") + " لبدء محرك " + selectedStore.name + "…"
                linkCursorMessage = scannerMessage
                withContext(Dispatchers.Main.immediate) {
                    require(webView != null) { "WEBVIEW_NOT_READY" }
                    webView?.loadUrl(target)
                    if (isTrendyol) armAutoScanWatchdog()
                }
            } catch (error: Exception) {
                autoScanAfterNavigation = false
                autoStartLocalEngineAfterNavigation = false
                autoAdvanceLocalEngineCycle = false
                linkCursorMessage = "تعذر بدء دورة الروابط: " + (error.message ?: "خطأ")
                scannerMessage = linkCursorMessage
            } finally {
                linkCursorBusy = false
            }
        }
    }


    var handledHomeScanRequest by remember { mutableIntStateOf(0) }
    LaunchedEffect(startSavedLinksRequest, selectedStoreId, webView) {
        if (startSavedLinksRequest <= handledHomeScanRequest || webView == null) return@LaunchedEffect
        expanded = true
        selectedPanelTab = "control"
        if (selectedStoreId != "trendyol") {
            selectedStoreId = "trendyol"
            return@LaunchedEffect
        }
        handledHomeScanRequest = startSavedLinksRequest
        startSavedLinkCycle()
    }
    fun postDeviceScanStatus(state: String, event: JSONObject? = null, lastError: String? = null) {
        val base=serverBase; val token=deviceToken ?: return
        if(base.isBlank()) return
        val payload=JSONObject()
            .put("storeId","trendyol").put("state",state).put("sessionId",scannerSessionId)
            .put("pageUrl",webView?.url ?: JSONObject.NULL)
            .put("scanned",event?.optInt("scanned",0) ?: 0)
            .put("stored",event?.optInt("stored",0) ?: 0)
            .put("qualified",event?.optInt("qualified",0) ?: 0)
            .put("steps",event?.optInt("steps",0) ?: 0)
            .put("diagnostics",JSONObject()
                .put("extracted",event?.optInt("extracted",0) ?: 0)
                .put("serverStored",event?.optInt("serverStored",0) ?: 0)
                .put("cardNotFound",event?.optInt("cardNotFound",0) ?: 0)
                .put("priceNotFound",event?.optInt("priceNotFound",0) ?: 0)
                .put("otherRejected",event?.optInt("otherRejected",0) ?: 0)
                .put("discountUnknown",event?.optInt("discountUnknown",0) ?: 0)
                .put("duplicateAnchors",event?.optInt("duplicateAnchors",0) ?: 0)
                .put("uploadFailed",event?.optInt("uploadFailed",0) ?: 0))
            .put("lastError",lastError ?: JSONObject.NULL)
        scope.launch { runCatching { withContext(Dispatchers.IO) { apiRequest(base,"/api/v1/device/scan/status","POST",token,payload) } } }
    }
    fun acknowledgeRemoteCommand(commandId: String, resultStatus: String, detail: String) {
        val base=serverBase; val token=deviceToken ?: return
        if(base.isBlank() || commandId.isBlank()) return
        scope.launch {
            runCatching { withContext(Dispatchers.IO) {
                apiRequest(base,"/api/v1/device/scan/commands/" + commandId + "/ack","POST",token,
                    JSONObject().put("status",resultStatus).put("details",JSONObject().put("message",detail.take(160))))
            } }
        }
    }
    fun dispatchRemoteDeviceCommand(command: JSONObject) {
        val commandId=command.optString("command_id")
        val action=command.optString("action")
        val storeId=command.optString("store_id","trendyol")
        if(action=="link_next") {
            scope.launch {
                try {
                    val currentPageUrl = withContext(Dispatchers.Main.immediate) { webView?.url ?: currentUrl }
                    val result=withContext(Dispatchers.IO) {
                        apiRequest(serverBase,"/api/v1/device/link-cursor/advance","POST",deviceToken,
                            JSONObject().put("storeId",storeId).put("currentUrl",currentPageUrl))
                    }
                    val cursor=result.getJSONObject("cursor")
                    val target=cursor.optString("url")
                    if(target.isBlank()) error("NEXT_SAVED_LINK_EMPTY")
                    withContext(Dispatchers.IO) {
                        localFirstStore.alignCursorToRemoteLink(storeId, cursor.optString("linkId"), cursor.optLong("cycleCount"))
                    }
                    withContext(Dispatchers.Main.immediate) {
                        webView?.loadUrl(target)
                        linkCursorMessage="فتح الرابط " + cursor.optInt("position") + " من " + cursor.optInt("total") + " · الدورة " + cursor.optInt("cycleCount")
                    }
                    acknowledgeRemoteCommand(commandId,"completed",linkCursorMessage)
                } catch(error:Exception) { acknowledgeRemoteCommand(commandId,"failed",error.message ?: "LINK_NEXT_FAILED") }
            }
            return
        }
        if (action == "scan_stop") autoScanAfterNavigation = false
        if(action !in setOf("scan_start","scan_pause","scan_resume","scan_stop") || storeId!="trendyol") {
            acknowledgeRemoteCommand(commandId,"rejected","UNSUPPORTED_DEVICE_COMMAND"); return
        }
        selectedStoreId="trendyol"
        val profile=stores.firstOrNull { it.id=="trendyol" }
        val settings=runCatching { JSONObject(profile?.settingsJson ?: "{}") }.getOrDefault(JSONObject())
        val host=try { URI(webView?.url ?: "").host?.lowercase() } catch (_:Exception) { null }
        val validation=when {
            webView==null -> "WEBVIEW_NOT_READY"
            action=="scan_start" && host !in setOf("www.trendyol.com","trendyol.com") -> "OPEN_TRENDYOL_SEARCH_PAGE_FIRST"
            action=="scan_start" && scannerScript.isBlank() -> "SCANNER_SCRIPT_MISSING"
            else -> null
        }
        if(validation!=null) {
            acknowledgeRemoteCommand(commandId,"rejected",validation)
            postDeviceScanStatus("rejected",lastError=validation)
            scannerMessage="رفض أمر Telegram: " + validation
            return
        }
        val options=JSONObject().put("speedLevel",settings.optInt("speedLevel",5).coerceIn(1,10))
            .put("maxScrollSteps",2500).put("maxDurationMs",720000).put("initialContentGraceMs",18000)
            .put("minimumDiscountPercent",normalizeDiscountPercent(settings.optDouble("minimumDiscountPercent",70.0)))
            .put("applyDiscountThreshold",settings.optString("monitorMode","advertised_discount") == "advertised_discount")
        val safe=JSONObject.quote(options.toString())
        val js=when(action) {
            "scan_start" -> "window.Trend2TrendyolScanner ? window.Trend2TrendyolScanner.start(JSON.parse(" + safe + ")) : {ok:false,error:'SCANNER_NOT_INJECTED'}"
            "scan_pause" -> "({ok:!!(window.Trend2TrendyolScanner && window.Trend2TrendyolScanner.pause())})"
            "scan_resume" -> "({ok:!!(window.Trend2TrendyolScanner && window.Trend2TrendyolScanner.resume())})"
            else -> "({ok:!!(window.Trend2TrendyolScanner && window.Trend2TrendyolScanner.stop('REMOTE_STOP'))})"
        }
        webView?.evaluateJavascript(js) { raw ->
            val result=runCatching { JSONObject(raw ?: "{}") }.getOrDefault(JSONObject())
            if(result.optBoolean("ok",false)) {
                if (action == "scan_start") beginNewProductScanEpoch()
                if(action=="scan_pause") { scannerPaused=true; scannerMessage="أوقف Telegram الفحص مؤقتًا." }
                if(action=="scan_resume") { scannerPaused=false; scannerMessage="استؤنف الفحص بأمر Telegram." }
                acknowledgeRemoteCommand(commandId,"accepted",action)
            } else {
                val reason=result.optString("error","SCANNER_ACTION_REJECTED")
                acknowledgeRemoteCommand(commandId,"rejected",reason)
                scannerMessage="تعذر تنفيذ أمر Telegram: " + reason
            }
        } ?: acknowledgeRemoteCommand(commandId,"rejected","WEBVIEW_NOT_READY")
    }

    val scannerBridge = remember {
        Trend2NativeScannerBridge(
            onBatch = { rawPayload ->
                if (pendingScannerUploads.incrementAndGet() > 1) {
                    pendingScannerUploads.decrementAndGet()
                    false
                } else {
                    scope.launch {
                        var batchId = ""
                        var acknowledgement = JSONObject().put("ok", false).put("error", "SCAN_BATCH_UPLOAD_FAILED")
                        try {
                            val batch = JSONObject(rawPayload)
                            batchId = batch.optString("batchId", "")
                            val currentHost = try { URI(webView?.url ?: "").host?.lowercase() } catch (_: Exception) { null }
                            if (!scannerBusy || selectedStoreId != "trendyol" ||
                                (!BackgroundSearchScheduler.isManualScanLeaseActive(context) &&
                                    !BackgroundSearchScheduler.acquireManualScanLease(context)) ||
                                currentHost !in setOf("www.trendyol.com", "trendyol.com")) {
                                error("SCANNER_CONTEXT_CHANGED_OR_UNSUPPORTED_STORE")
                            }
                            // Commit to the local outbox first. A scan batch is only acknowledged
                            // after this durable local write succeeds, even when the server is offline.
                            val local = withContext(Dispatchers.IO) { localFirstStore.enqueueScanBatch(rawPayload) }
                            val newDiscoveryRows = local.optJSONArray("newProducts")?.let { products ->
                                (0 until products.length()).mapNotNull { products.optJSONObject(it) }
                            }.orEmpty()
                            // Notify once, immediately after the first durable local insertion of each product.
                            Trend2NewProductNotifications.notifyDiscovered(context, local.optJSONArray("newProducts"))
                            if (selectedPanelTab == "offers" && personalProductsMode == "new" && productLibraryNewSinceMillis > 0L) {
                                val cutoff = productLibraryNewSinceMillis
                                // Merge the full just-persisted batch, not only the first 100 Room rows.
                                val localRows = newDiscoveryRows
                                val cachedNewRows = withContext(Dispatchers.IO) {
                                    loadPersonalProductsCache(context, "trendyol", "new")
                                }
                                remoteListings = filterNewPersonalProducts(
                                    mergePersonalProductSources(cachedNewRows, remoteListings, localRows), cutoff
                                )
                                withContext(Dispatchers.IO) {
                                    savePersonalProductsCache(context, "trendyol", "new", remoteListings)
                                }
                                productLibraryNextCursor = null
                            }
                            val activeCacheForWidget = withContext(Dispatchers.IO) {
                                loadPersonalProductsCache(context, "trendyol", "active")
                            }
                            val localProductsForWidget = withContext(Dispatchers.IO) {
                                loadLocalPendingListings(context, "trendyol", 0)
                            }
                            savePersonalWidgetSnapshot(context, mergeLocalPendingListings(activeCacheForWidget, localProductsForWidget))
                            runCatching { refreshTrend2ProductsWidget(context) }
                            val storedLocal = local.optInt("stored", 0)
                            val newProductsCount = local.optJSONArray("newProducts")?.length() ?: 0
                            acknowledgement = JSONObject().put("ok", true).put("stored", storedLocal)
                                .put("qualified", batch.optJSONArray("items")?.length() ?: 0)
                                .put("newlyDiscovered", newProductsCount).put("enqueued", newProductsCount)
                                .put("serverStored", 0).put("queuedLocal", true)
                                .put("pendingBatches", local.optInt("pendingBatches"))
                            if (!serverBase.isBlank() && !deviceToken.isNullOrBlank()) {
                                try {
                                    val result = withContext(Dispatchers.IO) {
                                        apiRequest(serverBase, "/api/v1/scans/trendyol/batches", "POST", deviceToken, batch)
                                    }
                                    val serverStored = result.optInt("stored", 0)
                                    val qualified = result.optInt("qualified", 0)
                                    val enqueued = result.optInt("enqueued", 0)
                                    val rejectedArray = result.optJSONArray("rejected")
                                    val rejected = rejectedArray?.length() ?: 0
                                    val rejectionSummary = rejectedArray?.let { list ->
                                        (0 until minOf(5, list.length())).mapNotNull { index ->
                                            list.optJSONObject(index)?.optString("reason")?.takeIf { it.isNotBlank() }
                                        }.distinct().joinToString("، ")
                                    }.orEmpty()
                                    if (rejected > 0) {
                                        withContext(Dispatchers.IO) { localFirstStore.markBatchRejected(batchId, result) }
                                    } else {
                                        withContext(Dispatchers.IO) { localFirstStore.markBatchSynced(batchId) }
                                    }
                                    // Refresh remote price-cycle events as soon as this scan batch is accepted.
                                    ScanOutboxScheduler.enqueueNotificationCheckNow(context)
                                    if (selectedPanelTab == "offers" && personalProductsMode == "new" && productLibraryNewSinceMillis > 0L) {
                                        runCatching {
                                            val discoveredAfter = java.time.Instant.ofEpochMilli(productLibraryNewSinceMillis).toString()
                                            val page = withContext(Dispatchers.IO) {
                                                fetchPersonalListingsPage(serverBase, deviceToken!!, "trendyol", "active", false,
                                                    discoveredAfter = discoveredAfter)
                                            }
                                            val localNewRows = newDiscoveryRows
                                            val cachedNewRows = withContext(Dispatchers.IO) {
                                                loadPersonalProductsCache(context, "trendyol", "new")
                                            }
                                            val cachedActiveRows = withContext(Dispatchers.IO) {
                                                loadPersonalProductsCache(context, "trendyol", "active")
                                            }
                                            val cachedRows = mergeLocalPendingListings(cachedNewRows, cachedActiveRows)
                                            val mergedNewRows = mergePersonalProductSources(cachedRows, page.rows, localNewRows)
                                            remoteListings = filterNewPersonalProducts(mergedNewRows, productLibraryNewSinceMillis)
                                            productLibraryNextCursor = page.nextCursor
                                            withContext(Dispatchers.IO) {
                                                savePersonalProductsCache(context, "trendyol", "new", remoteListings)
                                            }
                                        }
                                    }
                                    scannerMessage = "حُفظ محليًا " + storedLocal + "؛ قبله الخادم " + serverStored +
                                        "؛ خصم مؤكد " + qualified + "؛ Telegram " + enqueued +
                                        (if (rejected > 0) "؛ رُفض " + rejected + " واحتُفظ بها محليًا للمراجعة" +
                                            (if (rejectionSummary.isNotBlank()) "؛ الأسباب: " + rejectionSummary else "") else "") +
                                        (if (result.optBoolean("duplicateBatch", false)) "؛ دفعة سابقة تحتاج مراجعة السجل" else "")
                                    acknowledgement.put("stored", storedLocal).put("serverStored", serverStored)
                                        .put("qualified", qualified).put("enqueued", enqueued)
                                        .put("rejected", rejected).put("rejectionSummary", rejectionSummary)
                                        .put("queuedLocal", false).put("duplicate", result.optBoolean("duplicateBatch", false))
                                    recordBrowserEvent("دفعة Trendyol: محلي " + storedLocal + "، خادم " + serverStored +
                                        "، مرفوض " + rejected)
                                } catch (syncError: Exception) {
                                    scannerMessage = "حُفظت الدفعة محليًا؛ تنتظر المزامنة: " + (syncError.message ?: "انقطاع الاتصال")
                                    recordBrowserEvent("حُفظت دفعة فحص محليًا بانتظار المزامنة")
                                    ScanOutboxScheduler.enqueueNow(context)
                                }
                            } else {
                                scannerMessage = "حُفظت الدفعة محليًا دون خادم؛ ستتم مزامنتها بعد الإقران."
                            }
                        } catch (error: Exception) {
                            val reason = error.message ?: "خطأ اتصال"
                            scannerMessage = "تعذر حفظ دفعة الفحص: " + reason
                            acknowledgement = JSONObject().put("ok", false).put("error", reason)
                        } finally {
                            pendingScannerUploads.decrementAndGet()
                            if (batchId.isNotBlank()) {
                                webView?.post {
                                    val safeBatch = JSONObject.quote(batchId)
                                    val safeResult = JSONObject.quote(acknowledgement.toString())
                                    webView?.evaluateJavascript(
                                        "window.Trend2TrendyolScanner && window.Trend2TrendyolScanner.ackBatch(" +
                                            safeBatch + ", JSON.parse(" + safeResult + "));",
                                        null
                                    )
                                }
                            }
                        }
                    }
                    true
                }
            },
            onEvent = { rawEvent ->
                scope.launch {
                    try {
                        val event = JSONObject(rawEvent)
                        recordScannerDiagnostic(event)
                        when (event.optString("type")) {
                            "started" -> {
                                // The first batch can reach this bridge before the queued
                                // "started" event coroutine acquires the lease. Reuse a lease
                                // acquired by onBatch instead of treating it as a competing scan.
                                if (BackgroundSearchScheduler.isManualScanLeaseActive(context) ||
                                    BackgroundSearchScheduler.acquireManualScanLease(context)) {
                                    BackgroundSearchScheduler.recordManualProgress(context, event)
                                } else {
                                    scannerBusy = false
                                    scannerMessage = "هناك جلسة فحص أخرى تعمل؛ لن يبدأ فحص يدوي متداخل."
                                    recordBrowserEvent(scannerMessage)
                                    webView?.post {
                                        webView?.evaluateJavascript("window.Trend2TrendyolScanner && window.Trend2TrendyolScanner.stop('BACKGROUND_SCAN_ACTIVE')", null)
                                    }
                                }
                            }
                            "progress", "paused", "resumed", "batch-saved", "upload-error" -> {
                                BackgroundSearchScheduler.recordManualProgress(context, event)
                                if (BackgroundSearchScheduler.consumeManualStopRequest(context)) {
                                    webView?.post {
                                        webView?.evaluateJavascript("window.Trend2TrendyolScanner && window.Trend2TrendyolScanner.stop('NOTIFICATION_STOP')", null)
                                    }
                                }
                            }
                            "finished" ->
                                BackgroundSearchScheduler.finishManualScan(context, event.optString("pageUrl", currentUrl), event)
                        }
                        when (event.optString("type")) {
                            "started" -> {
                                autoScanStartInFlight = false
                                autoScanGeneration += 1
                                if (BackgroundSearchScheduler.isManualScanLeaseActive(context)) {
                                    scannerBusy=true; scannerPaused=false; scannerSessionId=event.optString("sessionId")
                                    scannerMessage="بدأ فحص صفحة Trendyol الظاهرة؛ قراءة المنتجات ونسب الخصم جارية."
                                    postDeviceScanStatus("running",event)
                                } else {
                                    scannerBusy = false
                                    scannerMessage = "توقف الفحص المرئي لأن جلسة أخرى تملك محرك البحث."
                                }
                            }
                            "paused" -> {
                                scannerPaused = true
                                scannerMessage = if (event.optString("pauseReason") == "PAGE_HIDDEN") {
                                    "أُوقف الفحص مؤقتًا لأن الصفحة أو التطبيق أصبح في الخلفية؛ لا يجري فحص في الخلفية، وسيستأنف تلقائيًا عند العودة إلى التطبيق."
                                } else {
                                    "الفحص متوقف مؤقتًا بأمر المستخدم."
                                }
                                postDeviceScanStatus("paused",event)
                            }
                            "resumed" -> {
                                scannerPaused = false
                                scannerMessage = "استؤنف الفحص بعد عودة الصفحة إلى الواجهة."
                                postDeviceScanStatus("running",event)
                            }
                            "progress" -> {
                                scannerMessage = "منتجات مرصودة " + event.optInt("scanned") + "؛ محاولات استخراج " + event.optInt("attempted") +
                                    "؛ مستخرج " + event.optInt("extracted") + "؛ قيد إعادة المحاولة " + event.optInt("pendingRetry") +
                                    "؛ حفظ محلي " + event.optInt("stored") + "؛ قبل الخادم " + event.optInt("serverStored") +
                                    "؛ خصم مؤكد " + event.optInt("qualified") +
                                    "؛ حد الخصم ≥" + normalizeDiscountPercent(event.optDouble("minimumDiscountPercent",70.0)) + "%" +
                                    "؛ مطابق للحد " + event.optInt("thresholdMatched") + "؛ أقل من الحد " + event.optInt("belowThreshold") +
                                    "؛ خصم/سعر مرجعي غير مكتمل " + event.optInt("discountUnknown") +
                                    "؛ خصم غير معروف مستبعد " + event.optInt("discountUnknownFiltered") +
                                    "؛ بطاقة غير معروفة " + event.optInt("cardNotFound") + "؛ سعر غير موجود " + event.optInt("priceNotFound") +
                                    "؛ آخر سبب " + event.optString("lastFailureReason", "—") +
                                    "؛ تكرار روابط " + event.optInt("duplicateAnchors") + "؛ تمرير " + event.optInt("steps")
                                postDeviceScanStatus(if(scannerPaused) "paused" else "running",event)
                            }
                            "upload-error" -> {
                                scannerMessage = "فشل تسليم دفعة للحفظ: " + event.optString("uploadError","غير معروف") +
                                    "؛ منتجات لم يثبت حفظها: " + event.optInt("uploadFailed")
                                recordBrowserEvent(scannerMessage)
                            }
                            "finished" -> {
                                scannerBusy = false
                                scannerPaused = false
                                val reason = when (event.optString("reason")) {
                                    "PAGE_END_CONFIRMED" -> "وصل إلى نهاية الصفحة"
                                    "SCROLL_BUDGET_REACHED" -> "اكتملت ميزانية التمرير لهذا الرابط"
                                    "TIME_BUDGET_REACHED" -> "اكتملت مهلة الفحص لهذا الرابط"
                                    "PAGE_HIDDEN" -> "توقّف لأن الصفحة أصبحت مخفية"
                                    "CHALLENGE_DETECTED" -> "توقّف بسبب صفحة تحقق/حماية"
                                    "BATCH_UPLOAD_FAILED" -> "فشل حفظ دفعة؛ لم تُحسب كمنتجات محفوظة"
                                    "PRODUCT_LIST_NOT_READY" -> "لم تظهر بطاقات منتجات Trendyol بعد انتظار اكتمال تحميل الصفحة؛ راجع خطأ React في سجل المتصفح أو أعد تحميل الرابط يدويًا"
                                    "USER_STOP" -> "أوقفته يدويًا"
                                    else -> event.optString("reason", "اكتمل الفحص")
                                }
                                val extracted = event.optInt("extracted")
                                val cardMiss = event.optInt("cardNotFound")
                                val priceMiss = event.optInt("priceNotFound")
                                val uploadMiss = event.optInt("uploadFailed")
                                val samples = event.optJSONArray("unresolvedSamples")
                                val sampleText = if (samples == null || samples.length() == 0) "" else
                                    "؛ أمثلة غير مستخرجة: " + (0 until minOf(samples.length(), 5)).mapNotNull { index ->
                                        samples.optJSONObject(index)?.let { it.optString("listingId") + "=" + it.optString("reason") }
                                    }.joinToString("، ")
                                scannerMessage = reason + "؛ منتجات مرصودة " + event.optInt("scanned") +
                                    "، محاولات استخراج " + event.optInt("attempted") + "، قيد إعادة المحاولة " + event.optInt("pendingRetry") +
                                    "، مستخرج " + extracted + "، مطابق للحد " + event.optInt("thresholdMatched") +
                                    "، أقل من الحد " + event.optInt("belowThreshold") +
                                    "، خصم/سعر مرجعي غير مكتمل " + event.optInt("discountUnknown") +
                                    "، خصم غير معروف مستبعد " + event.optInt("discountUnknownFiltered") +
                                    "، حفظ محلي " + event.optInt("stored") +
                                    "، قبل الخادم " + event.optInt("serverStored") + "، خصم مؤكد " + event.optInt("qualified") + "، فشل البطاقة " + cardMiss +
                                    "، فشل السعر " + priceMiss + "، غير محفوظ " + uploadMiss + sampleText
                                recordBrowserEvent("انتهى ماسح Trendyol: " + scannerMessage)
                                val terminalState=if(event.optString("reason") in setOf("USER_STOP","REMOTE_STOP")) "stopped" else "completed"
                                postDeviceScanStatus(terminalState,event,
                                    event.optString("reason").takeIf { it !in setOf("COMPLETED","PAGE_END_CONFIRMED","SCROLL_BUDGET_REACHED","TIME_BUDGET_REACHED","USER_STOP","REMOTE_STOP") })
                                val finishReason = event.optString("reason")
                                val mayAdvanceSavedLink = finishReason == "PAGE_END_CONFIRMED" &&
                                    uploadMiss == 0 && event.optInt("pendingRetry",0) == 0
                                if (mayAdvanceSavedLink) {
                                    val profile = stores.firstOrNull { it.id == "trendyol" }
                                    val settings = runCatching { JSONObject(profile?.settingsJson ?: "{}") }.getOrDefault(JSONObject())
                                    val cycleMode = settings.optString("cycleMode", "continuous")
                                    if (cycleMode == "once" || cycleMode == "continuous") {
                                        scope.launch {
                                            try {
                                                val currentPageUrl = withContext(Dispatchers.Main.immediate) { webView?.url ?: currentUrl }
                                                val cursor = advanceSavedSearchLink("trendyol", currentPageUrl)
                                                val wrapped = cursor.optBoolean("wrapped", false)
                                                if (cycleMode == "once" && wrapped) {
                                                    scannerMessage += "؛ اكتملت دورة روابط البحث مرة واحدة."
                                                    recordBrowserEvent("اكتملت دورة الروابط بنمط once")
                                                } else {
                                                    val target = cursor.optString("url")
                                                    require(target.startsWith("https://")) { "NEXT_SAVED_LINK_INVALID" }
                                                    if (wrapped && cycleMode == "continuous") {
                                                        val interval = settings.optInt("scanIntervalMinutes", 15).coerceIn(5, 10080)
                                                        scannerMessage = "اكتملت دورة الروابط؛ استراحة " + interval + " دقيقة قبل الدورة التالية."
                                                        recordBrowserEvent(scannerMessage)
                                                        delay(interval * 60_000L)
                                                        beginNewProductScanEpoch()
                                                    } else {
                                                        scannerMessage = "انتهى الرابط الحالي؛ الانتقال إلى " +
                                                            cursor.optInt("position") + " من " + cursor.optInt("total")
                                                    }
                                                    autoScanAfterNavigation = true
                                                    autoScanStartInFlight = false
                                                    withContext(Dispatchers.Main.immediate) {
                                                        webView?.loadUrl(target)
                                                        armAutoScanWatchdog()
                                                    }
                                                }
                                            } catch (nextError: Exception) {
                                                autoScanAfterNavigation = false
                                                scannerMessage += "؛ تعذر الانتقال للرابط التالي: " + (nextError.message ?: "خطأ")
                                                recordBrowserEvent(scannerMessage)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } catch (_: Exception) { }
                }
            }
        )
    }

    val storeScannerBridge = remember {
        Trend2NativeStoreScannerBridge(
            onBatch = { rawPayload ->
                if (pendingStoreScannerUploads.incrementAndGet() > 1) {
                    pendingStoreScannerUploads.decrementAndGet()
                    false
                } else {
                    scope.launch {
                        var batchId = ""
                        val acknowledgement = JSONObject().put("ok", false).put("error", "LOCAL_ONLY_BATCH_SAVE_FAILED")
                        try {
                            val batch = JSONObject(rawPayload)
                            batchId = batch.optString("batchId")
                            val storeId = batch.optString("storeId")
                            val currentPageUrl = webView?.url ?: currentUrl
                            val currentStoreId = storeIdFor(currentPageUrl, stores)
                            if (!scannerBusy || storeId != currentStoreId ||
                                !StoreEngineRegistry.isLocalCaptureOnly(storeId)) {
                                error("LOCAL_ONLY_SCANNER_CONTEXT_CHANGED")
                            }
                            val items = batch.optJSONArray("items") ?: JSONArray()
                            val saved = withContext(Dispatchers.IO) {
                                localFirstStore.saveLocalOnlyProducts(storeId, items)
                            }
                            val count = saved.optInt("stored")
                            if (selectedPanelTab == "offers") {
                                val cached = withContext(Dispatchers.IO) {
                                    loadPersonalProductsCache(context, storeId, personalProductsMode)
                                }
                                val localRows = withContext(Dispatchers.IO) {
                                    loadLocalPendingListings(context, storeId, 0)
                                }
                                val otherStoreRows = remoteListings.filter { it.optString("storeId") != storeId }
                                val sameStoreRows = remoteListings.filter { it.optString("storeId") == storeId }
                                val mergedStoreRows = mergePersonalProductSources(cached, sameStoreRows, localRows)
                                val mergedAllStores = mergePersonalProductSources(otherStoreRows, mergedStoreRows, emptyList())
                                remoteListings = if (personalProductsMode == "new" && productLibraryNewSinceMillis > 0L) {
                                    filterNewPersonalProducts(mergedAllStores, productLibraryNewSinceMillis)
                                } else mergedAllStores
                            }
                            acknowledgement.put("ok", true)
                                .put("storeId", storeId)
                                .put("stored", count)
                                .put("localOnly", true)
                                .put("serverStored", 0)
                                .put("sourceApprovalState", "SOURCE_APPROVAL_REQUIRED")
                            scannerMessage = "حُفظ محليًا في ${StoreEngineRegistry.definition(storeId)?.displayName ?: storeId}: $count منتجًا. لم تُرسل الأسعار إلى الخادم أو Telegram قبل اعتماد مصدر المتجر."
                        } catch (error: Exception) {
                            val reason = error.message ?: "LOCAL_ONLY_BATCH_SAVE_FAILED"
                            acknowledgement.put("ok", false).put("error", reason.take(180))
                            scannerMessage = "تعذر حفظ نتائج المحرك المحلي: " + reason
                            recordBrowserEvent(scannerMessage)
                        } finally {
                            pendingStoreScannerUploads.decrementAndGet()
                            if (batchId.isNotBlank()) {
                                webView?.post {
                                    val safeBatch = JSONObject.quote(batchId)
                                    val safeResult = JSONObject.quote(acknowledgement.toString())
                                    webView?.evaluateJavascript(
                                        "window.Trend2StoreEngine && window.Trend2StoreEngine.ackBatch(" +
                                            safeBatch + ", JSON.parse(" + safeResult + "));",
                                        null
                                    )
                                }
                            }
                        }
                    }
                    true
                }
            },
            onEvent = { rawEvent ->
                scope.launch {
                    try {
                        val event = JSONObject(rawEvent)
                        val storeId = event.optString("storeId")
                        val storeName = StoreEngineRegistry.definition(storeId)?.displayName ?: storeId
                        when (event.optString("type")) {
                            "scan-start" -> {
                                scannerBusy = true
                                scannerSessionId = event.optString("sessionId")
                                scannerMessage = "بدأ محرك $storeName المستقل؛ الحفظ محلي فقط إلى حين اعتماد مصدر المتجر."
                                recordBrowserEvent(scannerMessage)
                            }
                            "scan-waiting" -> {
                                scannerMessage = "ينتظر محرك $storeName ظهور بطاقات المنتجات بعد تحميل الموقع؛ لا يعتبر الصفحة فارغة فورًا."
                            }
                            "scan-diagnostic" -> {
                                recordBrowserEvent("تشخيص محرك $storeName: " + event.toString())
                            }
                            "scan-progress" -> {
                                scannerMessage = "$storeName · تمرير ${event.optInt("step")} · مستخرج ${event.optInt("extracted")}"
                            }
                            "scan-complete" -> {
                                scannerBusy = false
                                scannerPaused = false
                                val reason = when (event.optString("reason")) {
                                    "PAGE_END_CONFIRMED" -> "اكتمل المرور حتى نهاية الصفحة"
                                    "PRODUCT_CARDS_NOT_FOUND" -> "لم تظهر بطاقات منتجات مطابقة لمحددات هذا المتجر بعد انتظار تحميل الصفحة؛ راجع تشخيص المحددات"
                                    "SCROLL_BUDGET_REACHED" -> "اكتملت ميزانية التمرير"
                                    "TIME_BUDGET_REACHED" -> "انتهت مهلة الفحص"
                                    "CHALLENGE_DETECTED" -> "توقف عند صفحة تحقق/حماية"
                                    "PAGE_HIDDEN" -> "أوقف لأن التطبيق أصبح مخفيًا"
                                    "USER_STOP" -> "أوقف يدويًا"
                                    "LOCAL_SAVE_FAILED" -> "تعذر حفظ الدفعة محليًا"
                                    else -> event.optString("reason", "اكتمل الفحص")
                                }
                                scannerMessage = "$storeName · $reason · إجمالي مستخرج ${event.optInt("extracted")} · النتائج محلية فقط"
                                recordBrowserEvent("انتهى محرك $storeName: " + scannerMessage)
                                if (event.optString("reason") == "PAGE_END_CONFIRMED" && autoAdvanceLocalEngineCycle) {
                                    scope.launch {
                                        linkCursorBusy = true
                                        try {
                                            val profile = stores.firstOrNull { it.id == storeId } ?: error("STORE_NOT_FOUND")
                                            val settings = runCatching { JSONObject(profile.settingsJson) }.getOrDefault(JSONObject())
                                            val cycleMode = settings.optString("cycleMode", "once")
                                            if (cycleMode !in setOf("once", "continuous")) {
                                                autoAdvanceLocalEngineCycle = false
                                                return@launch
                                            }
                                            val currentPageUrl = withContext(Dispatchers.Main.immediate) { webView?.url ?: currentUrl }
                                            val cursor = advanceSavedSearchLink(storeId, currentPageUrl)
                                            val wrapped = cursor.optBoolean("wrapped", false)
                                            if (cycleMode == "once" && wrapped) {
                                                autoAdvanceLocalEngineCycle = false
                                                scannerMessage = "اكتملت دورة روابط $storeName مرة واحدة؛ بقيت المنتجات محفوظة محليًا."
                                                recordBrowserEvent(scannerMessage)
                                            } else {
                                                if (wrapped && cycleMode == "continuous") {
                                                    val interval = settings.optInt("scanIntervalMinutes", 15).coerceIn(5, 10080)
                                                    scannerMessage = "اكتملت دورة $storeName؛ استراحة $interval دقيقة قبل الدورة التالية."
                                                    recordBrowserEvent(scannerMessage)
                                                    delay(interval * 60_000L)
                                                    if (!autoAdvanceLocalEngineCycle) return@launch
                                                }
                                                val target = cursor.optString("url")
                                                require(target.startsWith("https://")) { "NEXT_SAVED_LINK_INVALID" }
                                                autoStartLocalEngineAfterNavigation = true
                                                withContext(Dispatchers.Main.immediate) { webView?.loadUrl(target) }
                                            }
                                        } catch (nextError: Exception) {
                                            autoAdvanceLocalEngineCycle = false
                                            autoStartLocalEngineAfterNavigation = false
                                            scannerMessage = "انتهى فحص $storeName؛ تعذر الانتقال للرابط التالي: " + (nextError.message ?: "خطأ")
                                            recordBrowserEvent(scannerMessage)
                                        } finally {
                                            linkCursorBusy = false
                                        }
                                    }
                                } else if (autoAdvanceLocalEngineCycle && event.optString("reason") != "PAGE_END_CONFIRMED") {
                                    autoAdvanceLocalEngineCycle = false
                                }
                            }
                        }
                    } catch (_: Exception) { }
                }
            }
        )
    }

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

    LaunchedEffect(keepScreenOn, desktopMode, pageZoomPercent, cardScalePercent, websiteNightMode) {
        browserPrefs.edit()
            .putBoolean("keep_screen_on", keepScreenOn)
            .putBoolean("desktop_mode", desktopMode)
            .putFloat("page_zoom", pageZoomPercent)
            .putFloat("card_scale", cardScalePercent)
            .putBoolean("website_night_mode", websiteNightMode)
            .apply()
    }
    LaunchedEffect(pageZoomPercent, cardScalePercent, websiteNightMode, webView) {
        val view = webView ?: return@LaunchedEffect
        // Use an app-owned CSS theme on every WebView version; relying only on API 29
        // algorithmic darkening leaves older Android WebViews unchanged.
        // Use the app-owned Trend2 CSS theme only; engine inversion can recolor product images.
        if (android.os.Build.VERSION.SDK_INT >= 29) view.settings.forceDark = WebSettings.FORCE_DARK_OFF
        view.evaluateJavascript(pageDisplayScript(pageZoomPercent, cardScalePercent), null)
        view.evaluateJavascript(WebsiteNightModeScript.build(websiteNightMode), null)
    }

    LaunchedEffect(desktopMode, webView) {
        val view = webView ?: return@LaunchedEffect
        view.settings.userAgentString = if (desktopMode) desktopUserAgent(context) else WebSettings.getDefaultUserAgent(context)
        view.settings.useWideViewPort = true
        view.settings.loadWithOverviewMode = false
        view.reload()
    }

    LaunchedEffect(panelLeftDp, panelTopDp, panelWidth, panelHeightDp, panelUiScalePercent, expanded, selectedPanelTab, selectedStoreId) {
        panelPrefs.edit()
            .putFloat("leftDp", panelLeftDp)
            .putFloat("topDp", panelTopDp)
            .putFloat("widthDp", panelWidth)
            .putFloat("heightDp", panelHeightDp)
            .putFloat("uiScalePercent", panelUiScalePercent)
            .putBoolean("expanded", expanded)
            .putString("activeTab", selectedPanelTab)
            .putString("selectedStoreId", selectedStoreId)
            .apply()
    }

    LaunchedEffect(serverBase, deviceToken, pairingSyncToken) {
        if (!serverBase.isBlank() && !deviceToken.isNullOrBlank() && deviceToken != pairingSyncToken) {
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
                try {
                    val remotePreferences = withContext(Dispatchers.IO) { fetchRemoteDevicePreferences(serverBase, deviceToken!!) }
                    if (remotePreferences.optInt("revision", 0) == 0) {
                        val initial = withContext(Dispatchers.IO) {
                            updateRemoteDevicePreferences(serverBase, deviceToken!!, 0, currentDevicePreferencesPayload())
                        }
                        applyRemoteDevicePreferences(initial.getJSONObject("devicePreferences"))
                        devicePreferencesMessage = "حُفظت الإعدادات المحلية كخط أساس لهذا الجهاز."
                    } else {
                        applyRemoteDevicePreferences(remotePreferences)
                    }
                } catch (preferenceError: Exception) {
                    devicePreferencesMessage = "تعذر مزامنة إعدادات اللوحة: ${preferenceError.message ?: "خطأ"}"
                }
            } catch (error: Exception) {
                syncMessage = "تعذر التزامن: ${error.message ?: "خطأ اتصال"}"
            }
        }
    }

    LaunchedEffect(serverBase, deviceToken) {
        val base=serverBase
        val token=deviceToken
        val lifecycleOwner=context.findActivity() as? LifecycleOwner
        if(base.isBlank() || token.isNullOrBlank() || lifecycleOwner==null) return@LaunchedEffect
        while(isActive) {
            if(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                try {
                    val result=withContext(Dispatchers.IO) { apiRequest(base,"/api/v1/device/scan/commands","GET",token) }
                    result.optJSONObject("command")?.let { dispatchRemoteDeviceCommand(it) }
                } catch (_:Exception) { }
            }
            delay(12_000)
        }
    }

    LaunchedEffect(selectedPanelTab, selectedStoreId, serverBase, deviceToken, pairingSyncToken) {
        if (selectedPanelTab == "links") {
            // Always render the local saved-link list first, whether paired or offline.
            remoteLinks = withContext(Dispatchers.IO) { localFirstStore.listLinks(selectedStoreId) }
            val localCursor = withContext(Dispatchers.IO) { localFirstStore.cursorInfo(selectedStoreId) }
            linkCursorMessage = "المؤشر المحلي: " + localCursor.optInt("position") + " من " +
                localCursor.optInt("total") + " · الدورة " + localCursor.optLong("cycleCount")
        }
        if (selectedPanelTab == "offers" && (serverBase.isBlank() || deviceToken.isNullOrBlank())) {
            // Offline-first: aggregate the local cache and Room rows for every configured store.
            val cutoff = if (personalProductsMode == "new") ensureNewProductEpoch() else 0L
            remoteListings = loadAllStorePersonalListings(context, stores, personalProductsMode, cutoff)
            personalProductModeCache[personalProductsMode] = remoteListings
            val activeRows = if (personalProductsMode == "active") remoteListings else
                loadAllStorePersonalListings(context, stores, "active", 0L)
            savePersonalWidgetSnapshot(context, activeRows)
            scope.launch { runCatching { refreshTrend2ProductsWidget(context) } }
        }
        if (serverBase.isBlank() || deviceToken.isNullOrBlank() || deviceToken == pairingSyncToken) return@LaunchedEffect
        try {
            when (selectedPanelTab) {
                "links" -> {
                    val profile = stores.firstOrNull { it.id == selectedStoreId } ?: selectedStore
                    withContext(Dispatchers.IO) {
                        syncLocalSavedLinks(context, serverBase, deviceToken!!, profile)
                        syncPendingScanBatches(context, serverBase, deviceToken!!, 2)
                    }
                    remoteLinks = withContext(Dispatchers.IO) { localFirstStore.listLinks(selectedStoreId) }
                    val cursorResponse = withContext(Dispatchers.IO) {
                        apiRequest(serverBase, "/api/v1/device/link-cursor?storeId=" + selectedStoreId, "GET", deviceToken)
                    }
                    val cursor = cursorResponse.optJSONObject("cursor") ?: JSONObject()
                    withContext(Dispatchers.IO) {
                        localFirstStore.alignCursorToRemoteLink(selectedStoreId, cursor.optString("lastLinkId"), cursor.optLong("cycleCount"))
                    }
                    val localCursor = withContext(Dispatchers.IO) { localFirstStore.cursorInfo(selectedStoreId) }
                    linkCursorMessage = "المؤشر المحفوظ: " + localCursor.optInt("position") + " من " +
                        localCursor.optInt("total") + " · الدورة " + localCursor.optInt("cycleCount")
                }
                "offers" -> {
                    val cutoff = if (personalProductsMode == "new") ensureNewProductEpoch() else 0L
                    remoteListings = loadAllStorePersonalListings(
                        context, stores, personalProductsMode, cutoff, serverBase, deviceToken
                    )
                    personalProductModeCache[personalProductsMode] = remoteListings
                    productLibraryNextCursor = null
                    productLibraryLocalOffset = 0
                    productLibraryHasMoreLocal = false
                    val activeRows = if (personalProductsMode == "active") remoteListings else
                        loadAllStorePersonalListings(context, stores, "active", 0L, serverBase, deviceToken)
                    savePersonalWidgetSnapshot(context, activeRows)
                    productLibraryMessage = "تم تحميل منتجات جميع المتاجر من الذاكرة المحلية وسجل الأسعار المتاح."
                    scope.launch { runCatching { refreshTrend2ProductsWidget(context) } }
                }
                "monitor" -> {
                    val data = withContext(Dispatchers.IO) { fetchDashboardSummary(serverBase, deviceToken!!) }
                    dashboardSummary = data.getJSONObject("summary")
                    serverEvents = withContext(Dispatchers.IO) { fetchServerEvents(serverBase, deviceToken!!, 30) }
                }
                "more" -> serverEvents = withContext(Dispatchers.IO) { fetchServerEvents(serverBase, deviceToken!!, 100) }
            }
        } catch (error: Exception) {
            val message = "تعذر تحميل بيانات القسم: ${error.message ?: "خطأ اتصال"}"
            if (selectedPanelTab == "links") linksMessage = "تظهر الروابط المحلية؛ تعذرت المزامنة: " + message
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
            val browserChromeHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 64.dp
            val minPanelWidthDp = 190f
            val minPanelHeightDp = 220f
            val maxPanelWidthDp = 420f
            val maxPanelHeightDp = 900f
            val effectivePanelWidth = panelWidth.coerceIn(
                minPanelWidthDp,
                (viewportWidth.value - panelLeftDp - 12f).coerceAtLeast(minPanelWidthDp).coerceAtMost(maxPanelWidthDp)
            ).dp
            val effectivePanelHeight = panelHeightDp.coerceIn(
                minPanelHeightDp,
                (viewportHeight.value - panelTopDp - 12f).coerceAtLeast(minPanelHeightDp).coerceAtMost(maxPanelHeightDp)
            ).dp

            LaunchedEffect(viewportWidth, viewportHeight) {
                val maxLeft = (viewportWidth.value - minPanelWidthDp - 12f).coerceAtLeast(12f)
                val maxTop = (viewportHeight.value - minPanelHeightDp - 12f).coerceAtLeast(72f)
                panelLeftDp = panelLeftDp.coerceIn(12f, maxLeft)
                panelTopDp = panelTopDp.coerceIn(72f, maxTop)
                val maxWidth = (viewportWidth.value - panelLeftDp - 12f).coerceAtLeast(minPanelWidthDp).coerceAtMost(maxPanelWidthDp)
                val maxHeight = (viewportHeight.value - panelTopDp - 12f).coerceAtLeast(minPanelHeightDp).coerceAtMost(maxPanelHeightDp)
                panelWidth = panelWidth.coerceIn(minPanelWidthDp, maxWidth)
                panelHeightDp = panelHeightDp.coerceIn(minPanelHeightDp, maxHeight)
            }

            fun resizePanelFromCorner(corner: PanelResizeCorner, dragXpx: Float, dragYpx: Float) {
                val deltaX = with(density) { dragXpx.toDp().value }
                val deltaY = with(density) { dragYpx.toDp().value }
                val safeLeft = panelLeftDp.coerceIn(12f, (viewportWidth.value - minPanelWidthDp - 12f).coerceAtLeast(12f))
                val safeTop = panelTopDp.coerceIn(72f, (viewportHeight.value - minPanelHeightDp - 12f).coerceAtLeast(72f))
                val oldWidth = panelWidth.coerceIn(minPanelWidthDp,
                    (viewportWidth.value - safeLeft - 12f).coerceAtLeast(minPanelWidthDp).coerceAtMost(maxPanelWidthDp))
                val oldHeight = panelHeightDp.coerceIn(minPanelHeightDp,
                    (viewportHeight.value - safeTop - 12f).coerceAtLeast(minPanelHeightDp).coerceAtMost(maxPanelHeightDp))
                val fixedRight = safeLeft + oldWidth
                val fixedBottom = safeTop + oldHeight

                val newWidth = if (corner.left) {
                    val maximum = (fixedRight - 12f).coerceAtLeast(minPanelWidthDp).coerceAtMost(maxPanelWidthDp)
                    (oldWidth - deltaX).coerceIn(minPanelWidthDp, maximum)
                } else {
                    val maximum = (viewportWidth.value - safeLeft - 12f).coerceAtLeast(minPanelWidthDp).coerceAtMost(maxPanelWidthDp)
                    (oldWidth + deltaX).coerceIn(minPanelWidthDp, maximum)
                }
                val newHeight = if (corner.top) {
                    val maximum = (fixedBottom - 72f).coerceAtLeast(minPanelHeightDp).coerceAtMost(maxPanelHeightDp)
                    (oldHeight - deltaY).coerceIn(minPanelHeightDp, maximum)
                } else {
                    val maximum = (viewportHeight.value - safeTop - 12f).coerceAtLeast(minPanelHeightDp).coerceAtMost(maxPanelHeightDp)
                    (oldHeight + deltaY).coerceIn(minPanelHeightDp, maximum)
                }

                panelLeftDp = if (corner.left) fixedRight - newWidth else safeLeft
                panelTopDp = if (corner.top) fixedBottom - newHeight else safeTop
                panelWidth = newWidth
                panelHeightDp = newHeight
                panelDimensionsCustomized = true
                panelPrefs.edit()
                    .putFloat("leftDp", panelLeftDp)
                    .putFloat("topDp", panelTopDp)
                    .putFloat("widthDp", panelWidth)
                    .putFloat("heightDp", panelHeightDp)
                    .putBoolean("dimensionsCustomized", true)
                    .apply()
            }

            key(webViewGeneration) {
            AndroidView(
                modifier = Modifier.fillMaxSize().padding(top = browserChromeHeight),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        // Keep product image URLs in the DOM for the scanner, but do not
                        // download/render retailer images inside WebView. Offer thumbnails
                        // are fetched separately by Trend2ProductImages for the control panel.
                        settings.loadsImagesAutomatically = false
                        settings.blockNetworkImage = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        settings.setSupportMultipleWindows(false)
                        settings.safeBrowsingEnabled = true
                        // Trend2's scoped CSS owns night mode; disable WebView image inversion.
                        if (android.os.Build.VERSION.SDK_INT >= 29) settings.forceDark = WebSettings.FORCE_DARK_OFF
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = false
                        settings.userAgentString = if (desktopMode) desktopUserAgent(ctx) else WebSettings.getDefaultUserAgent(ctx)
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                // A new main-frame navigation gets one engine injection. Repeated
                                // onPageFinished callbacks for that same navigation must not reset
                                // the local scanner instance or start the same search twice.
                                lastStoreEngineInjectionKey = ""
                                if (autoAdvanceLocalEngineCycle && !autoStartLocalEngineAfterNavigation && !scannerBusy) {
                                    // A navigation not started by the local cycle cancels its pending continuation.
                                    autoAdvanceLocalEngineCycle = false
                                }
                                if (scannerBusy) {
                                    view?.evaluateJavascript("window.Trend2TrendyolScanner && window.Trend2TrendyolScanner.stop('PAGE_NAVIGATED'); window.Trend2StoreEngine && window.Trend2StoreEngine.stop()", null)
                                    scannerBusy = false
                                    BackgroundSearchScheduler.releaseManualScanLease(context)
                                    autoStartLocalEngineAfterNavigation = false
                                    autoAdvanceLocalEngineCycle = false
                                    scannerMessage = "توقف الفحص بسبب الانتقال إلى صفحة أخرى."
                                }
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
                                    if (desktopMode && safeHostLabel(url).endsWith("trendyol.com")) view?.evaluateJavascript(desktopViewportScript(), null)
                                    view?.evaluateJavascript(pageDisplayScript(pageZoomPercent, cardScalePercent), null)
                                    view?.evaluateJavascript(WebsiteNightModeScript.build(websiteNightMode), null)
                                    val host = try { URI(url).host?.lowercase() } catch (_: Exception) { null }
                                    if ((host == "www.trendyol.com" || host == "trendyol.com") && scannerScript.isNotBlank()) {
                                        if (autoScanAfterNavigation) {
                                            autoScanAfterNavigation = false
                                            autoScanStartInFlight = true
                                            scannerBusy = true
                                            armAutoScanWatchdog()
                                            scannerMessage = "تم تحميل رابط البحث المحفوظ؛ جارٍ انتظار ظهور بطاقات المنتجات وتهيئة الماسح…"
                                            recordBrowserEvent(scannerMessage)
                                            val profile = stores.firstOrNull { it.id == "trendyol" }
                                            val settings = runCatching { JSONObject(profile?.settingsJson ?: "{}") }.getOrDefault(JSONObject())
                                            val options = JSONObject().put("speedLevel", settings.optInt("speedLevel", 5).coerceIn(1,10))
                                                .put("maxScrollSteps", 2500).put("maxDurationMs", 720000).put("initialContentGraceMs", 18000)
                                                .put("minimumDiscountPercent", normalizeDiscountPercent(settings.optDouble("minimumDiscountPercent",70.0)))
                                                .put("applyDiscountThreshold", settings.optString("monitorMode","advertised_discount") == "advertised_discount")
                                            val safeOptions = JSONObject.quote(options.toString())
                                            view?.evaluateJavascript(scannerScript) {
                                                view?.postDelayed({
                                                    view?.evaluateJavascript(
                                                        "window.Trend2TrendyolScanner ? window.Trend2TrendyolScanner.start(JSON.parse(" + safeOptions + ")) : {ok:false,error:'SCANNER_NOT_INJECTED'}"
                                                    ) { raw ->
                                                        val started = runCatching { JSONObject(raw ?: "{}") }.getOrDefault(JSONObject())
                                                        if (!started.optBoolean("ok", false)) {
                                                            scannerBusy = false
                                                            autoScanStartInFlight = false
                                                            autoScanGeneration += 1
                                                            scannerMessage = "تعذر بدء فحص الرابط المحفوظ: " + started.optString("error", "SCANNER_NOT_READY")
                                                            linkCursorMessage = scannerMessage
                                                            recordBrowserEvent(scannerMessage)
                                                        } else {
                                                            scannerBusy = true
                                                            autoScanStartInFlight = false
                                                            autoScanGeneration += 1
                                                            scannerMessage = "بدأ فحص الرابط المحفوظ تلقائيًا؛ حد الخصم ≥" +
                                                                normalizeDiscountPercent(options.optDouble("minimumDiscountPercent",70.0)) + "%."
                                                        }
                                                    }
                                                }, 1100L)
                                            }
                                        } else {
                                            view?.evaluateJavascript(scannerScript, null)
                                        }
                                    } else {
                                        val detectedStoreId = storeIdFor(url, stores)
                                        val otherEngineScript = detectedStoreId?.let { storeEngineScripts[it] }
                                        if (otherEngineScript != null) {
                                            val storeEngineInjectionKey = "$detectedStoreId|$url"
                                            if (lastStoreEngineInjectionKey == storeEngineInjectionKey) {
                                                recordBrowserEvent("تم تجاهل حدث اكتمال تحميل مكرر للمحرك ${StoreEngineRegistry.definition(detectedStoreId)?.displayName ?: detectedStoreId}.")
                                            } else {
                                                lastStoreEngineInjectionKey = storeEngineInjectionKey
                                                view?.evaluateJavascript(otherEngineScript) {
                                                    if (autoStartLocalEngineAfterNavigation) {
                                                        autoStartLocalEngineAfterNavigation = false
                                                        val safeOptions = JSONObject.quote(JSONObject().put("maxScrollSteps", 120)
                                                            .put("maxDurationMs", 600000).put("initialContentGraceMs", 15000).toString())
                                                        view?.postDelayed({
                                                            scannerBusy = true
                                                            view?.evaluateJavascript(
                                                                "window.Trend2StoreEngine ? window.Trend2StoreEngine.start(JSON.parse(" + safeOptions + ")) : {ok:false,error:'STORE_ENGINE_NOT_INJECTED'}"
                                                            ) { raw ->
                                                                val started = runCatching { JSONObject(raw ?: "{}") }.getOrDefault(JSONObject())
                                                                if (!started.optBoolean("ok", false)) {
                                                                    scannerBusy = false
                                                                    scannerMessage = "تعذر بدء محرك المتجر المحفوظ: " + started.optString("error", "STORE_ENGINE_NOT_READY")
                                                                } else {
                                                                    scannerMessage = "بدأ محرك ${StoreEngineRegistry.definition(detectedStoreId)?.displayName ?: detectedStoreId} تلقائيًا بعد فتح رابط البحث المحفوظ؛ النتائج محلية فقط."
                                                                }
                                                            }
                                                        }, 900L)
                                                    } else {
                                                        scannerMessage = "تم التعرف تلقائيًا على ${StoreEngineRegistry.definition(detectedStoreId)?.displayName ?: detectedStoreId} وتحميل محركه المستقل. اضغط بدء الفحص للبدء؛ الحفظ محلي فقط."
                                                    }
                                                }
                                            }
                                        } else if (autoScanAfterNavigation) {
                                            autoScanAfterNavigation = false
                                            autoScanStartInFlight = false
                                            autoScanGeneration += 1
                                            scannerBusy = false
                                            scannerMessage = "تعذر متابعة الدورة لأن الرابط التالي ليس صفحة بحث Trendyol."
                                            linkCursorMessage = scannerMessage
                                        }
                                    }
                                    recordBrowserEvent("اكتمل التحميل ${safeHostLabel(url)}")
                                }
                            }
                            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: android.webkit.WebResourceError?) {
                                if (request?.isForMainFrame == true) {
                                    autoScanAfterNavigation = false
                                    autoScanStartInFlight = false
                                    autoScanGeneration += 1
                                    loading = false
                                    navigationError = "تعذر تحميل الصفحة: ${error?.description ?: "خطأ اتصال"}"
                                    if (scannerBusy) {
                                        view?.evaluateJavascript("window.Trend2TrendyolScanner && window.Trend2TrendyolScanner.stop('MAIN_FRAME_LOAD_ERROR'); window.Trend2StoreEngine && window.Trend2StoreEngine.stop()", null)
                                        autoStartLocalEngineAfterNavigation = false
                                        autoAdvanceLocalEngineCycle = false
                                        scannerBusy = false
                                        autoScanAfterNavigation = false
                                        autoScanStartInFlight = false
                                        autoScanGeneration += 1
                                        scannerMessage = "توقف الماسح بسبب خطأ في تحميل الصفحة."
                                    }
                                    recordBrowserEvent(navigationError)
                                }
                            }
                            override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
                                if (request?.isForMainFrame == true) {
                                    val status = errorResponse?.statusCode ?: 0
                                    if (status == 403 || status == 429 || status == 503) {
                                        autoScanAfterNavigation = false
                                        autoScanStartInFlight = false
                                        autoScanGeneration += 1
                                        view?.evaluateJavascript("window.Trend2TrendyolScanner && window.Trend2TrendyolScanner.stop('HTTP_" + status + "')", null)
                                        scannerBusy = false
                                        scannerMessage = "أوقف الماسح تلقائيًا بسبب استجابة المتجر HTTP " + status + "؛ لا يحاول تجاوز الحماية أو إعادة الطلب تلقائيًا."
                                        recordBrowserEvent(scannerMessage)
                                    }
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
                        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: android.webkit.ConsoleMessage?): Boolean {
                if (consoleMessage != null && consoleMessage.messageLevel() in setOf(
                        android.webkit.ConsoleMessage.MessageLevel.ERROR,
                        android.webkit.ConsoleMessage.MessageLevel.WARNING
                    )) {
                    val message = consoleMessage.message()
                    if (!shouldIgnoreExpectedWebViewNoise(message)) {
                        val level = consoleMessage.messageLevel().name
                        browserConsoleDeduper.next(
                            level = level,
                            message = message,
                            source = consoleMessage.sourceId(),
                            line = consoleMessage.lineNumber()
                        )?.let(::recordBrowserEvent)
                    }
                }
                return true
            }
        }
                        addJavascriptInterface(scannerBridge, "Trend2NativeScanner")
                        addJavascriptInterface(storeScannerBridge, "Trend2NativeStoreScanner")
                        loadUrl(currentUrl)
                        webView = this
                    }
                }, update = { if (webView !== it) webView = it }
            )
            }

            // Compose-owned panel: mounted in the very first composition, independently from WebView/DOM.
            Card(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            with(density) { panelLeftDp.dp.roundToPx() },
                            with(density) { panelTopDp.dp.roundToPx() }
                        )
                    }
                    .align(Alignment.TopStart)
                    .width(effectivePanelWidth)
                    .height(if (expanded) effectivePanelHeight else 68.dp),
                colors = CardDefaults.cardColors(containerColor = Panel.copy(alpha = 0.97f)),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 10.dp)
            ) {
                Box(Modifier.fillMaxSize()) {
                    val panelUiScale = (panelUiScalePercent / 100f).coerceIn(0.65f, 1f)
                    CompositionLocalProvider(LocalDensity provides Density(density.density * panelUiScale, fontScale = density.fontScale * 0.90f)) {
                    Box(Modifier.fillMaxSize()) {
                    val tabs = listOf("control" to "التحكم", "links" to "الروابط", "offers" to "العروض", "monitor" to "المراقبة", "more" to "المزيد", "backup" to "النسخ", "stores" to "المتاجر")
                    val tabVisuals = mapOf(
                        "control" to ("⚙️" to Color(0xFF38BDF8)),
                        "links" to ("🔗" to Color(0xFF34D399)),
                        "offers" to ("🛍️" to Color(0xFFF59E0B)),
                        "monitor" to ("📊" to Color(0xFFA78BFA)),
                        "more" to ("🧭" to Color(0xFF60A5FA)),
                        "backup" to ("🔐" to Color(0xFF2DD4BF)),
                        "stores" to ("🏬" to Color(0xFFF472B6))
                    )
                    val offersOwnScroll = expanded && selectedPanelTab == "offers"
                    Column(
                        Modifier.fillMaxSize()
                            .then(if (offersOwnScroll) Modifier else Modifier.verticalScroll(rememberScrollState()))
                            .padding(
                                start = 9.dp,
                                top = if (expanded) { if (selectedPanelTab == "offers") 272.dp else 133.dp } else 8.dp,
                                end = 9.dp,
                                bottom = if (expanded) 28.dp else 8.dp
                            ),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                    if (expanded) {
                        when (selectedPanelTab) {
                            "control" -> {
                                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF283342)), modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Text("■ Hunter — حالة التشغيل", color = Color.White, fontWeight = FontWeight.Bold)
                                        Text("يفحص الصفحة المفتوحة داخل WebView على الهاتف فقط. الخادم لا يفتح المتجر ولا يشغّل متصفحًا؛ بل يتحقق من البيانات ويحفظها ويرسل التنبيهات.", color = Muted, style = MaterialTheme.typography.bodySmall)
                                        Button(
                                            onClick = { startSavedLinkCycle() },
                                            enabled = !linkCursorBusy && !scannerBusy && !autoScanAfterNavigation && !autoScanStartInFlight &&
                                        (selectedStore.id == "trendyol" || StoreEngineRegistry.isLocalCaptureOnly(selectedStore.id)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) { Text(if (linkCursorBusy) "جارٍ فتح الرابط المحفوظ…" else "بدء دورة الروابط المحفوظة") }
                                        Button(onClick = {
                                            if (selectedStore.id != "trendyol") {
                                                startOtherStoreLocalEngine()
                                            } else {
                                                val host = try { URI(webView?.url ?: "").host?.lowercase() } catch (_: Exception) { null }
                                                val settings = runCatching { JSONObject(selectedStore.settingsJson) }.getOrDefault(JSONObject())
                                                when {
                                                    host !in setOf("www.trendyol.com", "trendyol.com") -> scannerMessage = "افتح صفحة بحث أو تصنيف Trendyol أولًا."
                                                    scannerScript.isBlank() -> scannerMessage = "ملف ماسح Trendyol غير موجود داخل التطبيق؛ أعد تثبيت إصدار يحتوي عليه."
                                                    else -> {
                                                        val view = webView
                                                        if (view == null) {
                                                            scannerMessage = "المتصفح غير جاهز بعد."
                                                        } else {
                                                            scannerBusy = true
                                                            autoScanStartInFlight = true
                                                            scannerMessage = "جارٍ تهيئة ماسح Trendyol والتحقق من جاهزية الصفحة…"
                                                            armAutoScanWatchdog()
                                                            val options = JSONObject().put("speedLevel", settings.optInt("speedLevel", 5).coerceIn(1,10))
                                                                .put("maxScrollSteps", 2500).put("maxDurationMs", 720000).put("initialContentGraceMs", 18000)
                                                                .put("minimumDiscountPercent", normalizeDiscountPercent(settings.optDouble("minimumDiscountPercent",70.0)))
                                                                .put("applyDiscountThreshold", settings.optString("monitorMode","advertised_discount") == "advertised_discount")
                                                            val safeOptions = JSONObject.quote(options.toString())
                                                            // A page can finish before React has mounted; reinject the versioned runner
                                                            // immediately before starting instead of assuming the prior page callback ran.
                                                            view.evaluateJavascript(scannerScript) {
                                                                view.postDelayed({
                                                                    view.evaluateJavascript(
                                                                        "window.Trend2TrendyolScanner ? window.Trend2TrendyolScanner.start(JSON.parse(" + safeOptions + ")) : {ok:false,error:'SCANNER_NOT_INJECTED'}"
                                                                    ) { result ->
                                                                        val response = runCatching { JSONObject(result ?: "{}") }.getOrDefault(JSONObject())
                                                                        if (!response.optBoolean("ok", false)) {
                                                                            scannerBusy = false
                                                                            autoScanStartInFlight = false
                                                                            autoScanGeneration += 1
                                                                            scannerMessage = "تعذر بدء الماسح: " + response.optString("error", "الصفحة غير جاهزة")
                                                                            recordBrowserEvent(scannerMessage)
                                                                        } else {
                                                                            beginNewProductScanEpoch()
                                                                        }
                                                                    }
                                                                }, 500L)
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }, enabled = !scannerBusy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF9F3336))) {
                                            Text(if (scannerBusy) "المحرك يعمل على الصفحة…" else "بدء فحص الصفحة المفتوحة")
                                        }
                                        if (selectedStore.id == "trendyol") {
                                            Row(horizontalArrangement=Arrangement.spacedBy(6.dp),modifier=Modifier.fillMaxWidth()) {
                                                OutlinedButton(onClick={ webView?.evaluateJavascript("window.Trend2TrendyolScanner && window.Trend2TrendyolScanner.pause()",null) },
                                                    enabled=scannerBusy && !scannerPaused,modifier=Modifier.weight(1f)) { Text("إيقاف مؤقت") }
                                                OutlinedButton(onClick={ webView?.evaluateJavascript("window.Trend2TrendyolScanner && window.Trend2TrendyolScanner.resume()",null) },
                                                    enabled=scannerBusy && scannerPaused,modifier=Modifier.weight(1f)) { Text("استئناف") }
                                            }
                                        }
                                        OutlinedButton(onClick = {
                                            webView?.evaluateJavascript("window.Trend2TrendyolScanner && window.Trend2TrendyolScanner.stop('USER_STOP'); window.Trend2StoreEngine && window.Trend2StoreEngine.stop()", null)
                                            if (linkCursorBusy && autoAdvanceLocalEngineCycle) webView?.stopLoading()
                                            BackgroundSearchScheduler.releaseManualScanLease(context)
                                            scannerBusy = false; scannerPaused=false
                                            autoStartLocalEngineAfterNavigation = false
                                            autoAdvanceLocalEngineCycle = false
                                            scannerMessage = "تم إرسال أمر الإيقاف."
                                        }, enabled = scannerBusy || autoAdvanceLocalEngineCycle, modifier = Modifier.fillMaxWidth()) { Text("إيقاف Hunter") }
                                        Text(scannerMessage, color = Muted, style = MaterialTheme.typography.labelSmall)
                                        Text("المتجر الحالي: " + selectedStore.name + " · فحص مرئي يدوي فقط · بلا حد ثابت لعدد المنتجات · حد التمرير والوقت فقط", color = Muted, style = MaterialTheme.typography.labelSmall)
                                        Text("جاهزية التشغيل المجدول فقط: " + readinessArabic(selectedStore.readiness), color = Muted, style = MaterialTheme.typography.labelSmall)
                                        if (selectedStore.id == "trendyol" && selectedStore.readiness == "FIXTURES_REQUIRED") {
                                            Text("هذه الحالة لا تمنع الفحص اليدوي. ابدأ الفحص ما دامت صفحة Trendyol والتطبيق ظاهرين على الشاشة.", color = Muted, style = MaterialTheme.typography.labelSmall)
                                        }
                                        if (StoreEngineRegistry.isLocalCaptureOnly(selectedStore.id)) {
                                            Text("هذا محرك مستقل ويحفظ النتائج على الهاتف فقط. لن يرسل الأسعار أو التنبيهات للخادم قبل اعتماد مصدر المتجر واختبارات المطابقة.", color = Orange, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.weight(1f)) {
                                        Text("إبقاء الشاشة مضاءة", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                        Text("يعمل فقط أثناء ظهور التطبيق، ولا يتجاوز قيود Doze.", color = Muted, style = MaterialTheme.typography.labelSmall)
                                    }
                                    Switch(checked = keepScreenOn, onCheckedChange = { keepScreenOn = it; recordBrowserEvent(if (it) "تم تفعيل إبقاء الشاشة مضاءة" else "تم إيقاف إبقاء الشاشة مضاءة") })
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.weight(1f)) {
                                        Text("وضع سطح المكتب", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                        Text("تغيير User-Agent وعرض الصفحة مع إعادة التحميل.", color = Muted, style = MaterialTheme.typography.labelSmall)
                                    }
                                    Switch(checked = desktopMode, onCheckedChange = { desktopMode = it; recordBrowserEvent(if (it) "تم تفعيل وضع سطح المكتب" else "تم إيقاف وضع سطح المكتب") })
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.weight(1f)) {
                                        Text("الوضع الليلي للموقع", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                        Text("ألوان داكنة لصفحة المتجر مع الحفاظ على ألوان صور المنتجات، حتى مع تحديث محتوى الصفحة.", color = Muted, style = MaterialTheme.typography.labelSmall)
                                    }
                                    Switch(checked = websiteNightMode, onCheckedChange = { websiteNightMode = it })
                                }
                                Text("تكبير وتصغير صفحة المتجر", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                Slider(value = pageZoomPercent, onValueChange = { pageZoomPercent = it }, valueRange = 50f..200f, steps = 29)
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text("50%", color = Muted, style = MaterialTheme.typography.labelSmall)
                                    Text(pageZoomPercent.toInt().toString() + "%", color = Orange)
                                    Text("200%", color = Muted, style = MaterialTheme.typography.labelSmall)
                                }
                                Text("حجم بطاقات المنتجات", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                Slider(value = cardScalePercent, onValueChange = { cardScalePercent = it }, valueRange = 80f..140f, steps = 5)
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text("80%", color = Muted, style = MaterialTheme.typography.labelSmall)
                                    Text(cardScalePercent.toInt().toString() + "%", color = Orange)
                                    Text("140%", color = Muted, style = MaterialTheme.typography.labelSmall)
                                }
                                OutlinedButton(onClick = { pageZoomPercent = 100f; cardScalePercent = 100f }, modifier = Modifier.fillMaxWidth()) { Text("استعادة حجم الصفحة والبطاقات الافتراضي") }
                                OutlinedButton(
                                    onClick = {
                                        try {
                                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                                            context.startActivity(intent)
                                        } catch (error: Exception) { syncMessage = "تعذر فتح إعدادات Android: " + error.message }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("إعدادات البطارية والأذونات للتطبيق") }
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2B40)),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text("البحث التلقائي في الخلفية", color = Color.White, fontWeight = FontWeight.Bold,
                                                    style = MaterialTheme.typography.bodySmall)
                                                Text("الهاتف هو محرك البحث والخادم المحلي؛ Cloudflare يبقى وسيط Telegram ولا ينفذ البحث.",
                                                    color = Color(0xFF93C5FD), style = MaterialTheme.typography.labelSmall)
                                                Text("تُحفظ النتائج على الهاتف أولًا ثم تُرسل إلى Cloudflare عند توفر الإنترنت.",
                                                    color = Muted, style = MaterialTheme.typography.labelSmall)
                                            }
                                            Switch(
                                                checked = backgroundSearchEnabled,
                                                onCheckedChange = { requested ->
                                                    val accepted = BackgroundSearchScheduler.setEnabled(context, requested)
                                                    if (!accepted) {
                                                        backgroundSearchEnabled = false
                                                        backgroundSearchMessage = "تعذر التفعيل: ملف محرك Trendyol الخلفي غير موجود."
                                                    } else {
                                                        backgroundSearchEnabled = requested
                                                        backgroundSearchMessage = if (requested) "تم تفعيل البحث؛ بدأ فحص أول رابط محفوظ الآن." else "تم إيقاف البحث الخلفي."
                                                        if (requested && Build.VERSION.SDK_INT >= 33 &&
                                                            !NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                                        }
                                                    }
                                                },
                                                enabled = BackgroundSearchScheduler.hasApprovedSource(context)
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text("الفاصل بين عمليات البحث", color = Color.White, style = MaterialTheme.typography.labelSmall)
                                                Text("يُحفظ على الهاتف؛ يحاول Android تنفيذ الفحص بهذا الفاصل وقد يؤخر النظام وقت التشغيل.",
                                                    color = Muted, style = MaterialTheme.typography.labelSmall)
                                            }
                                            Box {
                                                OutlinedButton(
                                                    onClick = { backgroundIntervalMenuExpanded = true },
                                                    modifier = Modifier.height(34.dp),
                                                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                                                    colors = ButtonDefaults.outlinedButtonColors(
                                                        containerColor = Color(0xFF1D4ED8).copy(alpha = 0.24f),
                                                        contentColor = Color(0xFFDBEAFE)
                                                    ),
                                                    shape = RoundedCornerShape(8.dp)
                                                ) {
                                                    Text("⏱ $backgroundIntervalMinutes دقيقة",
                                                        style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                                }
                                                DropdownMenu(
                                                    expanded = backgroundIntervalMenuExpanded,
                                                    onDismissRequest = { backgroundIntervalMenuExpanded = false }
                                                ) {
                                                    listOf(15, 30, 60).forEach { minutes ->
                                                        DropdownMenuItem(
                                                            text = {
                                                                Text(
                                                                    (if (backgroundIntervalMinutes == minutes) "✓  " else "") + "$minutes دقيقة",
                                                                    color = if (backgroundIntervalMinutes == minutes) Color(0xFF60A5FA) else Color.White,
                                                                    style = MaterialTheme.typography.bodySmall
                                                                )
                                                            },
                                                            onClick = {
                                                                backgroundIntervalMinutes = minutes
                                                                BackgroundSearchScheduler.saveInterval(context, minutes)
                                                                backgroundIntervalMenuExpanded = false
                                                                backgroundSearchMessage = "تم حفظ الفاصل: $minutes دقيقة."
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        Text(
                                            backgroundSearchMessage,
                                            color = if (BackgroundSearchScheduler.hasApprovedSource(context)) Color(0xFF4ADE80) else Orange,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                        Text(
                                            "يعمل البحث في WebView منفصلة ويظهر إشعارًا مستمرًا أثناء التشغيل. يعيد استخدام محلل Trendyol نفسه ولا يتجاوز CAPTCHA أو حماية الموقع، ويتوقف مؤقتًا 6 ساعات عند اكتشافها.",
                                            color = Muted, style = MaterialTheme.typography.labelSmall
                                        )
                                        Text(
                                            "يفحص كل تشغيل رابط Trendyol محفوظًا واحدًا ثم ينتقل إلى الرابط التالي في التشغيل اللاحق. تُحفظ النتائج في Room وتظهر في قائمة المنتجات مع إشعار Android، ثم تزامن إلى Cloudflare وTelegram عند توفر الخادم.",
                                            color = Muted, style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                try {
                                                    val remote = withContext(Dispatchers.IO) { fetchRemoteDevicePreferences(serverBase, deviceToken!!) }
                                                    applyRemoteDevicePreferences(remote, forcePanelDimensions = true)
                                                } catch (error: Exception) { devicePreferencesMessage = "تعذر جلب إعدادات Telegram: " + error.message }
                                            }
                                        },
                                        enabled = !deviceToken.isNullOrBlank(),
                                        modifier = Modifier.weight(1f)
                                    ) { Text("تحديث إعدادات Telegram") }
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                try {
                                                    val result = withContext(Dispatchers.IO) {
                                                        updateRemoteDevicePreferences(serverBase, deviceToken!!, devicePreferencesRevision, currentDevicePreferencesPayload())
                                                    }
                                                    applyRemoteDevicePreferences(result.getJSONObject("devicePreferences"), forcePanelDimensions = true)
                                                    devicePreferencesMessage = "تمت مزامنة إعدادات Android إلى Telegram."
                                                } catch (error: Exception) {
                                                    devicePreferencesMessage = if (error.message?.contains("DEVICE_PREFERENCES_CONFLICT") == true) {
                                                        "توجد نسخة أحدث على الخادم؛ اضغط تحديث إعدادات Telegram أولًا."
                                                    } else "تعذرت مزامنة الإعدادات: " + error.message
                                                }
                                            }
                                        },
                                        enabled = !deviceToken.isNullOrBlank(),
                                        modifier = Modifier.weight(1f)
                                    ) { Text("مزامنة إلى Telegram") }
                                }
                                Text(devicePreferencesMessage, color = Muted, style = MaterialTheme.typography.labelSmall)
                            }
                            "links" -> {
                                Text("مدير الروابط — " + selectedStore.name, color = Color.White, fontWeight = FontWeight.Bold)
                                Text("اختر المتجر ثم أضف روابط البحث، رابطًا في كل سطر. تُحفظ الروابط على الجهاز حتى دون إقران الخادم.", color = Muted, style = MaterialTheme.typography.labelSmall)
                                OutlinedButton(onClick = { showStoresSheet = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text("اختيار المتجر: " + selectedStore.name)
                                }
                                Button(
                                    onClick = { startSavedLinkCycle() },
                                    enabled = !linkCursorBusy && !scannerBusy && !autoScanAfterNavigation && !autoScanStartInFlight &&
                                        (selectedStore.id == "trendyol" || StoreEngineRegistry.isLocalCaptureOnly(selectedStore.id)),
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(if (linkCursorBusy) "جارٍ فتح الرابط المحفوظ…" else "بدء دورة الروابط المحفوظة") }
                                Text("يتعرف التطبيق على نطاق الرابط ويحفظه للمتجر الصحيح. دورة Trendyol تستخدم محركها المعتاد؛ المتاجر الأخرى تستخدم محركات مستقلة بحفظ محلي فقط حتى اعتماد مصادرها.",
                                    color = Muted, style = MaterialTheme.typography.labelSmall)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(enabled = !linkCursorBusy, onClick = {
                                        scope.launch {
                                            linkCursorBusy = true
                                            try {
                                                val cursor = if (!serverBase.isBlank() && !deviceToken.isNullOrBlank()) {
                                                    val currentPageUrl = withContext(Dispatchers.Main.immediate) { webView?.url ?: currentUrl }
                                                    val response = withContext(Dispatchers.IO) {
                                                        apiRequest(serverBase, "/api/v1/device/link-cursor/advance", "POST", deviceToken,
                                                            JSONObject().put("storeId", selectedStore.id).put("currentUrl", currentPageUrl))
                                                    }
                                                    response.getJSONObject("cursor").also { remote ->
                                                        withContext(Dispatchers.IO) {
                                                            localFirstStore.alignCursorToRemoteLink(selectedStore.id,
                                                                remote.optString("linkId"), remote.optLong("cycleCount"))
                                                        }
                                                    }
                                                } else {
                                                    val currentPageUrl = withContext(Dispatchers.Main.immediate) { webView?.url ?: currentUrl }
                                                    withContext(Dispatchers.IO) { localFirstStore.advanceLink(selectedStore.id, currentPageUrl) }
                                                        ?: error("NO_ENABLED_LINKS")
                                                }
                                                val target = cursor.optString("url")
                                                require(target.startsWith("https://")) { "NEXT_SAVED_LINK_INVALID" }
                                                val targetStoreId = storeIdFor(target, stores)
                                                autoAdvanceLocalEngineCycle = false
                                                autoStartLocalEngineAfterNavigation = targetStoreId != null &&
                                                    StoreEngineRegistry.isLocalCaptureOnly(targetStoreId)
                                                withContext(Dispatchers.Main.immediate) { webView?.loadUrl(target) }
                                                linkCursorMessage = "فتح الرابط " + cursor.optInt("position") + " من " +
                                                    cursor.optInt("total") + " · الدورة " + cursor.optLong("cycleCount")
                                            } catch (error: Exception) {
                                                linkCursorMessage = "تعذر فتح الرابط التالي: " + (error.message ?: "خطأ")
                                            } finally { linkCursorBusy = false }
                                        }
                                    }) { Text(if (linkCursorBusy) "جارٍ الفتح…" else "فتح الرابط التالي") }
                                    Text(linkCursorMessage, color = Muted, style = MaterialTheme.typography.labelSmall)
                                }
                                OutlinedTextField(value = bulkLinkUrls, onValueChange = { bulkLinkUrls = it },
                                    modifier = Modifier.fillMaxWidth(), label = { Text("اختر المتجر ثم أضف روابط البحث، رابطًا في كل سطر") },
                                    minLines = 3, maxLines = 5)
                                OutlinedTextField(value = bulkLinkLabels, onValueChange = { bulkLinkLabels = it },
                                    modifier = Modifier.fillMaxWidth(), label = { Text("أسماء الروابط — اختياري وبنفس الترتيب") },
                                    minLines = 2, maxLines = 3)
                                Button(onClick = {
                                    scope.launch {
                                        val labelLines = bulkLinkLabels.lines()
                                        val entries = SavedLinkInputParser.parse(bulkLinkUrls, bulkLinkLabels)
                                        val fallbackStoreId = selectedStore.id
                                        val profilesById = stores.associateBy { it.id }
                                        val profileOrigins = stores.associate { it.id to it.origins }
                                        if (entries.isEmpty()) { linksMessage = "أدخل رابطًا واحدًا على الأقل."; return@launch }
                                        if (entries.size > 50) { linksMessage = "الحد الأقصى 50 رابطًا في العملية الواحدة."; return@launch }
                                        linksBusy = true
                                        linksMessage = "جارٍ التعرف على المتاجر وتحليل الروابط وحفظها…"
                                        var saved = 0
                                        var duplicates = 0
                                        var synced = 0
                                        val errors = mutableListOf<String>()
                                        val failedEntries = mutableListOf<Pair<Int, String>>()
                                        val detectedStoreCounts = linkedMapOf<String, Int>()
                                        try {
                                            for (entry in entries) {
                                                val originalLine = entry.lineIndex
                                                val rawUrl = entry.url
                                                try {
                                                    val targetStoreId = StoreEngineRegistry.detectStoreId(rawUrl, profileOrigins)
                                                        ?: fallbackStoreId
                                                    val targetStore = profilesById[targetStoreId] ?: selectedStore
                                                    val allowedHosts = targetStore.origins.mapNotNull { origin ->
                                                        try { URI(origin).host?.lowercase() } catch (_: Exception) { null }
                                                    }.toSet()
                                                    val normalized = SearchUrlPolicy.validate(targetStoreId, rawUrl, allowedHosts)
                                                    val label = entry.label
                                                    val local = withContext(Dispatchers.IO) {
                                                        localFirstStore.addLink(targetStoreId, normalized, label, allowedHosts)
                                                    }
                                                    detectedStoreCounts[targetStoreId] = (detectedStoreCounts[targetStoreId] ?: 0) + 1
                                                    if (local.optBoolean("duplicate", false)) duplicates++ else saved++
                                                    val localId = local.optString("localId")
                                                    val remoteId = local.optString("remoteId")
                                                    if (!serverBase.isBlank() && !deviceToken.isNullOrBlank() && remoteId.isBlank()) {
                                                        try {
                                                            val result = withContext(Dispatchers.IO) {
                                                                apiRequest(serverBase, "/api/v1/stores/$targetStoreId/links", "POST",
                                                                    deviceToken, JSONObject().put("url", normalized).put("label", label))
                                                            }
                                                            val remote = result.optJSONObject("link")
                                                            val id = remote?.optString("linkId").orEmpty()
                                                            if (id.isNotBlank() && withContext(Dispatchers.IO) {
                                                                localFirstStore.markLinkSynced(targetStoreId, localId, id)
                                                            }) synced++
                                                        } catch (_: Exception) {
                                                            errors += "السطر " + (originalLine + 1) + " محفوظ محليًا في " + targetStore.name + " وينتظر المزامنة."
                                                        }
                                                    }
                                                } catch (error: Exception) {
                                                    failedEntries += originalLine to rawUrl
                                                    errors += "السطر " + (originalLine + 1) + ": " + (error.message ?: "فشل التحقق")
                                                }
                                            }
                                            val singleDetectedStore = detectedStoreCounts.keys.singleOrNull()
                                            val listStoreId = singleDetectedStore ?: fallbackStoreId
                                            if (singleDetectedStore != null) selectedStoreId = singleDetectedStore
                                            remoteLinks = withContext(Dispatchers.IO) { localFirstStore.listLinks(listStoreId) }
                                            bulkLinkUrls = failedEntries.joinToString("\n") { it.second }
                                            bulkLinkLabels = failedEntries.joinToString("\n") { (line, _) -> labelLines.getOrNull(line).orEmpty() }
                                            val storeSummary = detectedStoreCounts.entries.joinToString("، ") { (id, count) ->
                                                (profilesById[id]?.name ?: id) + ": " + count
                                            }
                                            linksMessage = "حُفظ محليًا: $saved · مكرر: $duplicates" +
                                                (if (storeSummary.isNotBlank()) " · المتاجر المتعرّف عليها: $storeSummary" else "") +
                                                (if (synced > 0) " · تزامن مع الخادم: $synced" else "") +
                                                (if (serverBase.isBlank() || deviceToken.isNullOrBlank()) " · ستتم المزامنة بعد الإقران" else "") +
                                                (if (errors.isNotEmpty()) " · ملاحظات: " + errors.take(4).joinToString("؛ ") else "")
                                            recordBrowserEvent("حُفظت روابط البحث بعد التعرف التلقائي على المتاجر: " + storeSummary)
                                        } finally { linksBusy = false }
                                    }
                                }, enabled = !linksBusy, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (linksBusy) "جارٍ تحليل الروابط والحفظ…" else "تحليل الروابط وحفظها")
                                }
                                if (deviceToken.isNullOrBlank() || serverBase.isBlank()) {
                                    Text("وضع محلي: يمكنك إضافة الروابط واستخدامها الآن. الإقران مطلوب للمزامنة البعيدة وTelegram فقط.",
                                        color = Orange, style = MaterialTheme.typography.labelSmall)
                                }
                                Text(linksMessage, color = Muted, style = MaterialTheme.typography.labelSmall)
                                Text("روابط محفوظة: " + remoteLinks.size, color = Color.White, fontWeight = FontWeight.Bold)
                                if (remoteLinks.isEmpty()) Text("لا توجد روابط محفوظة لهذا المتجر.", color = Muted, style = MaterialTheme.typography.bodySmall)
                                remoteLinks.forEachIndexed { index, row ->
                                    val localId = row.optString("localId")
                                    val remoteId = row.optString("remoteId", row.optString("linkId"))
                                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0E1A29)), modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(8.dp)) {
                                            Text(row.optString("label"), color = Color.White, fontWeight = FontWeight.Bold)
                                            Text(row.optString("url"), color = Muted, style = MaterialTheme.typography.labelSmall, maxLines = 2)
                                            Text(when (row.optString("syncState")) {
                                                "synced" -> "متزامن مع الخادم"
                                                "pending_delete" -> "بانتظار حذف النسخة البعيدة"
                                                else -> "محفوظ على الجهاز · بانتظار المزامنة"
                                            }, color = if (row.optString("syncState") == "synced") Muted else Orange, style = MaterialTheme.typography.labelSmall)
                                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                TextButton(onClick = {
                                                    scope.launch {
                                                        try {
                                                            withContext(Dispatchers.IO) {
                                                                localFirstStore.setLinkEnabled(selectedStore.id, localId, !row.optBoolean("enabled", true))
                                                            }
                                                            if (remoteId.isNotBlank() && !deviceToken.isNullOrBlank() && serverBase.isNotBlank()) {
                                                                try { withContext(Dispatchers.IO) {
                                                                    apiRequest(serverBase, "/api/v1/links/$remoteId", "PATCH", deviceToken,
                                                                        JSONObject().put("enabled", !row.optBoolean("enabled", true)))
                                                                } } catch (_: Exception) { }
                                                            }
                                                            remoteLinks = withContext(Dispatchers.IO) { localFirstStore.listLinks(selectedStore.id) }
                                                        } catch (error: Exception) { linksMessage = error.message ?: "فشل تحديث الرابط محليًا" }
                                                    }
                                                }) { Text(if (row.optBoolean("enabled", true)) "إيقاف" else "تفعيل") }
                                                TextButton(onClick = {
                                                    scope.launch {
                                                        try {
                                                            withContext(Dispatchers.IO) { localFirstStore.deleteLink(selectedStore.id, localId) }
                                                            if (remoteId.isNotBlank() && !deviceToken.isNullOrBlank() && serverBase.isNotBlank()) {
                                                                try {
                                                                    withContext(Dispatchers.IO) {
                                                                        apiRequest(serverBase, "/api/v1/links/$remoteId", "DELETE", deviceToken)
                                                                        localFirstStore.removeDeletedLink(selectedStore.id, localId)
                                                                    }
                                                                } catch (_: Exception) { }
                                                            }
                                                            remoteLinks = withContext(Dispatchers.IO) { localFirstStore.listLinks(selectedStore.id) }
                                                        } catch (error: Exception) { linksMessage = error.message ?: "فشل حذف الرابط" }
                                                    }
                                                }) { Text("حذف", color = Orange) }
                                                TextButton(enabled = index > 0, onClick = {
                                                    scope.launch {
                                                        val ids = remoteLinks.map { it.optString("localId") }.toMutableList()
                                                        val temp = ids[index - 1]; ids[index - 1] = ids[index]; ids[index] = temp
                                                        if (withContext(Dispatchers.IO) { localFirstStore.reorderLinks(selectedStore.id, ids) }) {
                                                            remoteLinks = withContext(Dispatchers.IO) { localFirstStore.listLinks(selectedStore.id) }
                                                        }
                                                    }
                                                }) { Text("↑") }
                                                TextButton(enabled = index < remoteLinks.lastIndex, onClick = {
                                                    scope.launch {
                                                        val ids = remoteLinks.map { it.optString("localId") }.toMutableList()
                                                        val temp = ids[index + 1]; ids[index + 1] = ids[index]; ids[index] = temp
                                                        if (withContext(Dispatchers.IO) { localFirstStore.reorderLinks(selectedStore.id, ids) }) {
                                                            remoteLinks = withContext(Dispatchers.IO) { localFirstStore.listLinks(selectedStore.id) }
                                                        }
                                                    }
                                                }) { Text("↓") }
                                            }
                                        }
                                    }
                                }
                            }
                            "offers" -> {
                                val newCutoffMillis = productLibraryNewSinceMillis.takeIf { it > 0L } ?: 0L
                                LaunchedEffect(remoteListings, liveDiscoveredNewRows, personalProductsMode, newCutoffMillis, selectedDiscountBand, selectedProductSort) {
                                    // Filtering/sorting runs off the UI thread. Newly committed Room discoveries
                                    // are merged into the visible New tab without changing its user cutoff.
                                    val modeSnapshot = personalProductsMode
                                    val cutoffSnapshot = newCutoffMillis
                                    val bandSnapshot = selectedDiscountBand
                                    val sortSnapshot = selectedProductSort
                                    val rowsSnapshot = if (modeSnapshot == "new") {
                                        val merged = LinkedHashMap<String, JSONObject>()
                                        (remoteListings + liveDiscoveredNewRows).forEach { row ->
                                            val key = row.optString("listingKey").ifBlank {
                                                row.optString("storeId") + ":" + row.optString("listingId")
                                            }
                                            if (key.isNotBlank()) merged[key] = row
                                        }
                                        merged.values.toList()
                                    } else remoteListings
                                    val prepared = withContext(Dispatchers.Default) {
                                        val displayed = if (modeSnapshot == "new") filterNewPersonalProducts(rowsSnapshot, cutoffSnapshot)
                                            else rowsSnapshot
                                        displayed.size to sortPersonalProducts(
                                            filterPersonalProductsByDiscountBand(displayed, bandSnapshot),
                                            sortSnapshot
                                        )
                                    }
                                    displayedPersonalListingsCount = prepared.first
                                    filteredPersonalListings = prepared.second
                                }
                                LaunchedEffect(selectedProductSort, selectedDiscountBand, personalProductsMode) {
                                    // Reposition only after explicit filter/sort/tab changes. A live product
                                    // insertion must never steal the user's current scroll position.
                                    if (offersGridState.firstVisibleItemIndex > 0 || offersGridState.firstVisibleItemScrollOffset > 0) {
                                        offersGridState.animateScrollToItem(0)
                                    }
                                }
                                if (filteredPersonalListings.isEmpty()) Text(
                                    if (displayedPersonalListingsCount == 0) {
                                        when (personalProductsMode) {
                                            "archived" -> "لا توجد منتجات مؤرشفة."
                                            "new" -> "لا توجد اكتشافات منذ آخر تحديث للقائمة. ستتجمع هنا نتائج جميع عمليات البحث القادمة حتى تضغط تحديثًا جديدًا."
                                            else -> "لا توجد منتجات في هذه القائمة بعد."
                                        }
                                    } else {
                                        val selectedLabel = PERSONAL_PRODUCT_DISCOUNT_BANDS
                                            .firstOrNull { it.id == selectedDiscountBand }?.label ?: "الكل"
                                        "لا توجد منتجات ضمن نطاق الخصم $selectedLabel."
                                    },
                                    color = Muted, style = MaterialTheme.typography.bodySmall
                                )
                                val offersBaseDensity = LocalDensity.current
                                CompositionLocalProvider(
                                    LocalDensity provides Density(
                                        offersBaseDensity.density * offersListZoom,
                                        fontScale = offersBaseDensity.fontScale * offersListZoom
                                    )
                                ) {
                                    LazyVerticalGrid(
                                        state = offersGridState,
                                        columns = GridCells.Fixed(offersGridColumns),
                                        modifier = Modifier.fillMaxWidth().weight(1f)
                                            // Keep the LazyColumn viewport and its measured bounds in sync.
                                            // Pinch changes are accumulated locally and committed once on gesture end;
                                            // scaling the whole LazyColumn layer clips rows at the viewport edge.
                                            .pointerInput(offersListZoom) {
                                                awaitEachGesture {
                                                    awaitFirstDown(requireUnconsumed = false)
                                                    var committedGestureScale = offersListZoom
                                                    do {
                                                        val event = awaitPointerEvent()
                                                        val pressedChanges = event.changes.filter { it.pressed }
                                                        if (pressedChanges.size >= 2) {
                                                            val previousCenterX = pressedChanges.map { it.previousPosition.x }.average().toFloat()
                                                            val previousCenterY = pressedChanges.map { it.previousPosition.y }.average().toFloat()
                                                            val currentCenterX = pressedChanges.map { it.position.x }.average().toFloat()
                                                            val currentCenterY = pressedChanges.map { it.position.y }.average().toFloat()
                                                            val previousSpan = pressedChanges.map { change ->
                                                                val dx = change.previousPosition.x - previousCenterX
                                                                val dy = change.previousPosition.y - previousCenterY
                                                                kotlin.math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
                                                            }.average().toFloat()
                                                            val currentSpan = pressedChanges.map { change ->
                                                                val dx = change.position.x - currentCenterX
                                                                val dy = change.position.y - currentCenterY
                                                                kotlin.math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
                                                            }.average().toFloat()
                                                            val gestureZoom = if (previousSpan > 0.1f) currentSpan / previousSpan else 1f
                                                            if (gestureZoom.isFinite() && kotlin.math.abs(gestureZoom - 1f) > 0.001f) {
                                                                val currentScale = committedGestureScale
                                                                val nextScale = (currentScale * gestureZoom).coerceIn(0.75f, 1.50f)
                                                                if (kotlin.math.abs(nextScale - currentScale) > 0.001f) {
                                                                    committedGestureScale = nextScale
                                                                    pressedChanges.forEach { it.consume() }
                                                                }
                                                            }
                                                        }
                                                    } while (event.changes.any { it.pressed })
                                                    // Commit once when the gesture finishes. Compose remeasures the list only once.
                                                    if (kotlin.math.abs(committedGestureScale - offersListZoom) > 0.001f) {
                                                        offersListZoom = committedGestureScale
                                                        offersUiPrefs.edit().putFloat("list_zoom", committedGestureScale).apply()
                                                    }
                                                }
                                            },
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                        contentPadding = PaddingValues(bottom = 8.dp)
                                    ) {
                                gridItems(
                                    items = filteredPersonalListings,
                                    key = { item -> item.optString("listingKey").ifBlank {
                                        (item.optString("storeId") + ":" + item.optString("listingId")).ifBlank { "row-${item.hashCode()}" }
                                    } },
                                    contentType = { if (offersGridColumns == 1) "offer-large" else "offer-compact" }
                                ) { item ->
                                    val listingKey = item.optString("listingKey")
                                    val currentMinor = item.optLong("latestPriceMinor", -1L)
                                    val referenceMinor = item.optLong("referencePriceMinor", -1L)
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0E1A29)),
                                        shape = RoundedCornerShape(if (offersGridColumns == 4) 10.dp else 14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            Modifier.padding(when (offersGridColumns) { 4 -> 3.dp; 2 -> 4.dp; else -> 9.dp }),
                                            verticalArrangement = Arrangement.spacedBy(if (offersGridColumns == 1) 5.dp else 2.dp)
                                        ) {
                                            // Use one shared price resolver so cards never silently lose the old price
                                            // when only the advertised percentage or reference price is available.
                                            val oldPriceMinor = personalProductPreviousPriceMinor(item, currentMinor)
                                            val visibleDiscount = personalProductDiscountPercent(item, currentMinor)
                                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                                if (offersGridColumns == 1) {
                                                    val thumbnailWidth = (maxWidth * 0.54f).coerceIn(124.dp, 184.dp)
                                                    val thumbnailHeight = (thumbnailWidth * 1.28f).coerceIn(174.dp, 236.dp)
                                                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
                                                        ProductThumbnail(item.productImageUrls(), size = thumbnailWidth, width = thumbnailWidth, height = thumbnailHeight,
                                                            onLoadFailure = { recordImageLoadFailure(it) })
                                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                            StoreBrandBadge(item.optString("storeId").ifBlank { "trendyol" })
                                                            Text(item.optString("title", item.optString("listingId")), color = Color.White, fontWeight = FontWeight.Bold)
                                                            if (visibleDiscount in 1.0..100.0) {
                                                                Surface(color = Color(0xFF14532D), shape = RoundedCornerShape(9.dp)) {
                                                                    Text("🏷 خصم ${String.format(java.util.Locale.US, "%.0f", visibleDiscount)}%",
                                                                        color = Color(0xFFBBF7D0), fontWeight = FontWeight.ExtraBold,
                                                                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp),
                                                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                                                                }
                                                            }
                                                            Surface(color = Color(0xFF123B32), shape = RoundedCornerShape(10.dp)) {
                                                                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                                                                    horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                                                                    Text("💰", style = MaterialTheme.typography.titleMedium)
                                                                    Column {
                                                                        Text(if (item.optString("priceBasis") == "CART_CONDITIONAL") "سعر السلة (مشروط)" else "السعر الجديد",
                                                                            color = Color(0xFFBBF7D0), style = MaterialTheme.typography.labelSmall)
                                                                        Text(if (currentMinor > 0) String.format(java.util.Locale.US, "%.2f %s", currentMinor / 100.0, item.optString("currency", "TRY")) else "غير متاح",
                                                                            color = Color(0xFF4ADE80), fontWeight = FontWeight.ExtraBold,
                                                                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp))
                                                                    }
                                                                }
                                                            }
                                                            if (oldPriceMinor > currentMinor && oldPriceMinor > 0) {
                                                                Text(String.format(java.util.Locale.US, "السعر السابق: %.2f %s", oldPriceMinor / 100.0, item.optString("currency", "TRY")),
                                                                    color = Muted, style = MaterialTheme.typography.titleSmall,
                                                                    textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough)
                                                            }
                                                        }
                                                    }
                                                } else {
                                                    // Compact grid cards keep the product photo dominant and move all key
                                                    // facts into short, single-line rows beneath it.
                                                    val fourColumnGrid = offersGridColumns == 4
                                                    val infoFont = if (fourColumnGrid) 7.sp else 9.sp
                                                    val imageWidth = maxWidth
                                                    val imageHeight = imageWidth * if (fourColumnGrid) 0.94f else 0.98f
                                                    val discoveredCompact = item.optString("firstSeenAt").take(10).ifBlank { "—" }
                                                    val compactStatus = when {
                                                        item.optBoolean("localOnly", false) -> "محلي فقط"
                                                        item.optBoolean("localRejected", false) -> "مرفوض للمزامنة"
                                                        item.optBoolean("localPending", false) -> "بانتظار المزامنة"
                                                        item.optBoolean("latestConfirmed", false) -> "سعر مؤكد"
                                                        else -> "غير مؤكد"
                                                    }
                                                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                        ProductThumbnail(item.productImageUrls(), size = imageWidth, width = imageWidth, height = imageHeight,
                                                            onLoadFailure = { recordImageLoadFailure(it) })
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            StoreBrandBadge(item.optString("storeId").ifBlank { "trendyol" }, compact = true)
                                                            if (visibleDiscount in 1.0..100.0) {
                                                                Surface(color = Color(0xFF14532D), shape = RoundedCornerShape(6.dp)) {
                                                                    Text("−" + String.format(java.util.Locale.US, "%.0f", visibleDiscount) + "%",
                                                                        color = Color(0xFFBBF7D0), fontWeight = FontWeight.ExtraBold,
                                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = infoFont),
                                                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp), maxLines = 1)
                                                                }
                                                            }
                                                        }
                                                        Text(
                                                            item.optString("title", item.optString("listingId")),
                                                            color = Color.White,
                                                            fontWeight = FontWeight.Bold,
                                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = if (fourColumnGrid) 7.5.sp else 9.5.sp),
                                                            maxLines = 2,
                                                            minLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Surface(color = Color(0xFF123B32), shape = RoundedCornerShape(6.dp)) {
                                                            Row(
                                                                modifier = Modifier.fillMaxWidth().padding(
                                                                    horizontal = if (fourColumnGrid) 3.dp else 5.dp,
                                                                    vertical = if (fourColumnGrid) 2.dp else 3.dp
                                                                ),
                                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                                verticalAlignment = Alignment.CenterVertically
                                                            ) {
                                                                Text(
                                                                    if (item.optString("priceBasis") == "CART_CONDITIONAL") "سلة" else "السعر",
                                                                    color = Color(0xFFBBF7D0),
                                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = if (fourColumnGrid) 6.sp else 7.5.sp),
                                                                    maxLines = 1
                                                                )
                                                                Spacer(Modifier.weight(1f))
                                                                Text(
                                                                    if (currentMinor > 0) String.format(java.util.Locale.US, "%.2f", currentMinor / 100.0) else "—",
                                                                    color = Color(0xFF4ADE80),
                                                                    fontWeight = FontWeight.ExtraBold,
                                                                    style = MaterialTheme.typography.titleSmall.copy(fontSize = if (fourColumnGrid) 8.5.sp else 11.sp),
                                                                    maxLines = 1,
                                                                    softWrap = false
                                                                )
                                                                if (oldPriceMinor > currentMinor && oldPriceMinor > 0) {
                                                                    Text(
                                                                        String.format(java.util.Locale.US, "%.2f", oldPriceMinor / 100.0),
                                                                        color = Muted,
                                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = if (fourColumnGrid) 6.sp else 7.5.sp),
                                                                        textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough,
                                                                        maxLines = 1,
                                                                        softWrap = false
                                                                    )
                                                                }
                                                            }
                                                        }
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Text("📅 " + discoveredCompact, color = Muted,
                                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = infoFont), maxLines = 1)
                                                            Text(compactStatus, color = if (item.optBoolean("latestConfirmed", false)) Color(0xFF86EFAC) else Orange,
                                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = infoFont), maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis)
                                                        }
                                                    }
                                                }
                                            }
                                            if (offersGridColumns == 1) {
                                                if (referenceMinor > currentMinor && currentMinor > 0 && oldPriceMinor != referenceMinor) Text(
                                                    String.format(java.util.Locale.US, "السعر الأصلي: %.2f %s", referenceMinor / 100.0, item.optString("currency", "TRY")),
                                                    color = Muted, style = MaterialTheme.typography.bodySmall)
                                                val discovered = item.optString("firstSeenAt").replace('T', ' ').take(16)
                                                val lastObserved = item.optString("latestObservedAt").replace('T', ' ').take(16)
                                                Text("تاريخ الاكتشاف: " + if (discovered.isBlank()) "غير متاح" else discovered, color = Muted, style = MaterialTheme.typography.labelSmall)
                                                Text("آخر تحديث للسعر: " + if (lastObserved.isBlank()) item.optString("observedAt", "غير متاح") else lastObserved, color = Muted, style = MaterialTheme.typography.labelSmall)
                                                Text(when {
                                                    item.optBoolean("localOnly", false) -> "محفوظ على الهاتف فقط · محرك تجريبي بانتظار اعتماد مصدر المتجر"
                                                    item.optBoolean("localRejected", false) -> "محفوظ محليًا · رفض الخادم: " + item.optString("rejectionReason", "غير معروف")
                                                    item.optBoolean("localPending", false) -> "نتيجة محلية بانتظار التحقق والمزامنة"
                                                    item.optBoolean("latestConfirmed", false) -> "سعر مؤكد · دورة تنبيه " + item.optInt("alertCycleNumber", 0) + " · " + item.optString("alertCyclePhase", "غير مسلحة")
                                                    else -> "السعر غير مؤكد؛ لا يُستخدم لإرسال تنبيه"
                                                }, color = if (item.optBoolean("localOnly", false)) Orange else if (item.optBoolean("latestConfirmed", false)) Muted else Orange, style = MaterialTheme.typography.labelSmall)
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                                                TextButton(
                                                    onClick = {
                                                        val storeId = item.optString("storeId", selectedStoreId)
                                                        productLibraryMessage = when (openStoreProduct(context, item, storeId)) {
                                                            StoreProductOpenResult.OPENED_IN_TRENDYOL ->
                                                                "تم فتح المنتج مباشرة في تطبيق Trendyol."
                                                            StoreProductOpenResult.OPENED_BY_ANDROID ->
                                                                "أُرسل رابط المنتج إلى تطبيق المتجر أو المتصفح الذي يدعمه Android."
                                                            StoreProductOpenResult.INVALID_PRODUCT_URL ->
                                                                "تعذر فتح المنتج: رابط صفحة المنتج غير صالح أو لا يطابق متجره."
                                                            StoreProductOpenResult.NO_HANDLER_AVAILABLE ->
                                                                "لم يعثر Android على تطبيق أو متصفح لفتح رابط المنتج."
                                                        }
                                                    },
                                                    modifier = Modifier.weight(1f).then(if (offersGridColumns == 1) Modifier.defaultMinSize(minWidth = 0.dp, minHeight = 42.dp) else Modifier.height(if (offersGridColumns == 4) 24.dp else 30.dp)),
                                                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = if (offersGridColumns == 1) 4.dp else 1.dp)
                                                ) { Text(if (offersGridColumns == 4) "↗" else "فتح المنتج", style = MaterialTheme.typography.labelSmall.copy(fontSize = if (offersGridColumns == 4) 8.sp else 8.5.sp), maxLines = 1, softWrap = false) }
                                                TextButton(onClick = {
                                                    scope.launch {
                                                        if (listingKey.isBlank() || deviceToken.isNullOrBlank() || serverBase.isBlank()) {
                                                            productLibraryMessage = "يجب إقران الجهاز لفتح سجل الأسعار المؤكد."
                                                        } else try {
                                                            val page = withContext(Dispatchers.IO) { fetchPersonalPriceHistoryPage(serverBase, deviceToken!!, listingKey, 180) }
                                                            productHistoryListing = item
                                                            productHistoryRows = page.rows
                                                            productHistoryNextCursor = page.nextCursor
                                                        } catch (error: Exception) { productLibraryMessage = "تعذر تحميل التاريخ: " + (error.message ?: "خطأ") }
                                                    }
                                                }, modifier = Modifier.weight(1f).then(if (offersGridColumns == 1) Modifier.defaultMinSize(minWidth = 0.dp, minHeight = 42.dp) else Modifier.height(if (offersGridColumns == 4) 24.dp else 30.dp)),
                                                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = if (offersGridColumns == 1) 4.dp else 1.dp)
                                                ) { Text(if (offersGridColumns == 4) "▤" else "سجل الأسعار", style = MaterialTheme.typography.labelSmall.copy(fontSize = if (offersGridColumns == 4) 11.sp else 10.sp), maxLines = 1, softWrap = false) }
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                                                if (listingKey.isNotBlank() && !deviceToken.isNullOrBlank() && !serverBase.isBlank()) {
                                                    OutlinedButton(onClick = {
                                                        scope.launch {
                                                            try {
                                                                val updated = withContext(Dispatchers.IO) { updatePersonalListing(serverBase, deviceToken!!, listingKey,
                                                                    JSONObject().put("favorite", !item.optBoolean("favorite", false))) }
                                                                productLibraryMessage = if (updated) "تم تحديث المفضلة." else "تعذر تحديث المفضلة."
                                                                personalProductModeCache.clear()
                                                                val cutoff = if (personalProductsMode == "new") ensureNewProductEpoch() else 0L
                                                                 remoteListings = loadAllStorePersonalListings(
                                                                     context, stores, personalProductsMode, cutoff, serverBase, deviceToken
                                                                 )
                                                                 val activeRows = if (personalProductsMode == "active") remoteListings else
                                                                     loadAllStorePersonalListings(context, stores, "active", 0L, serverBase, deviceToken)
                                                                 savePersonalWidgetSnapshot(context, activeRows)
                                                                 refreshTrend2ProductsWidget(context)
                                                            } catch (error: Exception) { productLibraryMessage = "تعذر تحديث المفضلة: " + (error.message ?: "خطأ") }
                                                        }
                                                    }, modifier = Modifier.weight(1f).then(if (offersGridColumns == 1) Modifier.defaultMinSize(minWidth = 0.dp, minHeight = 46.dp) else Modifier.height(if (offersGridColumns == 4) 24.dp else 28.dp)),
                                                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = if (offersGridColumns == 1) 4.dp else 1.dp)
                                                    ) {
                                                        Text(if (offersGridColumns == 4) { if (item.optBoolean("favorite", false)) "♥" else "♡" } else if (item.optBoolean("favorite", false)) "إزالة المفضلة" else "إضافة للمفضلة",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    }
                                                    OutlinedButton(onClick = {
                                                        scope.launch {
                                                            try {
                                                                val target = if (personalProductsMode == "archived") "active" else "archived"
                                                                val statusSaved = withContext(Dispatchers.IO) {
                                                                    updatePersonalListing(serverBase, deviceToken!!, listingKey, JSONObject().put("status", target))
                                                                }
                                                                if (!statusSaved) error("PERSONAL_LISTING_STATUS_NOT_SAVED")
                                                                personalProductModeCache.clear()
                                                                val cutoff = if (personalProductsMode == "new") ensureNewProductEpoch() else 0L
                                                                 remoteListings = loadAllStorePersonalListings(
                                                                     context, stores, personalProductsMode, cutoff, serverBase, deviceToken
                                                                 )
                                                                 val activeRows = loadAllStorePersonalListings(
                                                                     context, stores, "active", 0L, serverBase, deviceToken
                                                                 )
                                                                 savePersonalWidgetSnapshot(context, activeRows)
                                                                 refreshTrend2ProductsWidget(context)
                                                                productLibraryMessage = if (target == "archived") "نُقل المنتج إلى الأرشيف وأُوقفت تنبيهاته؛ تاريخه محفوظ." else "تمت استعادة المنتج إلى القائمة النشطة؛ التنبيهات تبقى متوقفة حتى تفعيلها يدويًا."
                                                            } catch (error: Exception) { productLibraryMessage = "تعذر تغيير حالة المنتج: " + (error.message ?: "خطأ") }
                                                        }
                                                    }, modifier = Modifier.weight(1f).defaultMinSize(minWidth = 0.dp, minHeight = 46.dp),
                                                        contentPadding = PaddingValues(horizontal = 3.dp, vertical = 4.dp)
                                                    ) {
                                                        Text(if (offersGridColumns == 4) { if (personalProductsMode == "archived") "↩" else "▣" } else if (personalProductsMode == "archived") "استعادة" else "إزالة إلى الأرشيف",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                    }
                                                }
                                            }
                                            if (listingKey.isNotBlank() && !deviceToken.isNullOrBlank() && !serverBase.isBlank() && personalProductsMode != "archived") {
                                                OutlinedButton(onClick = {
                                                    scope.launch {
                                                        try {
                                                            val nextEnabled = !item.optBoolean("alertsEnabled", true)
                                                            val updated = withContext(Dispatchers.IO) { updatePersonalListing(serverBase, deviceToken!!, listingKey,
                                                                JSONObject().put("alertsEnabled", nextEnabled)) }
                                                            if (!updated) error("PERSONAL_ALERT_SETTING_NOT_SAVED")
                                                            personalProductModeCache.clear()
                                                            val cutoff = if (personalProductsMode == "new") ensureNewProductEpoch() else 0L
                                                             remoteListings = loadAllStorePersonalListings(
                                                                 context, stores, personalProductsMode, cutoff, serverBase, deviceToken
                                                             )
                                                             if (personalProductsMode == "active") {
                                                                 savePersonalWidgetSnapshot(context, remoteListings)
                                                                 refreshTrend2ProductsWidget(context)
                                                             }
                                                             productLibraryMessage = if (nextEnabled) "تم تفعيل تنبيه هذا المنتج." else "تم إيقاف تنبيه هذا المنتج؛ سجل الأسعار محفوظ."
                                                        } catch (error: Exception) {
                                                            productLibraryMessage = "تعذر تغيير التنبيه: " + (error.message ?: "خطأ")
                                                        }
                                                    }
                                                }, modifier = Modifier.fillMaxWidth().then(if (offersGridColumns == 1) Modifier.defaultMinSize(minHeight = 48.dp) else Modifier.height(if (offersGridColumns == 4) 23.dp else 27.dp)),
                                                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = if (offersGridColumns == 1) 6.dp else 1.dp)) {
                                                    Text(
                                                        if (offersGridColumns == 4) { if (item.optBoolean("alertsEnabled", true)) "🔔" else "🔕" }
                                                        else if (offersGridColumns == 2) { if (item.optBoolean("alertsEnabled", true)) "🔔 التنبيه" else "🔕 التنبيه" }
                                                        else if (item.optBoolean("alertsEnabled", true)) "إيقاف تنبيه هذا المنتج" else "تفعيل تنبيه هذا المنتج",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = if (offersGridColumns == 4) 8.sp else if (offersGridColumns == 2) 8.sp else 12.sp),
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                    }
                                }
                                if (productLibraryNextCursor != null || productLibraryHasMoreLocal) {
                                    OutlinedButton(onClick = {
                                        scope.launch {
                                            productLibraryBusy = true
                                            try {
                                                val status = when (personalProductsMode) { "archived" -> "archived"; "all" -> "all"; else -> "active" }
                                                val cursor = productLibraryNextCursor
                                                val discoveredAfter = productLibraryNewSinceMillis.takeIf { personalProductsMode == "new" && it > 0L }
                                                    ?.let { java.time.Instant.ofEpochMilli(it).toString() }
                                                val page = if (cursor != null && !deviceToken.isNullOrBlank() && serverBase.isNotBlank()) withContext(Dispatchers.IO) {
                                                    fetchPersonalListingsPage(serverBase, deviceToken!!, selectedStoreId, status,
                                                        personalProductsMode == "favorites", cursor, discoveredAfter)
                                                } else PersonalListingsPage(emptyList(), null)
                                                val local = if (productLibraryHasMoreLocal) withContext(Dispatchers.IO) {
                                                    loadLocalPendingListings(context, selectedStoreId, productLibraryLocalOffset)
                                                } else emptyList()
                                                productLibraryLocalOffset += local.size
                                                productLibraryHasMoreLocal = local.size == 100
                                                productLibraryNextCursor = page.nextCursor
                                                val mergedPage = mergeLocalPendingListings(remoteListings + page.rows, local)
                                                remoteListings = if (personalProductsMode == "new") filterNewPersonalProducts(mergedPage, productLibraryNewSinceMillis)
                                                    else mergedPage
                                                personalProductModeCache[personalProductsMode] = remoteListings
                                                if (page.rows.isEmpty() && local.isEmpty()) productLibraryMessage = "لا توجد صفحات إضافية."
                                            } catch (error: Exception) {
                                                productLibraryMessage = "تعذر تحميل الصفحة التالية: " + (error.message ?: "خطأ")
                                            } finally { productLibraryBusy = false }
                                        }
                                    }, enabled = !productLibraryBusy, modifier = Modifier.fillMaxWidth()) {
                                        Text(if (productLibraryBusy) "جارٍ تحميل المزيد…" else "تحميل المزيد من المنتجات")
                                    }
                                }
                                if (productHistoryListing != null) {
                                    AlertDialog(
                                        onDismissRequest = { productHistoryListing = null; productHistoryRows = emptyList(); productHistoryNextCursor = null },
                                        title = { Text("سجل أسعار المنتج") },
                                        text = {
                                            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                productHistoryListing?.let { selected ->
                                                    ProductThumbnail(selected.productImageUrls(), size = 224.dp, onLoadFailure = { recordImageLoadFailure(it) })
                                                    Text(selected.optString("title", "المنتج"), fontWeight = FontWeight.Bold)
                                                }
                                                if (productHistoryRows.isEmpty()) Text("لا توجد ملاحظات أسعار محفوظة خلال الفترة المحددة.", color = Muted)
                                                productHistoryRows.asReversed().forEach { observation ->
                                                    val amountMinor = observation.optLong("priceMinor", 0L)
                                                    val currency = observation.optString("currency", "TRY")
                                                    val historyPriceData = JSONObject()
                                                        .put("referencePriceMinor", observation.optLong("referencePriceMinor", 0L))
                                                        .put("advertisedDiscountPercent", observation.optDouble("advertisedDiscountPercent", -1.0))
                                                        .put("priceBasis", observation.optString("priceBasis"))
                                                    val referenceMinor = personalProductPreviousPriceMinor(historyPriceData, amountMinor)
                                                    val discount = personalProductDiscountPercent(historyPriceData, amountMinor)
                                                    if (discount in 1.0..100.0) {
                                                        Surface(color = Color(0xFF14532D), shape = RoundedCornerShape(7.dp)) {
                                                            Text("🏷 خصم ${String.format(java.util.Locale.US, "%.0f", discount)}%",
                                                                color = Color(0xFFBBF7D0), fontWeight = FontWeight.ExtraBold,
                                                                style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp), modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                                                        }
                                                    }
                                                    Text(String.format(java.util.Locale.US, "%s: %.2f %s",
                                                        if (observation.optString("priceBasis") == "CART_CONDITIONAL") "سعر السلة (مشروط)" else "السعر الجديد",
                                                        amountMinor / 100.0, currency),
                                                        color = if (observation.optBoolean("confirmed", false)) Color(0xFF4ADE80) else Orange,
                                                        fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                                    if (referenceMinor > amountMinor && amountMinor > 0L) Text(
                                                        String.format(java.util.Locale.US, "السعر السابق: %.2f %s", referenceMinor / 100.0, currency),
                                                        color = Muted, style = MaterialTheme.typography.bodySmall,
                                                        textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough)
                                                    Text(observation.optString("observedAt").replace('T', ' ').take(16) + if (observation.optBoolean("confirmed", false)) " · مؤكد" else " · غير مؤكد", color = Muted, style = MaterialTheme.typography.labelSmall)
                                                    HorizontalDivider(color = Color(0xFF34445A))
                                                }
                                            }
                                        },
                                        confirmButton = { TextButton(onClick = { productHistoryListing = null; productHistoryRows = emptyList(); productHistoryNextCursor = null }) { Text("إغلاق") } },
                                        dismissButton = {
                                            if (productHistoryNextCursor != null) TextButton(
                                                enabled = !productHistoryBusy,
                                                onClick = {
                                                    val selected = productHistoryListing ?: return@TextButton
                                                    val key = selected.optString("listingKey")
                                                    val cursor = productHistoryNextCursor ?: return@TextButton
                                                    scope.launch {
                                                        productHistoryBusy = true
                                                        try {
                                                            val page = withContext(Dispatchers.IO) {
                                                                fetchPersonalPriceHistoryPage(serverBase, deviceToken!!, key, 180, cursor)
                                                            }
                                                            productHistoryRows = productHistoryRows + page.rows
                                                            productHistoryNextCursor = page.nextCursor
                                                        } catch (error: Exception) {
                                                            productLibraryMessage = "تعذر تحميل المزيد من سجل الأسعار: " + (error.message ?: "خطأ")
                                                        } finally { productHistoryBusy = false }
                                                    }
                                                }
                                            ) { Text(if (productHistoryBusy) "جارٍ التحميل…" else "تحميل المزيد من السجل") }
                                        }
                                    )
                                }
                            }
                            "monitor" -> {
                                Text("لوحة المراقبة من قاعدة الخادم", color = Color.White, fontWeight = FontWeight.Bold)
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        try {
                                            dashboardSummary = withContext(Dispatchers.IO) { fetchDashboardSummary(serverBase, deviceToken!!).getJSONObject("summary") }
                                            serverEvents = withContext(Dispatchers.IO) { fetchServerEvents(serverBase, deviceToken!!, 50) }
                                        } catch (error: Exception) { syncMessage = "تعذر تحديث المراقبة: " + error.message }
                                    }
                                }, enabled = !deviceToken.isNullOrBlank(), modifier = Modifier.fillMaxWidth()) { Text("تحديث المراقبة") }
                                val summary = dashboardSummary
                                if (summary == null) Text("اربط الجهاز بالخادم ثم حدّث المؤشرات.", color = Muted, style = MaterialTheme.typography.bodySmall)
                                else {
                                    val metrics = listOf(
                                        "بطاقات محفوظة" to summary.optInt("listings"),
                                        "ملاحظات الأسعار" to summary.optInt("observations"),
                                        "أسعار مؤكدة" to summary.optInt("confirmedObservations"),
                                        "روابط معرفة" to summary.optInt("links"),
                                        "روابط مفعلة" to summary.optInt("enabledLinks"),
                                        "أحداث الخادم" to summary.optInt("events")
                                    )
                                    metrics.chunked(2).forEach { pair ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
                                            pair.forEach { metric ->
                                                Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color(0xFF283342))) {
                                                    Column(Modifier.padding(9.dp)) {
                                                        Text(metric.second.toString(), color = Orange, style = MaterialTheme.typography.titleLarge)
                                                        Text(metric.first, color = Muted, style = MaterialTheme.typography.labelSmall)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    Text("حالة الماسح: غير مهيأ · " + summary.optString("scannerStatus", "NOT_IMPLEMENTED"), color = Orange, style = MaterialTheme.typography.labelSmall)
                                }
                                Text("آخر أحداث الخادم", color = Color.White, fontWeight = FontWeight.Bold)
                                if (serverEvents.isEmpty()) Text("لا توجد أحداث مسجلة بعد.", color = Muted, style = MaterialTheme.typography.bodySmall)
                                serverEvents.take(30).forEach { event ->
                                    PersonalProductActivityEvent(event) { detail ->
                                        recordImageLoadFailure(detail)
                                    }
                                }
                            }
                            "more" -> {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFF182A42))
                                ) {
                                    Column(
                                        Modifier.fillMaxWidth().padding(9.dp),
                                        verticalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        Text("أيقونة التطبيق", color = Color.White, fontWeight = FontWeight.Bold)
                                        Text(
                                            "اختر الأيقونة التي تريد ظهورها في الشاشة الرئيسية. تبقى أيقونة واحدة فقط مفعّلة.",
                                            color = Muted,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                        Trend2LauncherIcons.options.forEach { option ->
                                            val selected = selectedLauncherIconId == option.id
                                            Row(
                                                Modifier.fillMaxWidth()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(if (selected) Color(0xFF263D59) else Color(0xFF101D30))
                                                    .clickable {
                                                        val applied = Trend2LauncherIcons.apply(context, option.id)
                                                        if (applied) {
                                                            selectedLauncherIconId = option.id
                                                            launcherIconMessage = "تم اختيار أيقونة: ${option.label}. قد يحتاج مشغّل الهاتف لحظات لتحديثها."
                                                        } else {
                                                            launcherIconMessage = "تعذر تغيير الأيقونة؛ بقي الاختيار السابق."
                                                            selectedLauncherIconId = Trend2LauncherIcons.selectedId(context)
                                                        }
                                                    }
                                                    .padding(horizontal = 7.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Image(
                                                    painter = painterResource(option.previewResource),
                                                    contentDescription = option.label,
                                                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
                                                    contentScale = ContentScale.Crop
                                                )
                                                Column(
                                                    Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                                ) {
                                                    Text(option.label, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                                    Text(option.description, color = Muted, style = MaterialTheme.typography.labelSmall)
                                                }
                                                RadioButton(
                                                    selected = selected,
                                                    onClick = {
                                                        val applied = Trend2LauncherIcons.apply(context, option.id)
                                                        if (applied) {
                                                            selectedLauncherIconId = option.id
                                                            launcherIconMessage = "تم اختيار أيقونة: ${option.label}. قد يحتاج مشغّل الهاتف لحظات لتحديثها."
                                                        } else {
                                                            launcherIconMessage = "تعذر تغيير الأيقونة؛ بقي الاختيار السابق."
                                                            selectedLauncherIconId = Trend2LauncherIcons.selectedId(context)
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                        Text(launcherIconMessage, color = Muted, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                Text("مظهر لوحة التحكم", color = Color.White, fontWeight = FontWeight.Bold)
                                Text("حجم الخط والأزرار والقوائم", color = Muted, style = MaterialTheme.typography.bodySmall)
                                Slider(value = panelUiScalePercent, onValueChange = { panelUiScalePercent = it }, valueRange = 65f..100f, steps = 6)
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text("أصغر 65%", color = Muted, style = MaterialTheme.typography.labelSmall)
                                    Text(panelUiScalePercent.toInt().toString() + "%", color = Orange, style = MaterialTheme.typography.labelSmall)
                                    Text("100%", color = Muted, style = MaterialTheme.typography.labelSmall)
                                }
                                OutlinedButton(onClick = { panelUiScalePercent = 85f }, modifier = Modifier.fillMaxWidth()) {
                                    Text("استعادة حجم لوحة التحكم الافتراضي")
                                }
                                Text("يُحفظ الحجم تلقائيًا على هذا الجهاز ويُزامن مع إعدادات الجهاز عند توفر الخادم.", color = Muted, style = MaterialTheme.typography.labelSmall)
                                Text("إشعارات المنتجات على الهاتف", color = Color.White, fontWeight = FontWeight.Bold)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("تنبيهات المنتجات وتغيرات الأسعار", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                        Text("إشعار فوري عند أول حفظ للمنتج على الهاتف، وتنبيه عند عودة انخفاض السعر بعد ارتفاعه. الفحص الدوري للخادم قد يتأخر حسب Android.", color = Muted, style = MaterialTheme.typography.labelSmall)
                                    }
                                    Switch(
                                        checked = notificationChecksEnabled,
                                        onCheckedChange = { enabled ->
                                            notificationChecksEnabled = enabled
                                            notificationPrefs.edit().putBoolean("enabled", enabled).apply()
                                            if (enabled) {
                                                ScanOutboxScheduler.ensureNotificationChecks(context)
                                                Trend2NewProductNotifications.flushPending(context)
                                                notificationPermissionMessage = "تم تفعيل إشعارات الاكتشاف والفحص الدوري؛ قد يؤخر Android الفحص الدوري فقط."
                                            } else {
                                                ScanOutboxScheduler.cancelNotificationChecks(context)
                                                Trend2NewProductNotifications.clearPending(context)
                                                notificationPermissionMessage = "تم إيقاف إشعارات المنتجات والفحص الدوري."
                                            }
                                        }
                                    )
                                }
                                if (Build.VERSION.SDK_INT >= 33) {
                                    OutlinedButton(
                                        onClick = { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("السماح بإشعارات الهاتف") }
                                } else {
                                    Text(
                                        if (NotificationManagerCompat.from(context).areNotificationsEnabled()) "إشعارات التطبيق مسموحة في Android."
                                        else "إشعارات التطبيق محظورة من إعدادات Android.",
                                        color = Muted,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                                OutlinedButton(
                                    onClick = { notificationPermissionMessage = BackgroundSearchStatusNotification.diagnostics(context) },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("تشخيص حالة إشعارات الهاتف") }
                                Text(notificationPermissionMessage, color = Muted, style = MaterialTheme.typography.labelSmall)
                                Text("صحة التخزين والمزامنة", color = Color.White, fontWeight = FontWeight.Bold)
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            localDiagnosticsBusy = true
                                            localDiagnosticsMessage = "جارٍ قراءة حالة قاعدة البيانات والانتظار…"
                                            try {
                                                localDiagnostics = withContext(Dispatchers.IO) { localFirstStore.storageDiagnostics() }
                                                localDiagnosticsMessage = "تم تحديث مؤشرات التخزين المحلية."
                                            } catch (error: Exception) {
                                                localDiagnosticsMessage = "تعذر قراءة التشخيص: " + (error.message ?: "خطأ")
                                            } finally { localDiagnosticsBusy = false }
                                        }
                                    },
                                    enabled = !localDiagnosticsBusy,
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(if (localDiagnosticsBusy) "جارٍ فحص التخزين…" else "تحديث تشخيص التخزين والانتظار") }
                                if (localDiagnostics != null) {
                                    val stats = localDiagnostics!!
                                    val dbMb = stats.optLong("databaseAndWalBytes") / (1024.0 * 1024.0)
                                    val webCacheMb = stats.optLong("webViewDiskCacheBytes") / (1024.0 * 1024.0)
                                    val appCacheMb = stats.optLong("appCacheBytes") / (1024.0 * 1024.0)
                                    val freeMb = stats.optLong("availableDiskBytes") / (1024.0 * 1024.0)
                                    val pendingAgeMinutes = stats.optLong("oldestPendingAgeMs") / 60_000L
                                    val lastSync = stats.optLong("lastSuccessfulSyncAt")
                                    Text("المنتجات المحلية: " + stats.optLong("localOfferCount") +
                                        " · سجلات الأسعار: " + stats.optLong("localPriceObservationCount"),
                                        color = Color.White, style = MaterialTheme.typography.labelSmall)
                                    Text("دفعات تنتظر الإرسال: " + stats.optInt("pendingOutboxBatches") +
                                        " · أقدم دفعة: " + pendingAgeMinutes + " دقيقة",
                                        color = if (stats.optInt("pendingOutboxBatches") > 0 && pendingAgeMinutes > 60) Color(0xFFFFB66D) else Muted,
                                        style = MaterialTheme.typography.labelSmall)
                                    Text("أرشيف الرفض: " + stats.optLong("rejectedArchiveBatches") +
                                        " · قاعدة البيانات وWAL: " + String.format(java.util.Locale.US, "%.1f MB", dbMb),
                                        color = Muted, style = MaterialTheme.typography.labelSmall)
                                    Text(
                                        "كاش WebView: " + String.format(java.util.Locale.US, "%.1f MB", webCacheMb) +
                                            " · كاش التطبيق: " + String.format(java.util.Locale.US, "%.1f MB", appCacheMb),
                                        color = Muted, style = MaterialTheme.typography.labelSmall
                                    )
                                    Text("المساحة الحرة: " + String.format(java.util.Locale.US, "%.0f MB", freeMb),
                                        color = if (freeMb < 300) Color(0xFFFFB66D) else Muted,
                                        style = MaterialTheme.typography.labelSmall)
                                    Text(
                                        "آخر مزامنة ناجحة: " + if (lastSync > 0L) java.time.Instant.ofEpochMilli(lastSync).toString() else "لم تسجل بعد",
                                        color = Muted, style = MaterialTheme.typography.labelSmall
                                    )
                                }
                                Text(localDiagnosticsMessage, color = Muted, style = MaterialTheme.typography.labelSmall)
                                Text("الاتصال والتشخيص", color = Color.White, fontWeight = FontWeight.Bold)
                                OutlinedButton(onClick = { showPairing = true }, modifier = Modifier.fillMaxWidth()) { Text(if (deviceToken.isNullOrBlank()) "ربط الخادم" else "حالة ربط الخادم") }
                                Text(syncMessage, color = Muted, style = MaterialTheme.typography.labelSmall)
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        if (serverBase.isBlank() || deviceToken.isNullOrBlank()) {
                                            syncMessage = "أضف عنوان Worker ورمز الاقتران من Telegram أولًا."
                                            showPairing = true
                                        } else {
                                            pairingBusy = true
                                            syncMessage = "جارٍ اختبار الخادم ومزامنة المتاجر والروابط والدفعات المحلية…"
                                            try {
                                                withContext(Dispatchers.IO) { checkWorkerHealth(serverBase) }
                                                val remote = withContext(Dispatchers.IO) { fetchRemoteStores(serverBase, deviceToken!!) }
                                                val synced = withContext(Dispatchers.IO) { syncPendingStoreProfiles(context, serverBase, deviceToken!!, remote) }
                                                withContext(Dispatchers.IO) {
                                                    synced.profiles.forEach { syncLocalSavedLinks(context, serverBase, deviceToken!!, it) }
                                                    syncPendingScanBatches(context, serverBase, deviceToken!!, 2)
                                                }
                                                stores = synced.profiles
                                                syncConflictIds = synced.conflicts
                                                remoteLinks = withContext(Dispatchers.IO) { localFirstStore.listLinks(selectedStoreId) }
                                                syncMessage = "اكتملت مزامنة المتاجر والروابط المحلية. تعارضات الإعدادات: " + synced.conflicts.size
                                            } catch (error: Exception) {
                                                syncMessage = "فشل الاتصال أو المزامنة: " + (error.message ?: "خطأ غير معروف")
                                            } finally { pairingBusy = false }
                                        }
                                    }
                                }, enabled = !pairingBusy, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (pairingBusy) "جارٍ الاختبار والمزامنة…" else "اختبار الاتصال ومزامنة المتاجر والروابط")
                                }
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        if (serverBase.isBlank()) updateMessage = "اربط التطبيق بعنوان خادم التحديثات أولًا."
                                        else {
                                            updateBusy = true; updateMessage = "جارٍ التحقق من الإصدار…"
                                            try {
                                                val installed = AppUpdater.installedVersionCode(context)
                                                updateManifest = withContext(Dispatchers.IO) { AppUpdater.check(serverBase, context.packageName, installed) }
                                                downloadedUpdatePath = ""
                                                updateMessage = if (updateManifest == null) "لا يوجد إصدار أحدث." else "يتوفر الإصدار " + updateManifest!!.versionName
                                            } catch (error: Exception) { updateMessage = "تعذر التحقق: " + error.message }
                                            finally { updateBusy = false }
                                        }
                                    }
                                }, enabled = !updateBusy, modifier = Modifier.fillMaxWidth()) { Text(if (updateBusy) "جارٍ التحقق…" else "التحقق من تحديث التطبيق") }
                                if (updateManifest != null) Button(onClick = {
                                    scope.launch {
                                        updateBusy = true
                                        try {
                                            val apk = withContext(Dispatchers.IO) { AppUpdater.download(context, updateManifest!!) }
                                            downloadedUpdatePath = apk.absolutePath
                                            updateMessage = "تم تنزيل الحزمة والتحقق من بصمتها."
                                        } catch (error: Exception) { updateMessage = "فشل التنزيل: " + error.message }
                                        finally { updateBusy = false }
                                    }
                                }, enabled = !updateBusy, modifier = Modifier.fillMaxWidth()) { Text("تنزيل التحديث " + updateManifest!!.versionName) }
                                if (downloadedUpdatePath.isNotBlank()) OutlinedButton(onClick = {
                                    try { AppUpdater.install(context, java.io.File(downloadedUpdatePath)); updateMessage = "أكمل الموافقة في مثبت Android." }
                                    catch (error: Exception) { updateMessage = "تعذر التثبيت: " + error.message }
                                }, modifier = Modifier.fillMaxWidth()) { Text("تثبيت التحديث") }
                                Text(updateMessage, color = Muted, style = MaterialTheme.typography.labelSmall)
                                val errorLogCount = diagnosticErrorCount(browserLogs, scannerDiagnosticLogs)
                                val appStepCount = (browserLogs.size + scannerDiagnosticLogs.size - errorLogCount).coerceAtLeast(0)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(onClick = { showLogsSheet = true }, modifier = Modifier.weight(1f)) {
                                        Text("سجل الأخطاء ($errorLogCount)")
                                    }
                                    OutlinedButton(onClick = { showAppStepsSheet = true }, modifier = Modifier.weight(1f)) {
                                        Text("خطوات التطبيق ($appStepCount)")
                                    }
                                }
                                serverEvents.take(15).forEach { event ->
                                    PersonalProductActivityEvent(event) { detail ->
                                        recordImageLoadFailure(detail)
                                    }
                                }
                            }
                            "backup" -> {
                                Text("النسخ الاحتياطي المشفر والاستعادة", color = Color.White, fontWeight = FontWeight.Bold)
                                Text("تُحفظ الروابط ومؤشرها وطابور نتائج الفحص وإعدادات المتاجر وواجهة الهاتف في نسخة محلية مشفرة. إذا كان الخادم متصلًا تُضاف نسخة D1 أيضًا. لا تشمل رموز الإقران أو أسرار الدخول.", color = Muted, style = MaterialTheme.typography.bodySmall)
                                OutlinedTextField(value = backupPassword, onValueChange = { backupPassword = it }, modifier = Modifier.fillMaxWidth(), label = { Text("كلمة مرور النسخة — 12 حرفًا على الأقل") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                                Button(onClick = {
                                    scope.launch {
                                        if (backupBusy) return@launch
                                        if (backupPassword.length < 12) { backupStatus = "استخدم كلمة مرور من 12 حرفًا على الأقل."; return@launch }
                                        backupBusy = true
                                        try {
                                            backupStatus = "جارٍ تجهيز نسخة الجهاز المحلية وتشفيرها…"

                                            val settings = JSONArray()
                                            stores.forEach { profile ->
                                                settings.put(JSONObject().put("storeId", profile.id)
                                                    .put("settingsJson", profile.settingsJson)
                                                    .put("settingsVersion", profile.settingsVersion))
                                            }
                                            val panelSnapshot = JSONObject()
                                            panelPrefs.all.forEach { (key, value) ->
                                                when (value) {
                                                    is Boolean, is Int, is Long, is Float, is String -> panelSnapshot.put(key, value)
                                                }
                                            }
                                            val browserSnapshot = JSONObject()
                                            browserPrefs.all.forEach { (key, value) ->
                                                when (value) {
                                                    is Boolean, is Int, is Long, is Float, is String -> browserSnapshot.put(key, value)
                                                }
                                            }
                                            browserSnapshot.put("keep_screen_on", keepScreenOn)
                                                .put("desktop_mode", desktopMode)
                                                .put("page_zoom", pageZoomPercent)
                                                .put("card_scale", cardScalePercent)
                                                .put("website_night_mode", websiteNightMode)
                                                .put("last_url", currentUrl)
                                            val backup = JSONObject()
                                                .put("format", "trend2-next-backup").put("schemaVersion", 1)
                                                .put("scope", "local-device").put("createdAt", System.currentTimeMillis())
                                                .put("selectedStoreId", selectedStoreId)
                                                .put("storeSettings", settings)
                                                .put("panelPreferences", panelSnapshot)
                                                .put("browserPreferences", browserSnapshot)
                                                .put("browserLogs", JSONArray(browserLogs))
                                            if (!serverBase.isBlank() && !deviceToken.isNullOrBlank()) {
                                                try {
                                                    val export = withContext(Dispatchers.IO) {
                                                        apiRequest(serverBase, "/api/v1/backup/export", "GET", deviceToken)
                                                    }
                                                    if (export.has("backup")) backup.put("remoteBackup", export.getJSONObject("backup"))
                                                } catch (_: Exception) { backup.put("remoteBackupPending", true) }
                                            } else backup.put("remoteBackupPending", true)
                                            backup.put("schemaVersion", 2)
                                            pendingBackupMetadata = backup
                                            pendingBackupPassword = backupPassword
                                            exportBackupLauncher.launch("Trend2-Next-Backup-v2.trend2backup")
                                            backupStatus = if (backup.optBoolean("remoteBackupPending", false))
                                                "تم تجهيز النسخة المحلية المتدفقة المشفرة؛ نسخة D1 غير مرفقة لأن الخادم غير متصل. اختر مكان الحفظ."
                                            else "تم تجهيز النسخة المحلية المتدفقة ونسخة D1 المشفرة. اختر مكان الحفظ."
                                        } catch (error: Exception) {
                                            backupStatus = "فشل إنشاء النسخة: " + (error.message ?: "خطأ غير معروف")
                                        } finally { backupBusy = false }
                                    }
                                }, enabled = !backupBusy, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (backupBusy) "جارٍ إنشاء النسخة…" else "حفظ نسخة احتياطية مشفرة")
                                }
                                OutlinedButton(onClick = { importBackupLauncher.launch(arrayOf("application/json", "application/octet-stream", "application/vnd.trend2.backup")) }, enabled = !backupBusy, modifier = Modifier.fillMaxWidth()) { Text("استعادة نسخة احتياطية") }
                                Text(backupStatus, color = Muted, style = MaterialTheme.typography.labelSmall)
                            }
                            "stores" -> {
                                Text("مركز إعدادات المتاجر — إعداد مستقل لكل متجر", color = Color.White, fontWeight = FontWeight.Bold)
                                stores.forEach { item ->
                                    OutlinedButton(onClick = { selectedStoreId = item.id }, modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
                                            Text(item.name, color = if (item.id == selectedStoreId) Orange else Color.White, fontWeight = FontWeight.Bold)
                                            Text(readinessArabic(item.readiness), color = Muted, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                                OutlinedButton(onClick = { showSettings = true }, modifier = Modifier.fillMaxWidth()) { Text("إعدادات " + selectedStore.name) }
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        try {
                                            val remote = withContext(Dispatchers.IO) { fetchRemoteStores(serverBase, deviceToken!!) }
                                            stores = remote
                                            syncMessage = "تم تحديث ملفات المتاجر من الخادم."
                                        } catch (error: Exception) { syncMessage = "فشل تحديث المتاجر: " + error.message }
                                    }
                                }, enabled = !deviceToken.isNullOrBlank(), modifier = Modifier.fillMaxWidth()) { Text("تحديث المتاجر") }
                            }
                        }
                    }
                    }
                    // Fixed navigation stays outside the vertical scroll container.
                    if (expanded) {
                        Row(
                            Modifier.align(Alignment.TopStart)
                                .fillMaxWidth()
                                .padding(start = 9.dp, top = 78.dp, end = 9.dp)
                                .background(Panel.copy(alpha = 0.99f))
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            tabs.forEach { (id, label) ->
                                val visual = tabVisuals.getValue(id)
                                FilterChip(
                                    selected = selectedPanelTab == id,
                                    onClick = { selectedPanelTab = id },
                                    label = {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                            Text(visual.first, style = MaterialTheme.typography.labelMedium)
                                            Text(label, maxLines = 1, softWrap = false,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp))
                                        }
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = visual.second.copy(alpha = 0.30f),
                                        selectedLabelColor = visual.second,
                                        containerColor = Color(0xFF17283D),
                                        labelColor = Muted
                                    ),
                                    modifier = Modifier.height(50.dp)
                                )
                            }
                        }
                    }
                    // Fixed offers filters stay visible while only the product list scrolls.
                    if (expanded && selectedPanelTab == "offers") {
                        Column(
                            Modifier.align(Alignment.TopStart)
                                .fillMaxWidth()
                                .padding(start = 9.dp, top = 133.dp, end = 9.dp)
                                .background(Panel.copy(alpha = 0.99f))
                                .padding(horizontal = 2.dp, vertical = 3.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.weight(1f)) {
                                    OutlinedButton(
                                        onClick = { productModeMenuExpanded = true },
                                        enabled = !productLibraryBusy,
                                        modifier = Modifier.fillMaxWidth().height(40.dp),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = Color(0xFF087E72).copy(alpha = 0.36f),
                                            contentColor = Color.White
                                        ),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("📁 قائمة المنتجات", color = Color(0xFF5EEAD4),
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp), maxLines = 1)
                                            Text(personalProductModeOptions.firstOrNull { it.first == personalProductsMode }?.second ?: "النشطة",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = productModeMenuExpanded,
                                        onDismissRequest = { productModeMenuExpanded = false }
                                    ) {
                                        personalProductModeOptions.forEach { (mode, label) ->
                                            val modeColor = when (mode) {
                                                "active" -> Color(0xFF14B8A6)
                                                "new" -> Color(0xFFFB923C)
                                                "favorites" -> Color(0xFFF472B6)
                                                "all" -> Color(0xFF60A5FA)
                                                else -> Color(0xFF94A3B8)
                                            }
                                            val modeIcon = when (mode) {
                                                "active" -> "●"
                                                "new" -> "✦"
                                                "favorites" -> "♥"
                                                "all" -> "▦"
                                                else -> "▣"
                                            }
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        "$modeIcon  " + (if (personalProductsMode == mode) "✓  " else "") + label,
                                                        color = if (personalProductsMode == mode) modeColor else Color.White,
                                                        style = MaterialTheme.typography.bodySmall
                                                    )
                                                },
                                                onClick = {
                                                    productModeMenuExpanded = false
                                                    if (mode != personalProductsMode) selectPersonalProductsMode(mode)
                                                }
                                            )
                                        }
                                    }
                                }
                                Box(Modifier.weight(1f)) {
                                    OutlinedButton(
                                        onClick = { discountBandMenuExpanded = true },
                                        modifier = Modifier.fillMaxWidth().height(40.dp),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = Color(0xFF6D28D9).copy(alpha = 0.34f),
                                            contentColor = Color.White
                                        ),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("🏷 نطاق الخصم", color = Color(0xFFE0D4FF),
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp), maxLines = 1)
                                            Text(PERSONAL_PRODUCT_DISCOUNT_BANDS.firstOrNull { it.id == selectedDiscountBand }?.label ?: "الكل",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = discountBandMenuExpanded,
                                        onDismissRequest = { discountBandMenuExpanded = false }
                                    ) {
                                        PERSONAL_PRODUCT_DISCOUNT_BANDS.forEach { band ->
                                            val bandColor = when (band.id) {
                                                "ALL" -> Color(0xFF94A3B8)
                                                "70_75" -> Color(0xFFFBBF24)
                                                "75_80" -> Color(0xFFFB923C)
                                                "80_85" -> Color(0xFFF472B6)
                                                "85_90" -> Color(0xFFA78BFA)
                                                "90_95" -> Color(0xFF60A5FA)
                                                else -> Color(0xFF34D399)
                                            }
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        "●  " + (if (selectedDiscountBand == band.id) "✓  " else "") + band.label,
                                                        color = if (selectedDiscountBand == band.id) bandColor else Color.White,
                                                        style = MaterialTheme.typography.bodySmall
                                                    )
                                                },
                                                onClick = {
                                                    selectedDiscountBand = band.id
                                                    offersUiPrefs.edit().putString("discount_band", band.id).apply()
                                                    discountBandMenuExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                                Box(Modifier.weight(1f)) {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch { offersGridState.animateScrollToItem(0) }
                                            productSortMenuExpanded = true
                                        },
                                        modifier = Modifier.fillMaxWidth().height(40.dp),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = Color(0xFF1D4ED8).copy(alpha = 0.36f),
                                            contentColor = Color.White
                                        ),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("↕ فرز العروض", color = Color(0xFFC7E0FF),
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp), maxLines = 1)
                                            Text(PERSONAL_PRODUCT_SORT_OPTIONS.firstOrNull { it.id == selectedProductSort }?.label ?: "الأحدث",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = productSortMenuExpanded,
                                        onDismissRequest = { productSortMenuExpanded = false }
                                    ) {
                                        PERSONAL_PRODUCT_SORT_OPTIONS.forEach { option ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        "↕  " + (if (selectedProductSort == option.id) "✓  " else "") + option.label,
                                                        color = if (selectedProductSort == option.id) Color(0xFF93C5FD) else Color.White,
                                                        style = MaterialTheme.typography.bodySmall
                                                    )
                                                },
                                                onClick = {
                                                    selectedProductSort = option.id
                                                    offersUiPrefs.edit().putString("sort_order", option.id).apply()
                                                    productSortMenuExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { refreshCurrentPersonalProducts() },
                                    enabled = !productLibraryBusy,
                                    modifier = Modifier.weight(1f).height(36.dp),
                                    contentPadding = PaddingValues(horizontal = 5.dp, vertical = 1.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = Color(0xFF087A42).copy(alpha = 0.36f),
                                        contentColor = Color(0xFFBBF7D0)
                                    ),
                                    shape = RoundedCornerShape(7.dp)
                                ) {
                                    Text(
                                        if (productLibraryBusy) "جارٍ التحديث…"
                                        else if (personalProductsMode == "new") "⟳ مسح القديمة / تحديث الجديدة"
                                        else "⟳ تحديث المحلي / الخادم",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = { refreshNewPersonalProductsFromLastSearch() },
                                    enabled = !productLibraryBusy,
                                    modifier = Modifier.weight(1f).height(36.dp),
                                    contentPadding = PaddingValues(horizontal = 5.dp, vertical = 1.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = Color(0xFF9A3412).copy(alpha = 0.36f),
                                        contentColor = Color(0xFFFED7AA)
                                    ),
                                    shape = RoundedCornerShape(7.dp)
                                ) {
                                    Text(
                                        "↻ تصفير القديمة / تحديث الجديدة",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    when {
                                        productLibraryBusy -> "جارٍ تحميل النتائج…"
                                        productLibraryMessage.contains("تعذر") || productLibraryMessage.contains("فشل") -> "تعذّر التحديث"
                                        deviceToken.isNullOrBlank() && remoteListings.isNotEmpty() -> "النتائج المحلية"
                                        remoteListings.isNotEmpty() -> "تم تحميل النتائج"
                                        personalProductsMode == "new" -> "لا توجد منتجات جديدة"
                                        else -> "جاهز"
                                    },
                                    color = if (productLibraryBusy) Color(0xFFFBBF24) else Muted,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "المنتجات المعروضة: " + filteredPersonalListings.size,
                                    color = Muted,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                    maxLines = 1
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 24.dp),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box {
                                    OutlinedButton(
                                        onClick = { offersLayoutMenuExpanded = true },
                                        modifier = Modifier.height(25.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0xFF243B57), contentColor = Color(0xFFDBEAFE)),
                                        shape = RoundedCornerShape(7.dp)
                                    ) {
                                        Text("▦ طريقة العرض · ${if (offersGridColumns == 4) "4 منتجات" else if (offersGridColumns == 2) "منتجان" else "قائمة"}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp), maxLines = 1)
                                    }
                                    DropdownMenu(expanded = offersLayoutMenuExpanded, onDismissRequest = { offersLayoutMenuExpanded = false }) {
                                        listOf(1 to "☰ منتج واحد · قائمة", 2 to "▦ منتجان بجانب بعض", 4 to "▦▦ أربعة منتجات بجانب بعض").forEach { (columns, label) ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text((if (offersGridColumns == columns) "✓  " else "") + label,
                                                        color = if (offersGridColumns == columns) Color(0xFF60A5FA) else Color.White,
                                                        style = MaterialTheme.typography.bodySmall)
                                                },
                                                onClick = {
                                                    offersGridColumns = columns
                                                    offersUiPrefs.edit().putInt("grid_columns", columns).apply()
                                                    offersLayoutMenuExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(start = 9.dp, top = if (expanded) 30.dp else 8.dp, end = 9.dp)
                            .background(Panel.copy(alpha = 0.99f)),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("TREND2 NEXT", color = Orange, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            Text(selectedStore.name, color = Color.White, fontWeight = FontWeight.Bold)
                        }
                        if (!expanded) {
                            IconButton(
                                onClick = { startSavedLinkCycle() },
                                enabled = !linkCursorBusy && !scannerBusy && !autoScanAfterNavigation && !autoScanStartInFlight && selectedStore.id == "trendyol",
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "بدء دورة الروابط المحفوظة", tint = if (linkCursorBusy) Muted else Orange)
                            }
                        }
                        Box(
                            Modifier.size(30.dp).pointerInput(viewportWidth, viewportHeight) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    val dx = with(density) { dragAmount.x.toDp().value }
                                    val dy = with(density) { dragAmount.y.toDp().value }
                                    val maxLeft = (viewportWidth.value - panelWidth - 12f).coerceAtLeast(12f)
                                    val maxTop = (viewportHeight.value - (if (expanded) panelHeightDp else 68f) - 12f).coerceAtLeast(72f)
                                    panelLeftDp = (panelLeftDp + dx).coerceIn(12f, maxLeft)
                                    panelTopDp = (panelTopDp + dy).coerceIn(72f, maxTop)
                                    panelPrefs.edit().putFloat("leftDp", panelLeftDp).putFloat("topDp", panelTopDp).apply()
                                }
                            },
                            contentAlignment = Alignment.Center
                        ) { Text("⠿", color = Orange, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
                        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "طي" else "فتح") }
                    }
                    }
                    }
                    if (expanded) {
                        PanelResizeGrip(PanelResizeCorner.TOP_START, "↘", Modifier.align(Alignment.TopStart).padding(3.dp), ::resizePanelFromCorner)
                        PanelResizeGrip(PanelResizeCorner.TOP_END, "↙", Modifier.align(Alignment.TopEnd).padding(3.dp), ::resizePanelFromCorner)
                        PanelResizeGrip(PanelResizeCorner.BOTTOM_START, "↗", Modifier.align(Alignment.BottomStart).padding(3.dp), ::resizePanelFromCorner)
                        PanelResizeGrip(PanelResizeCorner.BOTTOM_END, "↖", Modifier.align(Alignment.BottomEnd).padding(3.dp), ::resizePanelFromCorner)
                    }
                }
            }

            Surface(color = Panel.copy(alpha = .98f), modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(), shadowElevation = 12.dp) {
                Row(Modifier.statusBarsPadding().padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(onClick = { if (webView?.canGoBack() == true) webView?.goBack() }, modifier = Modifier.size(40.dp)) { Icon(Icons.Default.ArrowBack, contentDescription = "رجوع", tint = Color.White, modifier = Modifier.size(20.dp)) }
                    IconButton(onClick = { if (webView?.canGoForward() == true) webView?.goForward() }, modifier = Modifier.size(40.dp)) { Icon(Icons.Default.ArrowForward, contentDescription = "تقدم", tint = Color.White, modifier = Modifier.size(20.dp)) }
                    OutlinedTextField(value = address, onValueChange = { address = it }, modifier = Modifier.weight(1f).height(54.dp), singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), placeholder = { Text("عنوان HTTPS", fontSize = 11.sp, maxLines = 1) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        trailingIcon = { TextButton(onClick = { loadAddress(webView, address) }, contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp)) { Text("فتح", fontSize = 11.sp) } })
                    IconButton(onClick = { webView?.reload() }, modifier = Modifier.size(38.dp)) { Icon(Icons.Default.Refresh, contentDescription = "إعادة تحميل", tint = Color.White, modifier = Modifier.size(19.dp)) }
                    IconButton(onClick = { webView?.stopLoading(); loading = false }, modifier = Modifier.size(38.dp)) { Icon(Icons.Default.Stop, contentDescription = "إيقاف التحميل", tint = Color.White, modifier = Modifier.size(19.dp)) }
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
                    mode = "errors",
                    logs = browserLogs,
                    scannerEvents = scannerDiagnosticLogs,
                    onCopy = {
                        val report = buildDiagnosticExport(context, browserLogs, scannerDiagnosticLogs, webView?.url ?: currentUrl, imageLoadLogs)
                        runCatching {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Trend2-Next diagnostics", report))
                        }.onSuccess { recordBrowserEvent("تم نسخ تقرير التشخيص إلى الحافظة.") }
                            .onFailure { recordBrowserEvent("تعذر نسخ تقرير التشخيص: " + (it.message ?: "خطأ")) }
                    },
                    onExport = { diagnosticExportLauncher.launch("trend2-next-diagnostics.json") },
                    onClear = {
                        browserLogs = emptyList()
                        saveBrowserLog(context, emptyList(), null)
                        scannerDiagnosticLogs = emptyList()
                        clearScannerDiagnosticLogs(context)
                        imageLoadLogs = emptyList()
                        clearImageLoadDiagnostics(context)
                    },
                    onDismiss = { showLogsSheet = false }
                )
            }
        }
        if (showAppStepsSheet) {
            ModalBottomSheet(onDismissRequest = { showAppStepsSheet = false }, containerColor = Panel) {
                BrowserLogsSheet(
                    mode = "steps",
                    logs = browserLogs,
                    scannerEvents = scannerDiagnosticLogs,
                    onCopy = {
                        val report = buildDiagnosticExport(context, browserLogs, scannerDiagnosticLogs, webView?.url ?: currentUrl, imageLoadLogs)
                        runCatching {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Trend2-Next diagnostics", report))
                        }.onSuccess { recordBrowserEvent("تم نسخ تقرير التشخيص إلى الحافظة.") }
                            .onFailure { recordBrowserEvent("تعذر نسخ تقرير التشخيص: " + (it.message ?: "خطأ")) }
                    },
                    onExport = { diagnosticExportLauncher.launch("trend2-next-diagnostics.json") },
                    onClear = {
                        browserLogs = emptyList()
                        saveBrowserLog(context, emptyList(), null)
                        scannerDiagnosticLogs = emptyList()
                        clearScannerDiagnosticLogs(context)
                    },
                    onDismiss = { showAppStepsSheet = false }
                )
            }
        }
        if (showPairing) {
            ModalBottomSheet(onDismissRequest = { showPairing = false }, containerColor = Panel) {
                PairingSheet(serverBase = serverBase, tokenExists = !deviceToken.isNullOrBlank(), busy = pairingBusy, statusMessage = pairingMessage, onPair = { base, code ->
                    pairingBusy = true
                    pairingMessage = "جارٍ إقران الجهاز ومزامنة ملفات المتاجر…"
                    scope.launch {
                        syncMessage = "جارٍ إقران الجهاز…"
                        try {
                            val normalizedBase = validateApiBase(base)
                            withContext(Dispatchers.IO) { checkWorkerHealth(normalizedBase) }
                            val token = withContext(Dispatchers.IO) { enrollDevice(normalizedBase, code) }
                            // Pair codes are single-use. Persist the device token before catalogue or link sync.
                            check(DeviceTokenVault(context).save(token)) { "DEVICE_TOKEN_SAVE_FAILED" }
                            pairingSyncToken = token
                            check(context.getSharedPreferences("trend2_server", 0).edit().putString("base", normalizedBase).commit()) {
                                "SERVER_BASE_SAVE_FAILED"
                            }
                            serverBase = normalizedBase
                            deviceToken = token
                            ScanOutboxScheduler.enqueueNow(context)
                            BackgroundSearchScheduler.ensureCommandPolling(context)
                            pairingMessage = "تم إقران الجهاز. جارٍ مزامنة المتاجر والروابط المحلية…"
                            try {
                                val remote = withContext(Dispatchers.IO) { fetchRemoteStores(normalizedBase, token) }
                                val synced = withContext(Dispatchers.IO) { syncPendingStoreProfiles(context, normalizedBase, token, remote) }
                                val linkFailures = withContext(Dispatchers.IO) {
                                    var failed = 0
                                    synced.profiles.forEach { profile ->
                                        try { syncLocalSavedLinks(context, normalizedBase, token, profile) } catch (_: Exception) { failed++ }
                                    }
                                    syncPendingScanBatches(context, normalizedBase, token, 2)
                                    failed
                                }
                                if (selectedPanelTab == "offers") {
                                    runCatching {
                                        val cutoff = if (personalProductsMode == "new") ensureNewProductEpoch() else 0L
                                        remoteListings = loadAllStorePersonalListings(
                                            context, synced.profiles, personalProductsMode, cutoff, normalizedBase, token
                                        )
                                    }.onFailure {
                                        productLibraryMessage = "تم إقران الجهاز؛ تعذر تحديث بعض قوائم المنتجات."
                                    }
                                }
                                stores = synced.profiles
                                remoteLinks = withContext(Dispatchers.IO) { localFirstStore.listLinks(selectedStoreId) }
                                syncConflictIds = synced.conflicts
                                val incomplete = synced.failedCount + linkFailures
                                syncMessage = when {
                                    synced.conflicts.isNotEmpty() -> "تم الربط؛ توجد ${synced.conflicts.size} تعارضات تحتاج اختيارًا صريحًا"
                                    incomplete == 0 -> "تم ربط الجهاز ومزامنة المتاجر والروابط"
                                    else -> "تم الإقران؛ بقيت ${incomplete} عمليات مزامنة لإعادة المحاولة"
                                }
                                pairingMessage = syncMessage
                                showPairing = incomplete > 0 || synced.conflicts.isNotEmpty()
                            } catch (syncError: Exception) {
                                syncMessage = "الجهاز مقترن ومحفوظ؛ تعذرت مزامنة بيانات الخادم مؤقتًا."
                                pairingMessage = "تم الإقران بنجاح، لكن تعذرت المزامنة: " + (syncError.message ?: "خطأ اتصال") +
                                    ". لا تعِد استخدام رمز الاقتران؛ اضغط إعادة المزامنة."
                                showPairing = true
                            }
                        } catch (error: Exception) {
                            pairingMessage = "فشل الاقتران أو مزامنة المتاجر: " + (error.message ?: "خطأ اتصال")
                            syncMessage = pairingMessage
                        } finally { pairingBusy = false }
                    }
                }, onRetrySync = { base ->
                    pairingBusy = true
                    scope.launch {
                        try {
                            val normalizedBase = validateApiBase(base)
                            val token = deviceToken ?: DeviceTokenVault(context).load() ?: error("الجهاز غير مقترن.")
                            require(normalizedBase == serverBase) { "عنوان الخادم مختلف عن الخادم المقترن." }
                            checkWorkerHealth(normalizedBase)
                            val remote = withContext(Dispatchers.IO) { fetchRemoteStores(normalizedBase, token) }
                            val synced = withContext(Dispatchers.IO) { syncPendingStoreProfiles(context, normalizedBase, token, remote) }
                            val linkFailures = withContext(Dispatchers.IO) {
                                var failed = 0
                                synced.profiles.forEach { profile ->
                                    try { syncLocalSavedLinks(context, normalizedBase, token, profile) } catch (_: Exception) { failed++ }
                                }
                                syncPendingScanBatches(context, normalizedBase, token, 10)
                                failed
                            }
                            if (selectedPanelTab == "offers") {
                                runCatching {
                                    val cutoff = if (personalProductsMode == "new") ensureNewProductEpoch() else 0L
                                    remoteListings = loadAllStorePersonalListings(
                                        context, synced.profiles, personalProductsMode, cutoff, normalizedBase, token
                                    )
                                }.onFailure {
                                    productLibraryMessage = "تمت مزامنة المتاجر؛ تعذر تحديث بعض قوائم المنتجات."
                                }
                            }
                            stores = synced.profiles
                            syncConflictIds = synced.conflicts
                            remoteLinks = withContext(Dispatchers.IO) { localFirstStore.listLinks(selectedStoreId) }
                            val failed = synced.failedCount + linkFailures
                            syncMessage = if (failed == 0 && synced.conflicts.isEmpty()) "اكتملت مزامنة الجهاز والمتاجر والروابط." else
                                "الجهاز مقترن؛ بقيت عمليات أو تعارضات للمراجعة: " + (failed + synced.conflicts.size)
                            pairingMessage = syncMessage
                            if (failed == 0 && synced.conflicts.isEmpty()) showPairing = false
                        } catch (error: Exception) {
                            pairingMessage = "الجهاز ما زال مقترنًا؛ فشلت إعادة المزامنة فقط: " + (error.message ?: "خطأ")
                            syncMessage = pairingMessage
                        } finally { pairingBusy = false }
                    }
                }, onUnpair = {
                    DeviceTokenVault(context).clear(); pairingSyncToken = ""; deviceToken = null; syncMessage = "تم فصل جلسة الجهاز محليًا"; pairingMessage = syncMessage; showPairing = false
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


private fun desktopViewportScript(): String = """
    (function(){
      try {
        var content='width=1280, initial-scale='+Math.max(0.2,Math.min(1,(window.screen&&window.screen.width?window.screen.width:393)/1280))+', minimum-scale=0.2, maximum-scale=5, user-scalable=yes';
        function apply(){
          var head=document.head||document.getElementsByTagName('head')[0]; if(!head)return;
          var meta=head.querySelector('meta[name=viewport]');
          if(!meta){meta=document.createElement('meta');meta.name='viewport';head.appendChild(meta);}
          if(meta.getAttribute('content')!==content)meta.setAttribute('content',content);
        }
        apply();
        if(!window.__trend2NextViewportObserver && document.head && window.MutationObserver){
          window.__trend2NextViewportObserver=new MutationObserver(apply);
          window.__trend2NextViewportObserver.observe(document.head,{childList:true,subtree:true,attributes:true,attributeFilter:['content','name']});
        }
      } catch(e) {}
    })();
""".trimIndent()

private fun pageDisplayScript(pageZoomPercent: Float, cardScalePercent: Float): String {
    val pageZoom = (pageZoomPercent.coerceIn(50f, 200f) / 100f).toString()
    val cardZoom = (cardScalePercent.coerceIn(80f, 140f) / 100f).toString()
    return """
        (function () {
          try {
            document.documentElement.style.zoom = '$pageZoom';
            var styleId = 'trend2-next-card-scale';
            var style = document.getElementById(styleId);
            if (!style) {
              style = document.createElement('style');
              style.id = styleId;
              (document.head || document.documentElement).appendChild(style);
            }
            style.textContent = '.p-card-wrppr,.product-card,.product-card-wrapper,.prdct-cntnr-wrppr{zoom:$cardZoom !important;}';
            if (window.__trend2CardScaleObserver) window.__trend2CardScaleObserver.disconnect();
            var selectors = '.p-card-wrppr,.product-card,.product-card-wrapper,.prdct-cntnr-wrppr';
            var applyCardZoom = function (root) {
              if (!root || root.nodeType !== 1) return;
              if (root.matches && root.matches(selectors)) root.style.zoom = '$cardZoom';
              if (root.querySelectorAll) root.querySelectorAll(selectors).forEach(function (node) { node.style.zoom = '$cardZoom'; });
            };
            document.querySelectorAll(selectors).forEach(function (node) { node.style.zoom = '$cardZoom'; });
            window.__trend2CardScaleObserver = new MutationObserver(function (records) {
              records.forEach(function (record) {
                record.addedNodes.forEach(applyCardZoom);
              });
            });
            window.__trend2CardScaleObserver.observe(document.documentElement, { childList: true, subtree: true });
          } catch (error) {}
        })();
    """.trimIndent()
}

private fun desktopUserAgent(context: Context): String {
    val defaultAgent = WebSettings.getDefaultUserAgent(context)
    val chromeVersion = Regex("Chrome/([0-9.]+)").find(defaultAgent)?.groupValues?.getOrNull(1) ?: "120.0.0.0"
    return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromeVersion Safari/537.36"
}

private fun shouldIgnoreExpectedWebViewNoise(message: String): Boolean {
    val normalized = message.lowercase(java.util.Locale.ROOT)
    // Trend2 intentionally blocks retailer page images in WebView. The site's
    // preload warnings are expected side effects of that explicit performance policy.
    if (normalized.contains("a preload for") &&
        normalized.contains("not used because image loading is disabled")) return true
    if (normalized.contains("was preloaded using link preload but not used within a few seconds") &&
        normalized.contains("cdn.dsmcdn.com") &&
        (Regex("""\.(svg|png|jpe?g|webp|avif)(?:[?\s]|$)""", RegexOption.IGNORE_CASE).containsMatchIn(message) ||
            normalized.contains("/mnresize/"))) return true
    // Trendyol's Turkish ICU message falls back to simple interpolation; this is
    // a retailer localization warning, not an Android scanner failure.
    if (normalized.contains("[i18n] icu format failed") &&
        normalized.contains("falling back to simple interpolation")) return true
    return false
}

private fun isNonCriticalRetailerConsoleLine(value: String): Boolean {
    val normalized = value.lowercase(java.util.Locale.ROOT)
    return normalized.contains("withkbt") || normalized.contains("getkbt") ||
        normalized.contains("props of sd-basket-highlight fragment is not present") ||
        normalized.contains("props of web-navigation-account-menu fragment is not present") ||
        normalized.contains("[puzzle] dependency ty-react1926 not found") ||
        normalized.contains("[puzzle] dependency ty-sf-common-legacy not found") ||
        normalized.contains("[meta pixel] - invalid parameter format for currency")
}

private class BrowserConsoleDeduper(
    private val suppressionWindowMs: Long = 60_000L,
    private val maxEntries: Int = 256
) {
    private data class Entry(var lastLoggedAt: Long, var suppressed: Int)
    private val entries = LinkedHashMap<String, Entry>()

    @Synchronized
    fun next(level: String, message: String, source: String, line: Int, nowMs: Long = System.currentTimeMillis()): String? {
        val safeMessage = message.replace(Regex("\\s+"), " ").trim().take(400)
        val safeSource = source.take(180)
        val key = "$level|$safeSource|$line|$safeMessage"
        val prior = entries[key]
        if (prior != null && nowMs - prior.lastLoggedAt in 0..suppressionWindowMs) {
            prior.suppressed += 1
            return null
        }
        val repeats = prior?.suppressed ?: 0
        entries[key] = Entry(nowMs, 0)
        while (entries.size > maxEntries) entries.remove(entries.keys.first())
        val repeatNote = if (repeats > 0) " · تكرر $repeats مرة منذ التسجيل السابق" else ""
        return "WebView $level: $safeMessage$repeatNote · $safeSource:$line"
    }
}

private fun safeHostLabel(url: String): String = try {
    URI(url).host?.lowercase() ?: "صفحة"
} catch (_: Exception) { "صفحة" }

private fun loadBrowserLogs(context: Context): List<String> = try {
    val raw = context.getSharedPreferences("trend2_browser_state", 0).getString("browser_events", "[]") ?: "[]"
    val array = org.json.JSONArray(raw)
    (0 until array.length()).mapNotNull { array.optString(it).takeIf { value -> value.isNotBlank() } }
        .filterNot(::shouldIgnoreExpectedWebViewNoise)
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

private fun loadScannerDiagnosticLogs(context: Context): List<String> = try {
    val raw = context.getSharedPreferences("trend2_browser_state", 0)
        .getString("scanner_diagnostic_events", "[]") ?: "[]"
    val array = org.json.JSONArray(raw)
    (0 until array.length()).mapNotNull { array.optString(it).takeIf { value -> value.isNotBlank() } }.takeLast(300)
} catch (_: Exception) { emptyList() }

private fun saveScannerDiagnosticLog(
    context: Context,
    current: List<String>,
    event: JSONObject,
    pageUrl: String
): List<String> {
    val row = JSONObject(event.toString())
    val timestamp = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", java.util.Locale.US)
        .format(java.util.Date())
    row.put("recordedAt", timestamp)
    row.put("pageUrl", pageUrl.take(500))
    val encoded = row.toString()
    val next = (current + encoded).takeLast(300).toMutableList()
    var totalChars = next.sumOf { it.length }
    while (next.isNotEmpty() && totalChars > 480_000) {
        totalChars -= next.removeAt(0).length
    }
    context.getSharedPreferences("trend2_browser_state", 0).edit()
        .putString("scanner_diagnostic_events", org.json.JSONArray(next).toString())
        .apply()
    return next
}

private fun clearScannerDiagnosticLogs(context: Context) {
    context.getSharedPreferences("trend2_browser_state", 0).edit()
        .putString("scanner_diagnostic_events", "[]")
        .apply()
}

private fun loadImageLoadDiagnostics(context: Context): List<String> = try {
    val raw = context.getSharedPreferences("trend2_browser_state", 0)
        .getString("image_load_diagnostics", "[]") ?: "[]"
    val array = org.json.JSONArray(raw)
    (0 until array.length()).mapNotNull { array.optString(it).takeIf { value -> value.isNotBlank() } }.takeLast(200)
} catch (_: Exception) { emptyList() }

private fun saveImageLoadDiagnostic(context: Context, current: List<String>, detail: String): List<String> {
    val timestamp = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", java.util.Locale.US)
        .format(java.util.Date())
    val next = (current + "$timestamp · $detail").takeLast(200)
    context.getSharedPreferences("trend2_browser_state", 0).edit()
        .putString("image_load_diagnostics", org.json.JSONArray(next).toString())
        .apply()
    return next
}

private fun clearImageLoadDiagnostics(context: Context) {
    context.getSharedPreferences("trend2_browser_state", 0).edit()
        .putString("image_load_diagnostics", "[]")
        .apply()
}

private fun buildDiagnosticExport(
    context: Context,
    browserLogs: List<String>,
    scannerEvents: List<String>,
    pageUrl: String,
    imageLoadEvents: List<String> = emptyList()
): String {
    val generatedAt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", java.util.Locale.US)
        .format(java.util.Date())
    val structuredEvents = org.json.JSONArray()
    scannerEvents.forEach { raw ->
        val row = runCatching { JSONObject(raw) }.getOrElse { JSONObject().put("raw", raw) }
        structuredEvents.put(row)
    }
    val packageInfo = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
    val versionCode = packageInfo?.let {
        if (android.os.Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong()
    } ?: 0L
    return JSONObject()
        .put("format", "trend2-next-diagnostics")
        .put("schemaVersion", 1)
        .put("generatedAt", generatedAt)
        .put("appPackage", "com.trend2.app")
        .put("appVersionName", packageInfo?.versionName.orEmpty())
        .put("appVersionCode", versionCode)
        .put("pageUrl", pageUrl.take(500))
        .put("browserApplicationEvents", org.json.JSONArray(browserLogs.filterNot(::shouldIgnoreExpectedWebViewNoise)))
        .put("scannerEvents", structuredEvents)
        .put("imageLoadDiagnostics", org.json.JSONArray(imageLoadEvents))
        .toString(2)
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

private fun isDiagnosticErrorLine(value: String): Boolean {
    if (isNonCriticalRetailerConsoleLine(value)) return false
    val normalized = value.lowercase(java.util.Locale.ROOT)
    return listOf("error", "fatal", "exception", "failed", "failure", "timeout", "timed out",
        "تعذر", "فشل", "خطأ", "مرفوض", "رفض", "not_found", "not found", "invalid", "denied", "crash")
        .any { normalized.contains(it) }
}

private fun isScannerDiagnosticError(raw: String): Boolean {
    val event = runCatching { JSONObject(raw) }.getOrNull() ?: return isDiagnosticErrorLine(raw)
    val severity = event.optString("severity").lowercase(java.util.Locale.ROOT)
    return severity in setOf("error", "fatal", "critical") ||
        isDiagnosticErrorLine(event.optString("eventType")) ||
        isDiagnosticErrorLine(event.optString("message")) ||
        isDiagnosticErrorLine(event.optString("reason")) ||
        isDiagnosticErrorLine(event.optJSONObject("details")?.toString().orEmpty())
}

private fun diagnosticErrorCount(logs: List<String>, scannerEvents: List<String>): Int =
    logs.count(::isDiagnosticErrorLine) + scannerEvents.count(::isScannerDiagnosticError)

@Composable
private fun BrowserLogsSheet(
    mode: String,
    logs: List<String>,
    scannerEvents: List<String>,
    onCopy: () -> Unit,
    onExport: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val showingErrors = mode == "errors"
    val externalRetailerNotes = logs.filter(::isNonCriticalRetailerConsoleLine)
        .filterNot(::shouldIgnoreExpectedWebViewNoise)
    val visibleLogs = logs.filter {
        !isNonCriticalRetailerConsoleLine(it) && !shouldIgnoreExpectedWebViewNoise(it) &&
            isDiagnosticErrorLine(it) == showingErrors
    }
    val visibleScannerEvents = scannerEvents.filter { isScannerDiagnosticError(it) == showingErrors }
    Column(
        Modifier.fillMaxWidth().heightIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(if (showingErrors) "سجل الأخطاء" else "خطوات التطبيق", color = Color.White,
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(
            if (showingErrors)
                "يعرض هذا القسم الأخطاء والاستثناءات وفشل الطلبات فقط. خطوات التشغيل العادية موجودة في شاشة «خطوات التطبيق»."
            else
                "يعرض هذا القسم تسلسل التشغيل العادي: بدء الفحص، التمرير، إعادة المحاولة، قراءة البطاقات وحفظ النتائج. الأخطاء موجودة في شاشة مستقلة.",
            color = Muted, style = MaterialTheme.typography.bodySmall
        )
        Text("أحداث المتصفح والتطبيق: " + visibleLogs.size + " · أحداث الماسح: " + visibleScannerEvents.size +
            (if (showingErrors) " · ملاحظات Trendyol غير الحرجة: " + externalRetailerNotes.size else ""),
            color = Orange, style = MaterialTheme.typography.labelSmall)
        if (showingErrors && externalRetailerNotes.isNotEmpty()) {
            Text("ملاحظات من خدمات Trendyol الخارجية (ليست أعطالًا في محرك Trend2)", color = Color(0xFF93C5FD), fontWeight = FontWeight.Bold)
            Text("تتضمن خدمات قياس/تتبّع ومكوّنات اختيارية قد لا تكون متاحة لكل صفحة. تبقى منفصلة عن أخطاء تحميل الصفحة أو استخراج المنتجات.",
                color = Muted, style = MaterialTheme.typography.labelSmall)
            externalRetailerNotes.distinct().takeLast(12).forEach { line ->
                Text(line, color = Muted, style = MaterialTheme.typography.labelSmall)
                HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = onCopy, modifier = Modifier.weight(1f)) { Text("نسخ التقرير الكامل") }
            OutlinedButton(onClick = onExport, modifier = Modifier.weight(1f)) { Text("تحميل JSON") }
        }
        Text(if (showingErrors) "أخطاء التطبيق والمتصفح" else "خطوات التطبيق والمتصفح",
            color = Color.White, fontWeight = FontWeight.Bold)
        if (visibleLogs.isEmpty()) Text(
            if (showingErrors) "لا توجد أخطاء مسجلة." else "لا توجد خطوات تطبيق مسجلة.",
            color = Muted, style = MaterialTheme.typography.bodySmall)
        visibleLogs.asReversed().take(80).forEach { line ->
            Text(line, color = Color.White, style = MaterialTheme.typography.bodySmall)
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
        }
        Text(if (showingErrors) "أخطاء الماسح" else "خطوات الماسح",
            color = Color.White, fontWeight = FontWeight.Bold)
        if (visibleScannerEvents.isEmpty()) Text(
            if (showingErrors) "لا توجد أخطاء ماسح مسجلة." else "لا توجد خطوات ماسح مسجلة بعد.",
            color = Muted, style = MaterialTheme.typography.bodySmall)
        visibleScannerEvents.asReversed().take(120).forEach { raw ->
            val formatted = runCatching { JSONObject(raw).toString(2) }.getOrDefault(raw)
            Text(formatted, color = Color.White, style = MaterialTheme.typography.labelSmall)
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
        }
        Text("النسخ والتنزيل يتضمنان التقرير الكامل، حتى العناصر غير الظاهرة في هذه الشاشة.",
            color = Muted, style = MaterialTheme.typography.labelSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onClear, modifier = Modifier.weight(1f)) { Text("مسح جميع السجلات") }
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
        store.settingsFields.filter(::visible).filter { it.key != "imageAfterMatch" }.forEach { field ->
            val value = settings.opt(field.key)
            when (field.type) {
                "boolean" -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(field.label, color = Color.White, modifier = Modifier.weight(1f))
                    Switch(checked = settings.optBoolean(field.key, false), onCheckedChange = { next -> update(field.key, next) })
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
        if (store.readiness != "SCAN_READY") Text("يمكن حفظ تفعيل المتجر كإعداد. بدء الفحص الآلي يظل محجوبًا حتى اعتماد مصدر البيانات والمحرك والمسارات والاختبارات.", color = Orange, style = MaterialTheme.typography.bodySmall)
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

internal fun apiRequest(base: String, path: String, method: String, token: String? = null, body: JSONObject? = null, ifMatch: Int? = null): JSONObject {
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
        if (code !in 200..299) throw IllegalStateException("HTTP_$code:" + json.optString("error", "API_ERROR"))
        return json
    } finally { connection.disconnect() }
}


private fun syncLocalSavedLinks(
    context: Context,
    base: String,
    token: String,
    profile: StoreProfile
) {
    val local = LocalFirstStore(context)
    val all = local.listAllLinks(profile.id)
    val allowedHosts = profile.origins.mapNotNull { origin ->
        try { URI(origin).host?.lowercase() } catch (_: Exception) { null }
    }.toSet()
    var orderChanged = false
    all.forEach { row ->
        val localId = row.optString("localId")
        val remoteId = row.optString("remoteId")
        val state = row.optString("syncState")
        when {
            state == "pending_delete" -> {
                if (remoteId.isBlank()) local.removeDeletedLink(profile.id, localId)
                else {
                    apiRequest(base, "/api/v1/links/" + remoteId, "DELETE", token)
                    local.removeDeletedLink(profile.id, localId)
                }
            }
            remoteId.isBlank() -> {
                val safeUrl = SearchUrlPolicy.validate(profile.id, row.optString("url"), allowedHosts)
                val result = apiRequest(base, "/api/v1/stores/" + profile.id + "/links", "POST", token,
                    JSONObject().put("url", safeUrl).put("label", row.optString("label")))
                val id = result.optJSONObject("link")?.optString("linkId").orEmpty()
                require(id.isNotBlank()) { "REMOTE_LINK_ID_MISSING" }
                local.markLinkSynced(profile.id, localId, id)
            }
            state == "pending_update" -> {
                apiRequest(base, "/api/v1/links/" + remoteId, "PATCH", token,
                    JSONObject().put("enabled", row.optBoolean("enabled", true)))
                local.markLinkSynced(profile.id, localId, remoteId)
            }
            state == "pending_order" -> orderChanged = true
        }
    }
    if (orderChanged) {
        val ordered = local.listAllLinks(profile.id).filter { it.optString("syncState") != "pending_delete" }
        if (ordered.all { it.optString("remoteId").isNotBlank() }) {
            val ids = org.json.JSONArray(ordered.map { it.optString("remoteId") })
            apiRequest(base, "/api/v1/stores/" + profile.id + "/links/order", "PUT", token, JSONObject().put("linkIds", ids))
            ordered.forEach { local.markLinkSynced(profile.id, it.optString("localId"), it.optString("remoteId")) }
        }
    }
    val remote = fetchRemoteLinks(base, token, profile.id)
    local.mergeRemoteLinks(profile.id, remote)
}



private fun mergeLocalPendingListings(
    remote: List<JSONObject>,
    localPending: List<JSONObject>
): List<JSONObject> {
    fun identity(item: JSONObject): String {
        item.optString("listingKey").takeIf { it.isNotBlank() }?.let { return it }
        return listOf(item.optString("storeId"), item.optString("listingId"), item.optString("sellerKey"),
            item.optString("variantKey"), item.optString("condition").ifBlank { item.optString("conditionKey") },
            item.optString("currency"), item.optString("priceBasis")).joinToString("|")
    }
    fun observedAt(item: JSONObject): Long {
        val raw = item.optString("latestObservedAt").ifBlank {
            item.optString("lastSeenAt").ifBlank { item.optString("firstSeenAt").ifBlank {
                item.optString("personalFirstSeenAt").ifBlank { item.optString("discoveredAt") }
            } }
        }
        return runCatching { java.time.Instant.parse(raw).toEpochMilli() }.getOrElse { raw.toLongOrNull() ?: 0L }
    }
    fun missingIncoming(field: String, value: Any?, existing: Any?): Boolean {
        // Preserve server-only alert-cycle fields when an offline Room row has no server state.
        val serverOnlyAlertFields = setOf(
            "latestAlertCycleNumber", "latestAlertAt", "latestAlertType",
            "alertCycleNumber", "alertCyclePhase", "latestAlertCyclePhase"
        )
        if (field in serverOnlyAlertFields) {
            if (value == null || value == JSONObject.NULL) return existing != null && existing != JSONObject.NULL
            if (value is String && value.isBlank()) return existing != null && existing != JSONObject.NULL &&
                !(existing is String && existing.isBlank())
            if (value is Number && value.toDouble() <= 0.0)
                return existing is Number && existing.toDouble() > 0.0
        }
        if (value == null || value == JSONObject.NULL) return existing != null && existing != JSONObject.NULL
        if (value is String && value.isBlank()) return existing != null && existing != JSONObject.NULL &&
            !(existing is String && existing.isBlank())
        val priceFields = setOf("latestPriceMinor","currentPriceMinor","previousPriceMinor","referencePriceMinor",
            "discountPercent","advertisedDiscountPercent","calculatedDiscountPercent")
        if (value is Number && field in priceFields && value.toDouble() <= 0.0)
            return existing is Number && existing.toDouble() > 0.0
        return false
    }
    val merged = linkedMapOf<String, JSONObject>()
    (remote + localPending).forEach { item ->
        val key = identity(item)
        if (key.isNotBlank() && key != "||||||") {
            val previous = merged[key]
            if (previous == null) merged[key] = JSONObject(item.toString())
            else {
                val newer = if (observedAt(item) >= observedAt(previous)) item else previous
                val older = if (newer === item) previous else item
                merged[key] = JSONObject(older.toString()).apply {
                    val keys = newer.keys()
                    while (keys.hasNext()) {
                        val field = keys.next()
                        val incoming = newer.opt(field)
                        if (!missingIncoming(field, incoming, opt(field))) put(field, incoming)
                    }
                }
            }
        }
    }
    return merged.values.sortedWith(compareByDescending<JSONObject> { observedAt(it) }.thenBy { identity(it) })
}

internal fun mergePersonalProductSources(
    cachedRows: List<JSONObject>,
    serverRows: List<JSONObject>,
    localRows: List<JSONObject>
): List<JSONObject> = mergeLocalPendingListings(
    mergeLocalPendingListings(cachedRows, serverRows),
    localRows
)

private suspend fun loadLocalPendingListings(context: Context, storeId: String, offset: Int = 0): List<JSONObject> =
    LocalFirstStore(context).localProducts(storeId, limit = 100, offset = offset)


private suspend fun loadAllStorePersonalListings(
    context: Context,
    stores: List<StoreProfile>,
    mode: String,
    cutoffEpochMillis: Long = 0L,
    serverBase: String = "",
    deviceToken: String? = null
): List<JSONObject> {
    val safeMode = mode.takeIf { it in setOf("active", "new", "favorites", "all", "archived") } ?: "active"
    val status = when (safeMode) {
        "archived" -> "archived"
        "all" -> "all"
        else -> "active"
    }
    val discoveredAfter = cutoffEpochMillis.takeIf { safeMode == "new" && it > 0L }
        ?.let { java.time.Instant.ofEpochMilli(it).toString() }
    val allRows = mutableListOf<JSONObject>()

    stores.distinctBy { it.id }.forEach { store ->
        val storeId = store.id
        if (storeId.isBlank()) return@forEach
        val cacheModes = if (safeMode == "new") listOf("new", "active") else listOf(safeMode)
        val cachedRows = withContext(Dispatchers.IO) {
            cacheModes.flatMap { cacheMode -> loadPersonalProductsCache(context, storeId, cacheMode) }
        }
        // Drain all local Room pages; do not stop at the first 100 rows.
        val localRows = mutableListOf<JSONObject>()
        var localOffset = 0
        while (true) {
            val localPage = withContext(Dispatchers.IO) { loadLocalPendingListings(context, storeId, localOffset) }
            localRows += localPage
            if (localPage.size < 100) break
            localOffset += localPage.size
        }

        // Drain all Worker pages per store, guarding against a repeated cursor.
        val serverRows = mutableListOf<JSONObject>()
        if (serverBase.isNotBlank() && !deviceToken.isNullOrBlank()) {
            runCatching {
                var cursor: String? = null
                val seenCursors = mutableSetOf<String>()
                do {
                    val page = withContext(Dispatchers.IO) {
                        fetchPersonalListingsPage(
                            serverBase, deviceToken, storeId, status,
                            safeMode == "favorites", cursor = cursor, discoveredAfter = discoveredAfter
                        )
                    }
                    serverRows += page.rows
                    cursor = page.nextCursor
                    if (!cursor.isNullOrBlank() && !seenCursors.add(cursor)) break
                } while (!cursor.isNullOrBlank())
            }
        }

        val merged = mergePersonalProductSources(cachedRows, serverRows, localRows).map { row ->
            if (row.optString("storeId").isBlank()) row.put("storeId", storeId)
            row
        }
        val visibleRows = if (safeMode == "new") filterNewPersonalProducts(merged, cutoffEpochMillis) else merged
        withContext(Dispatchers.IO) {
            // Local-only retailer rows already live in Room; do not reclassify them as server-synced cache rows.
            savePersonalProductsCache(context, storeId, safeMode, visibleRows.filterNot { it.optBoolean("localOnly", false) })
        }
        allRows += visibleRows
    }

    return mergePersonalProductSources(emptyList(), allRows, emptyList())
}

private suspend fun syncPendingScanBatches(context: Context, base: String, token: String, limit: Int = 2): Int {
    val local = LocalFirstStore(context)
    var synced = 0
    for (row in local.pendingBatches(limit)) {
        val id = row.optString("batchId")
        val payload = row.optJSONObject("payload")
        if (row.optBoolean("payloadMalformed", false) || payload == null) {
            local.quarantineBatch(id, "LOCAL_OUTBOX_PAYLOAD_INVALID")
            continue
        }
        try {
            val result = apiRequest(base, "/api/v1/scans/trendyol/batches", "POST", token, payload)
            val rejected = result.optJSONArray("rejected")?.length() ?: 0
            if (rejected > 0) local.markBatchRejected(id, result)
            else if (local.markBatchSynced(id)) synced++
        } catch (error: Exception) {
            val message = error.message ?: "SCAN_BATCH_SYNC_FAILED"
            local.recordBatchFailure(id, message)
            if (isPermanentOutboxError(message)) local.quarantineBatch(id, message)
        }
    }
    return synced
}

private fun fetchRemoteLinks(base: String, token: String, storeId: String): List<JSONObject> {
    val response = apiRequest(base, "/api/v1/stores/$storeId/links", "GET", token)
    val array = response.optJSONArray("links") ?: return emptyList()
    return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
}

private fun fetchRemoteListings(base: String, token: String, storeId: String): List<JSONObject> {
    val encodedStore = java.net.URLEncoder.encode(storeId, "UTF-8")
    val response = apiRequest(base, "/api/v1/listings?storeId=$encodedStore&limit=100", "GET", token)
    val array = response.optJSONArray("listings") ?: return emptyList()
    return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
}

private fun fetchPersonalListingsPage(
    base: String,
    token: String,
    storeId: String,
    status: String,
    favorite: Boolean,
    cursor: String? = null,
    discoveredAfter: String? = null
): PersonalListingsPage {
    val encodedStore = java.net.URLEncoder.encode(storeId, "UTF-8")
    val safeStatus = if (status in setOf("active", "archived", "all")) status else "active"
    val suffix = (if (favorite) "&favorite=true" else "") +
        (if (cursor.isNullOrBlank()) "" else "&cursor=" + java.net.URLEncoder.encode(cursor, "UTF-8")) +
        (if (discoveredAfter.isNullOrBlank()) "" else "&discoveredAfter=" + java.net.URLEncoder.encode(discoveredAfter, "UTF-8"))
    val response = apiRequest(base, "/api/v1/my-products?storeId=$encodedStore&status=$safeStatus&limit=100$suffix", "GET", token)
    val array = response.optJSONArray("listings") ?: JSONArray()
    val rows = (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    val next = if (response.isNull("nextCursor")) null else response.optString("nextCursor").takeIf { it.isNotBlank() && it != "null" }
    return PersonalListingsPage(rows, next)
}

private fun fetchPersonalListings(
    base: String,
    token: String,
    storeId: String,
    status: String,
    favorite: Boolean,
    discoveredAfter: String? = null
): List<JSONObject> = fetchPersonalListingsPage(base, token, storeId, status, favorite, discoveredAfter = discoveredAfter).rows

private fun fetchPersonalPriceHistoryPage(base: String, token: String, listingKey: String, days: Int, cursor: String? = null): PersonalHistoryPage {
    val encodedKey = java.net.URLEncoder.encode(listingKey, "UTF-8").replace("+", "%20")
    val cursorSuffix = if (cursor.isNullOrBlank()) "" else "&cursor=" + java.net.URLEncoder.encode(cursor, "UTF-8")
    val response = apiRequest(base, "/api/v1/my-products/$encodedKey/history?days=${days.coerceIn(1,3650)}&limit=500$cursorSuffix", "GET", token)
    val array = response.optJSONArray("history") ?: JSONArray()
    val rows = (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    val next = if (response.isNull("nextCursor")) null else response.optString("nextCursor").takeIf { it.isNotBlank() && it != "null" }
    return PersonalHistoryPage(rows, next)
}

private fun updatePersonalListing(base: String, token: String, listingKey: String, patch: JSONObject): Boolean {
    val encodedKey = java.net.URLEncoder.encode(listingKey, "UTF-8").replace("+", "%20")
    return apiRequest(base, "/api/v1/my-products/$encodedKey", "PATCH", token, patch).optBoolean("ok", false)
}

private fun fetchDashboardSummary(base: String, token: String): JSONObject =
    apiRequest(base, "/api/v1/dashboard/summary", "GET", token)

private fun fetchServerEvents(base: String, token: String, limit: Int): List<JSONObject> {
    val safeLimit = limit.coerceIn(1, 200)
    val response = apiRequest(base, "/api/v1/events?limit=$safeLimit", "GET", token)
    val array = response.optJSONArray("events") ?: return emptyList()
    return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
}

private fun fetchRemoteDevicePreferences(base: String, token: String): JSONObject =
    apiRequest(base, "/api/v1/device/preferences", "GET", token).getJSONObject("devicePreferences")

private fun updateRemoteDevicePreferences(base: String, token: String, expectedRevision: Int, preferences: JSONObject): JSONObject {
    val body = JSONObject()
        .put("expectedRevision", expectedRevision)
        .put("preferences", preferences)
    return apiRequest(base, "/api/v1/device/preferences", "PUT", token, body)
}

private fun encryptBackupEnvelope(plaintext: String, password: String): String {
    val plainBytes = plaintext.toByteArray(Charsets.UTF_8)
    val payload = try { BackupCrypto.encrypt(plainBytes, password.toCharArray()) }
    finally { plainBytes.fill(0) }
    return JSONObject()
        .put("format", "trend2-next-encrypted-backup").put("version", 1)
        .put("kdf", "PBKDF2-SHA256").put("iterations", BackupCrypto.ITERATIONS)
        .put("cipher", "AES-256-GCM")
        .put("salt", Base64.encodeToString(payload.salt, Base64.NO_WRAP))
        .put("iv", Base64.encodeToString(payload.iv, Base64.NO_WRAP))
        .put("ciphertext", Base64.encodeToString(payload.ciphertext, Base64.NO_WRAP))
        .toString()
}


private const val MAX_BACKUP_PLAINTEXT_BYTES = 64 * 1024 * 1024
private const val MAX_LEGACY_BACKUP_ENVELOPE_BYTES = 96 * 1024 * 1024

private fun writeBackupJsonValue(writer: JsonWriter, value: Any?) {
    when (value) {
        null, JSONObject.NULL -> writer.nullValue()
        is JSONObject -> {
            writer.beginObject()
            val keys = value.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                writer.name(key)
                writeBackupJsonValue(writer, value.opt(key))
            }
            writer.endObject()
        }
        is JSONArray -> {
            writer.beginArray()
            for (index in 0 until value.length()) writeBackupJsonValue(writer, value.opt(index))
            writer.endArray()
        }
        is String -> writer.value(value)
        is Boolean -> writer.value(value)
        is Number -> writer.value(value)
        else -> writer.value(value.toString())
    }
}

private fun readBoundedBackupBytes(input: java.io.InputStream, maxBytes: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        require(total <= maxBytes) { "BACKUP_FILE_TOO_LARGE" }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}

private suspend fun decryptBackupFile(context: Context, uri: Uri, password: String): String =
    withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri) ?: error("BACKUP_FILE_UNAVAILABLE")
        BufferedInputStream(input).use { buffered ->
            buffered.mark(16)
            val prefix = ByteArray(8)
            val read = buffered.read(prefix)
            buffered.reset()
            if (read == prefix.size && BackupCrypto.isStreamingFormat(prefix)) {
                var plaintext: ByteArray? = null
                BackupCrypto.decryptStream(buffered, password.toCharArray()) { encrypted ->
                    GZIPInputStream(encrypted).use { compressed ->
                        plaintext = readBoundedBackupBytes(compressed, MAX_BACKUP_PLAINTEXT_BYTES)
                    }
                }
                val bytes = plaintext ?: error("BACKUP_STREAM_EMPTY")
                try {
                    String(bytes, Charsets.UTF_8).also { json ->
                        val root = JSONObject(json)
                        require(root.optString("format") == "trend2-next-backup" &&
                            root.optInt("schemaVersion", -1) == 2) { "BACKUP_DATA_INVALID" }
                    }
                } finally { bytes.fill(0) }
            } else {
                val envelopeBytes = readBoundedBackupBytes(buffered, MAX_LEGACY_BACKUP_ENVELOPE_BYTES)
                try {
                    decryptBackupEnvelope(String(envelopeBytes, Charsets.UTF_8), password)
                } finally { envelopeBytes.fill(0) }
            }
        }
    }

private fun decryptBackupEnvelope(envelopeText: String, password: String): String {
    require(envelopeText.toByteArray(Charsets.UTF_8).size <= MAX_LEGACY_BACKUP_ENVELOPE_BYTES) { "BACKUP_FILE_TOO_LARGE" }
    val envelope = JSONObject(envelopeText)
    require(envelope.optString("format") == "trend2-next-encrypted-backup" &&
        envelope.optInt("version", -1) == 1 &&
        envelope.optString("kdf") == "PBKDF2-SHA256" &&
        envelope.optInt("iterations", -1) == BackupCrypto.ITERATIONS &&
        envelope.optString("cipher") == "AES-256-GCM") { "BACKUP_ENVELOPE_INVALID" }
    val payload = BackupCiphertext(
        Base64.decode(envelope.getString("salt"), Base64.NO_WRAP),
        Base64.decode(envelope.getString("iv"), Base64.NO_WRAP),
        Base64.decode(envelope.getString("ciphertext"), Base64.NO_WRAP)
    )
    val plaintext = try { BackupCrypto.decrypt(payload, password.toCharArray()) }
    catch (_: Exception) { throw IllegalArgumentException("كلمة المرور غير صحيحة أو ملف النسخة تالف.") }
    try {
        val text = String(plaintext, Charsets.UTF_8)
        val backup = JSONObject(text)
        require(backup.optString("format") == "trend2-next-backup" && backup.optInt("schemaVersion", -1) == 1) { "BACKUP_DATA_INVALID" }
        return text
    } finally {
        plaintext.fill(0); payload.salt.fill(0); payload.iv.fill(0); payload.ciphertext.fill(0)
    }
}

private fun checkWorkerHealth(base: String): JSONObject {
    val health = apiRequest(base, "/health", "GET")
    require(health.optBoolean("databaseConfigured", false)) {
        "قاعدة D1 غير مرتبطة بالخادم (DATABASE_BINDING_MISSING). اربط DB وشغّل جميع migrations ثم أعد المحاولة."
    }
    return health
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

internal class DeviceTokenVault(private val context: Context) {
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
    fun save(token: String): Boolean {
        require(token.isNotBlank()) { "DEVICE_TOKEN_EMPTY" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, key())
        val tokenBytes = token.toByteArray(Charsets.UTF_8)
        val encrypted = try { cipher.doFinal(tokenBytes) } finally { tokenBytes.fill(0) }
        val combined = cipher.iv + encrypted
        return prefs.edit().putString("token", Base64.encodeToString(combined, Base64.NO_WRAP)).commit()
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
private fun PairingSheet(serverBase: String, tokenExists: Boolean, busy: Boolean, statusMessage: String, onPair: (String, String) -> Unit, onRetrySync: (String) -> Unit, onUnpair: () -> Unit) {
    var base by remember { mutableStateOf(serverBase) }
    var code by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("ربط Trend2 بالخادم", color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("افتح Telegram Mini App واضغط «إنشاء رمز اقتران»، ثم أدخل الرمز هنا. لا تضع أي Bot Token أو API Secret داخل التطبيق.", color = Muted, style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = base, onValueChange = { base = it }, modifier = Modifier.fillMaxWidth(), label = { Text("عنوان Worker API HTTPS") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        OutlinedTextField(value = code, onValueChange = { code = it.uppercase().filter { c -> c in "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" }.take(14) }, modifier = Modifier.fillMaxWidth(), label = { Text("رمز الاقتران") }, singleLine = true)
        Button(onClick = { onPair(base, code) }, enabled = base.isNotBlank() && code.length == 14 && !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "جارٍ الإقران والمزامنة…" else "إقران الجهاز ومزامنة المتاجر") }
        Text(statusMessage, color = if (statusMessage.startsWith("فشل") || statusMessage.startsWith("تعذر")) Orange else Muted, style = MaterialTheme.typography.bodySmall)
        if (tokenExists) {
            OutlinedButton(onClick = { onRetrySync(base) }, enabled = base.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "جارٍ إعادة المزامنة…" else "إعادة مزامنة المتاجر والروابط")
            }
            OutlinedButton(onClick = onUnpair, modifier = Modifier.fillMaxWidth()) { Text("فصل هذا الجهاز") }
        }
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
