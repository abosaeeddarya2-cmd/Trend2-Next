package com.trend2.app

import java.net.URI

/** Pure URL validation used by saved-link entry and JVM regression tests. */
internal object SearchUrlPolicy {
    fun validate(storeId: String, raw: String, allowedHosts: Set<String>): String {
        val value = raw.trim()
        require(value.isNotEmpty() && value.length <= 2048) { "رابط البحث فارغ أو أطول من 2048 حرفًا." }
        val uri = try { URI(value) } catch (_: Exception) {
            throw IllegalArgumentException("صيغة رابط البحث غير صالحة.")
        }
        require(uri.scheme.equals("https", ignoreCase = true) && uri.userInfo == null &&
            (uri.port == -1 || uri.port == 443)) { "يجب أن يكون الرابط HTTPS آمنًا ومن دون بيانات دخول أو منفذ غير قياسي." }
        val host = uri.host?.lowercase()?.removeSuffix(".")
            ?: throw IllegalArgumentException("اسم نطاق الرابط غير صالح.")
        val allowed = allowedHosts.map { it.lowercase().removeSuffix(".") }.toSet()
        require(host in allowed) { "نطاق الرابط لا يطابق المتجر المحدد." }
        val path = uri.rawPath.ifBlank { "/" }
        if (storeId == "trendyol") {
            require(!Regex("-p-\\d+(?:/|$)", RegexOption.IGNORE_CASE).containsMatchIn(path)) {
                "أدخل رابط بحث أو تصنيف، وليس صفحة منتج فردية."
            }
            require(path.startsWith("/sr") || path.startsWith("/butik") ||
                path.startsWith("/brand") || path.startsWith("/kategori")) {
                "رابط البحث يجب أن يكون من مسارات البحث أو التصنيفات المدعومة."
            }
        }
        val canonicalHost = if (storeId == "trendyol") "www.trendyol.com" else host
        val query = uri.rawQuery?.let { "?$it" } ?: ""
        return "https://$canonicalHost$path$query"
    }
}
