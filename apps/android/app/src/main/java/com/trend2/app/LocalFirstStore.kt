package com.trend2.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.UUID

private const val MAX_PENDING_SCAN_QUEUE_BYTES = 8 * 1024 * 1024
private const val MAX_LOCAL_PENDING_BATCHES_FOR_DISPLAY = 250

internal class LocalFirstStore(context: Context) {
    private val prefs = context.getSharedPreferences("trend2_local_first_v1", Context.MODE_PRIVATE)
    private val lock = Any()

    fun listLinks(storeId: String): List<JSONObject> = synchronized(lock) {
        val all = readLinks()
        (0 until all.length()).mapNotNull { all.optJSONObject(it) }
            .filter { it.optString("storeId") == storeId && it.optString("syncState") != "pending_delete" }
            .sortedWith(compareBy<JSONObject> { it.optInt("sortOrder") }.thenBy { it.optLong("createdAt") })
            .map { JSONObject(it.toString()) }
    }

    fun addLink(storeId: String, rawUrl: String, label: String, allowedHosts: Set<String>): JSONObject = synchronized(lock) {
        val normalized = SearchUrlPolicy.validate(storeId, rawUrl, allowedHosts)
        val all = readLinks()
        val found = (0 until all.length()).mapNotNull { all.optJSONObject(it) }
            .firstOrNull { it.optString("storeId") == storeId && canonical(it.optString("url")) == canonical(normalized) }
        if (found != null) {
            if (found.optString("syncState") == "pending_delete") {
                found.put("enabled", true)
                found.put("syncState", if (found.optString("remoteId").isBlank()) "pending" else "pending_update")
                check(writeLinks(all))
            }
            return@synchronized JSONObject(found.toString()).put("duplicate", true)
        }
        val storeCount = listLinks(storeId).size
        require(storeCount < 100 && all.length() < 500) { "LOCAL_MAX_LINKS_REACHED" }
        val row = JSONObject()
            .put("localId", UUID.randomUUID().toString()).put("linkId", "").put("remoteId", "")
            .put("storeId", storeId).put("url", normalized)
            .put("label", label.trim().take(100).ifBlank { "رابط " + (storeCount + 1) })
            .put("enabled", true).put("sortOrder", storeCount)
            .put("syncState", "pending").put("createdAt", System.currentTimeMillis())
        all.put(row)
        check(writeLinks(all)) { "LOCAL_LINK_SAVE_FAILED" }
        JSONObject(row.toString()).put("duplicate", false)
    }

    fun mergeRemoteLinks(storeId: String, remote: List<JSONObject>) = synchronized(lock) {
        val all = readLinks()
        remote.forEach { server ->
            val remoteId = server.optString("linkId", server.optString("link_id"))
            val url = server.optString("url")
            if (remoteId.isBlank() || url.isBlank()) return@forEach
            val existing = (0 until all.length()).mapNotNull { all.optJSONObject(it) }
                .firstOrNull { it.optString("storeId") == storeId &&
                    (it.optString("remoteId") == remoteId || canonical(it.optString("url")) == canonical(url)) }
            if (existing != null) {
                if (existing.optString("syncState") != "pending_delete") {
                    existing.put("remoteId", remoteId).put("linkId", remoteId)
                    if (existing.optString("syncState") == "pending") existing.put("syncState", "synced")
                    if (existing.optString("label").isBlank()) existing.put("label", server.optString("label"))
                }
            } else {
                all.put(JSONObject().put("localId", UUID.randomUUID().toString())
                    .put("linkId", remoteId).put("remoteId", remoteId).put("storeId", storeId)
                    .put("url", url).put("label", server.optString("label"))
                    .put("enabled", server.optBoolean("enabled", true)).put("sortOrder", all.length())
                    .put("syncState", "synced").put("createdAt", System.currentTimeMillis()))
            }
        }
        normalizeOrder(all, storeId)
        check(writeLinks(all)) { "LOCAL_LINK_MERGE_FAILED" }
    }

