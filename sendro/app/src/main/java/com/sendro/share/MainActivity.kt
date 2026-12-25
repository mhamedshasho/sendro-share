package com.sendro.share

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.p2p.WifiP2pDevice
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val WIFI_PORT = 43821
private const val NOTIFICATION_CHANNEL_ID = "sendro_transfers"
private const val NOTIFICATION_ID = 4101
private const val UPDATE_NOTIFICATION_CHANNEL_ID = "sendro_updates"
private const val UPDATE_NOTIFICATION_ID = 4102

class MainActivity : ComponentActivity() {
    private val profilePrefs by lazy { getSharedPreferences("sendro_profile", MODE_PRIVATE) }
    private val historyRepository by lazy { TransferHistoryRepository(applicationContext) }
    private val peerStore by lazy { PeerStore(applicationContext) }

    // Navigation and shared UI state (snapshot state so Compose reacts).
    private var screen by mutableStateOf("home")
    private var englishUi by mutableStateOf(false)
    private var profileName by mutableStateOf("SENDRO device")
    private var savedPeers by mutableStateOf<List<SavedPeer>>(emptyList())
    private var history by mutableStateOf<List<TransferHistoryEntry>>(emptyList())
    private var selectedFiles by mutableStateOf<List<File>>(emptyList())
    private var plannedFiles by mutableStateOf<List<File>>(emptyList())
    private var pickerSelection by mutableStateOf<List<PickItem>>(emptyList())
    private val stagedByKey = mutableMapOf<String, File>()
    private var mediaPermissionMissing by mutableStateOf(false)
    private var mediaPermissionRevision by mutableIntStateOf(0)
    private var wifiConnected by mutableStateOf(false)
    private val pendingCleanup = mutableListOf<File>()
    private var filesPreparing by mutableStateOf(false)
    private var statusMessage by mutableStateOf("")
    private var filesRefreshKey by mutableIntStateOf(0)
    private var vpnActive by mutableStateOf(false)
    private var availableUpdate by mutableStateOf<AppUpdateInfo?>(null)
    private val updateCheckInProgress = AtomicBoolean(false)

    // Receiver service state.
    private var receiverRunning by mutableStateOf(false)
    private var receiverStatus by mutableStateOf("")
    private var pairingToken by mutableStateOf<String?>(null)
    private var receiverWifiDirectHost by mutableStateOf("")
    private var activeReceiveSessions by mutableIntStateOf(0)
    private var receivedCount by mutableIntStateOf(0)
    private val receiveTransfers = mutableStateMapOf<String, ReceiveTransfer>()
    private val incomingRequests = mutableStateListOf<IncomingRequest>()

    // Discovery state.
    private val nsdPeers = linkedMapOf<String, NsdServiceInfo>()
    private var nearbyDevices by mutableStateOf<List<NearbyDevice>>(emptyList())
    private var directPeers by mutableStateOf<List<WifiP2pDevice>>(emptyList())
    private var isSearching by mutableStateOf(false)
    private var nearbyPermissionMissing by mutableStateOf(false)
    private var connectingTo by mutableStateOf<String?>(null)
    private var pendingDirectSend by mutableStateOf<PendingSend?>(null)
    private var wifiDirectController: WifiDirectController? = null
    private var nsdManager: NsdManager? = null
    private var nsdDiscovery: NsdManager.DiscoveryListener? = null
    private var discoveryGeneration = 0

    // Sending session.
    private var sendSession: SendSession? = null
    private var sendState by mutableStateOf(SendUiState())
    private var currentPeerName: String? = null

    private var networkRevision by mutableIntStateOf(0)
    private var networkCallbackRegistered = false
    private var receiverStatusRegistered = false

