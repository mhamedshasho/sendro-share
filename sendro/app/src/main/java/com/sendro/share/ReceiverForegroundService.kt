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
import androidx.core.app.NotificationCompat
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Owns incoming sockets independently of MainActivity. Requests are rejected unless explicitly approved. */
class ReceiverForegroundService : Service() {
    @Volatile private var wifiServer: ServerSocket? = null
    @Volatile private var bluetoothServer: BluetoothServerSocket? = null
    @Volatile private var activeWifiClient: Socket? = null
    @Volatile private var activeBluetoothClient: BluetoothSocket? = null
    @Volatile private var pendingDecision: PendingDecision? = null
    private val wifiRunning = AtomicBoolean(false)
    private val stopping = AtomicBoolean(false)
    private val nsdManager by lazy { getSystemService(NsdManager::class.java) }
    @Volatile private var nsdRegistration: NsdManager.RegistrationListener? = null
    private val bluetoothRunning = AtomicBoolean(false)
    private val approvalSequence = AtomicLong(System.currentTimeMillis().coerceAtLeast(1L) shl 10)
    private val pairingTokenVault = PairingTokenVault()
    @Volatile private var activePairingToken: String? = null
    @Volatile private var wifiDirectActive = false
    @Volatile private var wifiDirectHost: String? = null
    @Volatile private var wifiDirectPeerAddress: String? = null
    @Volatile private var wifiDirectController: WifiDirectController? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var wifiDirectSetupTimeout: Runnable? = null
    private val fileStore by lazy { IncomingFileStore(applicationContext) }
    private val pairedRoomRepository by lazy { PairedRoomRepository(applicationContext) }
    private val history by lazy { TransferHistoryRepository(applicationContext) }
    @Volatile private var activePairedRoomId: String? = null
    private val handler by lazy {
        IncomingTransferHandler(
            hasEnoughStorage = fileStore::hasEnoughStorage,
            awaitApproval = ::awaitIncomingApproval,
            saveIncoming = fileStore::save,
            recordTransfer = { direction, name, size -> history.record(direction, name, size) },
            receiveChatMessage = ::recordIncomingChatMessage
        )
    }
    private val bluetoothFileHandler by lazy {
        IncomingTransferHandler(
            hasEnoughStorage = fileStore::hasEnoughStorage,
            awaitApproval = { name, size ->
                awaitIncomingApproval(if (isChatMessageRecord(name)) "Bluetooth text file" else name, size)
            },
            saveIncoming = fileStore::save,
            recordTransfer = { direction, name, size -> history.record(direction, name, size) },
            supportChatMessages = false
        )
    }

    private data class PendingDecision(
        val id: Long,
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
            else publishStatus("رمز الاقتران غير صالح؛ أعد تشغيل الاستقبال")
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
            intent?.action == ACTION_START_BLUETOOTH ||
            intent?.action == ACTION_START_BOTH
        ) stopping.set(false)