    fun markLinkSynced(storeId: String, localId: String, remoteId: String): Boolean =
        mutate(storeId, localId) { put("remoteId", remoteId).put("linkId", remoteId).put("syncState", "synced") }

    fun listAllLinks(storeId: String): List<JSONObject> = synchronized(lock) {
        val all = readLinks()
        (0 until all.length()).mapNotNull { all.optJSONObject(it) }
            .filter { it.optString("storeId") == storeId }
            .sortedWith(compareBy<JSONObject> { it.optInt("sortOrder") }.thenBy { it.optLong("createdAt") })
            .map { JSONObject(it.toString()) }
    }

    fun removeDeletedLink(storeId: String, localId: String): Boolean = synchronized(lock) {
        val all = readLinks()
        val keep = JSONArray()
        var found = false
        for (i in 0 until all.length()) {
            val row = all.optJSONObject(i) ?: continue
            if (!found && row.optString("storeId") == storeId && row.optString("localId") == localId) found = true
            else keep.put(row)
        }
        if (found) check(writeLinks(keep))
        found
    }

    fun setLinkEnabled(storeId: String, localId: String, enabled: Boolean): Boolean =
        mutate(storeId, localId) {
            put("enabled", enabled).put("syncState", if (optString("remoteId").isBlank()) "pending" else "pending_update")
        }

    fun deleteLink(storeId: String, localId: String): Boolean = synchronized(lock) {
        val all = readLinks()
        val row = (0 until all.length()).mapNotNull { all.optJSONObject(it) }
            .firstOrNull { it.optString("storeId") == storeId && it.optString("localId") == localId }
            ?: return@synchronized false
        if (row.optString("remoteId").isBlank()) {
            val keep = JSONArray()
            for (i in 0 until all.length()) {
                val item = all.optJSONObject(i) ?: continue
                if (item.optString("localId") != localId) keep.put(item)
            }
            check(writeLinks(keep))
        } else {
            row.put("enabled", false).put("syncState", "pending_delete")
            check(writeLinks(all))
        }
        true
    }

    fun reorderLinks(storeId: String, ids: List<String>): Boolean = synchronized(lock) {
        val current = listLinks(storeId).map { it.optString("localId") }
        if (current.size != ids.size || current.toSet() != ids.toSet() || ids.toSet().size != ids.size) return@synchronized false
        val all = readLinks()
        ids.forEachIndexed { index, id ->
            (0 until all.length()).mapNotNull { all.optJSONObject(it) }
                .firstOrNull { it.optString("storeId") == storeId && it.optString("localId") == id }
                ?.put("sortOrder", index)
                ?.put("syncState", "pending_order")
        }
        check(writeLinks(all))
        true
    }

    fun advanceLink(storeId: String, currentUrl: String? = null): JSONObject? = synchronized(lock) {
        val enabled = listLinks(storeId).filter { it.optBoolean("enabled", true) }
        if (enabled.isEmpty()) return@synchronized null
        val cursorKey = "cursor:" + storeId
        val last = prefs.getString(cursorKey, "").orEmpty()
        val urlCurrent = currentUrl?.takeIf { it.isNotBlank() }?.let { input ->
            val key = cursorKey(input)
            enabled.indexOfFirst { cursorKey(it.optString("url")) == key }
        } ?: -1
        val current = if (urlCurrent >= 0) urlCurrent else enabled.indexOfFirst { it.optString("localId") == last }
        val next = if (current < 0) 0 else (current + 1) % enabled.size
        val wrapped = current >= 0 && next == 0
        val cycleKey = "cycle:" + storeId
        val cycles = prefs.getLong(cycleKey, 0L) + if (wrapped) 1L else 0L
        val row = enabled[next]
        check(prefs.edit().putString(cursorKey, row.optString("localId")).putLong(cycleKey, cycles).commit())
        JSONObject(row.toString()).put("position", next + 1).put("total", enabled.size)
            .put("cycleCount", cycles).put("wrapped", wrapped)
    }

