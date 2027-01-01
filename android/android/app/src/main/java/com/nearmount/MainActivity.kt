package com.nearmount

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.TrafficStats
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import com.nearmount.language.AppLanguage
import com.nearmount.language.Keys
import com.nearmount.ui.LocalizedText as Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.nearmount.ui.AboutScreen
import com.nearmount.ui.NearMountScreen
import com.nearmount.ui.NearMountTheme
import com.nearmount.ui.SavedDevicesScreen
import com.nearmount.ui.UpdatePromptDialog
import com.nearmount.ui.UpdateStatusBanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.NetworkInterface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val nativeCore = NativeCore()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ApprovalBridge.attach(applicationContext)
        com.nearmount.language.AppLanguage.init(applicationContext)

        setContent {
            NearMountTheme {
                NearMountDashboard(
                    nativeCore,
                    applicationContext,
                    intent?.getBooleanExtra("autostart", false) == true,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ApprovalBridge.setUiVisible(true)
    }

    override fun onPause() {
        super.onPause()
        ApprovalBridge.setUiVisible(false)
    }
}

fun hasAllFilesAccess(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

fun sharedStoragePath(context: Context): String =
    if (hasAllFilesAccess()) {
        Environment.getExternalStorageDirectory().absolutePath
    } else {
        (context.getExternalFilesDir(null) ?: context.filesDir).absolutePath
    }

fun privateStatePath(context: Context): String = context.filesDir.absolutePath

private val PRIVATE_STATE_FILES = listOf("identity.json", "tls-key.pem", "trusted-clients")

fun migrateLegacyState(context: Context, legacyRoot: String) {
    val privateDir = File(context.filesDir, ".nearmount")
    val legacyDir = File(legacyRoot, ".nearmount")
    if (runCatching { legacyDir.canonicalPath == privateDir.canonicalPath }.getOrDefault(false)) return
    if (!privateDir.exists() && legacyDir.isDirectory) {
        privateDir.mkdirs()
        PRIVATE_STATE_FILES.forEach { name ->
            val source = File(legacyDir, name)
            if (source.isFile) runCatching { source.copyTo(File(privateDir, name), overwrite = true) }
        }
    }
    PRIVATE_STATE_FILES.forEach { name ->
        val target = File(privateDir, name)
        if (target.isFile) runCatching { SecureStore.readText(target.absolutePath) }
    }
    PRIVATE_STATE_FILES.forEach { name -> runCatching { File(legacyDir, name).delete() } }
    if (legacyDir.isDirectory && legacyDir.list()?.isEmpty() == true) runCatching { legacyDir.delete() }
}

fun requestAllFilesAccess(context: Context) {
    val appIntent = Intent(
        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Uri.parse("package:${context.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(appIntent)
    } catch (e: Exception) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    return power.isIgnoringBatteryOptimizations(context.packageName)
}

fun requestIgnoreBatteryOptimizations(context: Context) {
    val direct = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${context.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(direct)
    } catch (e: Exception) {
        context.startActivity(
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private fun localAddresses(): List<String> {
    val result = mutableListOf<String>()
    runCatching {
        NetworkInterface.getNetworkInterfaces().toList().forEach { iface ->
            if (iface.isUp && !iface.isLoopback) {
                iface.inetAddresses.toList().forEach { address ->
                    if (address is Inet4Address) result.add(address.hostAddress ?: "")
                }
            }
        }
    }
    return result.filter { it.isNotEmpty() && !it.startsWith("127.") }
}

private fun formatBytes(bytes: Long): String {
    val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1.0) String.format(Locale.US, "%.1f GB", gb)
    else String.format(Locale.US, "%.0f MB", bytes.toDouble() / (1024.0 * 1024.0))
}

private fun formatDuration(millis: Long): String {
    val total = millis / 1000
    return String.format(Locale.US, "%d:%02d", total / 60, total % 60)
}

private fun stamp(): String = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NearMountDashboard(nativeCore: NativeCore, context: Context, autostart: Boolean = false) {
    var isRunning by remember { mutableStateOf(ServerState.running) }
    var allFiles by remember { mutableStateOf(hasAllFilesAccess()) }
    var sharedRoot by remember { mutableStateOf(sharedStoragePath(context)) }
    var clients by remember { mutableIntStateOf(0) }
    var uptimeMs by remember { mutableLongStateOf(0L) }
    var freeBytes by remember { mutableLongStateOf(-1L) }
    var transferText by remember { mutableStateOf("—") }
    var rxBase by remember { mutableLongStateOf(-1L) }
    var txBase by remember { mutableLongStateOf(-1L) }
    var address by remember { mutableStateOf(localAddresses().firstOrNull()) }
    var startedAt by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var batteryUnrestricted by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    var showBatteryPrompt by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showSavedDevices by remember { mutableStateOf(false) }
    val updatePrefs = remember { UpdatePreferences(context) }
    var checkAtStartup by remember { mutableStateOf(!updatePrefs.skipStartupPrompt) }
    var updateChecking by remember { mutableStateOf(false) }
    var updatePrompt by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateOfferSkip by remember { mutableStateOf(false) }
    var updateDownloading by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableStateOf(0f) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var updateStatus by remember { mutableStateOf<UpdateStatus?>(null) }
    var pendingApk by remember { mutableStateOf<java.io.File?>(null) }
    val updateScope = rememberCoroutineScope()
    val currentVersion = remember { appVersionName(context) }
    val activity = remember { mutableStateListOf<String>() }
    val runningNow = rememberUpdatedState(isRunning)
    var deviceName by remember { mutableStateOf(DevicePrefs.deviceName(context)) }
    var showNameDialog by remember { mutableStateOf(false) }
    var nameDraft by remember { mutableStateOf(deviceName) }
    var nameError by remember { mutableStateOf<String?>(null) }
    var pendingNameRestart by remember { mutableStateOf(false) }

    fun log(line: String) {
        activity.add(0, "${stamp()} · ${AppLanguage.tr(line)}")
        while (activity.size > 10) activity.removeAt(activity.size - 1)
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) log("Bildirim izni verilmedi; paylaşım arka planda sürdürülür.")
    }

    fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun startServer() {
        if (!hasAllFilesAccess()) {
            log("Tüm dosyalara erişim izni gereklidir.")
            return
        }
        requestNotificationPermissionIfNeeded()
        sharedRoot = sharedStoragePath(context)
        migrateLegacyState(context, sharedRoot)
        val stateRoot = privateStatePath(context)
        ShareService.start(context)
        nativeCore.startServer(sharedRoot, stateRoot, deviceName, 4242)
        ServerState.running = true
        isRunning = true
        startedAt = SystemClock.elapsedRealtime()
        NearMountTileService.requestUpdate(context)
        log("Paylaşım başlatıldı.")
    }

    fun stopServer() {
        ApprovalBridge.clear()
        nativeCore.stopServer()
        ShareService.stop(context)
        ServerState.running = false
        isRunning = false
        clients = 0
        uptimeMs = 0
        NearMountTileService.requestUpdate(context)
        log("Paylaşım durduruldu.")
    }

    fun closeUpdatePrompt() {
        updatePrompt = null
        updateOfferSkip = false
        updateDownloading = false
        updateProgress = 0f
        updateError = null
        pendingApk = null
    }

    fun runUpdateCheck(userInitiated: Boolean) {
        if (updateChecking) return
        if (!userInitiated && !checkAtStartup) return
        if (updatePrompt != null) return
        updateChecking = true
        if (userInitiated) {
            updateStatus = UpdateStatus("Güncellemeler denetleniyor…", UpdateTone.Info)
        }
        updateScope.launch {
            val result = checkForUpdate(context, currentVersion)
            updateChecking = false
            result.onSuccess { info ->
                if (info != null) {
                    updateOfferSkip = !userInitiated
                    updatePrompt = info
                    updateDownloading = false
                    updateProgress = 0f
                    updateError = null
                    updateStatus = null
                } else if (userInitiated) {
                    updateStatus = UpdateStatus(
                        AppLanguage.tr(Keys.K098_NEARMOUNT_V_GUNCEL, currentVersion),
                        UpdateTone.Success,
                    )
                }
            }.onFailure { error ->
                if (userInitiated) {
                    updateStatus = UpdateStatus(
                        AppLanguage.tr(Keys.K099_GUNCELLEMELER_DENETLENEMEDI, error.message ?: AppLanguage.tr(Keys.K121_BILINMEYEN_HATA)),
                        UpdateTone.Error,
                    )
                }
            }
        }
    }

    fun startUpdateInstall() {
        val info = updatePrompt ?: return
        if (updateDownloading) return
        if (info.downloadUrl.isEmpty()) {
            updateError = "Bu sürümde APK dosyası bulunmamaktadır."
            return
        }
        val existing = pendingApk
        if (existing != null && existing.exists()) {
            when (val outcome = installApk(context, existing)) {
                is InstallOutcome.Started -> {
                    closeUpdatePrompt()
                }
                is InstallOutcome.NeedsPermission -> {
                    updateError = "Bilinmeyen kaynaklardan yüklemeye izin verin, ardından yeniden deneyin."
                }
                is InstallOutcome.Failed -> updateError = outcome.message
            }
            return
        }
        updateDownloading = true
        updateProgress = 0f
        updateError = null
        updateScope.launch {
            val result = downloadApk(context, info) { fraction ->
                updateProgress = fraction
            }
            updateDownloading = false
            if (updatePrompt !== info) {
                result.getOrNull()?.delete()
                return@launch
            }
            result.onSuccess { file ->
                pendingApk = file
                when (val outcome = installApk(context, file)) {
                    is InstallOutcome.Started -> closeUpdatePrompt()
                    is InstallOutcome.NeedsPermission -> {
                        updateError = "Bilinmeyen kaynaklardan yüklemeye izin verin, ardından yeniden deneyin."
                    }
                    is InstallOutcome.Failed -> updateError = outcome.message
                }
            }.onFailure { error ->
                updateError = AppLanguage.tr(Keys.K100_INDIRME_GERCEKLESTIRILEMEDI, error.message ?: AppLanguage.tr(Keys.K121_BILINMEYEN_HATA))
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = hasAllFilesAccess()
                val root = sharedStoragePath(context)
                val unrestricted = isIgnoringBatteryOptimizations(context)
                address = localAddresses().firstOrNull()
                if (granted != allFiles) {
                    allFiles = granted
                    log(if (granted) "Dosya erişimi verildi." else "Dosya erişimi kaldırıldı.")
                    if (runningNow.value && root != sharedRoot) {
                        stopServer()
                        startServer()
                    }
                }
                if (unrestricted != batteryUnrestricted) {
                    batteryUnrestricted = unrestricted
                    log(if (unrestricted) "Pil optimizasyonu devre dışı bırakıldı." else "Pil optimizasyonu etkin.")
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(autostart) {
        if (!isRunning && !ServerState.running && hasAllFilesAccess() &&
            (autostart || SharePrefs.isEnabled(context))
        ) {
            startServer()
        }
    }

    LaunchedEffect(Unit) {
        if (ServerState.running && activity.isEmpty()) log("Paylaşım etkin")
    }

    LaunchedEffect(Unit) {
        if (checkAtStartup && !updateChecking && updatePrompt == null) {
            runUpdateCheck(false)
        }
    }

    LaunchedEffect(updateStatus, updateChecking) {
        if (updateStatus != null && !updateChecking) {
            delay(3000)
            updateStatus = null
        }
    }

    fun setSkipStartup(skip: Boolean) {
        checkAtStartup = !skip
        updatePrefs.skipStartupPrompt = skip
    }

    LaunchedEffect(isRunning) {
        while (true) {
            // ShareService can restart the native server on its own (sticky
            // restart after process death); keep the dashboard in sync.
            if (ServerState.running != isRunning) {
                isRunning = ServerState.running
            }
            if (runningNow.value) {
                clients = runCatching { nativeCore.clientCount() }.getOrDefault(0)
                val uid = context.applicationInfo.uid
                val rx = TrafficStats.getUidRxBytes(uid)
                val tx = TrafficStats.getUidTxBytes(uid)
                if (rx >= 0 && tx >= 0) {
                    if (rxBase < 0) {
                        rxBase = rx
                        txBase = tx
                    }
                    transferText = "${formatBytes((rx - rxBase).coerceAtLeast(0))} / ${formatBytes((tx - txBase).coerceAtLeast(0))}"
                }
            } else {
                rxBase = -1L
                txBase = -1L
                transferText = "—"
            }
            delay(1000)
        }
    }

    LaunchedEffect(sharedRoot, isRunning) {
        val stats = withContext(Dispatchers.IO) {
            runCatching {
                val stat = StatFs(sharedRoot)
                stat.availableBytes to stat.totalBytes
            }.getOrNull()
        }
        freeBytes = stats?.first ?: -1L
    }

    val state = when {
        !allFiles -> State.Permission
        !isRunning -> State.Discover
        clients > 0 -> State.Mounted
        else -> State.Connected
    }
    val freeText = if (freeBytes >= 0) AppLanguage.tr(Keys.K102_BOS, formatBytes(freeBytes)) else "—"

    Box(modifier = Modifier.fillMaxSize()) {
        if (showAbout) {
            AboutScreen(
                onBack = { showAbout = false },
                checking = updateChecking,
                skipStartupCheck = checkAtStartup,
                onCheckUpdates = { runUpdateCheck(true) },
                onSkipStartupChange = { checked -> setSkipStartup(!checked) },
            )
        } else if (showSavedDevices) {
            SavedDevicesScreen(
                nativeCore = nativeCore,
                stateRoot = privateStatePath(context),
                onBack = { showSavedDevices = false },
            )
        } else {
            NearMountScreen(
                state = state,
                deviceName = deviceName,
                address = address,
                running = isRunning,
                allFiles = allFiles,
                clients = clients,
                freeText = freeText,
                transferText = transferText,
                activity = activity,
                batteryUnrestricted = batteryUnrestricted,
                onToggleServer = {
                    when {
                        isRunning -> stopServer()
                        batteryUnrestricted -> startServer()
                        else -> showBatteryPrompt = true
                    }
                },
                onRequestBatteryExemption = {
                    log("Pil optimizasyonu izni talep ediliyor.")
                    requestIgnoreBatteryOptimizations(context)
                },
                onCopyAddress = {
                    if (address != null) {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("NearMount", "$address:4242"))
                        log("Adres kopyalandı.")
                    }
                },
                onEditName = {
                    nameDraft = deviceName
                    nameError = null
                    showNameDialog = true
                },
                onGrantAccess = { requestAllFilesAccess(context) },
                onOpenSavedDevices = { showSavedDevices = true },
                onOpenAbout = { showAbout = true },
            )
        }
        updateStatus?.let { status ->
            UpdateStatusBanner(
                status = status,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
            )
        }
    }

    if (showNameDialog) {
        AlertDialog(
            onDismissRequest = { showNameDialog = false },
            title = { Text("Cihaz adı") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { value ->
                            nameDraft = value.take(DevicePrefs.MAX_NAME_LENGTH)
                            nameError = null
                        },
                        label = { Text("Cihaz adı") },
                        supportingText = {
                            Text("Bu ad diğer cihazlarda ve dosya yöneticilerinde görüntülenir.")
                        },
                        singleLine = true,
                        isError = nameError != null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    nameError?.let {
                        Text(
                            it,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val saved = DevicePrefs.setDeviceName(context, nameDraft)
                        if (saved == null) {
                            nameError = "Cihaz adı boş olamaz."
                            return@TextButton
                        }
                        val changed = saved != deviceName
                        deviceName = saved
                        showNameDialog = false
                        if (changed) {
                            log(AppLanguage.tr(Keys.K103_CIHAZ_ADI_DEGISTIRILDI, saved))
                            if (isRunning) {
                                pendingNameRestart = true
                                stopServer()
                                updateScope.launch {
                                    delay(1200)
                                    if (pendingNameRestart) {
                                        pendingNameRestart = false
                                        if (!isRunning && allFiles) startServer()
                                    }
                                }
                            }
                        }
                    }
                ) { Text("Kaydet") }
            },
            dismissButton = {
                TextButton(onClick = { showNameDialog = false }) { Text("Vazgeç") }
            },
        )
    }

    if (showBatteryPrompt) {
        AlertDialog(
            onDismissRequest = { showBatteryPrompt = false },
            title = { Text("Arka planda paylaşım") },
            text = {
                Text(
                    "Android pil optimizasyonu, ekran kapandığında paylaşımı durdurabilir." +
                        "NearMount uygulamasının pil optimizasyonundan muaf tutulmasına izin verin."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showBatteryPrompt = false
                        startServer()
                        log("Pil optimizasyonu izni talep ediliyor.")
                        requestIgnoreBatteryOptimizations(context)
                    }
                ) { Text("İzin ver") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showBatteryPrompt = false
                        startServer()
                    }
                ) { Text("Daha sonra") }
            },
        )
    }

    val activeUpdate = updatePrompt
    if (activeUpdate != null) {
        UpdatePromptDialog(
            prompt = activeUpdate,
            currentVersion = currentVersion,
            offerSkip = updateOfferSkip,
            skipStartupCheck = checkAtStartup,
            downloading = updateDownloading,
            progress = updateProgress,
            error = updateError,
            onDismiss = { closeUpdatePrompt() },
            onInstall = { startUpdateInstall() },
            onSkipStartupChange = { checked -> setSkipStartup(!checked) },
        )
    }

    val pending by ApprovalBridge.pending.collectAsState()
    val request = pending
    if (request != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                ApprovalBridge.clear()
                nativeCore.decideAccess(false, null, false)
            },
            sheetState = sheetState,
        ) {
            AccessApprovalContent(request) { granted, code, trusted ->
                nativeCore.decideAccess(granted, code, trusted)
                ApprovalBridge.clear()
            }
        }
    }
}
