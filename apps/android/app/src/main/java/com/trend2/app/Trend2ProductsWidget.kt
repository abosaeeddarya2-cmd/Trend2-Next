package com.trend2.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

private const val WIDGET_PREFS = "trend2_personal_products"
private const val WIDGET_PRODUCTS_KEY = "widget_products_json"

/** Cache only a small, already-confirmed snapshot for the Android launcher widget. */
internal fun savePersonalWidgetSnapshot(context: Context, products: List<JSONObject>) {
    val snapshot = JSONArray()
    products.asSequence()
        .filter { it.optString("status", "active") == "active" && it.optBoolean("latestConfirmed", false) && it.optLong("latestPriceMinor", 0L) > 0L }
        .take(3)
        .forEach { item ->
            snapshot.put(JSONObject()
                .put("title", item.optString("title", "منتج"))
                .put("price", item.optLong("latestPriceMinor"))
                .put("currency", item.optString("currency", "TRY"))
                .put("discount", item.optDouble("advertisedDiscountPercent", item.optDouble("calculatedDiscountPercent", -1.0)))
                .put("previousPrice", item.optLong("previousPriceMinor", -1L))
                .put("foundAt", item.optString("firstSeenAt"))
                .put("url", item.optString("url"))
                .put("observedAt", item.optString("latestObservedAt")))
        }
    context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        .edit().putString(WIDGET_PRODUCTS_KEY, snapshot.toString()).apply()
}

class Trend2ProductsWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val currentContext = LocalContext.current
            val raw = currentContext.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
                .getString(WIDGET_PRODUCTS_KEY, "[]") ?: "[]"
            val products = runCatching {
                val array = JSONArray(raw)
                (0 until array.length()).mapNotNull { array.optJSONObject(it) }
            }.getOrDefault(emptyList())

            Column(
                modifier = GlanceModifier.fillMaxSize()
                    .background(ColorProvider(ComposeColor(0xFF142237)))
                    .padding(12.dp),
                verticalAlignment = Alignment.Top,
                horizontalAlignment = Alignment.Start
            ) {
                Text("Trend2 · منتجاتي", style = TextStyle(
                    color = ColorProvider(ComposeColor.White), fontSize = 15.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.size(7.dp))
                if (products.isEmpty()) {
                    Text("لا توجد أسعار مؤكدة بعد. افتح التطبيق وحدّث منتجاتك.", style = TextStyle(
                        color = ColorProvider(ComposeColor(0xFFACB9C9)), fontSize = 12.sp))
                } else {
                    products.forEachIndexed { index, item ->
                        Column(modifier = GlanceModifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            Text(item.optString("title", "منتج").take(52), style = TextStyle(
                                color = ColorProvider(ComposeColor.White), fontSize = 12.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                            val date = item.optString("observedAt").replace('T', ' ').take(16)
                            val found = item.optString("foundAt").replace('T', ' ').take(10)
                            val previous = item.optLong("previousPrice", -1L)
                            val previousText = if (previous > 0L) String.format(java.util.Locale.US, "السابق %.2f ₺", previous / 100.0) else "لا يوجد سعر سابق"
                            val amount = item.optLong("price", 0L) / 100.0
                            val currency = item.optString("currency", "TRY")
                            val currencyLabel = if (currency == "TRY") "₺" else currency
                            Text(String.format(java.util.Locale.US, "الحالي %.2f %s", amount, currencyLabel), style = TextStyle(
                                color = ColorProvider(ComposeColor.White), fontSize = 13.sp, fontWeight = FontWeight.Bold))
                            Text(previousText, style = TextStyle(
                                color = ColorProvider(ComposeColor(0xFFACB9C9)), fontSize = 9.sp), maxLines = 1)
                            Text((if (found.isBlank()) "تاريخ الاكتشاف غير متاح" else "اكتُشف $found") +
                                (if (date.isBlank()) "" else " · آخر تحديث $date"), style = TextStyle(
                                color = ColorProvider(ComposeColor(0xFFACB9C9)), fontSize = 9.sp), maxLines = 1)
                            val discount = item.optDouble("discount", -1.0)
                            if (discount >= 1.0 && discount <= 100.0) Text("خصم ${discount.toInt()}%", style = TextStyle(
                                color = ColorProvider(ComposeColor(0xFF4ADE80)), fontSize = 10.sp))
                        }
                        if (index < products.lastIndex) Spacer(GlanceModifier.size(1.dp).background(ColorProvider(ComposeColor(0xFF34445A))))
                    }
                }
                Spacer(GlanceModifier.size(6.dp))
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