    fun alignCursorToRemoteLink(storeId: String, remoteLinkId: String, cycleCount: Long): Boolean = synchronized(lock) {
        if (remoteLinkId.isBlank()) return@synchronized false
        val row = (0 until readLinks().length()).mapNotNull { readLinks().optJSONObject(it) }
            .firstOrNull {
                it.optString("storeId") == storeId &&
                    (it.optString("remoteId") == remoteLinkId || it.optString("linkId") == remoteLinkId) &&
                    it.optString("syncState") != "pending_delete"
            } ?: return@synchronized false
        check(prefs.edit()
            .putString("cursor:" + storeId, row.optString("localId"))
            .putLong("cycle:" + storeId, cycleCount.coerceAtLeast(0L))
            .commit()) { "LOCAL_CURSOR_SYNC_FAILED" }
        true
    }

    fun cursorInfo(storeId: String): JSONObject = synchronized(lock) {
        val enabled = listLinks(storeId).filter { it.optBoolean("enabled", true) }
        val last = prefs.getString("cursor:" + storeId, "").orEmpty()
        val index = enabled.indexOfFirst { it.optString("localId") == last }
        JSONObject().put("position", if (index < 0) 0 else index + 1)
            .put("total", enabled.size).put("cycleCount", prefs.getLong("cycle:" + storeId, 0L))
    }

    fun enqueueScanBatch(raw: String): JSONObject = synchronized(lock) {
        require(raw.toByteArray(Charsets.UTF_8).size <= 32 * 1024) { "LOCAL_BATCH_TOO_LARGE" }
        val payload = JSONObject(raw)
        val id = payload.optString("batchId")
        require(id.matches(Regex("[A-Za-z0-9_-]{1,100}"))) { "LOCAL_BATCH_ID_INVALID" }
        require(payload.optString("storeId", "trendyol") == "trendyol") { "LOCAL_SCAN_STORE_UNSUPPORTED" }
        val products = payload.optJSONArray("items") ?: payload.optJSONArray("products") ?: JSONArray()
        require(products.length() in 1..10) { "LOCAL_BATCH_PRODUCT_LIMIT" }
        val batches = readBatches()
        if ((0 until batches.length()).any { batches.optJSONObject(it)?.optString("batchId") == id }) {
            return@synchronized JSONObject().put("duplicate", true).put("stored", products.length())
        }
        batches.put(JSONObject().put("batchId", id).put("payload", payload)
            .put("productCount", products.length()).put("createdAt", System.currentTimeMillis()))
        require(batches.toString().toByteArray(Charsets.UTF_8).size <= MAX_PENDING_SCAN_QUEUE_BYTES) {
            "LOCAL_SCAN_QUEUE_STORAGE_LIMIT"
        }
        check(writeBatches(batches)) { "LOCAL_SCAN_QUEUE_SAVE_FAILED" }
        JSONObject().put("duplicate", false).put("stored", products.length()).put("pendingBatches", batches.length())
    }

    fun pendingBatches(limit: Int = 2): List<JSONObject> = synchronized(lock) {
        val batches = readBatches()
        (0 until minOf(limit.coerceIn(1, MAX_LOCAL_PENDING_BATCHES_FOR_DISPLAY), batches.length())).mapNotNull {
            batches.optJSONObject(it)?.let { row -> JSONObject(row.toString()) }
        }
    }

    fun markBatchSynced(batchId: String): Boolean = synchronized(lock) {
        val batches = readBatches()
        val keep = JSONArray()
        var found = false
        for (i in 0 until batches.length()) {
            val row = batches.optJSONObject(i) ?: continue
            if (!found && row.optString("batchId") == batchId) found = true else keep.put(row)
        }
        if (found) check(writeBatches(keep))
        found
    }

    fun rejectedBatches(limit: Int = 50): List<JSONObject> = synchronized(lock) {
        val rows = readRejectedBatches()
        (0 until minOf(limit.coerceIn(1,50), rows.length())).mapNotNull { rows.optJSONObject(it)?.let { row -> JSONObject(row.toString()) } }
    }

