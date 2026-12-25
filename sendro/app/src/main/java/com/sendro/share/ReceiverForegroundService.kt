package com.sendro.share

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.PushbackInputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Owns incoming connections independently of MainActivity.
 *
 * - Tap-to-connect (SENDRO v3): the sender asks to connect; the receiver user accepts the
 *   device once ("X wants to send you files"), then the pairing secret is saved for one-tap
 *   reconnects. Every file still requires its own Accept/Decline.
 * - QR fallback (SENDRO v2): one-time pairing token scanned from this phone.
 * - Several senders can transfer at the same time.
 */
class ReceiverForegroundService : Service() {
    @Volatile private var wifiServer: ServerSocket? = null
    @Volatile private var bluetoothServer: BluetoothServerSocket? = null
    private val clients: MutableSet<Closeable> = ConcurrentHashMap.newKeySet()
    private val pending = ConcurrentHashMap<Long, PendingDecision>()
    private val activeSessions = AtomicInteger(0)
    private val wifiRunning = AtomicBoolean(false)
    private val stopping = AtomicBoolean(false)
    private val nsdManager by lazy { getSystemService(NsdManager::class.java) }
    @Volatile private var nsdRegistration: NsdManager.RegistrationListener? = null
    private val bluetoothRunning = AtomicBoolean(false)
    private val approvalSequence = AtomicLong(SystemClock.elapsedRealtime())
    private val pairingTokenVault = PairingTokenVault()
    @Volatile private var activePairingToken: String? = null
    @Volatile private var wifiDirectActive = false
    @Volatile private var wifiDirectHost: String? = null
    @Volatile private var wifiDirectController: WifiDirectController? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var wifiDirectSetupTimeout: Runnable? = null
    private val fileStore by lazy { IncomingFileStore(applicationContext) }
    private val history by lazy { TransferHistoryRepository(applicationContext) }
    private val peerStore by lazy { PeerStore(applicationContext) }
    private val handler by lazy {
        IncomingTransferHandler(
            hasEnoughStorage = fileStore::hasEnoughStorage,
            awaitApproval = { name, size -> awaitDecision(KIND_FILE, tr("Bluetooth device"), name, size, FILE_APPROVAL_MS) },
            saveIncoming = fileStore::save,
            recordTransfer = { direction, name, size -> history.record(direction, name, size, null) }
        )
    }

    private data class PendingDecision(
        val id: Long,
        val kind: String,
        val latch: CountDownLatch = CountDownLatch(1),
        val accepted: AtomicBoolean = AtomicBoolean(false)
    )

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getStringExtra(EXTRA_PAIRING_TOKEN)?.let { token ->
            if (pairingTokenVault.install(token)) activePairingToken = token
        }
        when (intent?.action) {
            ACTION_STOP -> { stopReceiver(); return START_NOT_STICKY }
            ACTION_QUERY_STATUS -> {
                publishStatusSnapshot()
                if (!wifiRunning.get() && !bluetoothRunning.get()) stopSelf(startId)
                return START_NOT_STICKY
            }
            ACTION_ACCEPT -> { resolveApproval(intent, accepted = true); return START_NOT_STICKY }
            ACTION_REJECT -> { resolveApproval(intent, accepted = false); return START_NOT_STICKY }
        }

        if (intent?.action == ACTION_START_WIFI ||
            intent?.action == ACTION_START_WIFI_DIRECT ||
            intent?.action == ACTION_START_ALL ||
            intent?.action == ACTION_START_BLUETOOTH
        ) stopping.set(false)