        val notification = buildStatusNotification("جاهز لاستقبال الملفات")
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        when (intent?.action) {
            ACTION_START_WIFI -> startWifi()
            ACTION_START_WIFI_DIRECT -> startWifiDirect()
            ACTION_START_BLUETOOTH -> startBluetooth()
            ACTION_START_BOTH -> { startWifi(); startBluetooth() }
        }
        return START_NOT_STICKY
    }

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
                publishStatus("Wi-Fi Direct did not become ready. Stop receiving and retry, or select the same-network fallback.")
            }
        }
        wifiDirectSetupTimeout = setupTimeout
        mainHandler.postDelayed(setupTimeout, 45_000L)
        nsdRegistration?.let { listener -> try { nsdManager.unregisterService(listener) } catch (_: Exception) { } }
        nsdRegistration = null
        startWifi(registerNsd = false)
        wifiDirectController?.close()
        wifiDirectController = WifiDirectController(
            this,
            onPeers = { },
            onConnection = { connection ->
                if (connection == null) {
                    wifiDirectHost = null
                    wifiDirectPeerAddress = null
                } else if (connection.isGroupOwner) {
                    wifiDirectHost = connection.groupOwnerHost
                    wifiDirectPeerAddress = connection.peerDeviceAddresses.firstOrNull()
                    wifiDirectSetupTimeout?.let(mainHandler::removeCallbacks)
                    wifiDirectSetupTimeout = null
                    publishStatus("استقبال Wi-Fi Direct جاهز · ${connection.groupOwnerHost}:$WIFI_PORT")
                } else {
                    wifiDirectHost = null
                    wifiDirectPeerAddress = null
                    publishStatus("لم يصبح هذا الجهاز مضيف مجموعة Wi-Fi Direct؛ أعد المحاولة أو استخدم شبكة Wi-Fi الحالية")
                }
            },
            onStatus = { message -> publishStatus(message) }
        ).also { it.createReceiverGroup() }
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
                publishStatus(if (wifiDirectActive) "خادم Wi-Fi Direct يعمل؛ بانتظار تكوين الاتصال" else "استقبال Wi-Fi يعمل · المنفذ $WIFI_PORT")
                while (!server.isClosed && !stopping.get()) {
                    val client = server.accept()
                    activeWifiClient = client
                    try {
                        client.soTimeout = 75_000
                        DataInputStream(BufferedInputStream(client.getInputStream())).use { input ->
                            DataOutputStream(client.getOutputStream()).use { output ->
                                val tokenBytes = activePairingToken?.let { tokenText ->
                                    try { java.util.Base64.getUrlDecoder().decode(tokenText) }
                                    catch (e: Exception) { throw IOException("بيانات الاقتران غير صالحة", e) }
                                }
                                val savedCredentials = pairedRoomRepository.load().mapNotNull { room ->
                                    try { room.credentialBytes() } catch (_: Exception) { null }
                                }
                                val candidates = listOfNotNull(tokenBytes) + savedCredentials
                                if (candidates.isEmpty()) throw IOException("لا توجد بيانات اقتران؛ اعرض رمز QR أولاً")
                                var authenticatedWithQr = false
                                val handshake = try {
                                    AuthenticatedSessionCrypto.serverHandshakeWithCandidates(input, output, candidates) { candidate ->
                                        if (tokenBytes != null && java.security.MessageDigest.isEqual(candidate, tokenBytes)) {
                                            pairingTokenVault.consumeBytes(candidate).also { authenticatedWithQr = it }
                                        } else pairedRoomRepository.findByCredential(candidate) != null
                                    }
                                } catch (e: Exception) {
                                    tokenBytes?.fill(0)
                                    savedCredentials.forEach { it.fill(0) }
                                    throw e
                                }
                                val session = handshake.session
                                try {
                                    if (authenticatedWithQr) rotatePairingToken()
                                    var authenticatedRoomId: String? = null
                                    if (authenticatedWithQr) {
                                        val roomCredential = AuthenticatedSessionCrypto.derivePairingCredential(session.key)
                                        try {
                                            val remoteHost = client.inetAddress?.hostAddress
                                                ?: throw IOException("Could not identify paired device address")
                                            val room = pairedRoomRepository.upsert(
                                                credentialBytes = roomCredential,
                                                name = "SENDRO · ${remoteHost.take(40)}",
                                                host = remoteHost,
                                                port = WIFI_PORT,
                                                transport = if (wifiDirectActive) "direct" else "wifi",
                                                wifiDirectPeerAddress = if (wifiDirectActive) wifiDirectPeerAddress else null
                                            )
                                            authenticatedRoomId = room.id
                                            sendBroadcast(Intent(ACTION_PAIRED_ROOM_UPDATE).setPackage(packageName))
                                        } finally { roomCredential.fill(0) }
                                    } else {
                                        authenticatedRoomId = pairedRoomRepository
                                            .findByCredential(handshake.credentialUsed)?.id
                                    }
                                    activePairedRoomId = authenticatedRoomId
                                    val secureInput = DataInputStream(
                                        AuthenticatedFrameInputStream(input, session.key, 0)
                                    )
                                    val secureOutput = DataOutputStream(
                                        AuthenticatedFrameOutputStream(output, session.key, 1)
                                    )
                                    while (!stopping.get()) {
                                        val savedName = handler.receiveNext(secureInput, secureOutput) ?: break
                                        publishReceiveResult(savedName)
                                    }
                                } finally {
                                    handshake.credentialUsed.fill(0)
                                    tokenBytes?.fill(0)
                                    savedCredentials.forEach { it.fill(0) }
                                    session.key.fill(0)
                                }
                            }
                        }
                    } catch (e: Exception) {
                        if (!stopping.get()) publishStatus("فشل استقبال Wi-Fi: " + (e.localizedMessage ?: "خطأ"))
                    } finally {
                        try { client.close() } catch (_: Exception) {}
                        if (activeWifiClient === client) activeWifiClient = null
                    }
                }
            } catch (e: Exception) {
                if (!stopping.get()) publishStatus("تعذر تشغيل استقبال Wi-Fi: " + (e.localizedMessage ?: "خطأ"))
            } finally {
                nsdRegistration?.let { listener ->
                    try { nsdManager.unregisterService(listener) } catch (_: Exception) { }
                }
                nsdRegistration = null
                wifiServer = null
                wifiRunning.set(false)
                wifiDirectSetupTimeout?.let(mainHandler::removeCallbacks)
                wifiDirectSetupTimeout = null
                wifiDirectController?.removeGroupAndClose()
                wifiDirectController = null
                wifiDirectActive = false
                wifiDirectHost = null
                sendStatusSnapshot(
                    if (bluetoothRunning.get()) "استقبال Bluetooth يعمل"
                    else if (stopping.get()) "تم إيقاف الاستقبال"
                    else "تم إيقاف استقبال Wi-Fi"
                )
                if (!bluetoothRunning.get()) stopSelf()
            }
        }, "SENDRO-WiFi-Receiver").start()
    }

    private fun rotatePairingToken() {
        val token = pairingTokenVault.issue()
        activePairingToken = token
        sendBroadcast(Intent(ACTION_PAIRING_TOKEN_UPDATE).setPackage(packageName)
            .putExtra(EXTRA_PAIRING_TOKEN, token))
    }

    private fun registerWifiService(port: Int) {
        if (nsdRegistration != null) return
        val info = NsdServiceInfo().apply {
            val deviceName = getSharedPreferences("sendro_profile", MODE_PRIVATE).getString("name", Build.MODEL) ?: Build.MODEL
            serviceName = "SENDRO-" + deviceName.take(18)
            serviceType = "_sendro._tcp."
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) { }
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                nsdRegistration = null
            }
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) { }
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                nsdRegistration = null
            }
        }
        nsdRegistration = listener
        try { nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
        catch (_: Exception) { nsdRegistration = null }
    }

    private fun startBluetooth() {
        if (!bluetoothRunning.compareAndSet(false, true)) return
        Thread({
            try {
                val adapter = BluetoothAdapter.getDefaultAdapter() ?: throw IOException("Bluetooth unavailable")
                if (Build.VERSION.SDK_INT >= 31 &&
                    checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) throw SecurityException("Bluetooth permission required")
                val server = adapter.listenUsingRfcommWithServiceRecord(
                    SERVICE_NAME, UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
                )
                bluetoothServer = server
                publishStatus("استقبال Bluetooth يعمل")
                while (!stopping.get()) {
                    val client = server.accept()
                    activeBluetoothClient = client
                    try {
                        DataInputStream(BufferedInputStream(client.inputStream)).use { input ->
                            DataOutputStream(client.outputStream).use { output ->
                                val savedName = bluetoothFileHandler.receive(input, output)
                                publishReceiveResult(savedName)
                            }
                        }
                    } catch (e: Exception) {
                        if (!stopping.get()) publishStatus("فشل استقبال Bluetooth: " + (e.localizedMessage ?: "خطأ"))
                    } finally {
                        try { client.close() } catch (_: Exception) {}
                        if (activeBluetoothClient === client) activeBluetoothClient = null
                    }
                }
            } catch (e: Exception) {
                if (!stopping.get()) publishStatus("تعذر تشغيل استقبال Bluetooth: " + (e.localizedMessage ?: "خطأ"))
            } finally {
                bluetoothServer = null
                bluetoothRunning.set(false)
                sendStatusSnapshot(
                    if (wifiRunning.get() && wifiDirectActive) "استقبال Wi-Fi Direct يعمل"
                    else if (wifiRunning.get()) "استقبال Wi-Fi يعمل · المنفذ $WIFI_PORT"
                    else if (stopping.get()) "تم إيقاف الاستقبال"
                    else "تم إيقاف استقبال Bluetooth"
                )
                if (!wifiRunning.get()) stopSelf()
            }
        }, "SENDRO-Bluetooth-Receiver").start()
    }

    private fun resolveApproval(intent: Intent, accepted: Boolean) {
        val requestId = intent.getLongExtra(EXTRA_REQUEST_ID, -1L)
        synchronized(this) {
            val current = pendingDecision
            if (current != null && current.id == requestId) {
                current.accepted.set(accepted)
                current.latch.countDown()
            }
        }
    }

    private fun recordIncomingChatMessage(text: String) {
        ChatMessageRepository(chatHistoryFile(filesDir, activePairedRoomId))
            .append(ChatDirection.INCOMING, text)
        sendBroadcast(Intent(ACTION_CHAT_MESSAGE).setPackage(packageName)
            .putExtra(EXTRA_ROOM_ID, activePairedRoomId.orEmpty()))
        publishStatus("تم استقبال رسالة SENDRO")
    }

    private fun publishReceiveResult(result: String) {
        if (result == CHAT_MESSAGE_RECEIVED_MARKER) publishStatus("تم استقبال رسالة SENDRO")
        else publishStatus("تم استقبال الملف: $result")
    }

    private fun awaitIncomingApproval(name: String, size: Long): Boolean {
        val decision = PendingDecision(id = approvalSequence.incrementAndGet())
        synchronized(this) {
            if (pendingDecision != null) return false
            pendingDecision = decision
        }
        val requestCode = ((decision.id xor (decision.id ushr 32)) and 0x3FFFFFFFL).toInt()
        val acceptIntent = Intent(this, ReceiverForegroundService::class.java)
            .setAction(ACTION_ACCEPT).putExtra(EXTRA_REQUEST_ID, decision.id)
        val rejectIntent = Intent(this, ReceiverForegroundService::class.java)
            .setAction(ACTION_REJECT).putExtra(EXTRA_REQUEST_ID, decision.id)
        val accept = PendingIntent.getService(this, requestCode * 2,
            acceptIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val reject = PendingIntent.getService(this, requestCode * 2 + 1,
            rejectIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val isMessage = isChatMessageRecord(name)
        val requestLabel = if (isMessage) "رسالة نصية جديدة" else "طلب استقبال ملف"
        val requestDescription = if (isMessage) "هل تريد استقبال رسالة نصية؟ (${formatSize(size)})" else "هل تريد استقبال الملف $name (${formatSize(size)})؟"
        val request = NotificationCompat.Builder(this, REQUEST_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(requestLabel)
            .setContentText(if (isMessage) "رسالة SENDRO · ${formatSize(size)}" else "$name · ${formatSize(size)}")
            .setStyle(NotificationCompat.BigTextStyle().bigText(requestDescription))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .addAction(android.R.drawable.checkbox_on_background, "قبول", accept)
            .addAction(android.R.drawable.ic_delete, "رفض", reject)
            .build()
        getSystemService(NotificationManager::class.java).notify(REQUEST_NOTIFICATION_ID, request)
        sendBroadcast(Intent(ACTION_INCOMING_REQUEST).setPackage(packageName)
            .putExtra(EXTRA_REQUEST_ID, decision.id)
            .putExtra(EXTRA_REQUEST_NAME, name)
            .putExtra(EXTRA_REQUEST_SIZE, size))
        val accepted = try { decision.latch.await(60, TimeUnit.SECONDS) && decision.accepted.get() }
            catch (_: InterruptedException) { false }
        synchronized(this) { if (pendingDecision === decision) pendingDecision = null }
        getSystemService(NotificationManager::class.java).cancel(REQUEST_NOTIFICATION_ID)
        sendBroadcast(Intent(ACTION_INCOMING_REQUEST_FINISHED).setPackage(packageName)
            .putExtra(EXTRA_REQUEST_ID, decision.id))
        return accepted && !stopping.get()
    }

    private fun stopReceiver() {
        stopping.set(true)
        pendingDecision?.let { it.accepted.set(false); it.latch.countDown() }
        val stoppedMessage = "تم إيقاف الاستقبال"
        sendStatusSnapshot(stoppedMessage, running = false)
        try { activeWifiClient?.close() } catch (_: Exception) {}
        try { activeBluetoothClient?.close() } catch (_: Exception) {}
        try { wifiServer?.close() } catch (_: Exception) {}
        try { bluetoothServer?.close() } catch (_: Exception) {}
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "حالة استقبال SENDRO", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "حالة خدمة استقبال الملفات" })
            manager.createNotificationChannel(
                NotificationChannel(REQUEST_CHANNEL_ID, "طلبات استقبال الملفات", NotificationManager.IMPORTANCE_HIGH)
                    .apply {
                        description = "تحتاج إلى قبول أو رفض كل ملف وارد"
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
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("SENDRO · استقبال الملفات")
            .setContentText(message)
            .setContentIntent(openApp)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "إيقاف الاستقبال", stop)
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
            wifiRunning.get() && bluetoothRunning.get() -> "استقبال Wi-Fi وBluetooth يعمل"
            wifiRunning.get() && wifiDirectActive && !wifiDirectHost.isNullOrBlank() -> "استقبال Wi-Fi Direct جاهز · ${wifiDirectHost}:$WIFI_PORT"
            wifiRunning.get() && wifiDirectActive -> "استقبال Wi-Fi Direct يعمل؛ بانتظار تكوين الاتصال"
            wifiRunning.get() -> "استقبال Wi-Fi يعمل · المنفذ $WIFI_PORT"
            bluetoothRunning.get() -> "استقبال Bluetooth يعمل"
            else -> "الاستقبال متوقف"
        }
        sendStatusSnapshot(message, running)
    }

    private fun sendStatusSnapshot(message: String, running: Boolean = wifiRunning.get() || bluetoothRunning.get()) {
        sendBroadcast(Intent(ACTION_STATUS_UPDATE).setPackage(packageName)
            .putExtra(EXTRA_STATUS, message)
            .putExtra(EXTRA_RECEIVER_RUNNING, running)
            .putExtra(EXTRA_WIFI_DIRECT_ACTIVE, wifiDirectActive)
            .putExtra(EXTRA_WIFI_DIRECT_HOST, wifiDirectHost ?: "")
            .putExtra(EXTRA_PAIRING_TOKEN, activePairingToken ?: ""))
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

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15 enforces a time budget for dataSync foreground services.
        stopReceiver()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopping.set(true)
        pendingDecision?.let { it.accepted.set(false); it.latch.countDown() }
        try { activeWifiClient?.close() } catch (_: Exception) {}
        try { activeBluetoothClient?.close() } catch (_: Exception) {}
        try { wifiServer?.close() } catch (_: Exception) {}
        try { bluetoothServer?.close() } catch (_: Exception) {}
        nsdRegistration?.let { try { nsdManager.unregisterService(it) } catch (_: Exception) {} }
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
        const val ACTION_START_BLUETOOTH = "com.sendro.share.START_BLUETOOTH_RECEIVER"
        const val ACTION_START_BOTH = "com.sendro.share.START_BOTH_RECEIVERS"
        const val ACTION_STOP = "com.sendro.share.STOP_RECEIVER"
        const val ACTION_ACCEPT = "com.sendro.share.ACCEPT_INCOMING"
        const val ACTION_REJECT = "com.sendro.share.REJECT_INCOMING"
        const val ACTION_STATUS_UPDATE = "com.sendro.share.RECEIVER_STATUS_UPDATE"
        const val ACTION_INCOMING_REQUEST = "com.sendro.share.INCOMING_REQUEST"
        const val ACTION_INCOMING_REQUEST_FINISHED = "com.sendro.share.INCOMING_REQUEST_FINISHED"
        const val ACTION_CHAT_MESSAGE = "com.sendro.share.CHAT_MESSAGE"
        const val ACTION_PAIRED_ROOM_UPDATE = "com.sendro.share.PAIRED_ROOM_UPDATE"
        const val ACTION_PAIRING_TOKEN_UPDATE = "com.sendro.share.PAIRING_TOKEN_UPDATE"
        const val ACTION_QUERY_STATUS = "com.sendro.share.QUERY_RECEIVER_STATUS"
        const val EXTRA_STATUS = "status"
        const val EXTRA_RECEIVER_RUNNING = "receiver_running"
        const val EXTRA_REQUEST_ID = "approval_request_id"
        const val EXTRA_REQUEST_NAME = "approval_request_name"
        const val EXTRA_REQUEST_SIZE = "approval_request_size"
        const val EXTRA_PAIRING_TOKEN = "pairing_token"
        const val EXTRA_WIFI_DIRECT_ACTIVE = "wifi_direct_active"
        const val EXTRA_WIFI_DIRECT_HOST = "wifi_direct_host"
        const val EXTRA_ROOM_ID = "paired_room_id"
        private const val CHANNEL_ID = "sendro_receiver_service"
        private const val REQUEST_CHANNEL_ID = "sendro_incoming_requests"
        private const val NOTIFICATION_ID = 4201
        private const val REQUEST_NOTIFICATION_ID = 4202
        private const val STOP_CODE = 4203
        private const val WIFI_PORT = 43821
        private const val SERVICE_NAME = "SENDRO"
    }
}
