package com.sendro.share

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Looper
import androidx.core.content.ContextCompat
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

internal data class WifiDirectConnection(
    val groupOwnerHost: String,
    val isGroupOwner: Boolean,
    val peerDeviceAddresses: Set<String> = emptySet()
)

/** Small lifecycle-owned wrapper around Android's Wi-Fi P2P callbacks. */
internal class WifiDirectController(
    context: Context,
    private val onPeers: (List<WifiP2pDevice>) -> Unit,
    private val onConnection: (WifiDirectConnection?) -> Unit,
    private val onStatus: (String) -> Unit
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(WifiP2pManager::class.java)
    private val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
    private val channel = manager?.initialize(appContext, Looper.getMainLooper()) {
        onStatus("Wi-Fi Direct channel lost; retry discovery")
        onConnection(null)
    }
    private val closed = AtomicBoolean(false)
    private val registered = AtomicBoolean(false)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val enabled = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, WifiP2pManager.WIFI_P2P_STATE_DISABLED) ==
                        WifiP2pManager.WIFI_P2P_STATE_ENABLED
                    if (!enabled) {
                        onConnection(null)
                        onStatus("Wi-Fi Direct is turned off")
                    }
                }
                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> requestPeers()
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> requestConnectionInfo()
                WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> Unit
            }
        }
    }

    init {
        if (manager == null || channel == null) {
            onStatus("Wi-Fi Direct is not available on this device")
        } else {
            val filter = IntentFilter().apply {
                addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
            }
            try {
                // Android's Wi-Fi P2P broadcasts originate from privileged system components.
                // EXPORTED is needed on newer Android versions to receive those system broadcasts.
                ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
                registered.set(true)
                requestConnectionInfo()
            } catch (e: Exception) {
                onStatus("Could not start Wi-Fi Direct monitoring: ${e.localizedMessage ?: "error"}")
            }
        }
    }

    fun isAvailable(): Boolean = manager != null && channel != null && registered.get() && !closed.get()

    fun discoverPeers() {
        val m = manager ?: return onStatus("Wi-Fi Direct is not available on this device")
        val c = channel ?: return onStatus("Wi-Fi Direct is not ready")
        try {
            m.discoverPeers(c, object : WifiP2pManager.ActionListener {
                override fun onSuccess() { onStatus("Searching for nearby Wi-Fi Direct devices…") }
                override fun onFailure(reason: Int) { onStatus("Wi-Fi Direct discovery failed (${failureName(reason)})") }
            })
        } catch (e: SecurityException) {
            onStatus("Allow Nearby devices permission to use Wi-Fi Direct")
        } catch (e: Exception) {
            onStatus("Wi-Fi Direct discovery failed: ${e.localizedMessage ?: "error"}")
        }
    }

    fun createReceiverGroup() {
        val m = manager ?: return onStatus("Wi-Fi Direct is not available on this device")
        val c = channel ?: return onStatus("Wi-Fi Direct is not ready")
        try {
            m.createGroup(c, object : WifiP2pManager.ActionListener {
                override fun onSuccess() { onStatus("Starting a private Wi-Fi Direct group…") }
                override fun onFailure(reason: Int) { onStatus("Could not start Wi-Fi Direct (${failureName(reason)})") }
            })
        } catch (e: SecurityException) {
            onStatus("Allow Nearby devices permission to use Wi-Fi Direct")
        } catch (e: Exception) {
            onStatus("Could not start Wi-Fi Direct: ${e.localizedMessage ?: "error"}")
        }
    }

    fun connect(device: WifiP2pDevice) {
        val m = manager ?: return onStatus("Wi-Fi Direct is not available on this device")
        val c = channel ?: return onStatus("Wi-Fi Direct is not ready")
        try {
            val config = WifiP2pConfig().apply {
                deviceAddress = device.deviceAddress
                // The receiver has already formed the group; prefer that existing group owner.
                groupOwnerIntent = 0
            }
            m.connect(c, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() { onStatus("Joining ${device.deviceName} over Wi-Fi Direct…") }
                override fun onFailure(reason: Int) { onStatus("Could not connect to ${device.deviceName} (${failureName(reason)})") }
            })
        } catch (e: SecurityException) {
            onStatus("Allow Nearby devices permission to use Wi-Fi Direct")
        } catch (e: Exception) {
            onStatus("Wi-Fi Direct connection failed: ${e.localizedMessage ?: "error"}")
        }
    }

    fun removeGroup(onComplete: () -> Unit = {}) {
        val m = manager
        val c = channel
        if (m == null || c == null) {
            onConnection(null)
            onComplete()
            return
        }
        try {
            m.removeGroup(c, object : WifiP2pManager.ActionListener {
                override fun onSuccess() { onConnection(null); onComplete() }
                override fun onFailure(reason: Int) { onConnection(null); onComplete() }
            })
        } catch (_: Exception) {
            onConnection(null)
            onComplete()
        }
    }

    fun removeGroupAndClose() {
        if (closed.get()) return
        removeGroup { close() }
    }

    /** Prefer the published P2P Network; use Android's normal socket route when it is not exposed. */
    @Throws(IOException::class)
    fun bindSocketToDirectNetwork(socket: Socket, destinationHost: String) {
        val destination = try {
            InetAddress.getByName(destinationHost)
        } catch (e: Exception) {
            throw IOException("Invalid Wi-Fi Direct receiver address", e)
        }
        // P2P callbacks can precede ConnectivityManager's LinkProperties update. Give it a short
        // chance to publish the peer route; some Android builds do not expose a separate P2P Network.
        val deadline = System.nanoTime() + 2_000_000_000L
        var directNetwork: Network? = null
        do {
            directNetwork = connectivity.allNetworks.mapNotNull { network ->
                val caps = connectivity.getNetworkCapabilities(network) ?: return@mapNotNull null
                val link = connectivity.getLinkProperties(network) ?: return@mapNotNull null
                val interfaceName = link.interfaceName.orEmpty()
                val p2pInterface = interfaceName.contains("p2p", ignoreCase = true)
                val routePrefix = link.routes.asSequence()
                    .filter { it.matches(destination) }
                    .map { it.destination.prefixLength }
                    .maxOrNull() ?: -1
                when {
                    p2pInterface -> Triple(network, 1, routePrefix)
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && routePrefix > 0 ->
                        Triple(network, 0, routePrefix)
                    else -> null
                }
            }.maxWithOrNull(compareBy<Triple<Network, Int, Int>> { it.second }.thenBy { it.third })?.first
            if (directNetwork == null && System.nanoTime() < deadline) Thread.sleep(150)
        } while (directNetwork == null && System.nanoTime() < deadline)

        try {
            val selectedNetwork = directNetwork
            if (selectedNetwork != null) {
                selectedNetwork.bindSocket(socket)
            } else {
                // This is the standard Wi-Fi P2P client pattern: leave the local address unset
                // and connect to WifiP2pInfo.groupOwnerAddress so Android routes via the P2P link.
                socket.bind(null)
            }
        } catch (e: Exception) {
            throw IOException("Could not prepare a Wi-Fi Direct socket to $destinationHost", e)
        }
    }

    private fun requestPeers() {
        val m = manager ?: return
        val c = channel ?: return
        try {
            m.requestPeers(c) { list -> onPeers(list.deviceList.toList()) }
        } catch (e: SecurityException) {
            onStatus("Allow Nearby devices permission to discover Wi-Fi Direct devices")
        } catch (e: Exception) {
            onStatus("Could not read Wi-Fi Direct devices: ${e.localizedMessage ?: "error"}")
        }
    }

    private fun requestConnectionInfo() {
        val m = manager ?: return
        val c = channel ?: return
        try {
            m.requestConnectionInfo(c) { info: WifiP2pInfo ->
                if (!info.groupFormed) {
                    onConnection(null)
                } else {
                    val host = info.groupOwnerAddress?.hostAddress
                    if (host.isNullOrBlank()) {
                        onConnection(null)
                        onStatus("Wi-Fi Direct connected without a usable group address")
                    } else {
                        m.requestGroupInfo(c) { group ->
                            val peerAddresses = if (info.isGroupOwner) {
                                group?.clientList.orEmpty().mapNotNull { it.deviceAddress?.takeIf { address -> address.isNotBlank() } }
                            } else {
                                listOfNotNull(group?.owner?.deviceAddress?.takeIf { address -> address.isNotBlank() })
                            }
                            onConnection(WifiDirectConnection(host, info.isGroupOwner, peerAddresses.toSet()))
                        }
                    }
                }
            }
        } catch (e: SecurityException) {
            onStatus("Allow Nearby devices permission to read the Wi-Fi Direct connection")
        } catch (e: Exception) {
            onConnection(null)
            onStatus("Could not read Wi-Fi Direct connection: ${e.localizedMessage ?: "error"}")
        }
    }

    private fun failureName(reason: Int): String = when (reason) {
        WifiP2pManager.BUSY -> "busy"
        WifiP2pManager.ERROR -> "system error"
        WifiP2pManager.P2P_UNSUPPORTED -> "unsupported"
        else -> "code $reason"
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        if (registered.compareAndSet(true, false)) {
            try { appContext.unregisterReceiver(receiver) } catch (_: Exception) { }
        }
        try { channel?.close() } catch (_: Exception) { }
    }
}
