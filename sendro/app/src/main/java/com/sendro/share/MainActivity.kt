package com.sendro.share

import android.annotation.SuppressLint

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.ContentValues
import android.content.ClipboardManager
import android.content.ClipData
import android.content.pm.PackageManager
import android.content.pm.ApplicationInfo
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.StatFs
import android.os.Environment
import android.graphics.Bitmap
import android.net.Uri
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.p2p.WifiP2pDevice
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private var appTheme by mutableStateOf("white_red")
private val Forest: Color get() = when (appTheme) { "black_red" -> Color(0xFFF5F5F5); "blue_white" -> Color(0xFF1557A6); else -> Color(0xFFD62828) }
private val Green: Color get() = when (appTheme) { "black_red" -> Color(0xFFE04444); "blue_white" -> Color(0xFF2878D0); else -> Color(0xFFE04444) }
private val Gold: Color get() = when (appTheme) { "black_red" -> Color(0xFFFF7777); "blue_white" -> Color(0xFF76B7FF); else -> Color(0xFFB51F2B) }
private val Canvas: Color get() = when (appTheme) { "black_red" -> Color(0xFF101012); "blue_white" -> Color(0xFFF0F6FF); else -> Color(0xFFFFF5F5) }
private val Ink: Color get() = if (appTheme == "black_red") Color(0xFFF5F5F5) else Color(0xFF20232A)
private const val WIFI_PORT = 43821
private const val SERVICE_NAME = "SENDRO"
private const val NOTIFICATION_CHANNEL_ID = "sendro_transfers"
private const val NOTIFICATION_ID = 4101
private const val UPDATE_NOTIFICATION_CHANNEL_ID = "sendro_updates"
private const val UPDATE_NOTIFICATION_ID = 4102
private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

private data class NearbyPeer(val name: String, val host: String, val port: Int)

private data class IncomingTransferRequest(
    val requestId: Long,
    val name: String,
    val size: Long,
    val isMessage: Boolean,
    val respond: (Boolean) -> Unit
)

