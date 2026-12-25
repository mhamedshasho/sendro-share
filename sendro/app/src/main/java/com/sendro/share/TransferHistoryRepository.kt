package com.sendro.share

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal data class TransferHistoryEntry(
    val direction: String,
    val name: String,
    val sizeBytes: Long,
    val timestamp: Long,
    val peer: String? = null
)

/** Application-scoped persistence for transfer history; safe to use from a Service. */
internal class TransferHistoryRepository(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences("sendro_local_history", Context.MODE_PRIVATE)

    fun load(): List<TransferHistoryEntry> {
        return try {
            val stored = preferences.getString("entries", "[]") ?: "[]"
            val json = JSONArray(stored)
            (0 until minOf(json.length(), MAX_ENTRIES)).mapNotNull { index ->
                val item = json.optJSONObject(index) ?: return@mapNotNull null
                TransferHistoryEntry(
                    direction = item.optString("direction"),
                    name = item.optString("name"),
                    sizeBytes = item.optLong("sizeBytes", 0L),
                    timestamp = item.optLong("timestamp", 0L),
                    peer = item.optString("peer").takeIf { it.isNotBlank() }
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun record(direction: String, name: String, sizeBytes: Long, peer: String? = null): List<TransferHistoryEntry> {
        val updated = (listOf(
            TransferHistoryEntry(direction, name, sizeBytes, System.currentTimeMillis(), peer)
        ) + load()).take(MAX_ENTRIES)
        val json = JSONArray()
        updated.forEach { entry ->
            json.put(JSONObject().apply {
                put("direction", entry.direction)
                put("name", entry.name)
                put("sizeBytes", entry.sizeBytes)
                put("timestamp", entry.timestamp)
                entry.peer?.let { put("peer", it) }
            })
        }
        preferences.edit().putString("entries", json.toString()).apply()
        return updated
    }

    fun clear() {
        preferences.edit().remove("entries").apply()
    }

    private companion object {
        const val MAX_ENTRIES = 100
    }
}
