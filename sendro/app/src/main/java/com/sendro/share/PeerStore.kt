package com.sendro.share

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/** A device that has completed a pairing once. Reconnect with one tap, no prompt. */
internal data class SavedPeer(
    val deviceId: String,
    val name: String,
    val secret: String,
    val lastHost: String,
    val lastPort: Int,
    val directAddress: String?,
    val lastSeen: Long,
    val transfers: Int
) {
    fun secretBytes(): ByteArray? = try { Base64.getUrlDecoder().decode(secret).takeIf { it.size == 32 } } catch (_: Exception) { null }
}

internal fun encodePeerSecret(secret: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(secret)

/** Local persistence of paired devices ("saved rooms"). Never leaves the phone. */
internal class PeerStore(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences("sendro_peers", Context.MODE_PRIVATE)

    @Synchronized
    fun all(): List<SavedPeer> = read().sortedByDescending { it.lastSeen }

    @Synchronized
    fun findById(deviceId: String): SavedPeer? = read().firstOrNull { it.deviceId == deviceId }

    @Synchronized
    fun findByName(name: String): SavedPeer? =
        read().filter { it.name.equals(name, ignoreCase = true) }.maxByOrNull { it.lastSeen }

    @Synchronized
    fun findByDirectAddress(address: String?): SavedPeer? =
        address?.let { addr -> read().firstOrNull { it.directAddress == addr } }

    @Synchronized
    fun upsert(peer: SavedPeer): SavedPeer {
        val current = read().filterNot { it.deviceId == peer.deviceId } + peer
        write(current.sortedByDescending { it.lastSeen }.take(MAX_PEERS))
        return peer
    }

    @Synchronized
    fun recordTransfer(deviceId: String): SavedPeer? {
        val peers = read()
        val existing = peers.firstOrNull { it.deviceId == deviceId } ?: return null
        val updated = existing.copy(transfers = existing.transfers + 1, lastSeen = System.currentTimeMillis())
        write(peers.map { if (it.deviceId == deviceId) updated else it })
        return updated
    }

    @Synchronized
    fun forget(deviceId: String) {
        write(read().filterNot { it.deviceId == deviceId })
    }

    @Synchronized
    fun clear() {
        preferences.edit().remove("peers").apply()
    }

    private fun read(): List<SavedPeer> = try {
        val json = JSONArray(preferences.getString("peers", "[]") ?: "[]")
        (0 until minOf(json.length(), MAX_PEERS)).mapNotNull { index ->
            val item = json.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("id")
            val secret = item.optString("secret")
            if (id.isBlank() || secret.isBlank()) return@mapNotNull null
            SavedPeer(
                deviceId = id,
                name = item.optString("name", "SENDRO device"),
                secret = secret,
                lastHost = item.optString("host"),
                lastPort = item.optInt("port", 43821),
                directAddress = item.optString("direct").takeIf { it.isNotBlank() },
                lastSeen = item.optLong("seen", 0L),
                transfers = item.optInt("transfers", 0)
            )
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun write(peers: List<SavedPeer>) {
        val json = JSONArray()
        peers.forEach { peer ->
            json.put(JSONObject().apply {
                put("id", peer.deviceId)
                put("name", peer.name)
                put("secret", peer.secret)
                put("host", peer.lastHost)
                put("port", peer.lastPort)
                peer.directAddress?.let { put("direct", it) }
                put("seen", peer.lastSeen)
                put("transfers", peer.transfers)
            })
        }
        preferences.edit().putString("peers", json.toString()).apply()
    }

    private companion object { const val MAX_PEERS = 50 }
}

/** Stable random device identity and the user-visible device name. */
internal object DeviceIdentity {
    fun id(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences("sendro_identity", Context.MODE_PRIVATE)
        prefs.getString("device_id", null)?.let { return it }
        val created = SndrProtocol.newDeviceId()
        prefs.edit().putString("device_id", created).apply()
        return created
    }

    fun name(context: Context): String =
        context.applicationContext.getSharedPreferences("sendro_profile", Context.MODE_PRIVATE)
            .getString("name", null)?.takeIf { it.isNotBlank() }
            ?: (Build.MODEL ?: "SENDRO device")
}
