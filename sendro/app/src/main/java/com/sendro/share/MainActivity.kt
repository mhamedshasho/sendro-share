package com.sendro.share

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
import android.os.Build
import android.os.Bundle
import android.os.StatFs
import android.os.Environment
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.Dispatchers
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private val Forest = Color(0xFF123B32)
private val Green = Color(0xFF1D6B57)
private val Gold = Color(0xFFC6A96B)
private val Canvas = Color(0xFFF5F7F4)
private val Ink = Color(0xFF17231F)
private const val WIFI_PORT = 43821
private const val SERVICE_NAME = "SENDRO"
private const val NOTIFICATION_CHANNEL_ID = "sendro_transfers"
private const val NOTIFICATION_ID = 4101
private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

private data class IncomingTransferRequest(
    val name: String,
    val size: Long,
    val respond: (Boolean) -> Unit
)

private data class TransferHistoryEntry(
    val direction: String,
    val name: String,
    val sizeBytes: Long,
    val timestamp: Long
)

class MainActivity : ComponentActivity() {
    @Volatile private var activeWifiSocket: Socket? = null
    @Volatile private var activeBluetoothSocket: BluetoothSocket? = null
    private var wifiServer: ServerSocket? = null
    private var bluetoothServer: BluetoothServerSocket? = null
    private val wifiReceiverActive = AtomicBoolean(false)
    private val bluetoothReceiverActive = AtomicBoolean(false)
    private val adapter: BluetoothAdapter? get() = BluetoothAdapter.getDefaultAdapter()
    private val nsdManager: NsdManager by lazy { getSystemService(NsdManager::class.java) }
    private var nsdRegistration: NsdManager.RegistrationListener? = null
    private var nsdDiscovery: NsdManager.DiscoveryListener? = null
    private val discoveredPeers = linkedMapOf<String, String>()
    private var incomingRequest by mutableStateOf<IncomingTransferRequest?>(null)
    private var transferHistory by mutableStateOf<List<TransferHistoryEntry>>(emptyList())
    private var showClearHistoryDialog by mutableStateOf(false)

    private fun awaitIncomingApproval(name: String, size: Long): Boolean {
        val latch = CountDownLatch(1)
        val decision = AtomicBoolean(false)
        val request = IncomingTransferRequest(name, size) { accepted ->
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
        setContent { SendroScreen() }
    }

    private fun loadTransferHistory(): List<TransferHistoryEntry> {
        return try {
            val stored = getSharedPreferences("sendro_local_history", MODE_PRIVATE)
                .getString("entries", "[]") ?: "[]"
            val json = org.json.JSONArray(stored)
            (0 until minOf(json.length(), 30)).mapNotNull { index ->
                val item = json.optJSONObject(index) ?: return@mapNotNull null
                TransferHistoryEntry(
                    direction = item.optString("direction"),
                    name = item.optString("name"),
                    sizeBytes = item.optLong("sizeBytes", 0L),
                    timestamp = item.optLong("timestamp", 0L)
                )
            }
        } catch (_: Exception) { emptyList() }
    }

    private fun recordTransfer(direction: String, name: String, sizeBytes: Long) {
        runOnUiThread {
            val updated = (listOf(TransferHistoryEntry(direction, name, sizeBytes, System.currentTimeMillis())) +
                transferHistory).take(30)
            transferHistory = updated
            val json = org.json.JSONArray()
            updated.forEach { entry ->
                json.put(org.json.JSONObject().apply {
                    put("direction", entry.direction)
                    put("name", entry.name)
                    put("sizeBytes", entry.sizeBytes)
                    put("timestamp", entry.timestamp)
                })
            }
            getSharedPreferences("sendro_local_history", MODE_PRIVATE)
                .edit().putString("entries", json.toString()).apply()
        }
    }

    private fun clearTransferHistory() {
        transferHistory = emptyList()
        getSharedPreferences("sendro_local_history", MODE_PRIVATE)
            .edit().remove("entries").apply()
        showClearHistoryDialog = false
    }

    private fun cancelActiveTransfer() {
        try { activeWifiSocket?.close() } catch (_: Exception) { }
        try { activeBluetoothSocket?.close() } catch (_: Exception) { }
        activeWifiSocket = null
        activeBluetoothSocket = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "إشعارات النقل",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "إشعارات إرسال واستقبال الملفات عبر SENDRO" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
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

    private fun hasBluetoothConnect(): Boolean = Build.VERSION.SDK_INT < 31 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun localIp(): String {
        return try {
            val interfaces = java.net.NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val network = interfaces.nextElement()
                if (!network.isUp || network.isLoopback) continue
                val addresses = network.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (address is java.net.Inet4Address && !address.isLoopbackAddress &&
                        (network.name.startsWith("wlan") || network.name.startsWith("ap") || network.name.startsWith("swlan"))) {
                        return address.hostAddress ?: "Connect to the same Wi-Fi network"
                    }
                }
            }
            "Connect to the same Wi-Fi network"
        } catch (_: Exception) { "Connect to the same Wi-Fi network" }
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

    private fun hasEnoughStorage(size: Long): Boolean {
        if (size < 0) return false
        return try {
            val stats = StatFs(Environment.getExternalStorageDirectory().absolutePath)
            canFitIncomingFile(size, stats.availableBytes)
        } catch (_: Exception) {
            false
        }
    }

    private fun saveIncoming(name: String, size: Long, input: DataInputStream): String {
        val safeName = sanitizeIncomingName(name)
        val resolver = contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, safeName)
            put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Downloads.RELATIVE_PATH, "Download/SENDRO")
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create destination file")
        try {
            val expectedDigest = ByteArray(32)
            input.readFully(expectedDigest)
            val digest = MessageDigest.getInstance("SHA-256")
            resolver.openOutputStream(uri)?.use { out ->
                val buffer = ByteArray(64 * 1024)
                var remaining = size
                while (remaining > 0) {
                    val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                    if (count < 0) throw IOException("Transfer ended unexpectedly")
                    digest.update(buffer, 0, count)
                    out.write(buffer, 0, count)
                    remaining -= count
                }
                out.flush()
            } ?: throw IOException("Could not open destination")
            if (!MessageDigest.isEqual(expectedDigest, digest.digest())) {
                throw IOException("File integrity check failed (SHA-256 mismatch)")
            }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return safeName
    }

