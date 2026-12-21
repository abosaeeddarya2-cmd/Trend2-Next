package com.trend2.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.defaultWeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

private const val WIDGET_PREFS = "trend2_personal_products"
private const val WIDGET_PRODUCTS_KEY = "widget_products_json"

/** Save a small launcher snapshot, including locally discovered rows that are not synced yet. */
internal fun savePersonalWidgetSnapshot(context: Context, products: List<JSONObject>) {
    val snapshot = JSONArray()
    products.asSequence()
        .filter { it.optString("status", "active") == "active" }
        .mapNotNull { item ->
            val price = item.optLong("latestPriceMinor", item.optLong("currentPriceMinor", 0L))
            if (price <= 0L) return@mapNotNull null
            val previous = item.optLong("previousPriceMinor", -1L)
            val reference = item.optLong("referencePriceMinor", -1L)
            val oldPrice = when {
                previous > price -> previous
                reference > price -> reference
                else -> -1L
            }
            val direct = item.optDouble("discountPercent", -1.0)
            val calculated = item.optDouble("calculatedDiscountPercent", -1.0)
            val advertised = item.optDouble("advertisedDiscountPercent", -1.0)
            val discount = when {
                direct in 1.0..100.0 -> direct
                calculated in 1.0..100.0 -> calculated
                advertised in 1.0..100.0 -> advertised
                oldPrice > price -> (oldPrice - price).toDouble() * 100.0 / oldPrice
                else -> -1.0
            }
            JSONObject()
                .put("title", item.optString("title", "منتج"))
                .put("price", price)
                .put("currency", item.optString("currency", "TRY"))
                .put("discount", discount)
                .put("previousPrice", oldPrice)
                .put("imageUrl", item.optString("imageUrl"))
                .put("foundAt", item.optString("firstSeenAt", item.optString("discoveredAt")))
                .put("url", item.optString("url"))
                .put("observedAt", item.optString("latestObservedAt", item.optString("observedAt")))
        }
        .take(3)
        .forEach { snapshot.put(it) }
    context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        .edit().putString(WIDGET_PRODUCTS_KEY, snapshot.toString()).apply()
}

class Trend2ProductsWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val raw = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
            .getString(WIDGET_PRODUCTS_KEY, "[]") ?: "[]"
        val products = runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { array.optJSONObject(it) }
        }.getOrDefault(emptyList())
        val prepared: List<Pair<JSONObject, Bitmap?>> = withContext(Dispatchers.IO) {
            coroutineScope {
                products.map { item -> async { item to Trend2ProductImages.load(item.optString("imageUrl")) } }.awaitAll()
            }
        }

        provideContent {
            val currentContext = LocalContext.current
            Column(
                modifier = GlanceModifier.fillMaxSize()
                    .background(ColorProvider(ComposeColor(0xFF142237)))
                    .padding(10.dp),
                verticalAlignment = Alignment.Top,
                horizontalAlignment = Alignment.Start
            ) {
                Text("Trend2 · منتجاتي", style = TextStyle(
                    color = ColorProvider(ComposeColor.White), fontSize = 15.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.size(6.dp))
                if (prepared.isEmpty()) {
                    Text("لا توجد منتجات بعد. افتح التطبيق وابدأ الفحص.", style = TextStyle(
                        color = ColorProvider(ComposeColor(0xFFACB9C9)), fontSize = 12.sp))
                } else {
                    prepared.forEachIndexed { index, entry ->
                        val item = entry.first
                        val bitmap = entry.second
                        Row(
                            modifier = GlanceModifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (bitmap != null) {
                                Image(
                                    provider = ImageProvider(bitmap),
                                    contentDescription = "صورة ${item.optString("title", "المنتج")}",
                                    modifier = GlanceModifier.size(70.dp).padding(end = 8.dp)
                                )
                            } else {
                                Column(
                                    modifier = GlanceModifier.size(70.dp)
                                        .background(ColorProvider(ComposeColor(0xFF263B51)))
                                        .padding(5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text("صورة", style = TextStyle(color = ColorProvider(ComposeColor(0xFFACB9C9)), fontSize = 10.sp))
                                }
                            }
                            Column(modifier = GlanceModifier.defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                                Text(item.optString("title", "منتج").take(48), style = TextStyle(
                                    color = ColorProvider(ComposeColor.White), fontSize = 11.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                                val discount = item.optDouble("discount", -1.0)
                                if (discount in 1.0..100.0) {
                                    Text("🏷 خصم ${String.format(Locale.US, "%.0f", discount)}%", style = TextStyle(
                                        color = ColorProvider(ComposeColor(0xFF86EFAC)), fontSize = 13.sp, fontWeight = FontWeight.Bold))
                                }
                                val amount = item.optLong("price", 0L) / 100.0
                                val currency = if (item.optString("currency", "TRY") == "TRY") "₺" else item.optString("currency", "TRY")
                                Text(String.format(Locale.US, "الجديد %.2f %s", amount, currency), style = TextStyle(
                                    color = ColorProvider(ComposeColor.White), fontSize = 13.sp, fontWeight = FontWeight.Bold))
                                val previous = item.optLong("previousPrice", -1L)
                                if (previous > item.optLong("price", 0L)) {
                                    Text(String.format(Locale.US, "السابق %.2f %s", previous / 100.0, currency), style = TextStyle(
                                        color = ColorProvider(ComposeColor(0xFFACB9C9)), fontSize = 10.sp))
                                }
                            }
                        }
                        if (index < prepared.lastIndex) {
                            Spacer(GlanceModifier.fillMaxWidth().height(1.dp).background(ColorProvider(ComposeColor(0xFF34445A))))
                        }
                    }
                }
                Spacer(GlanceModifier.size(5.dp))
                Text(
                    "▶ بدء فحص الروابط المحفوظة",
                    modifier = GlanceModifier.fillMaxWidth()
                        .background(ColorProvider(ComposeColor(0xFFFF8A36)))
                        .clickable(androidx.glance.appwidget.action.actionStartActivity(
                            Trend2HomeActions.startSavedLinksIntent(currentContext)
                        ))
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    style = TextStyle(color = ColorProvider(ComposeColor(0xFF142237)), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                Spacer(GlanceModifier.size(4.dp))
                Text("اضغط لفتح منتجاتك", modifier = GlanceModifier.clickable(
                    androidx.glance.appwidget.action.actionStartActivity(Intent(currentContext, MainActivity::class.java))), style = TextStyle(
                    color = ColorProvider(ComposeColor(0xFFFF8A36)), fontSize = 10.sp, fontWeight = FontWeight.Bold))
            }
        }
    }
}

class Trend2ProductsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = Trend2ProductsWidget()
}

internal suspend fun refreshTrend2ProductsWidget(context: Context) {
    Trend2ProductsWidget().updateAll(context)
}