    private val defaultNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) = refreshNetworkState()
        override fun onLost(network: android.net.Network) = refreshNetworkState()
        override fun onCapabilitiesChanged(network: android.net.Network, capabilities: NetworkCapabilities) = refreshNetworkState()
    }

    private fun refreshNetworkState() = runOnUiThread { networkRevision++; refreshVpnStatus(); refreshWifiConnected() }

    private val receiverStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ReceiverForegroundService.ACTION_STATUS_UPDATE -> {
                    receiverStatus = intent.getStringExtra(ReceiverForegroundService.EXTRA_STATUS).orEmpty()
                    receiverRunning = intent.getBooleanExtra(ReceiverForegroundService.EXTRA_RECEIVER_RUNNING, false)
                    receiverWifiDirectHost = intent.getStringExtra(ReceiverForegroundService.EXTRA_WIFI_DIRECT_HOST).orEmpty()
                    activeReceiveSessions = intent.getIntExtra(ReceiverForegroundService.EXTRA_ACTIVE_SESSIONS, 0)
                    if (intent.hasExtra(ReceiverForegroundService.EXTRA_PAIRING_TOKEN)) {
                        pairingToken = intent.getStringExtra(ReceiverForegroundService.EXTRA_PAIRING_TOKEN)?.takeIf { it.isNotBlank() }
                    }
                }
                ReceiverForegroundService.ACTION_PAIRING_TOKEN_UPDATE -> {
                    pairingToken = intent.getStringExtra(ReceiverForegroundService.EXTRA_PAIRING_TOKEN)
                }
                ReceiverForegroundService.ACTION_INCOMING_REQUEST -> {
                    val id = intent.getLongExtra(ReceiverForegroundService.EXTRA_REQUEST_ID, -1L)
                    if (id < 0 || incomingRequests.any { it.id == id }) return
                    incomingRequests.add(
                        IncomingRequest(
                            id = id,
                            kind = intent.getStringExtra(ReceiverForegroundService.EXTRA_REQUEST_KIND) ?: ReceiverForegroundService.KIND_FILE,
                            peer = intent.getStringExtra(ReceiverForegroundService.EXTRA_PEER_NAME).orEmpty(),
                            fileName = intent.getStringExtra(ReceiverForegroundService.EXTRA_REQUEST_NAME).orEmpty(),
                            size = intent.getLongExtra(ReceiverForegroundService.EXTRA_REQUEST_SIZE, 0L)
                        )
                    )
                }
                ReceiverForegroundService.ACTION_REQUEST_DONE -> {
                    val id = intent.getLongExtra(ReceiverForegroundService.EXTRA_REQUEST_ID, -1L)
                    incomingRequests.removeAll { it.id == id }
                }
                ReceiverForegroundService.ACTION_PEER_CONNECTED -> {
                    val peer = intent.getStringExtra(ReceiverForegroundService.EXTRA_PEER_NAME).orEmpty()
                    val newPair = intent.getBooleanExtra(ReceiverForegroundService.EXTRA_NEW_PAIR, false)
                    statusMessage = if (newPair) (if (englishUi) "$peer connected" else "اتصل $peer")
                    else (if (englishUi) "Saved device $peer connected" else "اتصل الجهاز المحفوظ $peer")
                    savedPeers = peerStore.all()
                }
                ReceiverForegroundService.ACTION_PEER_DISCONNECTED -> {
                    val peer = intent.getStringExtra(ReceiverForegroundService.EXTRA_PEER_NAME).orEmpty()
                    receiveTransfers.entries.removeAll { it.value.peer == peer && it.value.completed }
                }
                ReceiverForegroundService.ACTION_FILE_PENDING -> {
                    val peer = intent.getStringExtra(ReceiverForegroundService.EXTRA_PEER_NAME).orEmpty()
                    val name = intent.getStringExtra(ReceiverForegroundService.EXTRA_FILE_NAME).orEmpty()
                    val index = intent.getIntExtra(ReceiverForegroundService.EXTRA_FILE_INDEX, 0)
                    val total = intent.getIntExtra(ReceiverForegroundService.EXTRA_FILE_TOTAL, 1)
                    val size = intent.getLongExtra(ReceiverForegroundService.EXTRA_FILE_SIZE, 0L)
                    receiveTransfers["$peer|$index|$name"] = ReceiveTransfer(peer, name, index, total, 0L, size, pending = true)
                }
                ReceiverForegroundService.ACTION_RECEIVE_PROGRESS -> {
                    val peer = intent.getStringExtra(ReceiverForegroundService.EXTRA_PEER_NAME).orEmpty()
                    val name = intent.getStringExtra(ReceiverForegroundService.EXTRA_FILE_NAME).orEmpty()
                    val index = intent.getIntExtra(ReceiverForegroundService.EXTRA_FILE_INDEX, 0)
                    val key = "$peer|$index|$name"
                    val previous = receiveTransfers[key]
                    val bytes = intent.getLongExtra(ReceiverForegroundService.EXTRA_FILE_BYTES, 0L)
                    val now = System.currentTimeMillis()
                    val speed = if (previous != null && !previous.pending) {
                        val dt = ((now - previous.updatedAt).coerceAtLeast(1L)) / 1000.0
                        ((bytes - previous.bytes).coerceAtLeast(0L) / dt).toLong()
                    } else 0L
                    receiveTransfers[key] = ReceiveTransfer(
                        peer = peer, fileName = name, index = index,
                        total = intent.getIntExtra(ReceiverForegroundService.EXTRA_FILE_TOTAL, 1),
                        bytes = bytes, size = intent.getLongExtra(ReceiverForegroundService.EXTRA_FILE_SIZE, 0L),
                        pending = false, speed = speed, completed = false, updatedAt = now
                    )
                }
                ReceiverForegroundService.ACTION_FILE_RECEIVED -> {
                    val peer = intent.getStringExtra(ReceiverForegroundService.EXTRA_PEER_NAME).orEmpty()
                    val name = intent.getStringExtra(ReceiverForegroundService.EXTRA_FILE_NAME).orEmpty()
                    val index = intent.getIntExtra(ReceiverForegroundService.EXTRA_FILE_INDEX, 0)
                    val key = "$peer|$index|$name"
                    val previous = receiveTransfers[key]
                    receiveTransfers[key] = ReceiveTransfer(
                        peer = peer, fileName = name, index = index,
                        total = intent.getIntExtra(ReceiverForegroundService.EXTRA_FILE_TOTAL, 1),
                        bytes = previous?.bytes ?: intent.getLongExtra(ReceiverForegroundService.EXTRA_FILE_SIZE, 0L),
                        size = previous?.size ?: intent.getLongExtra(ReceiverForegroundService.EXTRA_FILE_SIZE, 0L),
                        pending = false, completed = true
                    )
                    receivedCount++
                    filesRefreshKey++
                    history = historyRepository.load()
                }
                ReceiverForegroundService.ACTION_BATCH_COMPLETE -> {
                    val peer = intent.getStringExtra(ReceiverForegroundService.EXTRA_PEER_NAME).orEmpty()
                    val count = intent.getIntExtra(ReceiverForegroundService.EXTRA_BATCH_COUNT, 0)
                    statusMessage = if (englishUi) "Received $count file(s) from $peer" else "استُلم $count ملف من $peer"
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createNotificationChannels()
        englishUi = profilePrefs.getBoolean("english_ui", false)
        Strings.english = englishUi
        profileName = DeviceIdentity.name(this)
        sendroPalette = paletteFor(profilePrefs.getString("theme", "classic"))
        savedPeers = peerStore.all()
        history = historyRepository.load()
        setContent { SendroApp() }
        scheduleBackgroundUpdateChecks()
        checkForUpdatesIfDue()
    }

    // ------------------------------------------------------------------ app shell

    @androidx.compose.runtime.Composable
    private fun SendroApp() {
        val scope = rememberCoroutineScope()
        val bottom = if (screen in setOf("home", "records", "files", "me")) screen else null

        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) stageFiles(uris)
        }
        val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) scope.launch {
                filesPreparing = true
                try {
                    val archive = withContext(Dispatchers.IO) { archiveFolder(this@MainActivity, uri) }
                    addFiles(listOf(archive))
                    statusMessage = if (englishUi) "Folder added: ${archive.name}" else "أُضيف المجلد: ${archive.name}"
                } catch (e: Exception) {
                    statusMessage = (if (englishUi) "Could not add the folder: " else "تعذر إضافة المجلد: ") + (e.localizedMessage ?: "")
                } finally { filesPreparing = false }
            }
        }
        val nearbyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startDiscovery() else {
                nearbyPermissionMissing = true
                statusMessage = if (englishUi) "Nearby devices permission is needed to find phones" else "يلزم السماح بالوصول إلى الأجهزة القريبة"
            }
        }
        val wifiDirectPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result.values.all { it }) {
                nearbyPermissionMissing = false
                if (screen == "connect") startDiscovery() else startReceivingService()
            } else {
                nearbyPermissionMissing = true
                statusMessage = if (englishUi) "Nearby devices permission is needed. You can still use QR codes."
                else "يلزم السماح بالأجهزة القريبة. ما زال بإمكانك استخدام رمز QR."
            }
        }
        val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        val mediaPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            mediaPermissionMissing = !MediaPermissions.hasAny(this@MainActivity)
            mediaPermissionRevision++
        }

        var showClearHistoryDialog by remember { mutableStateOf(false) }

        fun requestNearbyPermission(): Boolean {
            val required = if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
            else listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            val missing = required.filter { ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED }
            return if (missing.isEmpty()) true else {
                wifiDirectPermission.launch(missing.toTypedArray())
                false
            }
        }

        fun requestNotificationPermissionIfNeeded() {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        LaunchedEffect(screen) {
            if (screen == "send" || screen == "send_add") {
                mediaPermissionMissing = !MediaPermissions.hasAny(this@MainActivity)
                if (mediaPermissionMissing) mediaPermission.launch(MediaPermissions.required().toTypedArray())
            }
            if (screen == "prep") {
                while (isActive && screen == "prep") {
                    refreshWifiConnected()
                    delay(1500)
                }
            }
            if (screen == "connect") {
                startDiscovery()
                while (isActive && screen == "connect") {
                    delay(12_000)
                    if (screen == "connect" && isSearching && connectingTo == null && pendingDirectSend == null) {
                        wifiDirectController?.discoverPeers()
                        if (nsdDiscovery == null) startNsd()
                    }
                }
            } else {
                stopDiscovery()
            }
        }

        CompositionLocalProvider(LocalLayoutDirection provides (if (englishUi) LayoutDirection.Ltr else LayoutDirection.Rtl)) {
            SendroTheme(Palette) {
                ScreenScaffold(bottom = bottom, english = englishUi, onBottom = { screen = it }) {
                    when (screen) {
                        "home" -> HomeScreen(
                            profileName = profileName,
                            english = englishUi,
                            receiving = receiverRunning,
                            history = history,
                            onSend = { screen = "send" },
                            onReceive = { screen = "receive"; if (!receiverRunning) requestNearbyPermission() },
                            onSettings = { screen = "me" },
                            onViewRecords = { screen = "records" }
                        )
                        "send", "send_add" -> {
                            val addMode = screen == "send_add"
                            PickerScreen(
                                english = englishUi,
                                addMode = addMode,
                                selection = pickerSelection,
                                extraFiles = if (addMode) emptyList() else selectedFiles,
                                busy = filesPreparing,
                                permissionMissing = mediaPermissionMissing,
                                permissionRevision = mediaPermissionRevision,
                                status = statusMessage,
                                onGrantPermission = { mediaPermission.launch(MediaPermissions.required().toTypedArray()) },
                                onToggle = ::togglePick,
                                onClear = { clearSelectedFiles(silent = true); clearPicks() },
                                onRemoveExtra = ::removeFile,
                                onBrowseAll = { picker.launch(arrayOf("*/*")) },
                                onBrowseFolder = { folderPicker.launch(null) },
                                onBack = {
                                    if (addMode) {
                                        screen = "transfer"
                                    } else {
                                        clearSelectedFiles(silent = true)
                                        clearPicks()
                                        statusMessage = ""
                                        screen = "home"
                                    }
                                },
                                onNext = { prepareSelected(addMode) }
                            )
                        }
                        "prep" -> SendPrepScreen(
                            english = englishUi,
                            fileCount = plannedFiles.size,
                            totalSize = plannedFiles.sumOf { it.length() },
                            wifiConnected = wifiConnected,
                            permissionMissing = nearbyPermissionMissing || !hasNearbyPermission(),
                            onOpenWifi = ::openWifiSettings,
                            onOpenHotspot = ::openHotspotSettings,
                            onGrantPermission = { requestNearbyPermission() },
                            onBack = { screen = "send" },
                            onNext = {
                                if (plannedFiles.isEmpty()) {
                                    statusMessage = if (englishUi) "Pick at least one file to send" else "اختر ملفاً واحداً على الأقل للإرسال"
                                    screen = "send"
                                } else {
                                    connectingTo = null
                                    statusMessage = ""
                                    screen = "connect"
                                }
                            }
                        )
                        "connect" -> Column(Modifier.fillMaxSize()) {
                            if (vpnActive) VpnBanner()
                            ConnectScreen(
                                english = englishUi,
                                fileCount = plannedFiles.size,
                                totalSize = plannedFiles.sumOf { it.length() },
                                searching = isSearching,
                                nearby = nearbyDevices,
                                savedPeers = savedPeers,
                                connectingTo = connectingTo,
                                permissionMissing = nearbyPermissionMissing,
                                message = statusMessage,
                                onBack = {
                                    connectingTo = null
                                    pendingDirectSend = null
                                    screen = if (plannedFiles.isNotEmpty()) "prep" else "send"
                                },
                                onTapDevice = ::tapDevice,
                                onTapSaved = ::tapSavedPeer,
                                onScanQr = ::scanQr,
                                onGrantPermission = { requestNearbyPermission() }
                            )
                        }
                        "transfer" -> TransferScreen(
                            state = sendState,
                            english = englishUi,
                            onAddMore = { screen = "send_add" },
                            onDone = { sendSession?.finish() },
                            onCancel = { sendSession?.cancel() },
                            onBackHome = { finishSendUi() }
                        )
                        "receive" -> ReceiveScreen(
                            english = englishUi,
                            profileName = profileName,
                            running = receiverRunning,
                            qrBitmap = receiveQr(),
                            transfers = receiveTransfers.values.sortedBy { it.updatedAt },
                            receivedCount = receivedCount,
                            onToggle = {
                                if (receiverRunning) stopReceiving() else {
                                    requestNotificationPermissionIfNeeded()
                                    if (requestNearbyPermission()) startReceivingService()
                                }
                            },
                            onBack = { screen = "home" },
                            onGoHome = { screen = "home" }
                        )
                        "records" -> RecordsScreen(history, englishUi) { showClearHistoryDialog = true }
                        "files" -> ReceivedFilesScreen(englishUi, filesRefreshKey) { file -> openReceivedFile(file) }
                        "me" -> MeScreen(
                            profileName = profileName,
                            english = englishUi,
                            savedPeers = savedPeers,
                            versionName = BuildConfig.VERSION_NAME,
                            onNameChange = { newName ->
                                profileName = newName
                                profilePrefs.edit().putString("name", newName).apply()
                                restartReceiverIfRunning()
                            },
                            onLanguageChange = { english ->
                                englishUi = english
                                Strings.english = english
                                profilePrefs.edit().putBoolean("english_ui", english).apply()
                                restartReceiverIfRunning()
                            },
                            onThemeChange = { key ->
                                sendroPalette = paletteFor(key)
                                profilePrefs.edit().putString("theme", key).apply()
                            },
                            onForgetPeer = { peer ->
                                peerStore.forget(peer.deviceId)
                                savedPeers = peerStore.all()
                            }
                        )
                    }
                }

                // Incoming connection / file approval (SHAREit-style prompt, every file still needs approval).
                incomingRequests.firstOrNull()?.let { request ->
                    val isConnect = request.kind == ReceiverForegroundService.KIND_CONNECT
                    AlertDialog(
                        onDismissRequest = { respondToRequest(request, false) },
                        title = {
                            Text(if (isConnect) (if (englishUi) "Connection request" else "طلب اتصال") else (if (englishUi) "Incoming file" else "ملف وارد"))
                        },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (isConnect) {
                                    Row {
                                        DeviceAvatar(request.peer.ifBlank { "?" }, size = 40.dp)
                                        Spacer(Modifier.width(10.dp))
                                        Text(request.peer, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 16.sp)
                                    }
                                    Text(if (englishUi) "wants to send you files." else "يريد إرسال ملفات إليك.")
                                    Text(
                                        if (englishUi) "Accept to allow this device to connect. You will still approve every file."
                                        else "اقبل للسماح لهذا الجهاز بالاتصال. ستوافق على كل ملف على حدة.",
                                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    Text(request.fileName, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                    Text(humanSize(request.size))
                                    Text(if (englishUi) "from ${request.peer}" else "من ${request.peer}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(if (englishUi) "The file is saved to Downloads/SENDRO only after you accept." else "يُحفظ الملف في Downloads/SENDRO فقط بعد موافقتك.",
                                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (incomingRequests.size > 1) {
                                    Text(if (englishUi) "+${incomingRequests.size - 1} more waiting" else "+${incomingRequests.size - 1} طلب في الانتظار",
                                        fontSize = 11.sp, color = Palette.primary)
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { respondToRequest(request, true) }) {
                                Text(if (isConnect) (if (englishUi) "Accept" else "قبول") else (if (englishUi) "Accept file" else "قبول الملف"), color = Palette.primary)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { respondToRequest(request, false) }) {
                                Text(if (englishUi) "Decline" else "رفض", color = Color(0xFFE5484D))
                            }
                        }
                    )
                }

                if (showClearHistoryDialog) {
                    AlertDialog(
                        onDismissRequest = { showClearHistoryDialog = false },
                        title = { Text(if (englishUi) "Clear records?" else "مسح السجل؟") },
                        text = { Text(if (englishUi) "Only the transfer list on this phone is deleted. Files stay." else "يُحذف سجل النقل على هذا الهاتف فقط، والملفات تبقى.") },
                        confirmButton = {
                            TextButton(onClick = {
                                historyRepository.clear()
                                history = emptyList()
                                showClearHistoryDialog = false
                            }) { Text(if (englishUi) "Clear" else "مسح", color = Color(0xFFE5484D)) }
                        },
                        dismissButton = { TextButton(onClick = { showClearHistoryDialog = false }) { Text(if (englishUi) "Cancel" else "إلغاء") } }
                    )
                }

                availableUpdate?.let { update ->
                    AlertDialog(
                        onDismissRequest = { availableUpdate = null },
                        title = { Text(if (englishUi) "SENDRO update available" else "يتوفر تحديث SENDRO") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(update.releaseName, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                Text("${if (englishUi) "Installed" else "المثبّت"}: ${BuildConfig.VERSION_NAME}  →  ${update.version}")
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { openUpdateDetails(update); availableUpdate = null }) {
                                Text(if (englishUi) "Details" else "التفاصيل", color = Palette.primary)
                            }
                        },
                        dismissButton = { TextButton(onClick = { availableUpdate = null }) { Text(if (englishUi) "Later" else "لاحقاً") } }
                    )
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun VpnBanner() {
        Surface(color = Color(0xFFFFF4E5), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            Text(
                if (englishUi) "A VPN is on. If no device appears, turn it off temporarily."
                else "يوجد VPN مفعّل. إذا لم يظهر أي جهاز، أوقفه مؤقتاً.",
                fontSize = 12.sp, color = Color(0xFF9A5B00), modifier = Modifier.padding(12.dp)
            )
        }
    }

    // ------------------------------------------------------------------ file staging

    private fun stageFiles(uris: List<Uri>) {
        lifecycleScope.launch {
            filesPreparing = true
            try {
                val files = withContext(Dispatchers.IO) {
                    val staged = mutableListOf<File>()
                    try {
                        uris.map { uri -> stageUri(uri).also { staged += it } }
                    } catch (e: Exception) {
                        staged.forEach { file -> file.delete(); file.parentFile?.delete() }
                        throw e
                    }
                }
                addFiles(files)
            } catch (e: Exception) {
                statusMessage = (if (englishUi) "Could not open selection: " else "تعذر فتح الملف: ") + (e.localizedMessage ?: "")
            } finally { filesPreparing = false }
        }
    }

    private fun displayName(uri: Uri, fallback: String = "shared_file"): String = try {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } ?: fallback else fallback
        } ?: fallback
    } catch (_: Exception) { fallback }

    /** Copies one selected item into the transfer cache; returns the staged file. */
    private fun stageUri(uri: Uri, knownName: String? = null): File {
        val name = knownName ?: displayName(uri)
        val directory = File(cacheDir, "sendro-selection-${System.nanoTime()}")
        if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Could not prepare temporary storage")
        val temp = File(directory, sanitizeIncomingName(name))
        try {
            contentResolver.openInputStream(uri)?.use { input -> temp.outputStream().use { input.copyTo(it, 256 * 1024) } }
                ?: throw IOException("Cannot read selected file")
        } catch (e: Exception) {
            temp.delete(); directory.delete(); throw e
        }
        return temp
    }

    private fun togglePick(item: PickItem) {
        val keys = pickerSelection.map { it.key }
        pickerSelection = if (item.key in keys) {
            stagedByKey.remove(item.key)?.let(::deleteStaged)
            pickerSelection.filterNot { it.key == item.key }
        } else pickerSelection + item
    }

    private fun clearPicks() {
        stagedByKey.values.forEach(::deleteStaged)
        stagedByKey.clear()
        pickerSelection = emptyList()
    }

    /** Stages every picker item (apps are exported to APK, media is copied) then continues the flow. */
    private fun prepareSelected(addMode: Boolean) {
        if (pickerSelection.isEmpty() && selectedFiles.isEmpty()) return
        val items = pickerSelection
        val extras = selectedFiles
        lifecycleScope.launch {
            filesPreparing = true
            statusMessage = ""
            try {
                val files = withContext(Dispatchers.IO) {
                    val out = mutableListOf<File>()
                    out += extras
                    items.forEach { item ->
                        val cached = stagedByKey[item.key]
                        if (cached != null && cached.isFile) { out += cached; return@forEach }
                        val file = if (item.kind == PickKind.APP) {
                            val info = packageManager.getApplicationInfo(item.packageName!!, 0)
                            exportInstalledApp(info)
                        } else {
                            stageUri(item.uri ?: throw IOException("Missing file"), item.name)
                        }
                        stagedByKey[item.key] = file
                        out += file
                    }
                    out
                }
                selectedFiles = emptyList()
                if (addMode || screen == "transfer") {
                    addFiles(files)
                    clearPicks()
                    screen = "transfer"
                } else {
                    val previous = plannedFiles
                    previous.filter { it !in files }.forEach(::deleteStaged)
                    plannedFiles = files
                    screen = "prep"
                }
            } catch (e: Exception) {
                statusMessage = (if (englishUi) "Could not prepare files: " else "تعذر تجهيز الملفات: ") + (e.localizedMessage ?: "")
            } finally { filesPreparing = false }
        }
    }

    private fun addFiles(files: List<File>) {
        val session = sendSession
        if ((screen == "transfer" || screen == "send_add") && session != null) {
            pendingCleanup += files
            session.addBatch(files)
            sendState = sendState.copy(
                phase = SendPhase.SENDING,
                batchDone = 0,
                files = sendState.files + files.map { SendFileStatus(it.name, it.length(), "queued") }
            )
            statusMessage = if (englishUi) "Added ${files.size} file(s) to this transfer" else "أُضيف ${files.size} ملف إلى هذا النقل"
            return
        }
        selectedFiles = selectedFiles + files
        statusMessage = if (englishUi) "Added ${files.size} file(s)" else "أُضيف ${files.size} ملف"
    }

    private fun deleteStaged(file: File) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val cacheRoot = cacheDir.canonicalPath + File.separator
                if (file.canonicalPath.startsWith(cacheRoot)) {
                    file.delete()
                    file.parentFile?.takeIf { it.name.startsWith("sendro-selection-") }?.delete()
                }
            } catch (_: Exception) { }
        }
    }

    private fun removeFile(index: Int) {
        selectedFiles.getOrNull(index)?.let { deleteStaged(it) }
        selectedFiles = selectedFiles.filterIndexed { itemIndex, _ -> itemIndex != index }
    }

    private fun clearSelectedFiles(silent: Boolean = false) {
        val files = selectedFiles
        selectedFiles = emptyList()
        files.forEach(::deleteStaged)
        if (!silent) statusMessage = if (englishUi) "Selection cleared" else "تم مسح الاختيار"
    }

    // ------------------------------------------------------------------ discovery

    private fun startDiscovery() {
        if (!hasNearbyPermission()) {
            nearbyPermissionMissing = true
            return
        }
        nearbyPermissionMissing = false
        isSearching = true
        statusMessage = ""
        startNsd()
        val controller = wifiDirectController ?: WifiDirectController(
            this,
            onPeers = { peers -> runOnUiThread { directPeers = peers; rebuildNearby() } },
            onConnection = { connection -> runOnUiThread { onDirectConnection(connection) } },
            onStatus = { message -> runOnUiThread { if (!message.contains("Direct")) statusMessage = message } }
        ).also { wifiDirectController = it }
        controller.discoverPeers()
    }

    private fun startNsd() {
        if (nsdDiscovery != null) return
        val manager = nsdManager ?: getSystemService(NsdManager::class.java).also { nsdManager = it }
        val generation = ++discoveryGeneration
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) { }
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                if (generation == discoveryGeneration) { nsdDiscovery = null; runOnUiThread { isSearching = wifiDirectController != null } }
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) { }
            override fun onDiscoveryStopped(serviceType: String) { if (generation == discoveryGeneration) nsdDiscovery = null }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                if (generation != discoveryGeneration) return
                runOnUiThread { nsdPeers.remove(serviceInfo.serviceName); rebuildNearby() }
            }
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (generation != discoveryGeneration) return
                if (serviceInfo.serviceType.trimEnd('.') != "_sendro._tcp") return
                if (!serviceInfo.serviceName.startsWith("SENDRO-")) return
                try {
                    manager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) { }
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            if (generation != discoveryGeneration) return
                            if (info.host == null) return
                            runOnUiThread { nsdPeers[info.serviceName] = info; rebuildNearby() }
                        }
                    })
                } catch (_: Exception) { }
            }
        }
        nsdDiscovery = listener
        try { manager.discoverServices("_sendro._tcp.", NsdManager.PROTOCOL_DNS_SD, listener) }
        catch (_: Exception) { nsdDiscovery = null }
    }

    private fun stopDiscovery() {
        discoveryGeneration++
        val listener = nsdDiscovery
        nsdDiscovery = null
        nsdPeers.clear()
        isSearching = false
        nearbyDevices = emptyList()
        directPeers = emptyList()
    }

    private fun rebuildNearby() {
        val list = mutableListOf<NearbyDevice>()
        nsdPeers.values.forEach { info ->
            val displayName = info.serviceName.removePrefix("SENDRO-")
            val host = info.host?.hostAddress ?: return@forEach
            val port = if (info.port > 0) info.port else WIFI_PORT
            val saved = savedPeers.firstOrNull { it.name == displayName }
            list += NearbyDevice(
                key = "nsd:${info.serviceName}:$host",
                name = displayName,
                kind = NearbyKind.NEARBY,
                host = host,
                port = port,
                savedPeer = saved
            )
        }
        directPeers.filter { it.status == WifiP2pDevice.AVAILABLE }.forEach { device ->
            val displayName = device.deviceName.takeIf { it.isNotBlank() } ?: (if (englishUi) "Nearby Android device" else "جهاز Android قريب")
            list += NearbyDevice(
                key = "direct:${device.deviceAddress}",
                name = displayName,
                kind = NearbyKind.DIRECT,
                host = "",
                port = WIFI_PORT,
                directAddress = device.deviceAddress,
                savedPeer = savedPeers.firstOrNull { it.directAddress == device.deviceAddress },
                directDevice = device
            )
        }
        // Hide our own NSD advertisement.
        nearbyDevices = list.distinctBy { it.key }
    }

    private fun onDirectConnection(connection: WifiDirectConnection?) {
        val pending = pendingDirectSend ?: return
        pendingDirectSend = null
        if (connection == null) return
        if (connection.isGroupOwner) {
            // Unexpected: fall back to the same-network address if available.
            connectingTo = null
            sendState = SendUiState(phase = SendPhase.FAILED, targetName = pending.target.name,
                message = if (englishUi) "This phone became the group owner. Try again or use the same Wi-Fi." else "أصبح هذا الهاتف مضيف المجموعة. أعد المحاولة أو استخدم شبكة Wi-Fi نفسها.")
            screen = "transfer"
            return
        }
        val controller = wifiDirectController
        beginSend(
            PeerTarget(PeerKind.DIRECT, connection.groupOwnerHost, WIFI_PORT, pending.target.name,
                directAddress = pending.target.directAddress, savedPeer = pending.target.savedPeer),
            pending.files,
            bindDirect = { socket -> controller?.bindSocketToDirectNetwork(socket) }
        )
    }

    private fun tapDevice(device: NearbyDevice) {
        if (plannedFiles.isEmpty()) return
        val files = plannedFiles
        plannedFiles = emptyList()
        pendingCleanup += files
        stagedByKey.clear()
        pickerSelection = emptyList()
        when (device.kind) {
            NearbyKind.NEARBY -> beginSend(
                PeerTarget(PeerKind.NEARBY, device.host, device.port, device.name, savedPeer = device.savedPeer),
                files, bindDirect = null
            )
            NearbyKind.DIRECT -> {
                val direct = device.directDevice ?: return
                connectingTo = device.name
                pendingDirectSend = PendingSend(device, files)
                statusMessage = if (englishUi) "Joining ${device.name} over Wi-Fi Direct…" else "جارٍ الاتصال بـ ${device.name} عبر Wi-Fi Direct…"
                wifiDirectController?.connect(direct) ?: run {
                    pendingDirectSend = null; connectingTo = null
                    statusMessage = if (englishUi) "Wi-Fi Direct is not available" else "Wi-Fi Direct غير متاح"
                }
                lifecycleScope.launch {
                    delay(20_000)
                    if (pendingDirectSend != null) {
                        pendingDirectSend = null
                        connectingTo = null
                        pendingCleanup.removeAll(files)
                        plannedFiles = files + plannedFiles
                        statusMessage = if (englishUi) "Wi-Fi Direct did not connect. Try again or use the same Wi-Fi network."
                        else "لم يتم الاتصال عبر Wi-Fi Direct. أعد المحاولة أو استخدم شبكة Wi-Fi نفسها."
                    }
                }
            }
        }
    }

    private fun tapSavedPeer(peer: SavedPeer) {
        if (plannedFiles.isEmpty()) return
        if (peer.lastHost.isBlank()) {
            statusMessage = if (englishUi) "Turn on Receive on ${peer.name} first, then tap it in Nearby devices."
            else "فعّل الاستقبال على ${peer.name} أولاً، ثم اضغط عليه في الأجهزة القريبة."
            return
        }
        val files = plannedFiles
        plannedFiles = emptyList()
        pendingCleanup += files
        stagedByKey.clear()
        pickerSelection = emptyList()
        beginSend(
            PeerTarget(PeerKind.NEARBY, peer.lastHost, peer.lastPort.takeIf { it > 0 } ?: WIFI_PORT, peer.name, savedPeer = peer),
            files, bindDirect = null
        )
    }

    private fun scanQr() {
        GmsBarcodeScanning.getClient(this).startScan()
            .addOnSuccessListener { barcode ->
                val pairing = SendroQrAddress.parseSecure(barcode.rawValue.orEmpty())
                if (pairing == null) {
                    statusMessage = if (englishUi) "This is not a SENDRO pairing code" else "هذا ليس رمز اقتران SENDRO"
                    return@addOnSuccessListener
                }
                if (plannedFiles.isEmpty()) return@addOnSuccessListener
                val files = plannedFiles
                plannedFiles = emptyList()
                pendingCleanup += files
                stagedByKey.clear()
                pickerSelection = emptyList()
                beginSend(PeerTarget(PeerKind.QR, pairing.host, pairing.port, DeviceIdentity.name(this), qrToken = pairing.token), files, bindDirect = null)
            }
            .addOnFailureListener {
                statusMessage = if (englishUi) "Could not scan. Try again or tap the device in the list." else "تعذر المسح. حاول مجدداً أو اضغط على الجهاز في القائمة."
            }
    }

    // ------------------------------------------------------------------ sending

    private fun beginSend(target: PeerTarget, files: List<File>, bindDirect: ((java.net.Socket) -> Unit)?) {
        sendSession?.cancel()
        currentPeerName = target.displayName
        connectingTo = null
        sendState = SendUiState(
            phase = SendPhase.CONNECTING,
            targetName = target.displayName,
            files = files.map { SendFileStatus(it.name, it.length(), "queued") }
        )
        screen = "transfer"
        val session = SendSession(
            this,
            target,
            bindDirect,
            recordTransfer = { name, size ->
                runOnUiThread { history = historyRepository.record("out", name, size, currentPeerName) }
            },
            initialFiles = files,
            callbacks = SendCallbacks(
                onConnected = { peerName, isNewPair, transport ->
                    runOnUiThread {
                        currentPeerName = peerName
                        sendState = sendState.copy(phase = SendPhase.SENDING, targetName = peerName, transport = transport,
                            isNewPair = isNewPair, message = null)
                        savedPeers = peerStore.all()
                    }
                },
                onFileStarted = { index, total, name, size ->
                    runOnUiThread {
                        val files = sendState.files.map { if (it.name == name && it.state == "queued") it.copy(state = "sending") else it }
                        sendState = sendState.copy(
                            phase = SendPhase.SENDING,
                            currentIndex = index, currentTotal = total, currentName = name, currentSize = size,
                            sentBytes = 0L, completedCount = if (index == 0) 0 else sendState.completedCount,
                            files = files
                        )
                    }
                },
                onProgress = { sent, _, speed ->
                    runOnUiThread { sendState = sendState.copy(sentBytes = sent, speed = speed) }
                },
                onFileDone = { name, _ ->
                    runOnUiThread {
                        sendState = sendState.copy(
                            completedCount = sendState.completedCount + 1,
                            files = sendState.files.map { if (it.name == name && it.state != "done") it.copy(state = "done") else it }
                        )
                    }
                },
                onBatchComplete = { count ->
                    runOnUiThread { sendState = sendState.copy(phase = SendPhase.COMPLETE, batchDone = count, speed = 0L) }
                },
                onFinished = { message, cancelled ->
                    runOnUiThread {
                        sendSession = null
                        sendState = when {
                            cancelled -> sendState.copy(phase = SendPhase.FAILED, message = if (englishUi) "Transfer cancelled" else "تم إلغاء النقل", speed = 0L)
                            message != null -> sendState.copy(
                                phase = SendPhase.FAILED, message = message, speed = 0L,
                                files = sendState.files.map { if (it.state == "sending" || it.state == "queued") it.copy(state = "failed") else it }
                            )
                            else -> sendState.copy(phase = if (sendState.phase == SendPhase.COMPLETE) SendPhase.COMPLETE else SendPhase.CLOSED, speed = 0L)
                        }
                        savedPeers = peerStore.all()
                    }
                }
            )
        )
        sendSession = session
        session.start()
    }

    private fun finishSendUi() {
        sendSession?.cancel()
        sendSession = null
        currentPeerName = null
        sendState = SendUiState()
        val toDelete = pendingCleanup.toList()
        pendingCleanup.clear()
        toDelete.forEach(::deleteStaged)
        selectedFiles = emptyList()
        screen = "home"
    }

    // ------------------------------------------------------------------ receiving

    private fun startReceivingService() {
        val token = PairingTokenVault().issue()
        pairingToken = token
        try {
            ContextCompat.startForegroundService(this, Intent(this, ReceiverForegroundService::class.java)
                .setAction(ReceiverForegroundService.ACTION_START_ALL)
                .putExtra(ReceiverForegroundService.EXTRA_PAIRING_TOKEN, token))
            receiverRunning = true
            receiverStatus = if (englishUi) "Starting…" else "جارٍ التشغيل…"
        } catch (e: Exception) {
            statusMessage = e.localizedMessage ?: ""
        }
    }

    private fun stopReceiving() {
        try { startService(Intent(this, ReceiverForegroundService::class.java).setAction(ReceiverForegroundService.ACTION_STOP)) } catch (_: Exception) { }
        pairingToken = null
        receiverRunning = false
        receiveTransfers.clear()
    }

    private fun restartReceiverIfRunning() {
        if (receiverRunning) {
            try { startService(Intent(this, ReceiverForegroundService::class.java).setAction(ReceiverForegroundService.ACTION_STOP)) } catch (_: Exception) { }
            lifecycleScope.launch {
                delay(600)
                startReceivingService()
            }
        }
    }

    private fun respondToRequest(request: IncomingRequest, accepted: Boolean) {
        val action = if (accepted) ReceiverForegroundService.ACTION_ACCEPT else ReceiverForegroundService.ACTION_REJECT
        try {
            startService(Intent(this, ReceiverForegroundService::class.java).setAction(action)
                .putExtra(ReceiverForegroundService.EXTRA_REQUEST_ID, request.id))
        } catch (_: Exception) { }
        incomingRequests.removeAll { it.id == request.id }
    }

    private fun receiveQr(): Bitmap? {
        val token = pairingToken ?: return null
        if (!receiverRunning) return null
        val address = receiverWifiDirectHost.takeIf { it.isNotBlank() } ?: run {
            @Suppress("UNUSED_EXPRESSION") networkRevision
            localIp()
        }
        if (address.isBlank()) return null
        return createPairingQr(address, token)
    }

    private fun createPairingQr(host: String, token: String): Bitmap? = try {
        val payload = "sendro://connect?host=$host&port=$WIFI_PORT&token=$token"
        val matrix = MultiFormatWriter().encode(payload, BarcodeFormat.QR_CODE, 480, 480)
        Bitmap.createBitmap(480, 480, Bitmap.Config.RGB_565).also { bitmap ->
            for (x in 0 until 480) for (y in 0 until 480) {
                bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
            }
        }
    } catch (_: Exception) { null }

    private fun openReceivedFile(file: ReceivedFile) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(file.uri, file.mime ?: contentResolver.getType(file.uri) ?: "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (_: Exception) {
            Toast.makeText(this, if (englishUi) "No app can open this file" else "لا يوجد تطبيق لفتح هذا الملف", Toast.LENGTH_SHORT).show()
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun hasNearbyPermission(): Boolean = if (Build.VERSION.SDK_INT >= 33) {
        ContextCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
    } else {
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    private fun localIp(): String = try {
        val connectivity = getSystemService(ConnectivityManager::class.java)
        connectivity.allNetworks.asSequence().mapNotNull { network ->
            val capabilities = connectivity.getNetworkCapabilities(network) ?: return@mapNotNull null
            if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return@mapNotNull null
            connectivity.getLinkProperties(network)?.linkAddresses?.asSequence()
                ?.map { it.address }?.filterIsInstance<java.net.Inet4Address>()
                ?.firstOrNull { it.isSiteLocalAddress && !it.isLoopbackAddress }?.hostAddress
        }.firstOrNull().orEmpty()
    } catch (_: Exception) { "" }

    private fun exportInstalledApp(app: ApplicationInfo): File {
        val packageInfo = if (Build.VERSION.SDK_INT >= 33) {
            packageManager.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(app.packageName, PackageManager.GET_META_DATA)
        }
        val appName = app.loadLabel(packageManager).toString().replace(Regex("[^A-Za-z0-9._ -]"), "_").take(60).ifBlank { "app" }
        val baseApk = File(app.sourceDir)
        if (!baseApk.isFile) throw IOException("APK source is unavailable")
        val splits = packageInfo.applicationInfo?.splitSourceDirs?.map(::File).orEmpty().filter { it.isFile }
        val directory = File(cacheDir, "sendro-selection-${System.nanoTime()}").apply { mkdirs() }
        if (splits.isEmpty()) {
            val output = File(directory, "$appName-${app.packageName}.apk")
            baseApk.inputStream().use { input -> output.outputStream().use { input.copyTo(it) } }
            return output
        }
        val output = File(directory, "$appName-${app.packageName}-split-apks.zip")
        java.util.zip.ZipOutputStream(output.outputStream().buffered()).use { zip ->
            (listOf(baseApk) + splits).forEach { source ->
                zip.putNextEntry(java.util.zip.ZipEntry(source.name))
                source.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return output
    }

    private fun refreshVpnStatus() {
        val manager = getSystemService(ConnectivityManager::class.java)
        val network = manager.activeNetwork
        vpnActive = network != null && manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    }

    private fun refreshWifiConnected() {
        val manager = getSystemService(ConnectivityManager::class.java)
        val network = manager.activeNetwork
        wifiConnected = network != null && manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }

    private fun openWifiSettings() {
        val candidates = listOf(Intent(Settings.Panel.ACTION_WIFI), Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS))
        for (intent in candidates) {
            try { startActivity(intent); return } catch (_: Exception) { }
        }
    }

    private fun openHotspotSettings() {
        val candidates = if (Build.VERSION.SDK_INT >= 30)
            listOf(Intent("android.settings.WIFI_HOTSPOT_SETTINGS"), Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_SETTINGS))
        else listOf(Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_SETTINGS))
        for (intent in candidates) {
            try { startActivity(intent); return } catch (_: Exception) { }
        }
    }

    // ------------------------------------------------------------------ notifications / updates

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(NOTIFICATION_CHANNEL_ID, "إشعارات النقل", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "إشعارات إرسال واستقبال الملفات عبر SENDRO" })
            manager.createNotificationChannel(NotificationChannel(UPDATE_NOTIFICATION_CHANNEL_ID, "تحديثات SENDRO", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "تنبيهات عند توفر إصدار جديد من SENDRO" })
        }
    }

    private fun scheduleBackgroundUpdateChecks() {
        val request = PeriodicWorkRequestBuilder<AppUpdateWorker>(12, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(AppUpdateWorker.WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private fun checkForUpdatesIfDue() {
        if (!updateCheckInProgress.compareAndSet(false, true)) return
        lifecycleScope.launch {
            val prefs = getSharedPreferences("sendro_updates", MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val sixHours = 6L * 60L * 60L * 1000L
            try {
                if (now - prefs.getLong("last_check", 0L) < sixHours) {
                    val cachedTag = prefs.getString("latest_tag", null)
                    val cachedVersion = prefs.getString("latest_version", null)
                    val cachedName = prefs.getString("latest_name", null)
                    val cachedUrl = prefs.getString("latest_url", null)
                    if (cachedTag != null && cachedVersion != null && cachedUrl != null &&
                        AppUpdateChecker.isNewerVersion(cachedVersion, BuildConfig.VERSION_NAME)) {
                        val update = AppUpdateInfo(cachedTag, cachedVersion, cachedName ?: "SENDRO $cachedVersion", cachedUrl)
                        availableUpdate = update
                        if (prefs.getString("last_notified_tag", null) != cachedTag && postUpdateNotification(update)) {
                            prefs.edit().putString("last_notified_tag", cachedTag).apply()
                        }
                    }
                    return@launch
                }
                prefs.edit().putLong("last_check", now).apply()
                val update = withContext(Dispatchers.IO) { AppUpdateChecker.fetchLatestRelease() } ?: return@launch
                prefs.edit().putString("latest_tag", update.tag).putString("latest_version", update.version)
                    .putString("latest_name", update.releaseName).putString("latest_url", update.releaseUrl).apply()
                if (AppUpdateChecker.isNewerVersion(update.version, BuildConfig.VERSION_NAME)) {
                    availableUpdate = update
                    if (prefs.getString("last_notified_tag", null) != update.tag && postUpdateNotification(update)) {
                        prefs.edit().putString("last_notified_tag", update.tag).apply()
                    }
                } else availableUpdate = null
            } catch (_: Exception) {
                // Best effort only.
            } finally {
                updateCheckInProgress.set(false)
            }
        }
    }

    private fun postUpdateNotification(update: AppUpdateInfo): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return false
        val intent = PendingIntent.getActivity(this, UPDATE_NOTIFICATION_ID, Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, UPDATE_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sendro)
            .setContentTitle("يتوفر تحديث جديد من SENDRO")
            .setContentText("الإصدار ${update.version} متاح الآن")
            .setContentIntent(intent)
            .setAutoCancel(true)
            .build()
        return try { NotificationManagerCompat.from(this).notify(UPDATE_NOTIFICATION_ID, notification); true } catch (_: SecurityException) { false }
    }

    private fun openUpdateDetails(update: AppUpdateInfo) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl))) } catch (_: Exception) { }
    }

    // ------------------------------------------------------------------ lifecycle

    override fun onResume() {
        super.onResume()
        refreshVpnStatus()
        refreshWifiConnected()
        checkForUpdatesIfDue()
    }

    override fun onStart() {
        super.onStart()
        if (!networkCallbackRegistered) {
            try {
                getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(defaultNetworkCallback)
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
                    addAction(ReceiverForegroundService.ACTION_REQUEST_DONE)
                    addAction(ReceiverForegroundService.ACTION_PAIRING_TOKEN_UPDATE)
                    addAction(ReceiverForegroundService.ACTION_PEER_CONNECTED)
                    addAction(ReceiverForegroundService.ACTION_PEER_DISCONNECTED)
                    addAction(ReceiverForegroundService.ACTION_FILE_PENDING)
                    addAction(ReceiverForegroundService.ACTION_RECEIVE_PROGRESS)
                    addAction(ReceiverForegroundService.ACTION_FILE_RECEIVED)
                    addAction(ReceiverForegroundService.ACTION_BATCH_COMPLETE)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverStatusRegistered = true
        }
        startService(Intent(this, ReceiverForegroundService::class.java).setAction(ReceiverForegroundService.ACTION_QUERY_STATUS))
    }

    override fun onStop() {
        if (networkCallbackRegistered) {
            try { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(defaultNetworkCallback) } catch (_: Exception) { }
            networkCallbackRegistered = false
        }
        if (receiverStatusRegistered) {
            unregisterReceiver(receiverStatusReceiver)
            receiverStatusRegistered = false
        }
        super.onStop()
    }

    override fun onDestroy() {
        runCatching { stagedByKey.values.forEach(::deleteStaged) }
        stagedByKey.clear()
        incomingRequests.forEach { request ->
            try {
                startService(Intent(this, ReceiverForegroundService::class.java)
                    .setAction(ReceiverForegroundService.ACTION_REJECT)
                    .putExtra(ReceiverForegroundService.EXTRA_REQUEST_ID, request.id))
            } catch (_: Exception) { }
        }
        stopDiscovery()
        wifiDirectController?.close()
        wifiDirectController = null
        if (isFinishing) sendSession?.cancel()
        super.onDestroy()
    }
}