    private fun receiveFrom(socket: Socket): String {
        socket.use {
            it.soTimeout = 30_000
            val input = DataInputStream(BufferedInputStream(it.getInputStream()))
            val nameLength = input.readInt()
            if (nameLength !in 1..512) throw IOException("Invalid file name")
            val nameBytes = ByteArray(nameLength); input.readFully(nameBytes)
            val name = try { decodeTransferFileName(nameBytes) }
            catch (e: Exception) { throw IOException("Invalid UTF-8 file name", e) }
            val size = input.readLong()
            if (size < 0) throw IOException("Invalid file size")
            val response = DataOutputStream(it.getOutputStream())
            if (!hasEnoughStorage(size)) {
                response.apply { writeByte(2); flush() }
                throw IOException("Not enough storage space for this file")
            }
            if (!awaitIncomingApproval(name, size)) {
                response.apply { writeByte(0); flush() }
                throw IOException("Receiver declined or approval timed out")
            }
            DataOutputStream(it.getOutputStream()).apply { writeByte(1); flush() }
            try {
                val savedName = saveIncoming(name, size, input)
                recordTransfer("استقبال", savedName, size)
                DataOutputStream(it.getOutputStream()).apply { writeByte(1); flush() }
                return savedName
            } catch (e: Exception) {
                try { DataOutputStream(it.getOutputStream()).apply { writeByte(0); flush() } } catch (_: Exception) { }
                throw e
            }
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

    private fun discoverNearby(onUpdate: (List<Pair<String, String>>) -> Unit) {
        if (nsdDiscovery != null) return
        discoveredPeers.clear()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) { }
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { nsdDiscovery = null; onUpdate(emptyList()) }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) { }
            override fun onDiscoveryStopped(serviceType: String) { nsdDiscovery = null }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                discoveredPeers.remove(serviceInfo.serviceName)
                onUpdate(discoveredPeers.map { it.key to it.value })
            }
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType.trimEnd('.') != "_sendro._tcp") return
                if (!serviceInfo.serviceName.startsWith("SENDRO-")) return
                try {
                    nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) { }
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val host = info.host?.hostAddress ?: return
                            discoveredPeers[info.serviceName] = host
                            onUpdate(discoveredPeers.map { it.key to it.value })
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
        val listener = nsdDiscovery ?: return
        try { nsdManager.stopServiceDiscovery(listener) } catch (_: Exception) { }
        nsdDiscovery = null
    }

    private fun startWifiReceiver(onStatus: (String) -> Unit) {
        if (!wifiReceiverActive.compareAndSet(false, true)) {
            onStatus("Wi-Fi receiver is already running")
            return
        }
        Thread {
            try {
                val server = ServerSocket(WIFI_PORT)
                wifiServer = server
                registerWifiService(server.localPort)
                onStatus("Wi-Fi ready · " + localIp() + ":" + WIFI_PORT + " · SENDRO discovery active")
                while (true) {
                    val client = server.accept()
                    try { onStatus("Received: ${receiveFrom(client)}") }
                    catch (e: Exception) { onStatus("Receive failed: ${e.localizedMessage ?: "unknown error"}") }
                }
            } catch (e: Exception) { onStatus("Wi-Fi receiver stopped: ${e.localizedMessage ?: "error"}") }
            finally {
                wifiServer = null
                wifiReceiverActive.set(false)
            }
        }.start()
    }

    private fun startBluetoothReceiver(onStatus: (String) -> Unit) {
        if (!hasBluetoothConnect()) { onStatus("Allow Bluetooth permission first"); return }
        val bt = adapter ?: run { onStatus("Bluetooth is not available on this device"); return }
        if (!bluetoothReceiverActive.compareAndSet(false, true)) {
            onStatus("Bluetooth receiver is already running")
            return
        }
        Thread {
            try {
                val server = bt.listenUsingRfcommWithServiceRecord(SERVICE_NAME, SPP_UUID)
                bluetoothServer = server
                onStatus("Bluetooth receiver is ready · pair devices in Android settings")
                while (true) {
                    val client = server.accept()
                    try {
                        val input = DataInputStream(BufferedInputStream(client.inputStream))
                        val nameLength = input.readInt()
                        if (nameLength !in 1..512) throw IOException("Invalid file name")
                        val bytes = ByteArray(nameLength); input.readFully(bytes)
                        val name = try { decodeTransferFileName(bytes) }
                        catch (e: Exception) { throw IOException("Invalid UTF-8 file name", e) }
                        val size = input.readLong()
                        if (size < 0) throw IOException("Invalid file size")
                        val response = DataOutputStream(client.outputStream)
                        if (!hasEnoughStorage(size)) {
                            response.apply { writeByte(2); flush() }
                            throw IOException("Not enough storage space for this file")
                        }
                        if (!awaitIncomingApproval(name, size)) {
                            response.apply { writeByte(0); flush() }
                            throw IOException("Receiver declined or approval timed out")
                        }
                        DataOutputStream(client.outputStream).apply { writeByte(1); flush() }
                        try {
                            val savedName = saveIncoming(name, size, input)
                            recordTransfer("استقبال", savedName, size)
                            DataOutputStream(client.outputStream).apply { writeByte(1); flush() }
                            onStatus("Received: $savedName")
                        } catch (e: Exception) {
                            try { DataOutputStream(client.outputStream).apply { writeByte(0); flush() } } catch (_: Exception) { }
                            throw e
                        }
                    } catch (e: Exception) { onStatus("Bluetooth receive failed: ${e.localizedMessage ?: "error"}") }
                    finally { try { client.close() } catch (_: Exception) {} }
                }
            } catch (e: Exception) { onStatus("Bluetooth receiver stopped: ${e.localizedMessage ?: "error"}") }
            finally {
                bluetoothServer = null
                bluetoothReceiverActive.set(false)
            }
        }.start()
    }

    private fun sendFile(file: File, host: String, onStatus: (String) -> Unit) {
        Thread {
            try {
                Socket().use { socket ->
                    socket.connect(java.net.InetSocketAddress(host, WIFI_PORT), 8000)
                                        writeFile(file, DataOutputStream(BufferedOutputStream(socket.getOutputStream())), DataInputStream(BufferedInputStream(socket.getInputStream())))
                }
                onStatus("Sent successfully: ${file.name}")
            } catch (e: Exception) { onStatus("Wi-Fi send failed: ${e.localizedMessage ?: "error"}") }
        }.start()
    }

    private fun sendBluetooth(file: File, address: String, onStatus: (String) -> Unit) {
        if (!hasBluetoothConnect()) { onStatus("Allow Bluetooth permission first"); return }
        Thread {
            var socket: BluetoothSocket? = null
            try {
                val device: BluetoothDevice = adapter!!.getRemoteDevice(address)
                socket = device.createRfcommSocketToServiceRecord(SPP_UUID)
                socket.connect()
                                writeFile(file, DataOutputStream(BufferedOutputStream(socket.outputStream)), DataInputStream(BufferedInputStream(socket.inputStream)))
                onStatus("Sent over Bluetooth: ${file.name}")
            } catch (e: Exception) { onStatus("Bluetooth send failed: ${e.localizedMessage ?: "error"}") }
            finally { try { socket?.close() } catch (_: Exception) {} }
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
                val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (n < 0) throw IOException("File changed or ended while calculating its checksum")
                digest.update(buffer, 0, n)
                remaining -= n
            }
        }
        out.write(digest.digest())
        var sent = 0L
        val startedAt = System.nanoTime()
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            var remaining = total
            while (remaining > 0) {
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
        var status by remember { mutableStateOf("Ready to share") }
        var transferProgress by remember { mutableFloatStateOf(0f) }
        var isTransferring by remember { mutableStateOf(false) }
        var transferSpeedText by remember { mutableStateOf("") }
        var ip by remember { mutableStateOf("") }
        var selectedFiles by remember { mutableStateOf<List<File>>(emptyList()) }
        var paired by remember { mutableStateOf<List<BluetoothDevice>>(emptyList()) }
        var nearbyPeers by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
        var installedApps by remember { mutableStateOf<List<ApplicationInfo>>(emptyList()) }
        var showAppsDialog by remember { mutableStateOf(false) }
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
                        uris.map { uri ->
                            val name = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                                if (c.moveToFirst()) c.getString(0) else "shared_file"
                            } ?: "shared_file"
                            val temp = File(cacheDir, "${System.nanoTime()}-${name.replace("/", "_")}")
                            contentResolver.openInputStream(uri)?.use { input -> temp.outputStream().use { input.copyTo(it) } }
                                ?: throw IOException("Cannot read selected file")
                            temp
                        }
                    }
                    selectedFiles = files
                    status = "Selected ${files.size} file(s)"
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
        val nearbyWifiPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) discoverNearby { peers -> runOnUiThread { nearbyPeers = peers } }
            else status = "Nearby Wi-Fi permission is needed for device discovery"
        }
        val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result.values.all { it }) status = "Bluetooth permission granted" else status = "Bluetooth permission is required for Bluetooth transfers"
        }

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = lightColorScheme(primary = Forest, secondary = Green, background = Canvas, surface = Color.White)) {
            Surface(modifier = Modifier.fillMaxSize(), color = Canvas) {
                Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp).background(Forest, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                            Text("➤", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column { Text("SENDRO", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Forest, letterSpacing = 1.5.sp); Text("سريع. مباشر. خاص.", color = Color(0xFF66756E), fontSize = 12.sp) }
                        Spacer(Modifier.weight(1f))
                        Text("بدون إنترنت", color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.fillMaxWidth().background(Forest, RoundedCornerShape(24.dp)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("أرسل ملفاتك مباشرة", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        Text("بلا حسابات، بلا سحابة، بلا إعلانات.", color = Color(0xFFD1E1D9), fontSize = 13.sp)
                        Text("ملفاتك تنتقل مباشرة بين أجهزتك.", color = Gold, fontSize = 12.sp)
                    }
                    Text("إرسال ملف", color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    CardBlock {
                        Button(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(15.dp)) { Text(if (selectedFiles.isEmpty()) "اختر ملفات" else "إضافة ملفات") }
                        if (selectedFiles.isNotEmpty()) Text("${selectedFiles.size} ملف/ملفات محددة", color = Ink, fontSize = 12.sp)
                        OutlinedButton(onClick = {
                            try {
                                installedApps = packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
                                    .filter { it.packageName != packageName && (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && File(it.sourceDir).isFile }
                                    .sortedBy { it.loadLabel(packageManager).toString().lowercase() }
                                showAppsDialog = true
                            } catch (e: Exception) { status = "Could not list installed apps: ${e.localizedMessage}" }
                        }, modifier = Modifier.fillMaxWidth()) { Text("مشاركة تطبيق مثبت (APK)") }

                        OutlinedButton(onClick = { folderPicker.launch(null) }, modifier = Modifier.fillMaxWidth()) { Text("إضافة مجلد كامل") }
                        OutlinedTextField(value = ip, onValueChange = { ip = it }, modifier = Modifier.fillMaxWidth(), label = { Text("عنوان IP لجهاز الاستقبال") }, placeholder = { Text("192.168.1.20") }, singleLine = true, shape = RoundedCornerShape(14.dp))
                        OutlinedButton(onClick = {
                            status = "Searching for nearby SENDRO devices on this Wi-Fi..."
                            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
                                nearbyWifiPermission.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
                            } else discoverNearby { peers -> runOnUiThread { nearbyPeers = peers } }
                        }, modifier = Modifier.fillMaxWidth()) { Text("البحث عن أجهزة SENDRO القريبة") }
                        if (nearbyPeers.isNotEmpty()) {
                            Text("أجهزة SENDRO المكتشفة", color = Green, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            nearbyPeers.forEach { peer ->
                                OutlinedButton(onClick = { ip = peer.second; status = "تم اختيار " + peer.first + " · " + peer.second }, modifier = Modifier.fillMaxWidth()) {
                                    Text(peer.first + " · " + peer.second)
                                }
                            }
                        }
                        Button(onClick = {
                            val files = selectedFiles
                            if (files.isEmpty() || ip.isBlank()) status = "Choose files and enter the receiver IP"
                            else scope.launch {
                                isTransferring = true
                                transferProgress = 0f
                                transferSpeedText = ""
                                try {
                                    files.forEachIndexed { index, file ->
                                        status = "Sending ${index + 1}/${files.size}: ${file.name}"
                                        withContext(Dispatchers.IO) {
                                            val socket = Socket()
                                            activeWifiSocket = socket
                                            try {
                                                socket.use {
                                                    it.connect(java.net.InetSocketAddress(ip.trim(), WIFI_PORT), 8000)
                                                    it.soTimeout = 65_000
                                                    writeFile(file, DataOutputStream(BufferedOutputStream(it.getOutputStream())), DataInputStream(BufferedInputStream(it.getInputStream()))) { sent, total, speed ->
                                                        runOnUiThread {
                                                            transferProgress = (index.toFloat() + if (total > 0) sent.toFloat() / total else 1f) / files.size
                                                            transferSpeedText = android.text.format.Formatter.formatFileSize(this@MainActivity, speed) + "/s"
                                                        }
                                                    }
                                                    recordTransfer("إرسال", file.name, file.length())
                                                }
                                            } finally { activeWifiSocket = null }
                                        }
                                    }
                                    transferProgress = 1f
                                    status = "Sent successfully: ${files.size} file(s)"
                                    notifyForStatus(status)
                                } catch (e: Exception) {
                                    status = "Transfer cancelled or failed: ${e.localizedMessage ?: "connection closed"}"
                                } finally {
                                    isTransferring = false
                                    transferSpeedText = ""
                                    cancelActiveTransfer()
                                }
                            }
                        }, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) { Text("إرسال عبر Wi-Fi") }
                        OutlinedButton(onClick = {
                            if (!hasBluetoothConnect()) permissions.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
                            else {
                                try { paired = adapter?.bondedDevices?.toList() ?: emptyList(); showDevices = true }
                                catch (e: Exception) { status = "تعذّر قراءة الأجهزة المقترنة: ${e.localizedMessage}" }
                            }
                        }, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) { Text("اختيار جهاز Bluetooth مقترن") }
                        if (showDevices) {
                            Text("الأجهزة المقترنة", color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            if (paired.isEmpty()) Text("لا توجد أجهزة مقترنة. قم بإقران الأجهزة من إعدادات Bluetooth أولاً.", color = Color.Gray, fontSize = 12.sp)
                            LazyColumn(Modifier.heightIn(max = 150.dp)) {
                                items(paired) { device ->
                                    val label = try { device.name ?: device.address } catch (_: Exception) { device.address }
                                    TextButton(onClick = {
                                        val files = selectedFiles
                                        if (files.isEmpty()) status = "اختر ملفات أولاً"
                                        else scope.launch {
                                            isTransferring = true
                                            transferProgress = 0f
                                            transferSpeedText = ""
                                            try {
                                                files.forEachIndexed { index, file ->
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
                                                                recordTransfer("إرسال", file.name, file.length())
                                                            }
                                                        } finally { activeBluetoothSocket = null }
                                                    }
                                                }
                                                transferProgress = 1f
                                                status = "Sent over Bluetooth: ${files.size} file(s)"
                                                notifyForStatus(status)
                                            } catch (e: Exception) {
                                                status = "Bluetooth transfer cancelled or failed: ${e.localizedMessage ?: "connection closed"}"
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
                    Text("استقبال الملفات", color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    CardBlock {
                        Text("استقبال عبر Wi-Fi", fontWeight = FontWeight.Bold, color = Ink)
                        Text("١. شغّل الاستقبال على هذا الهاتف. ٢. انسخ العنوان وأرسله إلى الجهاز الآخر.", color = Color.Gray, fontSize = 12.sp)
                        Text("${localIp()}:$WIFI_PORT", color = Forest, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        OutlinedButton(onClick = {
                            val address = "${localIp()}:$WIFI_PORT"
                            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("SENDRO address", address))
                            status = "تم نسخ عنوان الاستقبال"
                        }, modifier = Modifier.fillMaxWidth().height(44.dp), shape = RoundedCornerShape(14.dp)) { Text("نسخ عنوان الاستقبال") }
                        Button(onClick = { startWifiReceiver { message -> runOnUiThread { status = message; notifyForStatus(message) } } }, modifier = Modifier.fillMaxWidth().height(46.dp), shape = RoundedCornerShape(14.dp)) { Text("تشغيل استقبال Wi-Fi") }
                        OutlinedButton(onClick = {
                            if (!hasBluetoothConnect()) permissions.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
                            else startBluetoothReceiver { message -> runOnUiThread { status = message; notifyForStatus(message) } }
                        }, modifier = Modifier.fillMaxWidth().height(46.dp), shape = RoundedCornerShape(14.dp)) { Text("تشغيل استقبال Bluetooth") }
                    }
                    Column(Modifier.fillMaxWidth().weight(1f, fill = false).background(Color.White, RoundedCornerShape(16.dp)).padding(14.dp)) {
                        Text("تقدم النقل", color = Green, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        LinearProgressIndicator(progress = { transferProgress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        if (transferSpeedText.isNotBlank()) Text("السرعة: $transferSpeedText", color = Ink, fontSize = 12.sp)
                        if (isTransferring) OutlinedButton(onClick = { cancelActiveTransfer(); status = "Cancelling transfer..." }, modifier = Modifier.fillMaxWidth()) { Text("إلغاء النقل") }
                        Text("الحالة", color = Green, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Spacer(Modifier.height(5.dp)); Text(status, color = Ink, fontSize = 13.sp)
                    }
                    CardBlock {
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
                    Text("SENDRO · مشاركة بسيطة، لا شيء أكثر.", modifier = Modifier.align(Alignment.CenterHorizontally), color = Color(0xFF87928C), fontSize = 11.sp)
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
                        title = { Text("استقبال ملف؟") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("يريد جهاز آخر إرسال الملف التالي:")
                                Text(request.name, fontWeight = FontWeight.Bold, color = Forest)
                                Text("الحجم: " + android.text.format.Formatter.formatFileSize(this@MainActivity, request.size))
                                Text("لن يُحفظ الملف إلا بعد موافقتك.")
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { request.respond(true) }) { Text("قبول الاستقبال") }
                        },
                        dismissButton = {
                            TextButton(onClick = { request.respond(false) }) { Text("رفض") }
                        }
                    )
                }
                if (showAppsDialog) {
                    AlertDialog(
                        onDismissRequest = { showAppsDialog = false },
                        title = { Text("اختر تطبيقاً لمشاركته") },
                        text = {
                            if (installedApps.isEmpty()) Text("لم يتم العثور على تطبيقات قابلة للمشاركة.")
                            else LazyColumn(Modifier.heightIn(max = 420.dp)) {
                                items(installedApps, key = { it.packageName }) { app ->
                                    TextButton(onClick = {
                                        showAppsDialog = false
                                        scope.launch {
                                            try {
                                                val apk = withContext(Dispatchers.IO) { exportInstalledApp(app) }
                                                selectedFiles = selectedFiles + apk
                                                status = "تم تجهيز التطبيق: " + app.loadLabel(packageManager)
                                            } catch (e: Exception) {
                                                status = "تعذّر تصدير التطبيق: ${e.localizedMessage}"
                                            }
                                        }
                                    }, modifier = Modifier.fillMaxWidth()) {
                                        Text(app.loadLabel(packageManager).toString(), color = Ink)
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { showAppsDialog = false }) { Text("إغلاق") } }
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
    }

    @Composable
    private fun CardBlock(content: @Composable ColumnScope.() -> Unit) {
        Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(20.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }

    override fun onDestroy() {
        incomingRequest?.respond(false)
        incomingRequest = null
        cancelActiveTransfer()
        try { wifiServer?.close() } catch (_: Exception) {}
        try { bluetoothServer?.close() } catch (_: Exception) {}
        stopNearbyDiscovery()
        nsdRegistration?.let { try { nsdManager.unregisterService(it) } catch (_: Exception) {} }
        nsdRegistration = null
        super.onDestroy()
    }
}
