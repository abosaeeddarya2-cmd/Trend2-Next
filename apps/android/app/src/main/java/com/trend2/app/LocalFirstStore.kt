package com.trend2.app

import android.content.Context
import android.util.JsonWriter
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.UUID


internal class LocalFirstStore(context: Context) {
    private val prefs = context.getSharedPreferences("trend2_local_first_v1", Context.MODE_PRIVATE)
    private val lock = Any()
    private val room = RoomLocalDataStore(context.applicationContext)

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

    suspend fun enqueueScanBatch(raw: String): JSONObject = room.enqueueScanBatch(raw)
    suspend fun saveLocalOnlyProducts(storeId: String, items: JSONArray): JSONObject = room.saveLocalOnlyProducts(storeId, items)

    suspend fun pendingBatches(limit: Int = 2): List<JSONObject> = room.pendingBatches(limit)

    suspend fun hasPendingBatches(): Boolean = room.hasPendingBatches()

    suspend fun recordBatchFailure(batchId: String, error: String) = room.recordBatchFailure(batchId, error)
    suspend fun quarantineBatch(batchId: String, reason: String): Boolean = room.quarantineBatch(batchId, reason)

    suspend fun localProducts(storeId: String, limit: Int = 100, offset: Int = 0): List<JSONObject> =
        room.localProducts(storeId, limit, offset)

    suspend fun priceHistory(storeId: String, listingKey: String, limit: Int = 100, offset: Int = 0): List<JSONObject> =
        room.priceHistory(storeId, listingKey, limit, offset)

    suspend fun markBatchSynced(batchId: String): Boolean = room.markBatchSynced(batchId)

    suspend fun rejectedBatches(limit: Int = 50): List<JSONObject> = room.rejectedBatches(limit)

    suspend fun storageDiagnostics(): JSONObject = room.storageDiagnostics()

    suspend fun markBatchRejected(batchId: String, serverResponse: JSONObject): Boolean =
        room.markBatchRejected(batchId, serverResponse)

    suspend fun exportSnapshot(): JSONObject {
        val metadata = synchronized(lock) {
            val cursors = JSONObject()
            val links = readLinks()
            (0 until links.length()).mapNotNull { links.optJSONObject(it)?.optString("storeId") }
                .filter { it.isNotBlank() }.toSet().forEach { store ->
                    cursors.put("cursor:" + store, prefs.getString("cursor:" + store, ""))
                    cursors.put("cycle:" + store, prefs.getLong("cycle:" + store, 0L))
                }
            JSONObject().put("format", "trend2-next-local-first")
                .put("savedLinks", links).put("cursors", cursors)
        }
        return room.buildSnapshot(metadata)
    }

    suspend fun writeSnapshotJson(writer: JsonWriter) {
        val metadata = synchronized(lock) {
            val cursors = JSONObject()
            val links = readLinks()
            (0 until links.length()).mapNotNull { links.optJSONObject(it)?.optString("storeId") }
                .filter { it.isNotBlank() }.toSet().forEach { store ->
                    cursors.put("cursor:" + store, prefs.getString("cursor:" + store, ""))
                    cursors.put("cycle:" + store, prefs.getLong("cycle:" + store, 0L))
                }
            JSONObject().put("format", "trend2-next-local-first")
                .put("savedLinks", links).put("cursors", cursors)
        }
        room.writeSnapshotJson(writer, metadata)
    }

    suspend fun restoreSnapshot(snapshot: JSONObject) {
        require(snapshot.optString("format") == "trend2-next-local-first")
        require(snapshot.optInt("schemaVersion") in 1..2) { "LOCAL_BACKUP_SCHEMA_UNSUPPORTED" }
        val links = snapshot.optJSONArray("savedLinks") ?: JSONArray()
        require((0 until links.length()).all { index ->
            val row = links.optJSONObject(index)
            row != null && row.optString("localId").isNotBlank() && row.optString("storeId").isNotBlank() &&
                row.optString("url").startsWith("https://")
        }) { "LOCAL_BACKUP_LINKS_INVALID" }
        room.restoreSnapshot(snapshot)
        synchronized(lock) {
            val cursors = snapshot.optJSONObject("cursors") ?: JSONObject()
            val edit = prefs.edit().putString("saved_links", links.toString())
            val keys = cursors.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key.startsWith("cursor:")) edit.putString(key, cursors.optString(key))
                if (key.startsWith("cycle:")) edit.putLong(key, cursors.optLong(key, 0L).coerceAtLeast(0L))
            }
            check(edit.commit()) { "LOCAL_BACKUP_RESTORE_FAILED" }
        }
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
    private fun writeLinks(value: JSONArray) = prefs.edit().putString("saved_links", value.toString()).commit()
}