    fun markBatchRejected(batchId: String, serverResponse: JSONObject): Boolean = synchronized(lock) {
        val batches = readBatches()
        val index = (0 until batches.length()).firstOrNull { batches.optJSONObject(it)?.optString("batchId") == batchId }
            ?: return@synchronized false
        val source = batches.optJSONObject(index) ?: return@synchronized false
        val payload = source.optJSONObject("payload") ?: return@synchronized false
        val sourceItems = payload.optJSONArray("items") ?: payload.optJSONArray("products") ?: JSONArray()
        val serverRejected = serverResponse.optJSONArray("rejected")
        val rejectedItems = JSONArray()
        val rejectedReasons = JSONArray()
        if (serverRejected != null && serverRejected.length() > 0) {
            for (i in 0 until serverRejected.length()) {
                val rejection = serverRejected.optJSONObject(i) ?: continue
                val itemIndex = rejection.optInt("index", -1)
                val item = sourceItems.optJSONObject(itemIndex) ?: continue
                rejectedItems.put(JSONObject(item.toString()).put("localRejectionReason", rejection.optString("reason", "SERVER_REJECTED")))
                rejectedReasons.put(JSONObject(rejection.toString()))
            }
        } else {
            // The server says this batch was already processed but cannot tell this retry which
            // products were accepted. Retain the originals as uncertain instead of deleting them.
            for (i in 0 until sourceItems.length()) {
                val item = sourceItems.optJSONObject(i) ?: continue
                rejectedItems.put(JSONObject(item.toString()).put("localRejectionReason", "SERVER_BATCH_ALREADY_PROCESSED_REVIEW_REMOTE_EVENTS"))
            }
            rejectedReasons.put(JSONObject().put("reason", "SERVER_BATCH_ALREADY_PROCESSED_REVIEW_REMOTE_EVENTS"))
        }
        val archivedPayload = JSONObject(payload.toString())
        archivedPayload.remove("products")
        archivedPayload.put("items", rejectedItems)
        val record = JSONObject()
            .put("batchId", batchId)
            .put("payload", archivedPayload)
            .put("rejections", rejectedReasons)
            .put("serverStored", serverResponse.optInt("stored", 0))
            .put("serverQualified", serverResponse.optInt("qualified", 0))
            .put("archivedAt", System.currentTimeMillis())
        val archive = readRejectedBatches()
        archive.put(record)
        val bounded = JSONArray()
        val start = (archive.length() - 50).coerceAtLeast(0)
        for (i in start until archive.length()) bounded.put(archive.getJSONObject(i))
        val remaining = JSONArray()
        for (i in 0 until batches.length()) if (i != index) remaining.put(batches.getJSONObject(i))
        check(prefs.edit()
            .putString("pending_batches", remaining.toString())
            .putString("rejected_scan_batches", bounded.toString())
            .commit()) { "LOCAL_SCAN_REJECTION_ARCHIVE_FAILED" }
        true
    }

    fun exportSnapshot(): JSONObject = synchronized(lock) {
        val cursors = JSONObject()
        (0 until readLinks().length()).mapNotNull { readLinks().optJSONObject(it)?.optString("storeId") }
            .filter { it.isNotBlank() }.toSet().forEach { store ->
                cursors.put("cursor:" + store, prefs.getString("cursor:" + store, ""))
                cursors.put("cycle:" + store, prefs.getLong("cycle:" + store, 0L))
            }
        JSONObject().put("format", "trend2-next-local-first").put("schemaVersion", 1)
            .put("savedLinks", readLinks()).put("pendingScanBatches", readBatches())
            .put("rejectedScanBatches", readRejectedBatches()).put("cursors", cursors)
    }

