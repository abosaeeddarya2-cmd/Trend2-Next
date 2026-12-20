package com.trend2.app

import java.net.URI

/** Store-aware URL validation for one-link-per-line saved search input. */
internal object SearchUrlPolicy {
    fun validate(storeId: String, raw: String, allowedHosts: Set<String>): String {
        val value = raw.trim()
            .removeSurrounding("<", ">")
            .removeSurrounding("\"", "\"")
            .removeSurrounding("'", "'")
            .trim()
        require(value.isNotEmpty() && value.length <= 2048) { "رابط البحث فارغ أو أطول من 2048 حرفًا." }
        require(!value.contains('\\n') && !value.contains('\\r') && !value.contains(' ')) {
            "يجب وضع رابط واحد صحيح في كل سطر."
        }

        val candidate = when {
            value.startsWith("//") -> "https:$value"
            Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(value) -> value
            else -> "https://$value"
        }
        val uri = try { URI(candidate) } catch (_: Exception) {
            throw IllegalArgumentException("صيغة رابط البحث غير صالحة.")
        }
        require(uri.userInfo == null) { "لا يُسمح بروابط تحتوي على اسم مستخدم أو كلمة مرور." }

        val scheme = uri.scheme?.lowercase()
        require(scheme == "https" || scheme == "http") { "الرابط يجب أن يستخدم HTTPS." }
        val host = uri.host?.lowercase()?.removeSuffix(".")
            ?: throw IllegalArgumentException("اسم نطاق الرابط غير صالح.")
        val configuredHosts = allowedHosts.map { it.lowercase().removeSuffix(".") }.toSet()
        val storeHosts = if (storeId == "trendyol") {
            configuredHosts + setOf("trendyol.com", "www.trendyol.com")
        } else configuredHosts
        require(host in storeHosts) { "نطاق الرابط لا يطابق المتجر المحدد." }

        val standardPort = when (scheme) {
            "https" -> uri.port == -1 || uri.port == 443
            "http" -> uri.port == -1 || uri.port == 80
            else -> false
        }
        require(standardPort) { "منفذ الرابط غير قياسي." }

        val path = uri.rawPath.ifBlank { "/" }
        if (storeId == "trendyol") {
            require(!Regex("-p-\\d+(?:/|$)", RegexOption.IGNORE_CASE).containsMatchIn(path)) {
                "أدخل رابط بحث أو تصنيف، وليس صفحة منتج فردية."
            }
            val lowerPath = path.lowercase()
            val acceptedPrefixes = listOf("/sr", "/arama", "/search", "/butik", "/brand", "/kategori")
            require(acceptedPrefixes.any { prefix ->
                lowerPath == prefix || lowerPath.startsWith("$prefix/")
            }) { "رابط البحث يجب أن يكون من مسارات البحث أو التصنيفات المدعومة." }
        }

        val canonicalHost = if (storeId == "trendyol") "www.trendyol.com" else host
        val query = uri.rawQuery?.let { "?$it" } ?: ""
        // Always use HTTPS and drop fragments; fragments are local browser state, not search identity.
        return "https://$canonicalHost$path$query"
    }
}