        val notification = buildStatusNotification(tr("Ready to receive"))
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        when (intent?.action) {
            ACTION_START_WIFI -> startWifi(registerNsd = true)
            ACTION_START_WIFI_DIRECT, ACTION_START_ALL -> startWifiDirect()
            ACTION_START_BLUETOOTH -> startBluetooth()
        }
        return START_NOT_STICKY
    }

    // ------------------------------------------------------------------ discovery / listener

    private fun startWifiDirect() {
        if (wifiDirectActive && wifiRunning.get() && wifiDirectController != null) {
            publishStatusSnapshot()
            return
        }
        wifiDirectActive = true
        wifiDirectHost = null
        wifiDirectSetupTimeout?.let(mainHandler::removeCallbacks)
        val setupTimeout = Runnable {
            if (wifiDirectActive && wifiRunning.get() && wifiDirectHost.isNullOrBlank()) {
                publishStatus(tr("Wi-Fi Direct is not ready yet. Same Wi-Fi network still works."))
            }
        }
        wifiDirectSetupTimeout = setupTimeout
        mainHandler.postDelayed(setupTimeout, 45_000L)
        // Same-network listeners stay on, so receivers are visible on shared Wi-Fi too.
        startWifi(registerNsd = true)
        wifiDirectController?.close()
        wifiDirectController = WifiDirectController(
            this,
            onPeers = { },
            onConnection = { connection ->
                if (connection == null) {
                    wifiDirectHost = null
                } else if (connection.isGroupOwner) {
                    wifiDirectHost = connection.groupOwnerHost
                    wifiDirectSetupTimeout?.let(mainHandler::removeCallbacks)
                    wifiDirectSetupTimeout = null
                    publishStatus(tr("Visible to nearby devices"))
                } else {
                    wifiDirectHost = null
                }
            },
            onStatus = { message -> publishStatus(message) }
        ).also { controller ->
            controller.createReceiverGroup()
            controller.discoverPeers()
        }
    }

    private fun startWifi(registerNsd: Boolean = true) {
        if (!wifiRunning.compareAndSet(false, true)) return
        Thread({
            try {
                val server = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(WIFI_PORT))
                }
                wifiServer = server
                if (registerNsd) registerWifiService(server.localPort)
                publishStatus(tr("Visible to nearby devices"))
                while (!server.isClosed && !stopping.get()) {
                    val client = server.accept()
                    if (stopping.get()) { try { client.close() } catch (_: Exception) { }; break }
                    clients.add(client)
                    Thread({ handleClient(client) }, "SENDRO-Receive").start()
                }
            } catch (e: Exception) {
                if (!stopping.get()) publishStatus(tr("Could not start receiving") + ": " + (e.localizedMessage ?: ""))
            } finally {
                nsdRegistration?.let { listener -> try { nsdManager.unregisterService(listener) } catch (_: Exception) { } }
                nsdRegistration = null
                wifiServer = null
                wifiRunning.set(false)
                wifiDirectSetupTimeout?.let(mainHandler::removeCallbacks)
                wifiDirectSetupTimeout = null
                wifiDirectController?.removeGroupAndClose()
                wifiDirectController = null
                wifiDirectActive = false
                wifiDirectHost = null
                sendStatusSnapshot(if (stopping.get()) tr("Receiving is off") else tr("Receiving is off"), running = bluetoothRunning.get())
                if (!bluetoothRunning.get()) stopSelf()
            }
        }, "SENDRO-WiFi-Receiver").start()
    }

    private fun rotatePairingToken() {
        val token = pairingTokenVault.issue()
        activePairingToken = token
        sendBroadcast(Intent(ACTION_PAIRING_TOKEN_UPDATE).setPackage(packageName).putExtra(EXTRA_PAIRING_TOKEN, token))
    }

    private fun registerWifiService(port: Int) {
        if (nsdRegistration != null) return
        val info = NsdServiceInfo().apply {
            serviceName = "SENDRO-" + DeviceIdentity.name(this@ReceiverForegroundService).take(18)
            serviceType = "_sendro._tcp."
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) { }
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { nsdRegistration = null }
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) { }
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { nsdRegistration = null }
        }
        nsdRegistration = listener
        try { nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
        catch (_: Exception) { nsdRegistration = null }
    }

    // ------------------------------------------------------------------ connections

    private fun handleClient(client: Socket) {
        try {
            client.soTimeout = IDLE_TIMEOUT_MS.toInt()
            client.tcpNoDelay = true
            val rawInput = PushbackInputStream(BufferedInputStream(client.getInputStream()), 8)
            val magic = ByteArray(SndrProtocol.MAGIC.size)
            var read = 0
            while (read < magic.size) {
                val count = rawInput.read(magic, read, magic.size - read)
                if (count < 0) break
                read += count
            }
            val output = DataOutputStream(BufferedOutputStream(client.getOutputStream()))
            val input = DataInputStream(rawInput)
            if (read == magic.size && magic.contentEquals(SndrProtocol.MAGIC)) {
                handleV3(client, input, output)
            } else {
                if (read > 0) rawInput.unread(magic, 0, read)
                handleQrFallback(input, output)
            }
        } catch (e: Exception) {
            if (!stopping.get() && !isNormalDisconnect(e)) publishStatus(e.localizedMessage ?: tr("Connection ended"))
        } finally {
            try { client.close() } catch (_: Exception) { }
            clients.remove(client)
        }
    }

    private fun isNormalDisconnect(e: Exception): Boolean =
        e is java.net.SocketTimeoutException ||
            (e is IOException && e.message?.contains("Missing secure frame") == true) ||
            (e is IOException && e.message?.contains("Connection reset") == true)

    private fun handleV3(client: Socket, input: DataInputStream, output: DataOutputStream) {
        val remoteHost = client.inetAddress?.hostAddress.orEmpty()
        val result = SndrProtocol.serverHello(
            input,
            output,
            selfDeviceId = DeviceIdentity.id(this),
            selfName = DeviceIdentity.name(this),
            findSecret = { id -> peerStore.findById(id)?.secretBytes() },
            approveNewDevice = { _, name -> awaitDecision(KIND_CONNECT, name, "", 0L, CONNECT_APPROVAL_MS) },
            saveNewDevice = { id, name, secret ->
                peerStore.upsert(SavedPeer(id, name, encodePeerSecret(secret), remoteHost, WIFI_PORT, null, System.currentTimeMillis(), 0))
            },
            busy = activeSessions.get() >= MAX_SESSIONS
        )
        if (result !is SndrHandshakeResult.Ok) {
            if (result is SndrHandshakeResult.Declined) publishStatus(tr("Connection declined"))
            return
        }
        val peerName = result.peerName
        activeSessions.incrementAndGet()
        broadcast(ACTION_PEER_CONNECTED, {
            putExtra(EXTRA_PEER_NAME, peerName)
            putExtra(EXTRA_PEER_ID, result.peerId)
            putExtra(EXTRA_NEW_PAIR, result.newPairingSecret != null)
        })
        publishStatus(tr("Connected with") + " " + peerName)
        try {
            val secureInput = DataInputStream(AuthenticatedFrameInputStream(input, result.sessionKey, 0))
            val secureOutput = DataOutputStream(AuthenticatedFrameOutputStream(output, result.sessionKey, 1))
            var batchCount = 0
            while (!stopping.get()) {
                val opcode = try { secureInput.read() } catch (_: java.net.SocketTimeoutException) { -1 }
                if (opcode < 0) break
                when (opcode) {
                    SndrProtocol.OP_FILE -> { receiveV3File(peerName, result.peerId, secureInput, secureOutput); batchCount++ }
                    SndrProtocol.OP_BATCH_END -> {
                        if (batchCount > 0) broadcast(ACTION_BATCH_COMPLETE, {
                            putExtra(EXTRA_PEER_NAME, peerName)
                            putExtra(EXTRA_BATCH_COUNT, batchCount)
                        })
                        batchCount = 0
                    }
                    SndrProtocol.OP_KEEP_ALIVE -> Unit
                    SndrProtocol.OP_CLOSE -> break
                    else -> throw IOException(tr("Unknown SENDRO message"))
                }
            }
        } catch (e: Exception) {
            if (!stopping.get() && !isNormalDisconnect(e)) publishStatus((e.localizedMessage ?: tr("Connection ended")))
        } finally {
            result.sessionKey.fill(0)
            activeSessions.decrementAndGet()
            broadcast(ACTION_PEER_DISCONNECTED, {
                putExtra(EXTRA_PEER_NAME, peerName)
                putExtra(EXTRA_PEER_ID, result.peerId)
            })
            publishStatus(tr("Ready to receive"))
        }
    }

    private fun receiveV3File(peerName: String, peerId: String, input: DataInputStream, output: DataOutputStream) {
        val header = readIncomingTransferHeader(input)
        val index = input.readInt()
        val total = input.readInt()
        if (index < 0 || total <= 0 || index >= total || total > 100_000) throw IOException(tr("Invalid transfer batch"))
        if (!fileStore.hasEnoughStorage(header.size)) {
            output.writeByte(REJECT_INSUFFICIENT_STORAGE); output.flush()
            throw IOException(tr("Not enough free storage for") + " " + header.name)
        }
        broadcast(ACTION_FILE_PENDING, {
            putExtra(EXTRA_PEER_NAME, peerName)
            putExtra(EXTRA_FILE_NAME, header.name)
            putExtra(EXTRA_FILE_SIZE, header.size)
            putExtra(EXTRA_FILE_INDEX, index)
            putExtra(EXTRA_FILE_TOTAL, total)
        })
        if (!awaitDecision(KIND_FILE, peerName, header.name, header.size, FILE_APPROVAL_MS)) {
            output.writeByte(0); output.flush()
            throw IOException(tr("File declined") + ": " + header.name)
        }
        output.writeByte(1); output.flush()
        try {
            var lastEmit = 0L
            val saved = fileStore.save(header.name, header.size, input) { received, size ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastEmit >= 250L || received >= size) {
                    lastEmit = now
                    broadcast(ACTION_RECEIVE_PROGRESS, {
                        putExtra(EXTRA_PEER_NAME, peerName)
                        putExtra(EXTRA_FILE_NAME, header.name)
                        putExtra(EXTRA_FILE_SIZE, size)
                        putExtra(EXTRA_FILE_INDEX, index)
                        putExtra(EXTRA_FILE_TOTAL, total)
                        putExtra(EXTRA_FILE_BYTES, received)
                    })
                }
            }
            history.record(DIRECTION_IN, saved, header.size, peerName)
            peerStore.recordTransfer(peerId)
            output.writeByte(1); output.flush()
            broadcast(ACTION_FILE_RECEIVED, {
                putExtra(EXTRA_PEER_NAME, peerName)
                putExtra(EXTRA_FILE_NAME, saved)
                putExtra(EXTRA_FILE_SIZE, header.size)
                putExtra(EXTRA_FILE_INDEX, index)
                putExtra(EXTRA_FILE_TOTAL, total)
            })
            publishStatus(tr("Received") + " " + saved)
        } catch (e: Exception) {
            try { output.writeByte(0); output.flush() } catch (_: Exception) { }
            throw e
        }
    }

    private fun handleQrFallback(input: DataInputStream, output: DataOutputStream) {
        val tokenText = activePairingToken ?: throw IOException(tr("Scan the QR code shown on the receiver"))
        val tokenBytes = try { java.util.Base64.getUrlDecoder().decode(tokenText) } catch (e: Exception) { throw IOException(tr("Invalid pairing data"), e) }
        val session = try {
            AuthenticatedSessionCrypto.serverHandshake(input, output, tokenBytes, pairingTokenVault::consumeBytes)
        } finally { tokenBytes.fill(0) }
        rotatePairingToken()
        activeSessions.incrementAndGet()
        try {
            val secureInput = DataInputStream(AuthenticatedFrameInputStream(input, session.key, 0))
            val secureOutput = DataOutputStream(AuthenticatedFrameOutputStream(output, session.key, 1))
            while (!stopping.get()) {
                val savedName = handler.receiveNext(secureInput, secureOutput) ?: break
                broadcast(ACTION_FILE_RECEIVED, {
                    putExtra(EXTRA_PEER_NAME, tr("QR device"))
                    putExtra(EXTRA_FILE_NAME, savedName)
                    putExtra(EXTRA_FILE_SIZE, 0L)
                })
                publishStatus(tr("Received") + " " + savedName)
            }
        } finally {
            session.key.fill(0)
            activeSessions.decrementAndGet()
        }
    }

    // ------------------------------------------------------------------ approvals

    private fun resolveApproval(intent: Intent, accepted: Boolean) {
        val id = intent.getLongExtra(EXTRA_REQUEST_ID, -1L)
        pending[id]?.let { decision ->
            decision.accepted.set(accepted)
            decision.latch.countDown()
        }
    }

    private fun awaitDecision(kind: String, peerName: String, fileName: String, size: Long, timeoutMillis: Long): Boolean {
        val decision = PendingDecision(approvalSequence.incrementAndGet(), kind)
        pending[decision.id] = decision
        val requestCode = (decision.id % Int.MAX_VALUE).toInt()
        val accept = PendingIntent.getService(this, requestCode * 2,
            Intent(this, ReceiverForegroundService::class.java).setAction(ACTION_ACCEPT).putExtra(EXTRA_REQUEST_ID, decision.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val reject = PendingIntent.getService(this, requestCode * 2 + 1,
            Intent(this, ReceiverForegroundService::class.java).setAction(ACTION_REJECT).putExtra(EXTRA_REQUEST_ID, decision.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val isConnect = kind == KIND_CONNECT
        val title = if (isConnect) tr("Connection request") else tr("Incoming file")
        val text = if (isConnect) "$peerName " + tr("wants to send you files")
        else "$fileName · " + formatSize(size) + " " + tr("from") + " " + peerName
        val request = NotificationCompat.Builder(this, REQUEST_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text + ". " + if (isConnect) tr("Accept to allow this device to connect.") else tr("The file is saved only after you accept.")))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .addAction(android.R.drawable.checkbox_on_background, tr("Accept"), accept)
            .addAction(android.R.drawable.ic_delete, tr("Decline"), reject)
            .build()
        val notificationId = REQUEST_NOTIFICATION_BASE + (requestCode % 900)
        getSystemService(NotificationManager::class.java).notify(notificationId, request)
        broadcast(ACTION_INCOMING_REQUEST, {
            putExtra(EXTRA_REQUEST_ID, decision.id)
            putExtra(EXTRA_REQUEST_KIND, kind)
            putExtra(EXTRA_PEER_NAME, peerName)
            putExtra(EXTRA_REQUEST_NAME, fileName)
            putExtra(EXTRA_REQUEST_SIZE, size)
        })
        val accepted = try { decision.latch.await(timeoutMillis, TimeUnit.MILLISECONDS) && decision.accepted.get() }
            catch (_: InterruptedException) { false }
        pending.remove(decision.id)
        getSystemService(NotificationManager::class.java).cancel(notificationId)
        broadcast(ACTION_REQUEST_DONE, { putExtra(EXTRA_REQUEST_ID, decision.id) })
        return accepted && !stopping.get()
    }

    // ------------------------------------------------------------------ bluetooth (optional)

    private fun startBluetooth() {
        if (!bluetoothRunning.compareAndSet(false, true)) return
        Thread({
            try {
                val adapter = BluetoothAdapter.getDefaultAdapter() ?: throw IOException("Bluetooth unavailable")
                if (Build.VERSION.SDK_INT >= 31 &&
                    checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) throw SecurityException("Bluetooth permission required")
                val server = adapter.listenUsingRfcommWithServiceRecord(SERVICE_NAME, UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"))
                bluetoothServer = server
                publishStatus(tr("Receiving over Bluetooth"))
                while (!stopping.get()) {
                    val client = server.accept()
                    clients.add(client)
                    Thread({
                        try {
                            DataInputStream(BufferedInputStream(client.inputStream)).use { input ->
                                DataOutputStream(client.outputStream).use { output ->
                                    val saved = handler.receive(input, output)
                                    publishStatus(tr("Received") + " " + saved)
                                }
                            }
                        } catch (_: Exception) { } finally {
                            try { client.close() } catch (_: Exception) { }
                            clients.remove(client)
                        }
                    }, "SENDRO-Bluetooth-Receive").start()
                }
            } catch (e: Exception) {
                if (!stopping.get()) publishStatus(tr("Could not start Bluetooth receiving"))
            } finally {
                bluetoothServer = null
                bluetoothRunning.set(false)
                if (!wifiRunning.get()) stopSelf()
            }
        }, "SENDRO-Bluetooth-Receiver").start()
    }

    // ------------------------------------------------------------------ lifecycle / status

    private fun stopReceiver() {
        stopping.set(true)
        pending.values.forEach { it.accepted.set(false); it.latch.countDown() }
        pending.clear()
        sendStatusSnapshot(tr("Receiving is off"), running = false)
        clients.forEach { closeable -> try { closeable.close() } catch (_: Exception) { } }
        try { wifiServer?.close() } catch (_: Exception) { }
        try { bluetoothServer?.close() } catch (_: Exception) { }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, tr("Receiving status"), NotificationManager.IMPORTANCE_LOW)
                    .apply { description = tr("SENDRO receiving status") })
            manager.createNotificationChannel(
                NotificationChannel(REQUEST_CHANNEL_ID, tr("Connection and file requests"), NotificationManager.IMPORTANCE_HIGH)
                    .apply {
                        description = tr("Each incoming device and file needs your approval")
                        lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    })
        }
    }

    private fun buildStatusNotification(message: String): Notification {
        val openApp = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, STOP_CODE,
            Intent(this, ReceiverForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sendro)
            .setContentTitle("SENDRO · " + tr("Receiving"))
            .setContentText(message)
            .setContentIntent(openApp)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, tr("Turn off"), stop)
            .build()
    }

    private fun publishStatus(message: String) {
        if (stopping.get()) return
        updateNotification(message)
        sendStatusSnapshot(message)
    }

    private fun publishStatusSnapshot() {
        val running = wifiRunning.get() || bluetoothRunning.get()
        val message = when {
            !running -> tr("Receiving is off")
            activeSessions.get() > 0 -> tr("Receiving") + " · " + activeSessions.get() + " " + tr("device(s)")
            else -> tr("Visible to nearby devices")
        }
        sendStatusSnapshot(message, running)
    }

    private fun sendStatusSnapshot(message: String, running: Boolean = wifiRunning.get() || bluetoothRunning.get()) {
        broadcast(ACTION_STATUS_UPDATE, {
            putExtra(EXTRA_STATUS, message)
            putExtra(EXTRA_RECEIVER_RUNNING, running)
            putExtra(EXTRA_WIFI_DIRECT_ACTIVE, wifiDirectActive)
            putExtra(EXTRA_WIFI_DIRECT_HOST, wifiDirectHost ?: "")
            putExtra(EXTRA_PAIRING_TOKEN, activePairingToken ?: "")
            putExtra(EXTRA_ACTIVE_SESSIONS, activeSessions.get())
        })
    }

    private fun broadcast(action: String, extras: Intent.() -> Unit) {
        sendBroadcast(Intent(action).setPackage(packageName).apply(extras))
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildStatusNotification(message))
    }

    private fun formatSize(size: Long): String = when {
        size >= 1_073_741_824L -> "%.2f GB".format(size / 1_073_741_824.0)
        size >= 1_048_576L -> "%.1f MB".format(size / 1_048_576.0)
        size >= 1024L -> "%.1f KB".format(size / 1024.0)
        else -> "$size B"
    }

    private fun tr(text: String): String = Strings.tr(text)

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopReceiver()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopping.set(true)
        pending.values.forEach { it.accepted.set(false); it.latch.countDown() }
        clients.forEach { closeable -> try { closeable.close() } catch (_: Exception) { } }
        try { wifiServer?.close() } catch (_: Exception) { }
        try { bluetoothServer?.close() } catch (_: Exception) { }
        nsdRegistration?.let { try { nsdManager.unregisterService(it) } catch (_: Exception) { } }
        nsdRegistration = null
        wifiDirectSetupTimeout?.let(mainHandler::removeCallbacks)
        wifiDirectSetupTimeout = null
        wifiDirectController?.removeGroupAndClose()
        wifiDirectController = null
        wifiDirectHost = null
        wifiDirectActive = false
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_WIFI = "com.sendro.share.START_WIFI_RECEIVER"
        const val ACTION_START_WIFI_DIRECT = "com.sendro.share.START_WIFI_DIRECT_RECEIVER"
        const val ACTION_START_ALL = "com.sendro.share.START_ALL_RECEIVERS"
        const val ACTION_START_BLUETOOTH = "com.sendro.share.START_BLUETOOTH_RECEIVER"
        const val ACTION_STOP = "com.sendro.share.STOP_RECEIVER"
        const val ACTION_ACCEPT = "com.sendro.share.ACCEPT_INCOMING"
        const val ACTION_REJECT = "com.sendro.share.REJECT_INCOMING"
        const val ACTION_STATUS_UPDATE = "com.sendro.share.RECEIVER_STATUS_UPDATE"
        const val ACTION_INCOMING_REQUEST = "com.sendro.share.INCOMING_REQUEST"
        const val ACTION_REQUEST_DONE = "com.sendro.share.REQUEST_DONE"
        const val ACTION_PAIRING_TOKEN_UPDATE = "com.sendro.share.PAIRING_TOKEN_UPDATE"
        const val ACTION_QUERY_STATUS = "com.sendro.share.QUERY_RECEIVER_STATUS"
        const val ACTION_PEER_CONNECTED = "com.sendro.share.PEER_CONNECTED"
        const val ACTION_PEER_DISCONNECTED = "com.sendro.share.PEER_DISCONNECTED"
        const val ACTION_FILE_PENDING = "com.sendro.share.FILE_PENDING"
        const val ACTION_RECEIVE_PROGRESS = "com.sendro.share.RECEIVE_PROGRESS"
        const val ACTION_FILE_RECEIVED = "com.sendro.share.FILE_RECEIVED"
        const val ACTION_BATCH_COMPLETE = "com.sendro.share.BATCH_COMPLETE"

        const val EXTRA_STATUS = "status"
        const val EXTRA_RECEIVER_RUNNING = "receiver_running"
        const val EXTRA_ACTIVE_SESSIONS = "active_sessions"
        const val EXTRA_REQUEST_ID = "approval_request_id"
        const val EXTRA_REQUEST_KIND = "approval_request_kind"
        const val EXTRA_REQUEST_NAME = "approval_request_name"
        const val EXTRA_REQUEST_SIZE = "approval_request_size"
        const val EXTRA_PEER_NAME = "peer_name"
        const val EXTRA_PEER_ID = "peer_id"
        const val EXTRA_NEW_PAIR = "new_pair"
        const val EXTRA_FILE_NAME = "file_name"
        const val EXTRA_FILE_SIZE = "file_size"
        const val EXTRA_FILE_BYTES = "file_bytes"
        const val EXTRA_FILE_INDEX = "file_index"
        const val EXTRA_FILE_TOTAL = "file_total"
        const val EXTRA_BATCH_COUNT = "batch_count"
        const val EXTRA_PAIRING_TOKEN = "pairing_token"
        const val EXTRA_WIFI_DIRECT_ACTIVE = "wifi_direct_active"
        const val EXTRA_WIFI_DIRECT_HOST = "wifi_direct_host"

        const val KIND_CONNECT = "connect"
        const val KIND_FILE = "file"

        private const val CHANNEL_ID = "sendro_receiver_service"
        private const val REQUEST_CHANNEL_ID = "sendro_incoming_requests"
        private const val NOTIFICATION_ID = 4201
        private const val REQUEST_NOTIFICATION_BASE = 5000
        private const val STOP_CODE = 4203
        private const val WIFI_PORT = 43821
        private const val SERVICE_NAME = "SENDRO"
        private const val MAX_SESSIONS = 4
        private const val IDLE_TIMEOUT_MS = 15L * 60L * 1000L
        private const val FILE_APPROVAL_MS = 60L * 1000L
        private const val CONNECT_APPROVAL_MS = 90L * 1000L
        private const val REJECT_INSUFFICIENT_STORAGE = 2
    }
}