    fun restoreSnapshot(snapshot: JSONObject) = synchronized(lock) {
        require(snapshot.optString("format") == "trend2-next-local-first" && snapshot.optInt("schemaVersion") == 1)
        val links = snapshot.optJSONArray("savedLinks") ?: JSONArray()
        val batches = snapshot.optJSONArray("pendingScanBatches") ?: JSONArray()
        val rejected = snapshot.optJSONArray("rejectedScanBatches") ?: JSONArray()
        require(links.length() <= 500 && rejected.length() <= 50) { "LOCAL_BACKUP_LIMIT_EXCEEDED" }
        require(batches.toString().toByteArray(Charsets.UTF_8).size <= MAX_PENDING_SCAN_QUEUE_BYTES) {
            "LOCAL_BACKUP_PENDING_QUEUE_TOO_LARGE"
        }
        require((0 until batches.length()).all { index ->
            val row = batches.optJSONObject(index)
            val payload = row?.optJSONObject("payload")
            val items = payload?.optJSONArray("items") ?: payload?.optJSONArray("products")
            row != null && row.optString("batchId").isNotBlank() && payload != null &&
                payload.toString().toByteArray(Charsets.UTF_8).size <= 32 * 1024 &&
                items != null && items.length() in 1..10
        }) { "LOCAL_BACKUP_PENDING_BATCHES_INVALID" }
        require((0 until links.length()).all { index ->
            val row = links.optJSONObject(index)
            row != null && row.optString("localId").isNotBlank() && row.optString("storeId").isNotBlank() &&
                row.optString("url").startsWith("https://")
        }) { "LOCAL_BACKUP_LINKS_INVALID" }
        val cursors = snapshot.optJSONObject("cursors") ?: JSONObject()
        val edit = prefs.edit().putString("saved_links", links.toString()).putString("pending_batches", batches.toString())
            .putString("rejected_scan_batches", rejected.toString())
        val keys = cursors.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key.startsWith("cursor:")) edit.putString(key, cursors.optString(key))
            if (key.startsWith("cycle:")) edit.putLong(key, cursors.optLong(key, 0L).coerceAtLeast(0L))
        }
        check(edit.commit()) { "LOCAL_BACKUP_RESTORE_FAILED" }
    }

    private fun mutate(storeId: String, localId: String, block: JSONObject.() -> Unit): Boolean = synchronized(lock) {
        val all = readLinks()
        val row = (0 until all.length()).mapNotNull { all.optJSONObject(it) }
            .firstOrNull { it.optString("storeId") == storeId && it.optString("localId") == localId }
            ?: return@synchronized false
        row.block()
        check(writeLinks(all))
        true
    }

    private fun cursorKey(value: String): String = try {
        val uri = URI(value)
        val host = uri.host?.lowercase()?.let { if (it == "trendyol.com") "www.trendyol.com" else it }.orEmpty()
        val query = uri.rawQuery?.split('&')?.filter { part ->
            val key = part.substringBefore('=').lowercase()
            key.isNotBlank() && key !in setOf("pi", "page", "pageno", "utm_source", "utm_medium", "utm_campaign")
        }?.sorted()?.joinToString("&").orEmpty()
        "https://" + host + uri.rawPath + "?" + query
    } catch (_: Exception) { value.trim() }

    private fun canonical(value: String): String = try {
        val uri = URI(value)
        val host = uri.host?.lowercase()?.let { if (it == "trendyol.com") "www.trendyol.com" else it }.orEmpty()
        val query = uri.rawQuery?.split('&')?.filter { it.isNotBlank() }?.sorted()?.joinToString("&").orEmpty()
        "https://" + host + uri.rawPath + "?" + query
    } catch (_: Exception) { value.trim() }

    private fun normalizeOrder(all: JSONArray, storeId: String) {
        val rows = (0 until all.length()).mapNotNull { all.optJSONObject(it) }
            .filter { it.optString("storeId") == storeId }
            .sortedWith(compareBy<JSONObject> { it.optInt("sortOrder") }.thenBy { it.optLong("createdAt") })
        rows.forEachIndexed { index, row -> row.put("sortOrder", index) }
    }

    private fun readLinks() = try { JSONArray(prefs.getString("saved_links", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
    private fun readBatches() = try { JSONArray(prefs.getString("pending_batches", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
    private fun readRejectedBatches() = try { JSONArray(prefs.getString("rejected_scan_batches", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
    private fun writeLinks(value: JSONArray) = prefs.edit().putString("saved_links", value.toString()).commit()
    private fun writeBatches(value: JSONArray) = prefs.edit().putString("pending_batches", value.toString()).commit()
}