class MainActivity : ComponentActivity() {
    private var vpnActive by mutableStateOf(false)
    private var networkRevision by mutableIntStateOf(0)
    private var networkCallbackRegistered = false
    private val defaultNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) = refreshNetworkState()
        override fun onLost(network: android.net.Network) = refreshNetworkState()
        override fun onCapabilitiesChanged(network: android.net.Network, networkCapabilities: NetworkCapabilities) = refreshNetworkState()
    }

    private fun refreshNetworkState() {
        runOnUiThread {
            networkRevision++
            refreshVpnStatus()
        }
    }
    private var receiverServiceStatus by mutableStateOf("")
    private var receiverIsRunning by mutableStateOf(false)
    private var receiverWifiDirectActive by mutableStateOf(false)
    private var receiverWifiDirectHost by mutableStateOf("")
    private var activePairingToken by mutableStateOf<String?>(null)
    private var pairedRoomRevision by mutableIntStateOf(0)
    private var requestedChatRoomId by mutableStateOf<String?>(null)
    private val receiverStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            when (intent?.action) {
                ReceiverForegroundService.ACTION_STATUS_UPDATE -> {
                    val message = intent.getStringExtra(ReceiverForegroundService.EXTRA_STATUS) ?: return
                    receiverServiceStatus = message
                    receiverIsRunning = intent.getBooleanExtra(ReceiverForegroundService.EXTRA_RECEIVER_RUNNING, false)
                    receiverWifiDirectActive = intent.getBooleanExtra(ReceiverForegroundService.EXTRA_WIFI_DIRECT_ACTIVE, false)
                    receiverWifiDirectHost = intent.getStringExtra(ReceiverForegroundService.EXTRA_WIFI_DIRECT_HOST).orEmpty()
                    if (intent.hasExtra(ReceiverForegroundService.EXTRA_PAIRING_TOKEN)) {
                        activePairingToken = intent.getStringExtra(ReceiverForegroundService.EXTRA_PAIRING_TOKEN)
                            ?.takeIf { it.isNotBlank() }
                    }
                }
                ReceiverForegroundService.ACTION_PAIRING_TOKEN_UPDATE -> {
                    activePairingToken = intent.getStringExtra(ReceiverForegroundService.EXTRA_PAIRING_TOKEN)
                }
                ReceiverForegroundService.ACTION_INCOMING_REQUEST -> {
                    val requestId = intent.getLongExtra(ReceiverForegroundService.EXTRA_REQUEST_ID, -1L)
                    val requestName = intent.getStringExtra(ReceiverForegroundService.EXTRA_REQUEST_NAME) ?: return
                    val requestSize = intent.getLongExtra(ReceiverForegroundService.EXTRA_REQUEST_SIZE, -1L)
                    if (requestId < 0L || requestSize < 0L) return
                    incomingRequest = IncomingTransferRequest(requestId, requestName, requestSize, isChatMessageRecord(requestName)) { accepted ->
                        val action = if (accepted) ReceiverForegroundService.ACTION_ACCEPT else ReceiverForegroundService.ACTION_REJECT
                        startService(Intent(this@MainActivity, ReceiverForegroundService::class.java)
                            .setAction(action)
                            .putExtra(ReceiverForegroundService.EXTRA_REQUEST_ID, requestId))
                        incomingRequest = null
                    }
                }
                ReceiverForegroundService.ACTION_INCOMING_REQUEST_FINISHED -> {
                    val requestId = intent.getLongExtra(ReceiverForegroundService.EXTRA_REQUEST_ID, -1L)
                    if (incomingRequest?.requestId == requestId) incomingRequest = null
                }
                ReceiverForegroundService.ACTION_CHAT_MESSAGE -> {
                    requestedChatRoomId = intent.getStringExtra(ReceiverForegroundService.EXTRA_ROOM_ID)
                        ?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
                    chatRevision++
                }
                ReceiverForegroundService.ACTION_PAIRED_ROOM_UPDATE -> pairedRoomRevision++
            }
        }
    }
    private var receiverStatusRegistered = false
    @Volatile private var activeWifiSocket: Socket? = null
    @Volatile private var activeBluetoothSocket: BluetoothSocket? = null
    @Volatile private var transferCancellationRequested = false
    private var wifiServer: ServerSocket? = null
    private var bluetoothServer: BluetoothServerSocket? = null
    private val wifiReceiverActive = AtomicBoolean(false)
    private val bluetoothReceiverActive = AtomicBoolean(false)
    private val adapter: BluetoothAdapter? get() = BluetoothAdapter.getDefaultAdapter()
    private val nsdManager: NsdManager by lazy { getSystemService(NsdManager::class.java) }
    private var wifiDirectController: WifiDirectController? = null
    private var nsdRegistration: NsdManager.RegistrationListener? = null
    private var nsdDiscovery: NsdManager.DiscoveryListener? = null
    private val discoveredPeers = linkedMapOf<String, NearbyPeer>()
    private var discoveryGeneration = 0
    private var incomingRequest by mutableStateOf<IncomingTransferRequest?>(null)
    private var chatRevision by mutableIntStateOf(0)
    private fun chatRepositoryForRoom(roomId: String?): ChatMessageRepository =
        ChatMessageRepository(chatHistoryFile(filesDir, roomId))
    private val pairedRoomRepository by lazy { PairedRoomRepository(applicationContext) }
    private var transferHistory by mutableStateOf<List<TransferHistoryEntry>>(emptyList())
    private var showClearHistoryDialog by mutableStateOf(false)
    private var availableUpdate by mutableStateOf<AppUpdateInfo?>(null)
    private val updateCheckInProgress = AtomicBoolean(false)

    private fun scheduleBackgroundUpdateChecks() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<AppUpdateWorker>(12, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            AppUpdateWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    private fun checkForUpdatesIfDue() {
        if (!updateCheckInProgress.compareAndSet(false, true)) return
        lifecycleScope.launch {
            val prefs = getSharedPreferences("sendro_updates", MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val sixHours = 6L * 60L * 60L * 1000L
            try {
                val cachedTag = prefs.getString("latest_tag", null)
                val cachedVersion = prefs.getString("latest_version", null)
                val cachedName = prefs.getString("latest_name", null)
                val cachedUrl = prefs.getString("latest_url", null)
                if (now - prefs.getLong("last_check", 0L) < sixHours) {
                    if (cachedTag != null && cachedVersion != null && cachedUrl != null &&
                        AppUpdateChecker.isNewerVersion(cachedVersion, BuildConfig.VERSION_NAME)) {
                        val cachedUpdate = AppUpdateInfo(cachedTag, cachedVersion, cachedName ?: "SENDRO $cachedVersion", cachedUrl)
                        availableUpdate = cachedUpdate
                        if (prefs.getString("last_notified_tag", null) != cachedTag &&
                            postUpdateNotification(cachedUpdate)) {
                            prefs.edit().putString("last_notified_tag", cachedTag).apply()
                        }
                    }
                    return@launch
                }
                prefs.edit().putLong("last_check", now).apply()
                val update = withContext(Dispatchers.IO) { AppUpdateChecker.fetchLatestRelease() }
                if (update == null) return@launch
                prefs.edit()
                    .putString("latest_tag", update.tag)
                    .putString("latest_version", update.version)
                    .putString("latest_name", update.releaseName)
                    .putString("latest_url", update.releaseUrl)
                    .apply()
                if (AppUpdateChecker.isNewerVersion(update.version, BuildConfig.VERSION_NAME)) {
                    availableUpdate = update
                    if (prefs.getString("last_notified_tag", null) != update.tag &&
                        postUpdateNotification(update)) {
                        prefs.edit().putString("last_notified_tag", update.tag).apply()
                    }
                } else {
                    availableUpdate = null
                }
            } catch (_: Exception) {
                // Update checks are best-effort; offline use and file transfers must remain unaffected.
            } finally {
                updateCheckInProgress.set(false)
            }
        }
    }

    private fun postUpdateNotification(update: AppUpdateInfo): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return false
        val releaseIntent = PendingIntent.getActivity(
            this, UPDATE_NOTIFICATION_ID,
            Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, UPDATE_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sendro)
            .setContentTitle("يتوفر تحديث جديد من SENDRO")
            .setContentText("الإصدار ${update.version} متاح الآن. افتح تفاصيل الإصدار لمعرفة طريقة التحديث.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("الإصدار ${update.version} متاح الآن. إذا ثبّت SENDRO من Aptoide، حدّث التطبيق من صفحة SENDRO في Aptoide للحفاظ على توافق توقيع المتجر."))
            .setContentIntent(releaseIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        return try {
            NotificationManagerCompat.from(this).notify(UPDATE_NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false // The in-app update prompt remains available.
        }
    }

    private fun openUpdateDetails(update: AppUpdateInfo) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl)))
        } catch (_: Exception) { }
    }

    private fun awaitIncomingApproval(name: String, size: Long): Boolean {
        val latch = CountDownLatch(1)
        val decision = AtomicBoolean(false)
        val request = IncomingTransferRequest(-1L, name, size, isChatMessageRecord(name)) { accepted ->
            decision.set(accepted)
            latch.countDown()
        }
        runOnUiThread {
            if (incomingRequest == null) incomingRequest = request
            else latch.countDown()
        }
        val completed = try { latch.await(60, TimeUnit.SECONDS) } catch (_: InterruptedException) { false }
        runOnUiThread { if (incomingRequest === request) incomingRequest = null }
        return completed && decision.get()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createNotificationChannel()
        transferHistory = loadTransferHistory()
        appTheme = getSharedPreferences("sendro_profile", MODE_PRIVATE).getString("theme", "white_red") ?: "white_red"
        setContent { SendroScreen() }
        scheduleBackgroundUpdateChecks()
        checkForUpdatesIfDue()
    }

    private val transferHistoryRepository by lazy { TransferHistoryRepository(applicationContext) }

    private fun loadTransferHistory(): List<TransferHistoryEntry> =
        transferHistoryRepository.load()

    private fun recordTransfer(direction: String, name: String, sizeBytes: Long) {
        runOnUiThread {
            transferHistory = transferHistoryRepository.record(direction, name, sizeBytes)
        }
    }

    private fun clearTransferHistory() {
        transferHistoryRepository.clear()
        transferHistory = emptyList()
        showClearHistoryDialog = false
    }

    private fun cancelActiveTransfer() {
        transferCancellationRequested = true
        val wifi = activeWifiSocket
        val bluetooth = activeBluetoothSocket
        try { wifi?.close() } catch (_: Exception) { }
        try { bluetooth?.close() } catch (_: Exception) { }
        if (activeWifiSocket === wifi) activeWifiSocket = null
        if (activeBluetoothSocket === bluetooth) activeBluetoothSocket = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "إشعارات النقل",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "إشعارات إرسال واستقبال الملفات عبر SENDRO" }
            val updateChannel = NotificationChannel(
                UPDATE_NOTIFICATION_CHANNEL_ID,
                "تحديثات SENDRO",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "تنبيهات عند توفر إصدار جديد من SENDRO" }
            manager.createNotificationChannel(channel)
            manager.createNotificationChannel(updateChannel)
        }
    }

    private fun postTransferNotification(title: String, message: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sendro)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification) }
        catch (_: SecurityException) { /* Notifications are optional if permission is denied. */ }
    }

    private fun notifyForStatus(message: String) {
        when {
            message.startsWith("Received:") -> postTransferNotification("اكتمل الاستقبال", message.removePrefix("Received:").trim())
            message.startsWith("Sent successfully:") || message.startsWith("Sent over Bluetooth:") ->
                postTransferNotification("اكتمل الإرسال", message.substringAfter(":").trim())
            message.contains("failed", ignoreCase = true) || message.contains("تعذّر", ignoreCase = true) ->
                postTransferNotification("تعذّر نقل الملف", message)
        }
    }

    private fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun hasBluetoothConnect(): Boolean = Build.VERSION.SDK_INT < 31 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun localIp(): String {
        val fallback = "Connect to the same Wi-Fi network"
        return try {
            val connectivity = getSystemService(ConnectivityManager::class.java)
            val candidates = connectivity.allNetworks.mapNotNull { network ->
                val capabilities = connectivity.getNetworkCapabilities(network) ?: return@mapNotNull null
                val priority = when {
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> 0
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> 1
                    else -> return@mapNotNull null
                }
                val address = connectivity.getLinkProperties(network)?.linkAddresses
                    ?.asSequence()
                    ?.map { it.address }
                    ?.filterIsInstance<java.net.Inet4Address>()
                    ?.firstOrNull { it.isSiteLocalAddress && !it.isLoopbackAddress && !it.isMulticastAddress }
                address?.hostAddress?.let { priority to it }
            }
            candidates.minByOrNull { it.first }?.second ?: fallback
        } catch (_: Exception) {
            fallback
        }
    }

    private fun exportInstalledApp(app: ApplicationInfo): File {
        val packageInfo = if (Build.VERSION.SDK_INT >= 33) {
            packageManager.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(app.packageName, PackageManager.GET_META_DATA)
        }
        val appName = app.loadLabel(packageManager).toString()
            .replace(Regex("[^A-Za-z0-9._ -]"), "_").take(60).ifBlank { "app" }
        val baseApk = File(app.sourceDir)
        if (!baseApk.isFile) throw IOException("APK source is unavailable")
        val splits = packageInfo.applicationInfo?.splitSourceDirs?.map(::File).orEmpty().filter { it.isFile }
        if (splits.isEmpty()) {
            val output = File(cacheDir, "$appName-${app.packageName}.apk")
            baseApk.inputStream().use { input -> output.outputStream().use { input.copyTo(it) } }
            return output
        }
        val output = File(cacheDir, "$appName-${app.packageName}-split-apks.zip")
        ZipOutputStream(output.outputStream().buffered()).use { zip ->
            (listOf(baseApk) + splits).forEach { source ->
                zip.putNextEntry(ZipEntry(source.name))
                source.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return output
    }

    private val incomingFileStore by lazy { IncomingFileStore(applicationContext) }

    private fun hasEnoughStorage(size: Long): Boolean =
        incomingFileStore.hasEnoughStorage(size)

    private fun saveIncoming(name: String, size: Long, input: DataInputStream): String =
        incomingFileStore.save(name, size, input)

    private val incomingTransferHandler by lazy {
        IncomingTransferHandler(
            hasEnoughStorage = ::hasEnoughStorage,
            awaitApproval = ::awaitIncomingApproval,
            saveIncoming = ::saveIncoming,
            recordTransfer = ::recordTransfer,
            supportChatMessages = false
        )
    }

    private fun receiveFrom(socket: Socket): String {
        socket.use {
            it.soTimeout = 30_000
            val input = DataInputStream(BufferedInputStream(it.getInputStream()))
            val output = DataOutputStream(it.getOutputStream())
            return incomingTransferHandler.receive(input, output)
        }
    }

    private fun registerWifiService(port: Int) {
        if (nsdRegistration != null) return
        val info = NsdServiceInfo().apply {
            serviceName = "SENDRO-" + Build.MODEL.take(18)
            serviceType = "_sendro._tcp."
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) { }
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { nsdRegistration = null }
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) { nsdRegistration = null }
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { }
        }
        nsdRegistration = listener
        try { nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
        catch (_: Exception) { nsdRegistration = null }
    }

    private fun discoverNearby(onUpdate: (List<NearbyPeer>) -> Unit) {
        if (nsdDiscovery != null) return
        discoveredPeers.clear()
        val generation = ++discoveryGeneration
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) { }
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                if (generation != discoveryGeneration) return
                nsdDiscovery = null
                discoveredPeers.clear()
                onUpdate(emptyList())
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) { }
            override fun onDiscoveryStopped(serviceType: String) {
                if (generation == discoveryGeneration) nsdDiscovery = null
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                if (generation != discoveryGeneration) return
                discoveredPeers.remove(serviceInfo.serviceName)
                onUpdate(discoveredPeers.values.toList())
            }
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (generation != discoveryGeneration) return
                if (serviceInfo.serviceType.trimEnd('.') != "_sendro._tcp") return
                if (!serviceInfo.serviceName.startsWith("SENDRO-")) return
                try {
                    nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) { }
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            if (generation != discoveryGeneration) return
                            val host = info.host?.hostAddress ?: return
                            discoveredPeers[info.serviceName] = NearbyPeer(info.serviceName, host, info.port)
                            onUpdate(discoveredPeers.values.toList())
                        }
                    })
                } catch (_: Exception) { }
            }
        }
        nsdDiscovery = listener
        try { nsdManager.discoverServices("_sendro._tcp.", NsdManager.PROTOCOL_DNS_SD, listener) }
        catch (_: Exception) { nsdDiscovery = null; onUpdate(emptyList()) }
    }

    private fun stopNearbyDiscovery() {
        discoveryGeneration++
        val listener = nsdDiscovery
        nsdDiscovery = null
        discoveredPeers.clear()
        if (listener != null) {
            try { nsdManager.stopServiceDiscovery(listener) } catch (_: Exception) { }
        }
    }

    private fun startReceiverService(action: String, onStatus: (String) -> Unit) {
        try {
            val intent = Intent(this, ReceiverForegroundService::class.java).setAction(action)
            if (action == ReceiverForegroundService.ACTION_START_WIFI ||
                action == ReceiverForegroundService.ACTION_START_WIFI_DIRECT
            ) {
                val token = PairingTokenVault().issue()
                activePairingToken = token
                intent.putExtra(ReceiverForegroundService.EXTRA_PAIRING_TOKEN, token)
            }
            ContextCompat.startForegroundService(this, intent)
            onStatus("تم تشغيل خدمة الاستقبال في الخلفية")
        } catch (e: Exception) {
            activePairingToken = null
            onStatus("تعذر تشغيل خدمة الاستقبال: ${e.localizedMessage ?: "خطأ"}")
        }
    }

    private fun startWifiReceiver(onStatus: (String) -> Unit) {
        startReceiverService(ReceiverForegroundService.ACTION_START_WIFI, onStatus)
    }

    private fun startWifiDirectReceiver(onStatus: (String) -> Unit) {
        startReceiverService(ReceiverForegroundService.ACTION_START_WIFI_DIRECT, onStatus)
    }

    private fun startBluetoothReceiver(onStatus: (String) -> Unit) {
        if (!hasBluetoothConnect()) {
            onStatus("Allow Bluetooth permission first")
            return
        }
        startReceiverService(ReceiverForegroundService.ACTION_START_BLUETOOTH, onStatus)
    }

    private fun stopReceiverService(onStatus: (String) -> Unit) {
        try {
            startService(Intent(this, ReceiverForegroundService::class.java)
                .setAction(ReceiverForegroundService.ACTION_STOP))
            activePairingToken = null
            onStatus("تم طلب إيقاف خدمة الاستقبال")
        } catch (e: Exception) {
            onStatus("تعذر إيقاف الخدمة: ${e.localizedMessage ?: "خطأ"}")
        }
    }

    private fun sendFile(file: File, host: String, onStatus: (String) -> Unit) {
        transferCancellationRequested = false
        val socket = Socket()
        activeWifiSocket = socket
        Thread {
            try {
                socket.use {
                    if (transferCancellationRequested) throw IOException("Transfer cancelled")
                    it.connect(java.net.InetSocketAddress(host, WIFI_PORT), 8000)
                    if (transferCancellationRequested) throw IOException("Transfer cancelled")
                    writeFile(file, DataOutputStream(BufferedOutputStream(it.getOutputStream())), DataInputStream(BufferedInputStream(it.getInputStream())))
                }
                onStatus("Sent successfully: ${file.name}")
            } catch (e: Exception) { onStatus("Wi-Fi send failed: ${e.localizedMessage ?: "error"}") }
            finally { if (activeWifiSocket === socket) activeWifiSocket = null }
        }.start()
    }

    @SuppressLint("MissingPermission")
    private fun sendBluetooth(file: File, address: String, onStatus: (String) -> Unit) {
        if (!hasBluetoothConnect()) { onStatus("Allow Bluetooth permission first"); return }
        transferCancellationRequested = false
        Thread {
            var socket: BluetoothSocket? = null
            try {
                val device: BluetoothDevice = adapter!!.getRemoteDevice(address)
                socket = device.createRfcommSocketToServiceRecord(SPP_UUID)
                activeBluetoothSocket = socket
                if (transferCancellationRequested) throw IOException("Transfer cancelled")
                socket.connect()
                if (transferCancellationRequested) throw IOException("Transfer cancelled")
                writeFile(file, DataOutputStream(BufferedOutputStream(socket.outputStream)), DataInputStream(BufferedInputStream(socket.inputStream)))
                onStatus("Sent over Bluetooth: ${file.name}")
            } catch (e: Exception) { onStatus("Bluetooth send failed: ${e.localizedMessage ?: "error"}") }
            finally {
                try { socket?.close() } catch (_: Exception) {}
                if (activeBluetoothSocket === socket) activeBluetoothSocket = null
            }
        }.start()
    }

    private fun writeFile(
        file: File,
        out: DataOutputStream,
        response: DataInputStream,
        onProgress: (Long, Long, Long) -> Unit = { _, _, _ -> }
    ) {
        val name = try {
            encodeTransferFileName(file.name)
        } catch (e: IllegalArgumentException) {
            throw IOException("File name is too long or invalid for SENDRO", e)
        }
        val total = file.length()
        if (total < 0) throw IOException("Could not determine file size")
        if (transferCancellationRequested) throw IOException("Transfer cancelled")
        out.writeInt(name.size); out.write(name); out.writeLong(total)
        out.flush()
        val approval = try { response.readUnsignedByte() } catch (e: Exception) {
            throw IOException("Receiver did not respond to the transfer request", e)
        }
        when (approval) {
            1 -> Unit
            2 -> throw IOException("Receiver does not have enough free storage")
            else -> throw IOException("Receiver declined the transfer")
        }
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            var remaining = total
            while (remaining > 0) {
                if (transferCancellationRequested) throw IOException("Transfer cancelled")
                val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (n < 0) throw IOException("File changed or ended while calculating its checksum")
                digest.update(buffer, 0, n)
                remaining -= n
            }
        }
        if (transferCancellationRequested) throw IOException("Transfer cancelled")
        out.write(digest.digest())
        var sent = 0L
        val startedAt = System.nanoTime()
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            var remaining = total
            while (remaining > 0) {
                if (transferCancellationRequested) throw IOException("Transfer cancelled")
                val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (n < 0) throw IOException("File changed or ended during transfer")
                out.write(buffer, 0, n)
                sent += n
                remaining -= n
                val elapsed = ((System.nanoTime() - startedAt) / 1_000_000_000.0).coerceAtLeast(0.001)
                onProgress(sent, total, (sent / elapsed).toLong())
            }
        }
        out.flush()
        val completed = try { response.readUnsignedByte() } catch (e: Exception) {
            throw IOException("Receiver did not confirm that the file was saved and verified", e)
        }
        if (completed != 1) throw IOException("Receiver could not save or verify the file")
    }

    @Composable
    private fun SendroScreen() {
        var activeTab by remember { mutableStateOf("home") }
        var status by remember { mutableStateOf("جاهز للمشاركة") }
        var draftMessage by remember { mutableStateOf("") }
        val receiveAddress = if (receiverWifiDirectActive) receiverWifiDirectHost else remember(networkRevision) { localIp() }
        val receiveQr = remember(receiveAddress, receiverIsRunning, receiverWifiDirectActive, activePairingToken) {
            if (receiverIsRunning && activePairingToken != null && (!receiverWifiDirectActive || receiveAddress.isNotBlank())) createPairingQr(receiveAddress, activePairingToken!!) else null
        }
        val profilePrefs = remember { getSharedPreferences("sendro_profile", MODE_PRIVATE) }
        var profileName by remember { mutableStateOf(profilePrefs.getString("name", Build.MODEL ?: "جهازي") ?: "جهازي") }
        var editProfileName by remember { mutableStateOf(profileName) }
        var showSettings by remember { mutableStateOf(false) }
        var englishUi by remember { mutableStateOf(profilePrefs.getBoolean("english_ui", false)) }
        var selectedFolderUri by remember { mutableStateOf<Uri?>(null) }
        var storageScan by remember { mutableStateOf<StorageScanResult?>(null) }
        var selectedFolderLabel by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(receiverServiceStatus) {
            if (receiverServiceStatus.isNotBlank()) status = receiverServiceStatus
        }
        var transferProgress by remember { mutableFloatStateOf(0f) }
        var isTransferring by remember { mutableStateOf(false) }
        var transferSpeedText by remember { mutableStateOf("") }
        var ip by remember { mutableStateOf("") }
        var scannedPairingToken by remember { mutableStateOf<String?>(null) }
        var pairedRooms by remember { mutableStateOf(pairedRoomRepository.load()) }
        LaunchedEffect(pairedRoomRevision) {
            pairedRooms = withContext(Dispatchers.IO) { pairedRoomRepository.load() }
        }
        var selectedRoomId by remember { mutableStateOf<String?>(null) }
        var roomToForgetId by remember { mutableStateOf<String?>(null) }
        val selectedRoom = pairedRooms.firstOrNull { it.id == selectedRoomId }
        LaunchedEffect(requestedChatRoomId, pairedRooms) {
            requestedChatRoomId?.takeIf { id -> pairedRooms.any { it.id == id } }?.let { id ->
                selectedRoomId = id
                requestedChatRoomId = null
            }
        }
        var chatMessages by remember { mutableStateOf(chatRepositoryForRoom(selectedRoomId).load()) }
        LaunchedEffect(chatRevision, selectedRoomId) {
            chatMessages = withContext(Dispatchers.IO) { chatRepositoryForRoom(selectedRoomId).load() }
        }
        var showManualAddress by remember { mutableStateOf(false) }
        var sendTransport by remember { mutableStateOf("direct") }
        var wifiDirectPeers by remember { mutableStateOf<List<WifiP2pDevice>>(emptyList()) }
        var wifiDirectConnection by remember { mutableStateOf<WifiDirectConnection?>(null) }
        var isWifiDirectDiscovering by remember { mutableStateOf(false) }
        var pendingWifiDirectAction by remember { mutableStateOf("") }
        var selectedFiles by remember { mutableStateOf<List<File>>(emptyList()) }
        var paired by remember { mutableStateOf<List<BluetoothDevice>>(emptyList()) }
        var nearbyPeers by remember { mutableStateOf<List<NearbyPeer>>(emptyList()) }
        var selectedWifiPort by remember { mutableIntStateOf(WIFI_PORT) }
        var isDiscovering by remember { mutableStateOf(false) }
        var installedApps by remember { mutableStateOf<List<ApplicationInfo>>(emptyList()) }
        var showAppsDialog by remember { mutableStateOf(false) }
        var appSearch by remember { mutableStateOf("") }
                var showDevices by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        var showNotificationPrompt by remember {
            mutableStateOf(Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                this@MainActivity, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED)
        }
        val notificationPermission = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            status = if (granted) "تم تفعيل إشعارات النقل" else "يمكنك تفعيل الإشعارات لاحقاً من إعدادات الهاتف"
        }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) scope.launch {
                try {
                    val files = withContext(Dispatchers.IO) {
                        val staged = mutableListOf<File>()
                        try {
                            uris.map { uri ->
                                val name = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                                    if (c.moveToFirst()) c.getString(0) else "shared_file"
                                } ?: "shared_file"
                                val tempDirectory = File(cacheDir, "sendro-selection-${System.nanoTime()}")
                                if (!tempDirectory.mkdirs() && !tempDirectory.isDirectory) {
                                    throw IOException("Could not prepare temporary selection storage")
                                }
                                val temp = File(tempDirectory, sanitizeIncomingName(name))
                                staged += temp
                                try {
                                    contentResolver.openInputStream(uri)?.use { input ->
                                        temp.outputStream().use { output -> input.copyTo(output) }
                                    } ?: throw IOException("Cannot read selected file")
                                } catch (e: Exception) {
                                    temp.delete()
                                    temp.parentFile?.delete()
                                    throw e
                                }
                                temp
                            }
                        } catch (e: Exception) {
                            // Do not leave partial cache copies behind when one item in a batch fails.
                            staged.forEach { file -> file.delete(); file.parentFile?.delete() }
                            throw e
                        }
                    }
                    selectedFiles = selectedFiles + files
                    status = "تمت إضافة ${files.size} ملف/ملفات إلى قائمة الإرسال"
                } catch (e: Exception) { status = "Could not open selection: ${e.localizedMessage}" }
            }
        }
        val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) scope.launch {
                try {
                    val archive = withContext(Dispatchers.IO) { archiveFolder(this@MainActivity, uri) }
                    selectedFiles = selectedFiles + archive
                    status = "Folder added: ${archive.name}"
                } catch (e: Exception) { status = "Could not archive folder: ${e.localizedMessage}" }
            }
        }
        val browseFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) scope.launch {
                try {
                    try {
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                    } catch (_: Exception) { }
                    val result = withContext(Dispatchers.IO) { scanUserFolder(this@MainActivity, uri) }
                    selectedFolderUri = uri
                    storageScan = result
                    selectedFolderLabel = androidx.documentfile.provider.DocumentFile.fromTreeUri(this@MainActivity, uri)?.name ?: "المجلد المحدد"
                    status = "اكتمل فحص ${result.files.size} ملف"
                } catch (e: Exception) {
                    status = "تعذّر فحص المجلد: ${e.localizedMessage ?: "خطأ غير معروف"}"
                }
            }
        }
        val nearbyWifiPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                isDiscovering = true
                discoverNearby { peers -> runOnUiThread { nearbyPeers = peers } }
            } else {
                isDiscovering = false
                status = "يلزم السماح بالوصول إلى أجهزة Wi-Fi القريبة للبحث"
            }
        }
        val wifiDirectPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
            val action = pendingWifiDirectAction
            pendingWifiDirectAction = ""
            val granted = if (Build.VERSION.SDK_INT >= 33) {
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
            } else {
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
                    ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            }
            if (!granted) {
                isWifiDirectDiscovering = false
                status = if (Build.VERSION.SDK_INT >= 33) "Nearby devices permission is needed for Wi-Fi Direct" else "Precise location permission is needed for Wi-Fi Direct discovery on this Android version"
            } else when (action) {
                "discover" -> { isWifiDirectDiscovering = true; wifiDirectController?.discoverPeers() }
                "receive" -> startWifiDirectReceiver { message -> runOnUiThread { status = message } }
            }
        }
        val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result.values.all { it }) status = "Bluetooth permission granted" else status = "Bluetooth permission is required for Bluetooth transfers"
        }
        fun performWifiDirectAction(action: String) {
            val requiredPermissions = if (Build.VERSION.SDK_INT >= 33) {
                listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
            } else {
                listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            val missingPermissions = requiredPermissions.filter {
                ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED
            }
            if (missingPermissions.isEmpty()) {
                when (action) {
                    "discover" -> {
                        isWifiDirectDiscovering = true
                        wifiDirectController?.discoverPeers()
                    }
                    "receive" -> startWifiDirectReceiver { message -> runOnUiThread { status = message } }
                }
            } else {
                pendingWifiDirectAction = action
                wifiDirectPermission.launch(missingPermissions.toTypedArray())
            }
        }
        LaunchedEffect(activeTab, sendTransport) {
            if (activeTab == "send" && sendTransport == "direct") {
                wifiDirectController?.close()
                wifiDirectController = WifiDirectController(
                    this@MainActivity,
                    onPeers = { peers -> wifiDirectPeers = peers; isWifiDirectDiscovering = false },
                    onConnection = { connection ->
                        wifiDirectConnection = connection
                        if (connection == null) {
                            status = "Wi-Fi Direct is disconnected"
                        } else if (connection.isGroupOwner) {
                            status = "Connected, but this phone is the Wi-Fi Direct group owner. Choose the receiving device and reconnect."
                        } else if (scannedPairingToken != null && connection.groupOwnerHost == ip) {
                            status = "Wi-Fi Direct connected to the paired receiver"
                        } else {
                            scannedPairingToken = null
                            status = "Connected to Wi-Fi Direct. Scan the receiver's current SENDRO QR code to pair securely."
                        }
                    },
                    onStatus = { message -> status = message }
                )
            } else {
                val previousController = wifiDirectController
                if (activeTab == "send" && sendTransport == "local") previousController?.removeGroupAndClose()
                else previousController?.close()
                wifiDirectController = null
                wifiDirectConnection = null
                wifiDirectPeers = emptyList()
                isWifiDirectDiscovering = false
            }
            if (activeTab == "send" && sendTransport == "local" && !isDiscovering && nearbyPeers.isEmpty()) {
                isDiscovering = true
                if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
                    nearbyWifiPermission.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
                } else {
                    discoverNearby { peers -> runOnUiThread { nearbyPeers = peers } }
                }
            }
            if (activeTab != "send" || sendTransport != "local") {
                stopNearbyDiscovery()
                isDiscovering = false
            }
        }
        LaunchedEffect(isWifiDirectDiscovering) {
            if (isWifiDirectDiscovering) {
                delay(30_000)
                if (isWifiDirectDiscovering) {
                    isWifiDirectDiscovering = false
                    status = if (englishUi) "Search timed out. Try again or use the same-network fallback." else "انتهت مهلة البحث. أعد المحاولة أو استخدم الشبكة الحالية كبديل."
                }
            }
        }

        fun sendWifiSelection() {
            val files = selectedFiles.toList()
            val messageText = draftMessage.trim()
            val hasMessage = messageText.isNotEmpty()
            if (files.isEmpty() && !hasMessage) {
                status = if (englishUi) "Choose a file or write a message first." else "اختر ملفاً أو اكتب رسالة أولاً."
                return
            }
            val sendHost = if (sendTransport == "direct") {
                if (wifiDirectConnection?.isGroupOwner == true) selectedRoom?.host.orEmpty()
                else wifiDirectConnection?.groupOwnerHost.orEmpty()
            } else ip.trim()
            val sendPort = selectedWifiPort
            val sendToken = scannedPairingToken ?: selectedRoom?.credential
            val establishingRoom = selectedRoom == null
            val useDirect = sendTransport == "direct"
            val directController = wifiDirectController
            val directReady = sendTransport != "direct" || wifiDirectConnection?.let { connection ->
                if (selectedRoom == null) !connection.isGroupOwner && connection.groupOwnerHost == ip
                else selectedRoom.transport == "direct" &&
                    selectedRoom.wifiDirectPeerAddress?.let { expected ->
                        connection.peerDeviceAddresses.any { it.equals(expected, ignoreCase = true) }
                    } == true
            } == true
            if (sendHost.isBlank() || sendToken == null || !directReady) {
                status = if (englishUi) "Select a paired room or connect to the receiver and scan its QR code." else "اختر غرفة مقترنة أو اتصل بالمستقبل وامسح رمز QR الخاص به."
                return
            }
            scope.launch {
                isTransferring = true
                transferProgress = 0f
                transferSpeedText = ""
                transferCancellationRequested = false
                var messageRecord: File? = null
                var createdRoomId: String? = null
                try {
                    withContext(Dispatchers.IO) {
                        if (hasMessage) messageRecord = createChatMessageRecord(cacheDir, messageText)
                        val sendItems = files + listOfNotNull(messageRecord)
                        val socket = Socket()
                        activeWifiSocket = socket
                        try {
                            socket.use {
                                if (useDirect) {
                                    (directController ?: throw IOException("Wi-Fi Direct is no longer connected"))
                                        .bindSocketToDirectNetwork(it, sendHost)
                                }
                                if (transferCancellationRequested) throw IOException("Transfer cancelled")
                                it.connect(java.net.InetSocketAddress(sendHost, sendPort), 8000)
                                it.soTimeout = 65_000
                                val rawOutput = DataOutputStream(BufferedOutputStream(it.getOutputStream()))
                                val rawInput = DataInputStream(BufferedInputStream(it.getInputStream()))
                                val tokenBytes = try {
                                    java.util.Base64.getUrlDecoder().decode(sendToken)
                                } catch (e: Exception) {
                                    throw IOException("Pairing data is invalid; scan the QR code again", e)
                                }
                                val session = try {
                                    AuthenticatedSessionCrypto.clientHandshake(rawInput, rawOutput, tokenBytes)
                                } finally { tokenBytes.fill(0) }
                                try {
                                    if (establishingRoom) {
                                        val roomCredential = AuthenticatedSessionCrypto.derivePairingCredential(session.key)
                                        try {
                                            val pairedRoom = pairedRoomRepository.upsert(
                                                credentialBytes = roomCredential,
                                                name = "SENDRO · ${sendHost.take(40)}",
                                                host = sendHost,
                                                port = sendPort,
                                                transport = sendTransport,
                                                wifiDirectPeerAddress = if (sendTransport == "direct")
                                                    wifiDirectConnection?.peerDeviceAddresses?.firstOrNull() else null
                                            )
                                            createdRoomId = pairedRoom.id
                                        } finally { roomCredential.fill(0) }
                                    }
                                    val secureOutput = DataOutputStream(AuthenticatedFrameOutputStream(rawOutput, session.key, 0))
                                    val secureInput = DataInputStream(AuthenticatedFrameInputStream(rawInput, session.key, 1))
                                    sendItems.forEachIndexed { index, file ->
                                        if (transferCancellationRequested) throw IOException("Transfer cancelled")
                                        val isMessage = isChatMessageRecord(file.name)
                                        val itemLabel = if (isMessage) "message" else file.name
                                        runOnUiThread { status = "Sending ${if (isMessage) "message" else "file"} ${index + 1} of ${sendItems.size}: $itemLabel" }
                                        writeFile(file, secureOutput, secureInput) { sent, total, speed ->
                                            runOnUiThread {
                                                transferProgress = (index.toFloat() + if (total > 0) sent.toFloat() / total else 1f) / sendItems.size
                                                transferSpeedText = android.text.format.Formatter.formatFileSize(this@MainActivity, speed) + "/s"
                                            }
                                        }
                                        runOnUiThread { transferProgress = (index + 1f) / sendItems.size }
                                        if (isMessage) chatRepositoryForRoom(selectedRoom?.id ?: createdRoomId)
                                            .append(ChatDirection.OUTGOING, messageText)
                                        else recordTransfer("إرسال", file.name, file.length())
                                    }
                                    secureOutput.flush()
                                } finally { session.key.fill(0) }
                            }
                        } finally { activeWifiSocket = null }
                    }
                    transferProgress = 1f
                    if (hasMessage) {
                        chatRevision++
                        draftMessage = ""
                    }
                    status = when {
                        files.isEmpty() && englishUi -> "Message sent to paired room."
                        files.isEmpty() -> "تم إرسال الرسالة إلى الغرفة المقترنة."
                        englishUi -> "Sent ${files.size} file(s)${if (hasMessage) " and message" else ""} to paired room."
                        else -> "تم إرسال ${files.size} ملف/ملفات${if (hasMessage) " ورسالة" else ""} إلى الغرفة المقترنة."
                    }
                    notifyForStatus(status)
                } catch (e: Exception) {
                    status = if (transferCancellationRequested) "Transfer cancelled" else "Send failed: ${e.localizedMessage ?: "connection lost"}"
                } finally {
                    withContext(Dispatchers.IO) { messageRecord?.delete() }
                    if (createdRoomId != null) {
                        try {
                            pairedRooms = pairedRoomRepository.load()
                            selectedRoomId = createdRoomId
                            // Keep a receiver socket available so the paired peer can initiate a reply.
                            val receiveIntent = Intent(this@MainActivity, ReceiverForegroundService::class.java)
                                .setAction(ReceiverForegroundService.ACTION_START_WIFI)
                            if (Build.VERSION.SDK_INT >= 26) startForegroundService(receiveIntent) else startService(receiveIntent)
                        } catch (e: Exception) {
                            status = if (englishUi) "Room saved, but reply listening could not start: ${e.localizedMessage ?: "error"}"
                            else "حُفظت الغرفة، لكن تعذر تشغيل الاستقبال للرد: ${e.localizedMessage ?: "خطأ"}"
                        }
                    }
                    isTransferring = false
                    if (selectedRoom == null) scannedPairingToken = null
                    transferSpeedText = ""
                    cancelActiveTransfer()
                }
            }
        }

        CompositionLocalProvider(LocalLayoutDirection provides (if (englishUi) LayoutDirection.Ltr else LayoutDirection.Rtl)) {
        val colorScheme = if (appTheme == "black_red") {
            darkColorScheme(
                primary = Green,
                onPrimary = Color.White,
                secondary = Gold,
                background = Canvas,
                onBackground = Ink,
                surface = Color(0xFF1D1D20),
                onSurface = Ink,
                onSurfaceVariant = Color(0xFFB8B8BE),
                primaryContainer = Color(0xFF3A2023),
                onPrimaryContainer = Color(0xFFFFDADA)
            )
        } else {
            lightColorScheme(
                primary = Forest,
                secondary = Green,
                background = Canvas,
                surface = Color.White,
                onSurface = Ink,
                onSurfaceVariant = Color(0xFF626A73)
            )
        }
        MaterialTheme(colorScheme = colorScheme) {
            Surface(modifier = Modifier.fillMaxSize(), color = Canvas) {
                Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = androidx.compose.ui.res.painterResource(R.drawable.ic_sendro),
                            contentDescription = "SENDRO",
                            modifier = Modifier.size(42.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("SENDRO", fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = Forest, letterSpacing = 1.2.sp)
                            Text(if (englishUi) "Direct sharing" else "مشاركة مباشرة", color = Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { editProfileName = profileName; showSettings = true }) { Text("⚙", color = Forest, fontSize = 23.sp) }
                    }
                    if (activeTab == "home") {
                        SendroHomeDashboard(
                            profileName = profileName,
                            english = englishUi,
                            historyCount = transferHistory.size,
                            onSend = { activeTab = "send" },
                            onReceive = { activeTab = "receive" },
                            onFiles = { activeTab = "history" },
                            onDownloads = { activeTab = "downloads" },
                            onMusic = { activeTab = "music" },
                            onVideo = { activeTab = "video" },
                            onCleaner = { activeTab = "tools" }
                        )
                    }
                    if (activeTab != "home") {
                        TextButton(onClick = { activeTab = "home" }, modifier = Modifier.fillMaxWidth()) {
                            Text("← القائمة الرئيسية", color = Forest, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (vpnActive && (activeTab == "send" || activeTab == "receive")) {
                        CardBlock {
                            Text("تم اكتشاف اتصال VPN", color = Color(0xFFB45309), fontWeight = FontWeight.Bold)
                            Text("قد يمنع VPN ظهور الأجهزة القريبة أو الاتصال بالشبكة المحلية. إذا لم يظهر الجهاز الآخر، أوقف VPN مؤقتاً من إعدادات الهاتف ثم أعد البحث. وجود VPN لا يعني دائماً أن النقل سيفشل.", color = Ink, fontSize = 12.sp)
                            OutlinedButton(onClick = {
                                try { startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS)) }
                                catch (_: Exception) { status = "افتح إعدادات الهاتف ثم VPN لإدارة الاتصال" }
                            }, modifier = Modifier.fillMaxWidth()) { Text("فتح إعدادات VPN") }
                        }
                    }
                    if (activeTab == "send" || activeTab == "receive") {
                        CardBlock {
                            Text("تنبيه أمان مهم", color = Color(0xFFB45309), fontWeight = FontWeight.Bold)
                            Text(
                                "يستخدم Wi-Fi اقتران SENDRO برمز QR مؤقتاً أحادي الاستخدام ومصافحة HMAC-SHA256 وإطارات AES-256-GCM موثّقة. لا تزال المراجعة الأمنية المستقلة واختبارات الأجهزة الحقيقية مطلوبة. Bluetooth Classic في هذه النسخة لا يستخدم هذا التشفير؛ لا ترسل عبره معلومات حساسة.",
                                color = Ink,
                                fontSize = 12.sp
                            )
                        }
                    }
                    if (activeTab == "send") {
                    Text("إرسال ملفات", color = Green, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(
                            modifier = Modifier.fillMaxWidth(),
                            selected = sendTransport == "direct",
                            onClick = {
                                if (sendTransport != "direct") {
                                    sendTransport = "direct"
                                    scannedPairingToken = null
                                    ip = ""
                                    selectedWifiPort = WIFI_PORT
                                    status = if (englishUi) "Scan the receiver's Wi-Fi Direct QR code to pair." else "امسح رمز Wi-Fi Direct من جهاز الاستقبال للاقتران."
                                }
                            },
                            label = { Text(if (englishUi) "Wi-Fi Direct · preferred" else "Wi-Fi Direct · أساسي") }
                        )
                        FilterChip(
                            modifier = Modifier.fillMaxWidth(),
                            selected = sendTransport == "local",
                            onClick = {
                                if (sendTransport != "local") {
                                    sendTransport = "local"
                                    scannedPairingToken = null
                                    ip = ""
                                    selectedWifiPort = WIFI_PORT
                                    status = if (englishUi) "Scan the receiver's same-network fallback QR code to pair." else "امسح رمز بديل الشبكة الحالية من جهاز الاستقبال للاقتران."
                                }
                            },
                            label = { Text(if (englishUi) "Existing Wi-Fi · fallback" else "شبكة Wi-Fi الحالية · بديل") }
                        )
                    }
                    if (pairedRooms.isNotEmpty()) {
                        CardBlock {
                            Text(if (englishUi) "Paired rooms" else "غرف مقترنة", color = Forest, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(
                                if (englishUi) "Select a saved room to reuse its encrypted credential. Wi-Fi Direct still needs an active Direct connection."
                                else "اختر غرفة محفوظة لإعادة استخدام بياناتها المشفرة. يحتاج Wi-Fi Direct إلى اتصال Direct نشط.",
                                color = Ink, fontSize = 12.sp
                            )
                            pairedRooms.forEach { room ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    FilterChip(
                                        modifier = Modifier.weight(1f),
                                        selected = selectedRoomId == room.id,
                                        onClick = {
                                            selectedRoomId = room.id
                                            scannedPairingToken = null
                                            ip = room.host
                                            selectedWifiPort = room.port
                                            sendTransport = room.transport
                                            status = if (englishUi) "Paired room selected: ${room.name}" else "تم اختيار الغرفة المقترنة: ${room.name}"
                                        },
                                        label = { Text("${room.name} · ${room.host}") }
                                    )
                                    TextButton(onClick = { roomToForgetId = room.id }) {
                                        Text(if (englishUi) "Forget" else "نسيان", color = Color(0xFFB04438))
                                    }
                                }
                            }
                        }
                    }
                    roomToForgetId?.let { roomId ->
                        val room = pairedRooms.firstOrNull { it.id == roomId }
                        if (room != null) {
                            AlertDialog(
                                onDismissRequest = { roomToForgetId = null },
                                title = { Text(if (englishUi) "Forget paired room?" else "هل تريد نسيان الغرفة المقترنة؟") },
                                text = {
                                    Text(if (englishUi) "${room.name} will be removed from this device and its credential will no longer be accepted here."
                                    else "ستُحذف ${room.name} من هذا الجهاز ولن يُقبل رمزها هنا بعد ذلك.")
                                },
                                confirmButton = {
                                    TextButton(onClick = {
                                        scope.launch {
                                            try {
                                                withContext(Dispatchers.IO) { pairedRoomRepository.remove(roomId) }
                                                pairedRooms = pairedRoomRepository.load()
                                                if (selectedRoomId == roomId) {
                                                    selectedRoomId = null
                                                    ip = ""
                                                    scannedPairingToken = null
                                                }
                                                status = if (englishUi) "Paired room forgotten." else "تم نسيان الغرفة المقترنة."
                                            } catch (e: Exception) {
                                                status = "Could not forget paired room: ${e.localizedMessage ?: "error"}"
                                            } finally { roomToForgetId = null }
                                        }
                                    }) { Text(if (englishUi) "Forget" else "نسيان") }
                                },
                                dismissButton = {
                                    TextButton(onClick = { roomToForgetId = null }) {
                                        Text(if (englishUi) "Cancel" else "إلغاء")
                                    }
                                }
                            )
                        }
                    }
                    CardBlock {
                        Text(if (englishUi) "Pair a new device" else "اقتران جهاز جديد", color = Forest, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (selectedRoom != null) {
                                if (englishUi) "Saved paired room selected. Send without scanning a new QR code."
                                else "تم اختيار غرفة مقترنة محفوظة. يمكنك الإرسال دون مسح رمز QR جديد."
                            } else if (scannedPairingToken != null) {
                                if (englishUi) "SENDRO pairing verified. Choose files and start sending."
                                else "تم التحقق من رمز SENDRO. اختر الملفات ثم ابدأ الإرسال."
                            } else if (englishUi) {
                                "On the receiving phone, start Wi-Fi receiving and scan its QR code. Device discovery or entering an IP finds the address only; it does not replace pairing."
                            } else {
                                "على الهاتف المستقبِل شغّل استقبال Wi-Fi، ثم امسح رمز QR الظاهر عليه. البحث عن الأجهزة أو إدخال IP يحددان العنوان فقط ولا يغنيان عن الاقتران."
                            },
                            color = Ink,
                            fontSize = 12.sp
                        )
                        OutlinedButton(onClick = {
                            GmsBarcodeScanning.getClient(this@MainActivity).startScan()
                                .addOnSuccessListener { barcode ->
                                    val pairing = SendroQrAddress.parseSecure(barcode.rawValue.orEmpty())
                                    if (pairing != null) {
                                        selectedRoomId = null
                                        ip = pairing.host
                                        selectedWifiPort = pairing.port
                                        scannedPairingToken = pairing.token
                                        showManualAddress = true
                                        status = "تم التحقق من رمز اقتران SENDRO. يمكنك اختيار الملفات والإرسال."
                                    } else status = "هذا الرمز ليس بصيغة اقتران SENDRO. امسح رمز SENDRO من جهاز الاستقبال."
                                }
                                .addOnFailureListener { status = "تعذّر مسح الرمز. يمكنك المحاولة مجدداً أو البحث عن الجهاز ثم مسح رمزه." }
                        }, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) {
                            Text(if (scannedPairingToken == null) {
                                if (englishUi) "Scan secure QR code" else "مسح رمز QR الآمن"
                            } else if (englishUi) "Scan a new QR code" else "إعادة مسح رمز QR")
                        }
                        if (scannedPairingToken != null) {
                            Text((if (englishUi) "Paired device: " else "الجهاز المقترن: ") + ip, color = Green, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    CardBlock {
                        Text(if (englishUi) "Messages" else "الرسائل", color = Forest, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        if (chatMessages.isEmpty()) {
                            Text(if (englishUi) "Write a message below. It will be delivered through the same secure paired session." else "اكتب رسالتك هنا؛ ستُرسل عبر جلسة الاقتران الآمنة نفسها.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        } else {
                            chatMessages.takeLast(5).forEach { message ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = if (message.direction == ChatDirection.OUTGOING) MaterialTheme.colorScheme.primaryContainer else Canvas,
                                    shape = RoundedCornerShape(13.dp)
                                ) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(if (message.direction == ChatDirection.OUTGOING) {
                                            if (englishUi) "You" else "أنت"
                                        } else if (englishUi) "Received" else "واردة", color = Forest, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        Text(message.text, color = Ink, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                        OutlinedTextField(
                            value = draftMessage,
                            onValueChange = { next -> if (next.length <= 1000) draftMessage = next },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(if (englishUi) "Write a message" else "اكتب رسالة") },
                            placeholder = { Text(if (englishUi) "Message the paired device…" else "اكتب رسالة للجهاز المقترن…") },
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(14.dp)
                        )
                        Text(
                            "${draftMessage.toByteArray(Charsets.UTF_8).size} / $MAX_CHAT_MESSAGE_BYTES bytes",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 10.sp,
                            modifier = Modifier.align(Alignment.End)
                        )
                    }
                    if (sendTransport == "direct") {
                        CardBlock {
                            Text(if (englishUi) "Wi-Fi Direct" else "اتصال Wi-Fi Direct", color = Forest, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(
                                if (englishUi) "Start Wi-Fi Direct receiving on the other phone, scan its SENDRO QR code above, then discover and connect to that phone here. If Direct is unavailable, both phones can use the same-network fallback."
                                else "شغّل استقبال Wi-Fi Direct على الهاتف الآخر، وامسح رمز SENDRO أعلاه، ثم ابحث عن الهاتف واتصل به هنا. إذا تعذّر Direct استخدما بديل الشبكة الحالية.",
                                color = Ink,
                                fontSize = 12.sp
                            )
                            Button(
                                onClick = { performWifiDirectAction("discover") },
                                enabled = !isWifiDirectDiscovering && !isTransferring,
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) { Text(if (isWifiDirectDiscovering) "Searching…" else if (englishUi) "Find nearby devices" else "البحث عن أجهزة قريبة") }
                            if (isWifiDirectDiscovering) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Text(if (englishUi) "Scanning with Android Wi-Fi Direct…" else "جارٍ البحث باستخدام Wi-Fi Direct…", color = Ink, fontSize = 12.sp)
                                }
                            }
                            if (wifiDirectPeers.isEmpty() && !isWifiDirectDiscovering) {
                                Text(if (englishUi) "No Direct devices listed yet. Make sure the other phone has Direct receiving active." else "لم تظهر أجهزة بعد. تأكد من تشغيل استقبال Direct على الهاتف الآخر.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                            }
                            wifiDirectPeers.forEach { device ->
                                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Canvas)) {
                                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Column(Modifier.weight(1f)) {
                                            Text(device.deviceName.ifBlank { if (englishUi) "Nearby Android device" else "جهاز Android قريب" }, fontWeight = FontWeight.Bold, color = Ink, fontSize = 13.sp)
                                            Text(if (englishUi) "Wi-Fi Direct peer" else "جهاز عبر Wi-Fi Direct", color = Color.Gray, fontSize = 10.sp)
                                        }
                                        Button(
                                            enabled = wifiDirectConnection == null && !isTransferring,
                                            onClick = { wifiDirectController?.connect(device) },
                                            shape = RoundedCornerShape(12.dp)
                                        ) { Text(if (englishUi) "Connect" else "اتصال") }
                                    }
                                }
                            }
                            wifiDirectConnection?.let { connection ->
                                Text(
                                    if (connection.isGroupOwner) "هذا الهاتف أصبح مضيف المجموعة؛ أعد الاتصال بالجهاز المستقبِل." else "${if (englishUi) "Direct link ready:" else "اتصال Direct جاهز:"} ${connection.groupOwnerHost}",
                                    color = if (connection.isGroupOwner) Color(0xFFB45309) else Green,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                OutlinedButton(
                                    enabled = !isTransferring,
                                    onClick = {
                                        wifiDirectController?.removeGroup()
                                        scannedPairingToken = null
                                        ip = ""
                                        status = if (englishUi) "Disconnected. Scan the receiver's current QR before sending again." else "تم قطع اتصال Direct. امسح رمز الجهاز الحالي قبل الإرسال مجدداً."
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(if (englishUi) "Disconnect Direct link" else "قطع اتصال Direct") }
                            }
                        }
                    }
                    CardBlock {
                        Text("اختر حسب نوع المحتوى", color = Forest, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = false, onClick = { picker.launch(arrayOf("image/*")) }, label = { Text("صور", fontSize = 11.sp) })
                            FilterChip(selected = false, onClick = { picker.launch(arrayOf("video/*")) }, label = { Text("فيديو", fontSize = 11.sp) })
                            FilterChip(selected = false, onClick = { picker.launch(arrayOf("audio/*")) }, label = { Text("صوت", fontSize = 11.sp) })
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = false, onClick = { picker.launch(arrayOf("application/pdf")) }, label = { Text("PDF", fontSize = 11.sp) })
                            FilterChip(selected = false, onClick = { picker.launch(arrayOf("*/*")) }, label = { Text("كل الملفات", fontSize = 11.sp) })
                        }
                        Button(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(15.dp)) { Text(if (selectedFiles.isEmpty()) "استعراض الملفات" else "إضافة ملفات أخرى") }
                        if (selectedFiles.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().background(
                                    if (appTheme == "black_red") Color(0xFF26352E) else Color(0xFFEAF2ED),
                                    RoundedCornerShape(14.dp)
                                ).padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("جاهز للإرسال", color = Forest, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    Text("${selectedFiles.size} ملف/ملفات", color = Ink, fontSize = 11.sp)
                                }
                                Text(
                                    android.text.format.Formatter.formatFileSize(this@MainActivity, selectedFiles.sumOf { it.length() }),
                                    color = Green,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            selectedFiles.forEachIndexed { index, file ->
                                SelectedFileRow(
                                    file = file,
                                    enabled = !isTransferring,
                                    onRemove = {
                                        selectedFiles = selectedFiles.filterIndexed { itemIndex, _ -> itemIndex != index }
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                try {
                                                    val cacheRoot = cacheDir.canonicalPath + File.separator
                                                    if (file.canonicalPath.startsWith(cacheRoot)) {
                                                        file.delete()
                                                        file.parentFile?.takeIf { it.name.startsWith("sendro-selection-") }?.delete()
                                                    }
                                                } catch (_: Exception) { }
                                            }
                                        }
                                    }
                                )
                            }
                            TextButton(
                                enabled = !isTransferring,
                                onClick = {
                                    val cacheRoot = cacheDir.canonicalPath + File.separator
                                    val temporaryFiles = selectedFiles.toList()
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            temporaryFiles.forEach { file ->
                                                try {
                                                    if (file.canonicalPath.startsWith(cacheRoot)) {
                                                    file.delete()
                                                    file.parentFile?.takeIf { it.name.startsWith("sendro-selection-") }?.delete()
                                                }
                                                } catch (_: Exception) { }
                                            }
                                        }
                                        selectedFiles = emptyList()
                                        status = "تمت إزالة الملفات المؤقتة من قائمة الإرسال"
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("إزالة الملفات المحددة وتحرير المساحة") }
                        }
                        OutlinedButton(onClick = {
                            scope.launch {
                                try {
                                    installedApps = withContext(Dispatchers.IO) {
                                        packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
                                            .filter { it.packageName != packageName && (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && File(it.sourceDir).isFile }
                                            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }
                                    }
                                    appSearch = ""
                                    showAppsDialog = true
                                } catch (e: Exception) { status = "Could not list installed apps: ${e.localizedMessage}" }
                            }
                        }, enabled = !isTransferring, modifier = Modifier.fillMaxWidth()) { Text("مشاركة تطبيق مثبت (APK)") }

                        OutlinedButton(onClick = { folderPicker.launch(null) }, modifier = Modifier.fillMaxWidth()) { Text("إضافة مجلد كامل") }
                        if (sendTransport == "local") {
                        TextButton(onClick = { showManualAddress = !showManualAddress }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (showManualAddress) "إخفاء إدخال العنوان اليدوي" else "لم يظهر الجهاز؟ إدخال العنوان يدوياً", color = Green)
                        }
                        if (showManualAddress) {
                            OutlinedTextField(value = ip, onValueChange = { next -> if (next != ip) scannedPairingToken = null; ip = next; selectedWifiPort = WIFI_PORT }, modifier = Modifier.fillMaxWidth(), label = { Text("عنوان IP لجهاز الاستقبال") }, placeholder = { Text("192.168.1.20") }, singleLine = true, shape = RoundedCornerShape(14.dp))
                        }
                        OutlinedButton(
                            onClick = {
                                if (isDiscovering) {
                                    stopNearbyDiscovery()
                                    isDiscovering = false
                                    status = "تم إيقاف البحث عن الأجهزة القريبة"
                                } else {
                                    nearbyPeers = emptyList()
                                    isDiscovering = true
                                    status = "جارٍ البحث عن أجهزة SENDRO على شبكة Wi-Fi نفسها..."
                                    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
                                        nearbyWifiPermission.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
                                    } else discoverNearby { peers -> runOnUiThread { nearbyPeers = peers } }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (isDiscovering) "إيقاف البحث" else "البحث عن أجهزة SENDRO القريبة")
                        }
                        if (isDiscovering) {
                            Row(
                                Modifier.fillMaxWidth().background(Canvas, RoundedCornerShape(12.dp)).padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text("نبحث عن الأجهزة التي تشغّل SENDRO على شبكة Wi-Fi نفسها...", color = Ink, fontSize = 12.sp)
                            }
                        } else if (nearbyPeers.isEmpty()) {
                            Text("لم يتم اختيار جهاز بعد. تأكد أن الجهاز الآخر يشغّل استقبال Wi-Fi.", color = Color.Gray, fontSize = 11.sp)
                        }
                        if (nearbyPeers.isNotEmpty()) {
                            Text("الأجهزة المتاحة · " + nearbyPeers.size, color = Green, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            nearbyPeers.forEach { peer ->
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = Canvas)
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(Modifier.size(38.dp).background(Color.White, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                            Text("📱", fontSize = 19.sp)
                                        }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(peer.name.removePrefix("SENDRO-"), color = Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                            Text("${peer.host}:${peer.port}", color = Color.Gray, fontSize = 11.sp)
                                        }
                                        Button(onClick = {
                                            ip = peer.host
                                            selectedWifiPort = peer.port
                                            scannedPairingToken = null
                                            status = "تم اختيار الجهاز " + peer.name + " · امسح رمز QR لهذا الجهاز لإكمال الاقتران"
                                        }, shape = RoundedCornerShape(12.dp)) { Text("اختيار") }
                                    }
                                }
                            }
                        }
                        }
                        Text(if (englishUi) "Use the fixed Send button below to share this selection." else "استخدم زر الإرسال الثابت أسفل الشاشة لإرسال المحتوى المحدد.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                        OutlinedButton(onClick = {
                            if (!hasBluetoothConnect()) permissions.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
                            else {
                                try { paired = adapter?.bondedDevices?.toList() ?: emptyList(); showDevices = true }
                                catch (e: Exception) { status = "تعذّر قراءة الأجهزة المقترنة: ${e.localizedMessage}" }
                            }
                        }, enabled = !isTransferring, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) { Text("اختيار جهاز Bluetooth مقترن") }
                        if (showDevices) {
                            Text("الأجهزة المقترنة", color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            if (paired.isEmpty()) Text("لا توجد أجهزة مقترنة. قم بإقران الأجهزة من إعدادات Bluetooth أولاً.", color = Color.Gray, fontSize = 12.sp)
                            LazyColumn(Modifier.heightIn(max = 150.dp)) {
                                items(paired) { device ->
                                    val label = try { device.name ?: device.address } catch (_: Exception) { device.address }
                                    TextButton(enabled = !isTransferring && selectedFiles.isNotEmpty(), onClick = {
                                        val files = selectedFiles
                                        if (files.isEmpty()) status = "اختر ملفات أولاً"
                                        else scope.launch {
                                            isTransferring = true
                                            transferProgress = 0f
                                            transferSpeedText = ""
                                            transferCancellationRequested = false
                                            try {
                                                files.forEachIndexed { index, file ->
                                                    if (transferCancellationRequested) throw IOException("Transfer cancelled")
                                                    withContext(Dispatchers.IO) {
                                                        val socket = device.createRfcommSocketToServiceRecord(SPP_UUID)
                                                        activeBluetoothSocket = socket
                                                        try {
                                                            socket.use {
                                                                it.connect()
                                                                writeFile(file, DataOutputStream(BufferedOutputStream(it.outputStream)), DataInputStream(BufferedInputStream(it.inputStream))) { sent, total, speed ->
                                                                    runOnUiThread {
                                                                        transferProgress = (index.toFloat() + if (total > 0) sent.toFloat() / total else 1f) / files.size
                                                                        transferSpeedText = android.text.format.Formatter.formatFileSize(this@MainActivity, speed) + "/s"
                                                                    }
                                                                }
                                                                runOnUiThread { transferProgress = (index + 1f) / files.size }
                                                                recordTransfer("إرسال", file.name, file.length())
                                                            }
                                                        } finally { activeBluetoothSocket = null }
                                                    }
                                                }
                                                transferProgress = 1f
                                                status = "تم الإرسال عبر Bluetooth: ${files.size} ملف"
                                                notifyForStatus(status)
                                            } catch (e: Exception) {
                                                status = if (transferCancellationRequested) "تم إلغاء النقل عبر Bluetooth" else "تعذّر الإرسال عبر Bluetooth: ${e.localizedMessage ?: "انقطع الاتصال"}"
                                            } finally {
                                                isTransferring = false
                                                transferSpeedText = ""
                                                cancelActiveTransfer()
                                            }
                                        }
                                    }) {
                                        Text("$label · ${device.address}", color = Ink)
                                    }
                                }
                            }
                        }
                    }
                    }
                    if (activeTab == "receive") {
                    Text("استقبال الملفات", color = Green, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    CardBlock {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("استقبال الملفات", fontWeight = FontWeight.Bold, color = Ink)
                            Surface(
                                color = if (appTheme == "black_red") {
                                    if (receiverIsRunning) Color(0xFF26352E) else Color(0xFF29292D)
                                } else if (receiverIsRunning) Color(0xFFE4F3EA) else Color(0xFFF0F2F0),
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    if (receiverIsRunning) "نشط الآن" else "متوقف",
                                    color = if (receiverIsRunning) Green else Color.Gray,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Text(
                            if (englishUi) "Choose a receiving method to start the service. Wi-Fi is recommended; opening this page does not start receiving automatically."
                            else "اختر طريقة الاستقبال لبدء الخدمة. يوصى بـ Wi-Fi؛ لا يبدأ الاستقبال تلقائياً عند فتح الصفحة.",
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                        Text(if (receiverWifiDirectActive) "استقبال عبر Wi-Fi Direct" else "استقبال عبر Wi-Fi", fontWeight = FontWeight.Bold, color = Ink)
                        Text(
                            when {
                                receiverWifiDirectActive && receiverWifiDirectHost.isNotBlank() -> "$receiverWifiDirectHost:$WIFI_PORT"
                                receiverWifiDirectActive -> if (englishUi) "Waiting for a Wi-Fi Direct group…" else "بانتظار إنشاء مجموعة Wi-Fi Direct…"
                                else -> "${localIp()}:$WIFI_PORT"
                            },
                            color = Forest, fontSize = 15.sp, fontWeight = FontWeight.Bold
                        )
                        receiveQr?.let { qr ->
                            Image(bitmap = qr.asImageBitmap(), contentDescription = "رمز اتصال SENDRO", modifier = Modifier.fillMaxWidth().height(220.dp), contentScale = ContentScale.Fit)
                        }
                        Text(
                            if (receiverWifiDirectActive && receiverWifiDirectHost.isBlank()) if (englishUi) "The secure QR appears when the Direct group is ready." else "سيظهر رمز QR الآمن بعد جاهزية مجموعة Direct."
                            else if (receiverIsRunning) "الرمز يحتوي بيانات اقتران مؤقتة لمرة واحدة. امسحه من جهاز الإرسال."
                            else "شغّل الاستقبال أولاً لإنشاء رمز اقتران آمن.",
                            color = if (receiverIsRunning) Green else Color.Gray,
                            fontSize = 12.sp
                        )
                        OutlinedButton(onClick = {
                            val address = "$receiveAddress:$WIFI_PORT"
                            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("SENDRO address", address))
                            status = "تم نسخ عنوان الاستقبال"
                        }, enabled = receiverIsRunning && (!receiverWifiDirectActive || receiverWifiDirectHost.isNotBlank()), modifier = Modifier.fillMaxWidth().height(44.dp), shape = RoundedCornerShape(14.dp)) { Text("نسخ عنوان الاستقبال") }
                        Button(
                            onClick = { performWifiDirectAction("receive") },
                            enabled = !receiverIsRunning,
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) { Text(if (receiverIsRunning && receiverWifiDirectActive) "استقبال Wi-Fi Direct يعمل" else if (englishUi) "Start Wi-Fi Direct receiving" else "تشغيل استقبال Wi-Fi Direct") }
                        OutlinedButton(
                            onClick = { startWifiReceiver { message -> runOnUiThread { status = message; notifyForStatus(message) } } },
                            enabled = !receiverIsRunning,
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) { Text(if (englishUi) "Same-network Wi-Fi · fallback" else "استقبال عبر شبكة Wi-Fi الحالية · بديل") }
                        OutlinedButton(onClick = {
                            if (!hasBluetoothConnect()) permissions.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
                            else startBluetoothReceiver { message -> runOnUiThread { status = message; notifyForStatus(message) } }
                        }, enabled = !receiverIsRunning, modifier = Modifier.fillMaxWidth().height(46.dp), shape = RoundedCornerShape(14.dp)) { Text("تشغيل استقبال Bluetooth") }
                        OutlinedButton(
                            onClick = { stopReceiverService { message -> runOnUiThread { status = message } } },
                            enabled = receiverIsRunning,
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) { Text("إيقاف الاستقبال") }
                    }
                    }
                    if (activeTab != "home") {
                    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).padding(14.dp)) {
                        Text("تقدم النقل", color = Green, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        LinearProgressIndicator(progress = { transferProgress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        if (transferSpeedText.isNotBlank()) Text("السرعة: $transferSpeedText", color = Ink, fontSize = 12.sp)
                        if (isTransferring) OutlinedButton(onClick = { cancelActiveTransfer(); status = "Cancelling transfer..." }, modifier = Modifier.fillMaxWidth()) { Text("إلغاء النقل") }
                        Text("الحالة", color = Green, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Spacer(Modifier.height(5.dp)); Text(status, color = Ink, fontSize = 13.sp)
                    }
                    }
                    if (activeTab == "downloads" || activeTab == "music" || activeTab == "video" || activeTab == "tools") {
                        LocalFilesHubScreen(
                            mode = activeTab,
                            english = englishUi,
                            folderLabel = selectedFolderLabel,
                            result = storageScan,
                            onChooseFolder = { browseFolderPicker.launch(selectedFolderUri) },
                            onOpenFile = { item ->
                                try {
                                    val mime = item.mimeType ?: contentResolver.getType(item.uri) ?: "*/*"
                                    startActivity(Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(item.uri, mime)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    })
                                } catch (_: Exception) {
                                    status = "لا يوجد تطبيق مناسب لفتح هذا الملف"
                                }
                            }
                        )
                    }
                    if (activeTab == "account") {
                        CardBlock {
                            Text(if (englishUi) "Device account" else "حساب الجهاز", fontWeight = FontWeight.Bold, color = Forest)
                            Text(profileName, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
                            Text(if (englishUi) "Local profile only. No account or cloud sign-in is required." else "ملف محلي فقط. لا يحتاج SENDRO إلى حساب أو تسجيل دخول سحابي.", fontSize = 12.sp, color = Color.Gray)
                            Button(onClick = { editProfileName = profileName; showSettings = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (englishUi) "Profile and settings" else "الملف الشخصي والإعدادات")
                            }
                        }
                    }
                    if (activeTab == "history") {
                    CardBlock {
                        Text("الملفات المرسلة والمستلمة", color = Forest, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("سجل آخر 30 عملية نقل. الملفات المستلمة تحفظ في Downloads/SENDRO.", color = Color.Gray, fontSize = 12.sp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("سجل النقل", color = Green, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            if (transferHistory.isNotEmpty()) {
                                TextButton(onClick = { showClearHistoryDialog = true }) {
                                    Text("مسح السجل", color = Color(0xFFB04438), fontSize = 12.sp)
                                }
                            }
                        }
                        if (transferHistory.isEmpty()) {
                            Text("ستظهر هنا الملفات التي اكتمل نقلها.", color = Color.Gray, fontSize = 12.sp)
                        } else {
                            LazyColumn(Modifier.heightIn(max = 150.dp)) {
                                items(transferHistory) { entry ->
                                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                        Text("${entry.direction}: ${entry.name}", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            android.text.format.Formatter.formatFileSize(this@MainActivity, entry.sizeBytes) +
                                                " · " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(entry.timestamp)),
                                            color = Color.Gray,
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                    }
                    Text("SENDRO · مشاركة بسيطة، لا شيء أكثر.", modifier = Modifier.align(Alignment.CenterHorizontally), color = Color(0xFF87928C), fontSize = 11.sp)
                }
                if (activeTab == "send") {
                    val fileBytes = selectedFiles.sumOf { it.length().coerceAtLeast(0L) }
                    val hasContent = selectedFiles.isNotEmpty() || draftMessage.isNotBlank()
                    val directReady = sendTransport != "direct" || wifiDirectConnection?.let { connection ->
                        if (selectedRoom == null) !connection.isGroupOwner && connection.groupOwnerHost == ip
                        else selectedRoom.transport == "direct" &&
                            selectedRoom.wifiDirectPeerAddress?.let { expected ->
                                connection.peerDeviceAddresses.any { it.equals(expected, ignoreCase = true) }
                            } == true
                    } == true
                    val canSendNow = hasContent && ip.isNotBlank() &&
                        (scannedPairingToken != null || selectedRoom != null) && directReady
                    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 5.dp) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        when {
                                            selectedFiles.isEmpty() && draftMessage.isNotBlank() -> if (englishUi) "Message ready" else "الرسالة جاهزة"
                                            selectedFiles.isEmpty() -> if (englishUi) "Choose content to enable Send" else "اختر محتوى لتفعيل الإرسال"
                                            draftMessage.isBlank() && englishUi -> "${selectedFiles.size} file(s) ready"
                                            draftMessage.isBlank() -> "${selectedFiles.size} ملف/ملفات جاهزة"
                                            englishUi -> "${selectedFiles.size} file(s) + message ready"
                                            else -> "${selectedFiles.size} ملف/ملفات + رسالة جاهزة"
                                        },
                                        color = Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        if (selectedFiles.isEmpty()) {
                                            if (draftMessage.isBlank()) (if (englishUi) "Choose content to enable Send" else "اختر محتوى لتفعيل الإرسال")
                                            else (if (englishUi) "Message only · ${draftMessage.toByteArray(Charsets.UTF_8).size} bytes" else "رسالة فقط · ${draftMessage.toByteArray(Charsets.UTF_8).size} بايت")
                                        } else (if (englishUi) "Files total · " else "حجم الملفات · ") + android.text.format.Formatter.formatFileSize(this@MainActivity, fileBytes),
                                        color = Green, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                                    )
                                }
                                if (transferSpeedText.isNotBlank()) Text(transferSpeedText, color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            if (isTransferring) LinearProgressIndicator(progress = { transferProgress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            Button(
                                onClick = { if (isTransferring) { cancelActiveTransfer(); status = "Cancelling transfer…" } else sendWifiSelection() },
                                enabled = isTransferring || canSendNow,
                                modifier = Modifier.fillMaxWidth().height(54.dp),
                                shape = RoundedCornerShape(15.dp)
                            ) {
                                Text(
                                    when {
                                        isTransferring -> if (englishUi) "Cancel transfer" else "إلغاء النقل"
                                        selectedFiles.isEmpty() && draftMessage.isNotBlank() -> if (englishUi) "Send message" else "إرسال الرسالة"
                                        englishUi -> "Send ${selectedFiles.size} file(s)${if (draftMessage.isNotBlank()) " + message" else ""}"
                                        else -> "إرسال ${selectedFiles.size} ملف/ملفات${if (draftMessage.isNotBlank()) " + رسالة" else ""}"
                                    },
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
                SendroBottomNavigation(
                    selected = when (activeTab) {
                        "downloads", "music", "video" -> "downloads"
                        "tools" -> "tools"
                        "account" -> "account"
                        else -> "home"
                    },
                    english = englishUi,
                    onSelect = { activeTab = it }
                )
                }
                if (showClearHistoryDialog) {
                    AlertDialog(
                        onDismissRequest = { showClearHistoryDialog = false },
                        title = { Text("مسح سجل النقل؟") },
                        text = { Text("سيتم حذف سجل العمليات المحفوظ على هذا الهاتف فقط. لن يؤثر ذلك على الملفات التي تم نقلها.") },
                        confirmButton = {
                            TextButton(onClick = { clearTransferHistory() }) {
                                Text("مسح السجل", color = Color(0xFFB04438))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showClearHistoryDialog = false }) {
                                Text("إلغاء")
                            }
                        }
                    )
                }
                incomingRequest?.let { request ->
                    AlertDialog(
                        onDismissRequest = { request.respond(false) },
                        title = { Text(if (request.isMessage) "استقبال رسالة؟" else "استقبال ملف؟") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(if (request.isMessage) "يريد جهاز آخر إرسال رسالة نصية:" else "يريد جهاز آخر إرسال الملف التالي:")
                                Text(if (request.isMessage) "رسالة SENDRO جديدة" else request.name, fontWeight = FontWeight.Bold, color = Forest)
                                Text("الحجم: " + android.text.format.Formatter.formatFileSize(this@MainActivity, request.size))
                                Text(if (request.isMessage) "ستظهر الرسالة في سجل المحادثة بعد موافقتك." else "لن يُحفظ الملف إلا بعد موافقتك.")
                            }
                        },
                        confirmButton = {
                            Button(onClick = { request.respond(true) }, modifier = Modifier.height(48.dp)) {
                                Text(if (request.isMessage) "قبول الرسالة" else "قبول الملف")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { request.respond(false) }) { Text("رفض وإغلاق", color = Color(0xFFB04438)) }
                        }
                    )
                }
                if (showAppsDialog) {
                    AlertDialog(
                        onDismissRequest = { showAppsDialog = false },
                        title = { Text("اختر تطبيقاً لمشاركته") },
                        text = {
                            if (installedApps.isEmpty()) Text("لم يتم العثور على تطبيقات قابلة للمشاركة.")
                            else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("ابحث واختر تطبيقاً. التطبيقات ذات split APK تُجهّز كملف ZIP.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                                OutlinedTextField(
                                    value = appSearch,
                                    onValueChange = { appSearch = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("بحث باسم التطبيق أو الحزمة") },
                                    singleLine = true
                                )
                                val filteredApps = installedApps.filter { app ->
                                    val query = appSearch.trim().lowercase()
                                    query.isBlank() || app.loadLabel(packageManager).toString().lowercase().contains(query) || app.packageName.lowercase().contains(query)
                                }
                                if (filteredApps.isEmpty()) Text("لا توجد نتائج لهذا البحث.", color = Color.Gray, fontSize = 12.sp)
                                else LazyColumn(Modifier.heightIn(max = 360.dp)) {
                                    items(filteredApps, key = { it.packageName }) { app ->
                                        val label = app.loadLabel(packageManager).toString()
                                        val versionName = remember(app.packageName) {
                                            try {
                                                if (Build.VERSION.SDK_INT >= 33) {
                                                    packageManager.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(0L)).versionName
                                                } else {
                                                    @Suppress("DEPRECATION")
                                                    packageManager.getPackageInfo(app.packageName, 0).versionName
                                                }
                                            } catch (_: Exception) { null }
                                        }
                                        val apkSize = remember(app.packageName) {
                                            val baseSize = File(app.sourceDir).length().coerceAtLeast(0L)
                                            baseSize + app.splitSourceDirs.orEmpty().sumOf { File(it).length().coerceAtLeast(0L) }
                                        }
                                        val splitCount = app.splitSourceDirs.orEmpty().size
                                        TextButton(onClick = {
                                            showAppsDialog = false
                                            scope.launch {
                                                try {
                                                    val apk = withContext(Dispatchers.IO) { exportInstalledApp(app) }
                                                    selectedFiles = selectedFiles + apk
                                                    status = "تم تجهيز التطبيق: $label"
                                                } catch (e: Exception) {
                                                    status = "تعذّر تصدير التطبيق: ${e.localizedMessage}"
                                                }
                                            }
                                        }, modifier = Modifier.fillMaxWidth()) {
                                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                                    Text(label.take(1).uppercase(), color = Forest, fontWeight = FontWeight.Bold)
                                                }
                                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(label, color = Ink, fontWeight = FontWeight.Bold)
                                                    Text(app.packageName, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                                                    Text("${versionName ?: "version unknown"} · ${android.text.format.Formatter.formatFileSize(this@MainActivity, apkSize)}${if (splitCount > 0) " · $splitCount split APKs → ZIP" else " · APK"}", color = Green, fontSize = 10.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { showAppsDialog = false }) { Text("إغلاق") } }
                    )
                }
                availableUpdate?.let { update ->
                    AlertDialog(
                        onDismissRequest = { availableUpdate = null },
                        title = { Text("يتوفر تحديث جديد من SENDRO") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(update.releaseName, color = Forest, fontWeight = FontWeight.Bold)
                                Text("الإصدار المثبّت: ${BuildConfig.VERSION_NAME}")
                                Text("الإصدار الجديد: ${update.version}")
                                Text("إذا ثبّت التطبيق من Aptoide، استخدم صفحة SENDRO في Aptoide للتحديث حتى يبقى توقيع التطبيق متوافقاً.")
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                openUpdateDetails(update)
                                availableUpdate = null
                            }) { Text("تفاصيل الإصدار") }
                        },
                        dismissButton = {
                            TextButton(onClick = { availableUpdate = null }) { Text("لاحقاً") }
                        }
                    )
                }
                if (showNotificationPrompt) {
                    AlertDialog(
                        onDismissRequest = { showNotificationPrompt = false },
                        title = { Text("فعّل إشعارات SENDRO") },
                        text = { Text("سنرسل لك تنبيهاً عند اكتمال إرسال الملفات أو استقبالها، أو عند حدوث مشكلة. لن نرسل إعلانات.") },
                        confirmButton = {
                            TextButton(onClick = {
                                showNotificationPrompt = false
                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }) { Text("تفعيل الإشعارات") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showNotificationPrompt = false }) { Text("ليس الآن") }
                        }
                    )
                }
            }
        }
        }
        if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                title = { Text("إعدادات SENDRO", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("الحساب المحلي", color = Forest, fontWeight = FontWeight.Bold)
                        Text("اسم الجهاز الذي سيظهر للأجهزة القريبة.", color = Color.Gray, fontSize = 12.sp)
                        OutlinedTextField(value = editProfileName, onValueChange = { editProfileName = it.take(28) }, label = { Text("اسم الجهاز") }, singleLine = true)
                        Text("اللغة / Language", color = Forest, fontWeight = FontWeight.Bold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = !englishUi, onClick = {
                                englishUi = false
                                profilePrefs.edit().putBoolean("english_ui", false).apply()
                            })
                            Text("العربية", color = Ink)
                            Spacer(Modifier.width(14.dp))
                            RadioButton(selected = englishUi, onClick = {
                                englishUi = true
                                profilePrefs.edit().putBoolean("english_ui", true).apply()
                            })
                            Text("English", color = Ink)
                        }
                        Text("المظهر", color = Forest, fontWeight = FontWeight.Bold)
                        listOf("black_red" to "أسود وأحمر", "white_red" to "أبيض وأحمر", "blue_white" to "أزرق وأبيض").forEach { (key, label) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = appTheme == key, onClick = {
                                    appTheme = key
                                    profilePrefs.edit().putString("theme", key).apply()
                                })
                                Text(label, color = Ink)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        profileName = editProfileName.trim().ifBlank { Build.MODEL ?: "جهازي" }
                        profilePrefs.edit().putString("name", profileName).apply()
                        showSettings = false
                    }) { Text("حفظ") }
                },
                dismissButton = { TextButton(onClick = { showSettings = false }) { Text("إلغاء") } }
            )
        }
    }

    @Composable
    private fun CardBlock(content: @Composable ColumnScope.() -> Unit) {
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(20.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }

    private fun createPairingQr(host: String, token: String): Bitmap? {
        return try {
            val payload = "sendro://connect?host=$host&port=$WIFI_PORT&token=$token"
            val matrix = MultiFormatWriter().encode(payload, BarcodeFormat.QR_CODE, 480, 480)
            Bitmap.createBitmap(480, 480, Bitmap.Config.RGB_565).also { bitmap ->
                for (x in 0 until 480) for (y in 0 until 480) {
                    bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                }
            }
        } catch (_: Exception) { null }
    }

    private fun refreshVpnStatus() {
        val manager = getSystemService(ConnectivityManager::class.java)
        val network = manager.activeNetwork
        vpnActive = network != null && manager.getNetworkCapabilities(network)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    }

    override fun onResume() {
        super.onResume()
        refreshVpnStatus()
        checkForUpdatesIfDue()
    }

    override fun onStart() {
        super.onStart()
        if (!networkCallbackRegistered) {
            try {
                getSystemService(ConnectivityManager::class.java)
                    .registerDefaultNetworkCallback(defaultNetworkCallback)
                networkCallbackRegistered = true
            } catch (_: Exception) { }
        }
        if (!receiverStatusRegistered) {
            ContextCompat.registerReceiver(
                this,
                receiverStatusReceiver,
                IntentFilter().apply {
                    addAction(ReceiverForegroundService.ACTION_STATUS_UPDATE)
                    addAction(ReceiverForegroundService.ACTION_INCOMING_REQUEST)
                    addAction(ReceiverForegroundService.ACTION_INCOMING_REQUEST_FINISHED)
                    addAction(ReceiverForegroundService.ACTION_CHAT_MESSAGE)
                    addAction(ReceiverForegroundService.ACTION_PAIRING_TOKEN_UPDATE)
                    addAction(ReceiverForegroundService.ACTION_PAIRED_ROOM_UPDATE)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverStatusRegistered = true
        }
        chatRevision++
        // Refresh the UI from the service after registering for status updates.
        startService(Intent(this, ReceiverForegroundService::class.java)
            .setAction(ReceiverForegroundService.ACTION_QUERY_STATUS))
    }

    override fun onStop() {
        if (networkCallbackRegistered) {
            try {
                getSystemService(ConnectivityManager::class.java)
                    .unregisterNetworkCallback(defaultNetworkCallback)
            } catch (_: Exception) { }
            networkCallbackRegistered = false
        }
        if (receiverStatusRegistered) {
            unregisterReceiver(receiverStatusReceiver)
            receiverStatusRegistered = false
        }
        super.onStop()
    }

    override fun onDestroy() {
        incomingRequest?.respond(false)
        incomingRequest = null
        cancelActiveTransfer()
        try { wifiServer?.close() } catch (_: Exception) {}
        try { bluetoothServer?.close() } catch (_: Exception) {}
        stopNearbyDiscovery()
        wifiDirectController?.removeGroupAndClose()
        wifiDirectController = null
        nsdRegistration?.let { try { nsdManager.unregisterService(it) } catch (_: Exception) {} }
        nsdRegistration = null
        super.onDestroy()
    }
}
