package com.digipandai.dsumultiloader

import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.File

private val BgObsidian = Color(0xFF0B0F1A)
private val CardDark = Color(0xFF141B2D)
private val CardBorder = Color(0xFF23304D)
private val CyanAccent = Color(0xFF00E5FF)
private val VioletAccent = Color(0xFF7C4DFF)
private val EmeraldOk = Color(0xFF22C55E)
private val AmberWarn = Color(0xFFF59E0B)
private val TextMuted = Color(0xFF94A3B8)

private val DarkPalette = darkColorScheme(
    primary = CyanAccent,
    onPrimary = Color(0xFF00141A),
    secondary = VioletAccent,
    background = BgObsidian,
    surface = CardDark,
    onBackground = Color(0xFFF1F5F9),
    onSurface = Color(0xFFF1F5F9),
    outline = CardBorder
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = DarkPalette) {
                DsuMultiLoaderApp()
            }
        }
    }
}

@Composable
fun DsuMultiLoaderApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var slots by remember { mutableStateOf(DsuEngine.loadSlots(context)) }
    var selectedSlotId by remember { mutableStateOf(slots.firstOrNull()?.id ?: "") }
    var privMode by remember { mutableStateOf(PrivilegeMode.ADB_ONLY) }
    var shizukuAlive by remember { mutableStateOf(false) }
    var gsiStatus by remember { mutableStateOf("Memeriksa...") }
    var lastLog by remember { mutableStateOf("Siap memuat OS DSU (All-in-One Built-in Wireless ADB + Shizuku + Root).") }
    var isBusy by remember { mutableStateOf(false) }
    var progressPercent by remember { mutableIntStateOf(0) }
    var progressLabel by remember { mutableStateOf("") }
    var freeGb by remember { mutableDoubleStateOf(DsuEngine.getFreeStorageGb()) }
    var showDownloadPicker by remember { mutableStateOf(false) }
    var downloadFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var showWirelessPairDialog by remember { mutableStateOf(false) }
    var pairPort by remember { mutableStateOf("") }
    var pairCode by remember { mutableStateOf("") }
    var connectPort by remember { mutableStateOf("") }
    var dsuInstallState by remember { mutableStateOf("idle") } // idle | installing | ready
    var installedSlotId by remember { mutableStateOf(DsuEngine.getInstalledSlotId(context)) }
    var pendingRebootSlot by remember { mutableStateOf<OsSlot?>(null) }
    var pendingDeleteSlot by remember { mutableStateOf<OsSlot?>(null) }
    var authTargetDeleteSlot by remember { mutableStateOf<OsSlot?>(null) }

    val selectedSlot = slots.firstOrNull { it.id == selectedSlotId } ?: slots.firstOrNull()

    fun refreshEnvironment() {
        scope.launch {
            withContext(Dispatchers.IO) {
                val alive = DsuEngine.isShizukuAlive()
                val mode = DsuEngine.detectPrivilegeMode(context)
                val status = DsuEngine.getGsiStatus(context, mode)
                withContext(Dispatchers.Main) {
                    shizukuAlive = alive
                    privMode = mode
                    gsiStatus = status
                    freeGb = DsuEngine.getFreeStorageGb()
                    if (status.lowercase().contains("normal") && !status.lowercase().contains("installed")) {
                        installedSlotId = null
                        DsuEngine.setInstalledSlotId(context, null)
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        val binderReceived = Shizuku.OnBinderReceivedListener { refreshEnvironment() }
        val binderDead = Shizuku.OnBinderDeadListener { refreshEnvironment() }
        val permResult = Shizuku.OnRequestPermissionResultListener { reqCode, grantResult ->
            if (reqCode == DsuEngine.SHIZUKU_REQ_CODE) {
                lastLog = if (grantResult == PackageManager.PERMISSION_GRANTED) "Izin Shizuku disetujui!" else "Izin Shizuku ditolak."
                refreshEnvironment()
            }
        }
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        Shizuku.addRequestPermissionResultListener(permResult)
        refreshEnvironment()
        onDispose {
            Shizuku.removeBinderReceivedListener(binderReceived)
            Shizuku.removeBinderDeadListener(binderDead)
            Shizuku.removeRequestPermissionResultListener(permResult)
        }
    }

    fun updateSlot(updated: OsSlot) {
        slots = slots.map { if (it.id == updated.id) updated else it }
        DsuEngine.saveSlots(context, slots)
    }

    fun addSlotFromPath(filePath: String) {
        val fileName = File(filePath).name
        val guessedType = when {
            fileName.contains("win", true) -> OsType.WINDOWS
            fileName.contains("ubuntu", true) || fileName.contains("linux", true) || fileName.contains("arch", true) -> OsType.LINUX
            fileName.contains("gbos", true) || fileName.contains("gsi", true) || fileName.contains("android", true) -> OsType.ANDROID
            else -> OsType.CUSTOM
        }
        scope.launch {
            isBusy = true
            val sz = withContext(Dispatchers.IO) { DsuEngine.inspectSystemImageSize(filePath) }
            val newSlot = OsSlot(
                name = fileName.substringBeforeLast("."),
                osType = guessedType,
                filePath = filePath,
                systemSizeBytes = sz,
                partitionCount = 2,
                userdataGb = if (guessedType == OsType.WINDOWS) 64 else 16
            )
            slots = listOf(newSlot) + slots
            selectedSlotId = newSlot.id
            DsuEngine.saveSlots(context, slots)
            lastLog = "Berhasil memuat $fileName (KEY_SYSTEM_SIZE = $sz byte)"
            isBusy = false
            selectedTab = 1
        }
    }

    fun performDeleteSlot(slot: OsSlot, wipeDsu: Boolean) {
        slots = slots.filterNot { it.id == slot.id }
        DsuEngine.saveSlots(context, slots)
        if (slot.id == installedSlotId) {
            installedSlotId = null
            DsuEngine.setInstalledSlotId(context, null)
        }
        if (wipeDsu && privMode != PrivilegeMode.ADB_ONLY) {
            scope.launch {
                Toast.makeText(context, "Menghapus & meng-uninstall partisi DSU…", Toast.LENGTH_SHORT).show()
                val r = withContext(Dispatchers.IO) {
                    DsuEngine.runPrivileged(context, "gsi_tool wipe", privMode)
                }
                lastLog = "Uninstall DSU (${slot.name}): ${r.output}"
                dsuInstallState = "idle"
                refreshEnvironment()
            }
        }
    }

    val confirmDeleteAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val slotToDel = authTargetDeleteSlot
        authTargetDeleteSlot = null
        if (res.resultCode == Activity.RESULT_OK && slotToDel != null) {
            performDeleteSlot(slotToDel, wipeDsu = true)
        } else {
            Toast.makeText(context, "Verifikasi dibatalkan — data DSU aman.", Toast.LENGTH_SHORT).show()
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            addSlotFromPath(DsuEngine.resolvePathFromUri(context, uri))
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            context.startForegroundService(Intent(context, AdbPairingService::class.java).apply {
                action = AdbPairingService.ACTION_START
            })
            try {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
            } catch (_: Exception) {
                context.startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        } else {
            Toast.makeText(context, "Izin notifikasi diperlukan untuk input kode pairing di tempat!", Toast.LENGTH_LONG).show()
        }
    }

    BackHandler(enabled = selectedTab == 1) {
        selectedTab = 0
    }

    Scaffold(
        containerColor = BgObsidian,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brush.linearGradient(listOf(CyanAccent, VioletAccent))),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("DM", fontWeight = FontWeight.ExtraBold, color = Color(0xFF00141A), fontSize = 15.sp)
                    }
                    Column {
                        Text("DSU Multi Loader", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(
                            "${String.format("%.1f", freeGb)} GB Free • ${privMode.label}",
                            fontSize = 12.sp,
                            color = if (privMode != PrivilegeMode.ADB_ONLY) EmeraldOk else AmberWarn
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = CardDark,
                    border = BorderStroke(1.dp, CardBorder)
                ) {
                    Text(
                        "v2.1.2",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = CyanAccent
                    )
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = CardDark, tonalElevation = 0.dp) {
                NavigationBarItem(
                    selected = selectedTab == 0 || selectedTab == 1,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.Layers, contentDescription = null) },
                    label = { Text(stringResource(R.string.tab_vault)) }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Rounded.Wifi, contentDescription = null) },
                    label = { Text(stringResource(R.string.tab_status)) }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                    label = { Text(stringResource(R.string.tab_credit)) }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            when (selectedTab) {
                0 -> VaultScreen(
                    slots = slots,
                    selectedId = selectedSlot?.id ?: "",
                    installedSlotId = installedSlotId,
                    gsiStatus = gsiStatus,
                    privMode = privMode,
                    onOpenWirelessAdb = { selectedTab = 2 },
                    onSelect = {
                        selectedSlotId = it.id
                        selectedTab = 1
                    },
                    onQuickStart = { slot, isInstalled ->
                        if (isInstalled) {
                            if (privMode != PrivilegeMode.ADB_ONLY) {
                                pendingRebootSlot = slot
                            } else {
                                selectedTab = 2
                            }
                        } else {
                            selectedSlotId = slot.id
                            selectedTab = 1
                        }
                    },
                    onDelete = { slot ->
                        if (privMode == PrivilegeMode.ADB_ONLY) {
                            Toast.makeText(context, context.getString(R.string.toast_connect_before_delete), Toast.LENGTH_LONG).show()
                            selectedTab = 2
                            return@VaultScreen
                        }
                        val isInstalled = (slot.id == installedSlotId) || (slots.size == 1 && gsiStatus.lowercase().contains("installed"))
                        if (isInstalled) {
                            pendingDeleteSlot = slot
                        } else {
                            performDeleteSlot(slot, wipeDsu = false)
                        }
                    },
                    onPickFile = { filePicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                    onScanDownload = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
                            val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            context.startActivity(i)
                            Toast.makeText(context, "Izinkan akses semua file untuk scan /Download", Toast.LENGTH_LONG).show()
                        } else {
                            downloadFiles = DsuEngine.scanDownloadFolder()
                            showDownloadPicker = true
                        }
                    }
                )

                1 -> ConfigLaunchScreen(
                    slot = selectedSlot,
                    freeGb = freeGb,
                    privMode = privMode,
                    isBusy = isBusy,
                    progressPercent = progressPercent,
                    progressLabel = progressLabel,
                    dsuInstallState = dsuInstallState,
                    isSlotInstalled = selectedSlot != null && (
                        selectedSlot.id == installedSlotId ||
                        dsuInstallState == "ready" ||
                        (slots.size == 1 && gsiStatus.lowercase().contains("installed"))
                    ),
                    lastLog = lastLog,
                    onBack = { selectedTab = 0 },
                    onUpdate = { updateSlot(it) },
                    onRebootDsu = { slot ->
                        if (privMode != PrivilegeMode.ADB_ONLY) {
                            pendingRebootSlot = slot
                        } else {
                            selectedTab = 2
                        }
                    },
                    onStartDsu = { slot ->
                        scope.launch {
                            isBusy = true
                            dsuInstallState = "idle"
                            progressPercent = 10
                            progressLabel = "Memeriksa ukuran system.img di dalam ZIP..."
                            val inspected = withContext(Dispatchers.IO) {
                                if (slot.systemSizeBytes > 0L) slot.systemSizeBytes
                                else DsuEngine.inspectSystemImageSize(slot.filePath)
                            }
                            val readySlot = slot.copy(systemSizeBytes = inspected)
                            updateSlot(readySlot)

                            progressPercent = 35
                            progressLabel = "Memastikan koneksi ${privMode.label}..."
                            var activeMode = privMode
                            if (activeMode == PrivilegeMode.ADB_ONLY) {
                                val reconnected = withContext(Dispatchers.IO) {
                                    try { LocalAdbManager.getInstance(context).autoConnect(context, 4000) } catch (_: Throwable) { false }
                                }
                                if (reconnected) {
                                    activeMode = PrivilegeMode.LOCAL_ADB
                                    privMode = activeMode
                                }
                            }

                            val cmd = DsuEngine.buildInstallShellCommand(readySlot)
                            if (activeMode != PrivilegeMode.ADB_ONLY) {
                                progressPercent = 55
                                progressLabel = "Membersihkan slot DSU lama (gsi_tool wipe)..."
                                withContext(Dispatchers.IO) {
                                    withTimeoutOrNull(10_000L) {
                                        DsuEngine.runPrivileged(context, "gsi_tool wipe", activeMode)
                                    }
                                }
                                progressPercent = 82
                                progressLabel = "Meluncurkan DSU VerificationActivity..."
                                val res = withContext(Dispatchers.IO) {
                                    withTimeoutOrNull(12_000L) {
                                        DsuEngine.runPrivileged(context, cmd, activeMode)
                                    } ?: CommandResult(false, "Timeout! Pastikan Wireless Debugging masih ON.")
                                }
                                progressPercent = 100
                                progressLabel = if (res.success) "Instalasi DSU dimulai — pantau status di bawah!" else "Gagal meluncurkan DSU."
                                lastLog = if (res.success) "Pop-up instalasi DSU diluncurkan via ${activeMode.label}!\n${res.output}"
                                else "Gagal (${activeMode.label}): ${res.output}"
                                isBusy = false

                                if (res.success) {
                                    dsuInstallState = "installing"
                                    scope.launch {
                                        var idleMisses = 0
                                        for (tick in 1..150) {
                                            kotlinx.coroutines.delay(2500L)
                                            val st = withContext(Dispatchers.IO) {
                                                DsuEngine.runPrivileged(context, "gsi_tool status", activeMode).output.lowercase()
                                            }
                                            gsiStatus = st.replace("\n", " • ")
                                            if (st.contains("installed") && !st.contains("running")) {
                                                dsuInstallState = "ready"
                                                installedSlotId = readySlot.id
                                                DsuEngine.setInstalledSlotId(context, readySlot.id)
                                                lastLog = "DSU OS (${readySlot.name}) selesai diinstal 100%! Siap reboot."
                                                break
                                            }
                                            if (tick > 6) {
                                                val svc = withContext(Dispatchers.IO) {
                                                    DsuEngine.runPrivileged(context, "dumpsys activity services com.android.dynsystem | grep DynamicSystemInstallationService", activeMode).output
                                                }
                                                if (!svc.contains("DynamicSystemInstallationService")) {
                                                    idleMisses++
                                                    if (idleMisses >= 4) {
                                                        if (dsuInstallState == "installing") dsuInstallState = "idle"
                                                        break
                                                    }
                                                } else {
                                                    idleMisses = 0
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                progressPercent = 0
                                progressLabel = ""
                                selectedTab = 2
                                lastLog = "Hubungkan Wireless ADB built-in dulu (tanpa PC & tanpa Shizuku!)."
                                isBusy = false
                            }
                        }
                    },
                    onCopyAdb = { slot ->
                        val cmd = "adb shell ${DsuEngine.buildInstallShellCommand(slot)}"
                        copyToClipboard(context, cmd)
                        lastLog = "Disalin ke clipboard:\n$cmd"
                        Toast.makeText(context, "Perintah ADB disalin!", Toast.LENGTH_SHORT).show()
                    }
                )

                2 -> WirelessDebugScreen(
                    privMode = privMode,
                    shizukuAlive = shizukuAlive,
                    isBusy = isBusy,
                    pairPort = pairPort,
                    pairCode = pairCode,
                    connectPort = connectPort,
                    lastLog = lastLog,
                    onPairPortChange = { pairPort = it.filter { c -> c.isDigit() } },
                    onPairCodeChange = { pairCode = it.filter { c -> c.isDigit() }.take(6) },
                    onConnectPortChange = { connectPort = it.filter { c -> c.isDigit() } },
                    onRefresh = { refreshEnvironment() },
                    onPairViaNotification = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            context.startForegroundService(Intent(context, AdbPairingService::class.java).apply {
                                action = AdbPairingService.ACTION_START
                            })
                            try {
                                context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                            } catch (_: Exception) {
                                context.startActivity(Intent(Settings.ACTION_SETTINGS))
                            }
                        }
                    },
                    onAutoConnect = {
                        scope.launch {
                            isBusy = true
                            val msg = withContext(Dispatchers.IO) {
                                try {
                                    val ok = LocalAdbManager.getInstance(context).autoConnect(context, 5000)
                                    if (ok) "BERHASIL auto-connect Wireless ADB!" else "Belum tersambung — pastikan Wireless Debugging ON & sudah pernah Pairing."
                                } catch (e: Throwable) {
                                    "Error: ${e.message}"
                                }
                            }
                            lastLog = msg
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            isBusy = false
                            refreshEnvironment()
                        }
                    },
                    onManualPairConnect = {
                        scope.launch {
                            isBusy = true
                            val msg = withContext(Dispatchers.IO) {
                                try {
                                    val mgr = LocalAdbManager.getInstance(context)
                                    if (pairPort.isNotBlank() && pairCode.length == 6) {
                                        val okPair = mgr.pair("127.0.0.1", pairPort.toInt(), pairCode)
                                        if (!okPair) return@withContext "Pairing gagal! Cek Port & Kode 6-digit."
                                    }
                                    val connected = if (connectPort.isNotBlank()) {
                                        mgr.connect("127.0.0.1", connectPort.toInt())
                                    } else {
                                        mgr.autoConnect(context, 5000)
                                    }
                                    if (connected) "BERHASIL terhubung ke Wireless ADB internal!"
                                    else "Pairing OK, tapi auto-connect gagal."
                                } catch (e: Throwable) {
                                    "Error: ${e.message}"
                                }
                            }
                            lastLog = msg
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            isBusy = false
                            refreshEnvironment()
                        }
                    },
                    onRequestShizuku = {
                        if (shizukuAlive) Shizuku.requestPermission(DsuEngine.SHIZUKU_REQ_CODE)
                        else Toast.makeText(context, "Gunakan Wireless ADB built-in di atas!", Toast.LENGTH_LONG).show()
                    }
                )

                3 -> CreditScreen(
                    onOpenWebsite = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://digipandai.com")))
                    }
                )
            }
        }
    }

    if (showWirelessPairDialog) {
        AlertDialog(
            onDismissRequest = { showWirelessPairDialog = false },
            containerColor = CardDark,
            title = { Text(stringResource(R.string.dialog_wireless_title), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(R.string.dialog_wireless_desc),
                        fontSize = 12.sp,
                        color = TextMuted
                    )
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            ) {
                                notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                context.startForegroundService(Intent(context, AdbPairingService::class.java).apply {
                                    action = AdbPairingService.ACTION_START
                                })
                                showWirelessPairDialog = false
                                try {
                                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                                } catch (_: Exception) {
                                    context.startActivity(Intent(Settings.ACTION_SETTINGS))
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = Color(0xFF00141A))
                    ) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.btn_pair_notif), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                isBusy = true
                                val msg = withContext(Dispatchers.IO) {
                                    try {
                                        val ok = LocalAdbManager.getInstance(context).autoConnect(context, 5000)
                                        if (ok) "BERHASIL auto-connect Wireless ADB!" else "Belum tersambung — pastikan Wireless Debugging ON & sudah pernah Pairing."
                                    } catch (e: Throwable) {
                                        "Error: ${e.message}"
                                    }
                                }
                                lastLog = msg
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                isBusy = false
                                refreshEnvironment()
                                if (msg.startsWith("BERHASIL")) showWirelessPairDialog = false
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.btn_autoconnect), fontSize = 12.sp)
                    }
                    OutlinedTextField(
                        value = pairPort,
                        onValueChange = { pairPort = it.filter { c -> c.isDigit() } },
                        label = { Text("Port Pairing (Manual, opsional)", fontSize = 12.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pairCode,
                        onValueChange = { pairCode = it.filter { c -> c.isDigit() }.take(6) },
                        label = { Text("Kode Pairing 6-Digit (Manual)", fontSize = 12.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    isBusy = true
                                    val msg = withContext(Dispatchers.IO) {
                                        try {
                                            val mgr = LocalAdbManager.getInstance(context)
                                            if (pairPort.isNotBlank() && pairCode.length == 6) {
                                                val okPair = mgr.pair("127.0.0.1", pairPort.toInt(), pairCode)
                                                if (!okPair) return@withContext "Pairing gagal! Cek Port & Kode 6-digit."
                                            }
                                            val connected = if (connectPort.isNotBlank()) {
                                                mgr.connect("127.0.0.1", connectPort.toInt())
                                            } else {
                                                mgr.autoConnect(context, 5000)
                                            }
                                            if (connected) "BERHASIL terhubung ke Wireless ADB internal!"
                                            else "Pairing OK, tapi auto-connect gagal."
                                        } catch (e: Throwable) {
                                            "Error: ${e.message}"
                                        }
                                    }
                                    lastLog = msg
                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                    isBusy = false
                                    refreshEnvironment()
                                    if (msg.startsWith("BERHASIL")) showWirelessPairDialog = false
                                }
                            },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(if (isBusy) "..." else "Pair Manual", fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showWirelessPairDialog = false }) { Text("Tutup") }
            }
        )
    }

    if (pendingDeleteSlot != null) {
        val delSlot = pendingDeleteSlot!!
        AlertDialog(
            onDismissRequest = { pendingDeleteSlot = null },
            containerColor = CardDark,
            title = { Text(stringResource(R.string.dialog_delete_title), fontWeight = FontWeight.Bold, color = Color(0xFFF87171)) },
            text = {
                Text(
                    stringResource(R.string.dialog_delete_desc, delSlot.name),
                    fontSize = 13.sp,
                    color = TextMuted
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteSlot = null
                        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                        @Suppress("DEPRECATION")
                        val authIntent = km.createConfirmDeviceCredentialIntent(
                            context.getString(R.string.auth_delete_title),
                            context.getString(R.string.auth_delete_desc, delSlot.name)
                        )
                        if (authIntent != null) {
                            authTargetDeleteSlot = delSlot
                            confirmDeleteAuthLauncher.launch(authIntent)
                        } else {
                            performDeleteSlot(delSlot, wipeDsu = true)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444), contentColor = Color.White)
                ) {
                    Text(stringResource(R.string.dialog_delete_confirm), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteSlot = null }) {
                    Text(stringResource(R.string.notif_cancel))
                }
            }
        )
    }

    if (pendingRebootSlot != null) {
        val targetSlot = pendingRebootSlot!!
        AlertDialog(
            onDismissRequest = { pendingRebootSlot = null },
            containerColor = CardDark,
            title = { Text(stringResource(R.string.dialog_reboot_title), fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    stringResource(R.string.dialog_reboot_desc, targetSlot.name),
                    fontSize = 13.sp,
                    color = TextMuted
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRebootSlot = null
                        scope.launch {
                            Toast.makeText(context, "Booting ${targetSlot.name}…", Toast.LENGTH_SHORT).show()
                            val r = withContext(Dispatchers.IO) {
                                DsuEngine.runPrivileged(context, "gsi_tool enable -s && svc power reboot", privMode)
                            }
                            lastLog = "Boot ${targetSlot.name}: ${r.output}"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldOk, contentColor = Color(0xFF021F14))
                ) {
                    Text(stringResource(R.string.btn_reboot_confirm), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRebootSlot = null }) {
                    Text(stringResource(R.string.notif_cancel))
                }
            }
        )
    }

    if (showDownloadPicker) {
        AlertDialog(
            onDismissRequest = { showDownloadPicker = false },
            containerColor = CardDark,
            title = { Text("File ZIP / IMG di /Download", fontWeight = FontWeight.Bold) },
            text = {
                if (downloadFiles.isEmpty()) {
                    Text("Tidak ditemukan file .zip atau .img di folder Download.", color = TextMuted)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(downloadFiles) { f ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = BgObsidian,
                                border = BorderStroke(1.dp, CardBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showDownloadPicker = false
                                        addSlotFromPath(f.absolutePath)
                                    }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(f.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(DsuEngine.formatBytes(f.length()), fontSize = 11.sp, color = CyanAccent, fontFamily = FontFamily.Monospace)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDownloadPicker = false }) { Text("Tutup") }
            }
        )
    }
}

@Composable
private fun VaultScreen(
    slots: List<OsSlot>,
    selectedId: String,
    installedSlotId: String?,
    gsiStatus: String,
    privMode: PrivilegeMode,
    onOpenWirelessAdb: () -> Unit,
    onSelect: (OsSlot) -> Unit,
    onQuickStart: (OsSlot, Boolean) -> Unit,
    onDelete: (OsSlot) -> Unit,
    onPickFile: () -> Unit,
    onScanDownload: () -> Unit
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 20.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CardDark,
                border = BorderStroke(1.dp, CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(stringResource(R.string.host_os_safe), fontSize = 12.sp, color = TextMuted)
                        Text("${Build.MODEL} • Android ${Build.VERSION.RELEASE}", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = EmeraldOk.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, EmeraldOk.copy(alpha = 0.5f))
                    ) {
                        Text(
                            "Auto-Fallback ON",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = EmeraldOk
                        )
                    }
                }
            }
        }

        if (privMode == PrivilegeMode.ADB_ONLY) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = CyanAccent.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenWirelessAdb() }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.connect_wireless_title),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = CyanAccent
                            )
                            Text(
                                stringResource(R.string.connect_wireless_desc),
                                fontSize = 11.sp,
                                color = TextMuted
                            )
                        }
                        Icon(Icons.Rounded.Wifi, contentDescription = null, tint = CyanAccent)
                    }
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onScanDownload,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.scan_download), fontSize = 12.sp)
                }
                Button(
                    onClick = onPickFile,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.load_zip_img), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        item {
            Text(
                stringResource(R.string.os_slots_header, slots.size),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextMuted,
                letterSpacing = 1.sp
            )
        }

        if (slots.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = CardDark,
                    border = BorderStroke(1.dp, CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Layers, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(36.dp))
                        Text(stringResource(R.string.empty_vault_title), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(
                            stringResource(R.string.empty_vault_desc),
                            fontSize = 12.sp,
                            color = TextMuted,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
        }

        items(slots, key = { it.id }) { slot ->
            val isSel = slot.id == selectedId
            val isInstalled = (slot.id == installedSlotId) || (slots.size == 1 && gsiStatus.lowercase().contains("installed"))
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CardDark,
                border = BorderStroke(
                    if (isInstalled || isSel) 1.5.dp else 1.dp,
                    if (isInstalled) EmeraldOk else if (isSel) CyanAccent else CardBorder
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(slot) }
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    slot.name,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (isInstalled) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = EmeraldOk.copy(alpha = 0.16f),
                                        border = BorderStroke(1.dp, EmeraldOk.copy(alpha = 0.6f))
                                    ) {
                                        Text(
                                            stringResource(R.string.badge_installed),
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = EmeraldOk
                                        )
                                    }
                                }
                            }
                            Text(slot.osType.label, fontSize = 12.sp, color = CyanAccent)
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Button(
                                onClick = { onQuickStart(slot, isInstalled) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(34.dp),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isInstalled) EmeraldOk else CyanAccent,
                                    contentColor = Color(0xFF00141A)
                                )
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(2.dp))
                                Text(stringResource(R.string.btn_slot_start), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            IconButton(onClick = { onDelete(slot) }, modifier = Modifier.size(34.dp)) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "Hapus",
                                    tint = if (privMode != PrivilegeMode.ADB_ONLY) Color(0xFFEF4444) else TextMuted.copy(alpha = 0.4f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                    Text(slot.filePath, fontSize = 11.sp, color = TextMuted, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoPill("${slot.partitionCount} Partisi")
                        InfoPill("Data ${slot.userdataGb} GB")
                        InfoPill("Sys ${DsuEngine.formatBytes(slot.systemSizeBytes)}")
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfigLaunchScreen(
    slot: OsSlot?,
    freeGb: Double,
    privMode: PrivilegeMode,
    isBusy: Boolean,
    progressPercent: Int,
    progressLabel: String,
    dsuInstallState: String,
    isSlotInstalled: Boolean,
    lastLog: String,
    onBack: () -> Unit,
    onUpdate: (OsSlot) -> Unit,
    onRebootDsu: (OsSlot) -> Unit,
    onStartDsu: (OsSlot) -> Unit,
    onCopyAdb: (OsSlot) -> Unit
) {
    if (slot == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.select_os_first), color = TextMuted)
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onBack() }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = CyanAccent, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.tab_vault), color = CyanAccent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = CardDark,
            border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.selected_os), fontSize = 12.sp, color = TextMuted)
                Text(slot.name, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(slot.filePath, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = TextMuted)
                Text(
                    "KEY_SYSTEM_SIZE: ${if (slot.systemSizeBytes > 0) "${slot.systemSizeBytes} byte (${DsuEngine.formatBytes(slot.systemSizeBytes)})" else "Otomatis saat Start"}",
                    fontSize = 12.sp,
                    color = CyanAccent,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = CardDark,
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.partitions_used), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(stringResource(R.string.partitions_count, slot.partitionCount), color = CyanAccent, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1 to "1 (Sys)", 2 to "2 (Sys+Data)", 3 to "3 (Full)").forEach { (count, label) ->
                        val active = slot.partitionCount == count
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) CyanAccent else BgObsidian,
                            border = BorderStroke(1.dp, if (active) CyanAccent else CardBorder),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onUpdate(slot.copy(partitionCount = count)) }
                        ) {
                            Text(
                                label,
                                modifier = Modifier.padding(vertical = 10.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) Color(0xFF00141A) else Color(0xFFF1F5F9)
                            )
                        }
                    }
                }
                val partDesc = when (slot.partitionCount) {
                    1 -> stringResource(R.string.part_desc_1)
                    2 -> stringResource(R.string.part_desc_2)
                    else -> stringResource(R.string.part_desc_3)
                }
                Text(partDesc, fontSize = 12.sp, color = TextMuted)
            }
        }

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = CardDark,
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            val allTiers = listOf(8, 16, 32, 64, 128)
            val sysGb = if (slot.systemSizeBytes > 0L) (slot.systemSizeBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)) else 6.0
            val maxSafeGb = (freeGb - sysGb - 4.0).toInt().coerceAtLeast(8)
            val allowedTiers = allTiers.filter { it <= maxSafeGb }.ifEmpty { listOf(8) }
            val effectiveGb = allowedTiers.minByOrNull { kotlin.math.abs(it - slot.userdataGb) } ?: allowedTiers.first()
            LaunchedEffect(effectiveGb, slot.id) {
                if (effectiveGb != slot.userdataGb) {
                    onUpdate(slot.copy(userdataGb = effectiveGb))
                }
            }
            val currentIdx = allowedTiers.indexOf(effectiveGb).coerceAtLeast(0)

            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.userdata_size), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text("$effectiveGb GB", color = CyanAccent, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
                Text(
                    "Host Free: ${String.format("%.1f", freeGb)} GB • Max Safe: ${allowedTiers.last()} GB",
                    fontSize = 11.sp,
                    color = TextMuted,
                    fontFamily = FontFamily.Monospace
                )
                if (allowedTiers.size > 1) {
                    Slider(
                        value = currentIdx.toFloat(),
                        onValueChange = { idx ->
                            val snapped = allowedTiers[idx.toInt().coerceIn(0, allowedTiers.lastIndex)]
                            if (snapped != slot.userdataGb) onUpdate(slot.copy(userdataGb = snapped))
                        },
                        valueRange = 0f..(allowedTiers.lastIndex.toFloat()),
                        steps = (allowedTiers.size - 2).coerceAtLeast(0)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    allTiers.forEach { gb ->
                        val enabled = gb <= maxSafeGb
                        val active = gb == effectiveGb
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = when {
                                active -> CyanAccent
                                enabled -> BgObsidian
                                else -> BgObsidian.copy(alpha = 0.4f)
                            },
                            border = BorderStroke(
                                1.dp,
                                when {
                                    active -> CyanAccent
                                    enabled -> CardBorder
                                    else -> CardBorder.copy(alpha = 0.3f)
                                }
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = enabled) {
                                    onUpdate(slot.copy(userdataGb = gb))
                                }
                        ) {
                            Text(
                                "${gb}G",
                                modifier = Modifier.padding(vertical = 7.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium,
                                color = when {
                                    active -> Color(0xFF00141A)
                                    enabled -> Color(0xFFF1F5F9)
                                    else -> TextMuted.copy(alpha = 0.35f)
                                }
                            )
                        }
                    }
                }
            }
        }

        if (dsuInstallState == "installing") {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF0C1E2E),
                border = BorderStroke(1.5.dp, CyanAccent),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = CyanAccent)
                        Text(
                            stringResource(R.string.status_installing_title),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = CyanAccent
                        )
                    }
                    Text(
                        stringResource(R.string.status_installing_desc),
                        fontSize = 12.sp,
                        color = Color(0xFFCBD5E1)
                    )
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = CyanAccent,
                        trackColor = BgObsidian
                    )
                }
            }
        } else if (isSlotInstalled || dsuInstallState == "ready") {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF0A261B),
                border = BorderStroke(1.5.dp, EmeraldOk),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(R.string.status_dsu_ready_title),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        color = EmeraldOk
                    )
                    Text(
                        stringResource(R.string.status_dsu_ready_desc),
                        fontSize = 12.sp,
                        color = Color(0xFFD1FAE5)
                    )
                    Button(
                        onClick = { onRebootDsu(slot) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldOk, contentColor = Color(0xFF021F14))
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.btn_reboot_dsu_now), fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        } else if (isBusy || progressPercent > 0) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = CardDark,
                border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            progressLabel.ifEmpty { "Memproses..." },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "$progressPercent%",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                            color = CyanAccent
                        )
                    }
                    LinearProgressIndicator(
                        progress = { progressPercent / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = CyanAccent,
                        trackColor = BgObsidian
                    )
                }
            }
        }

        if (!isSlotInstalled && dsuInstallState != "ready") {
            Button(
                onClick = { onStartDsu(slot) },
                enabled = !isBusy && dsuInstallState != "installing",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = Color(0xFF00141A))
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color(0xFF00141A))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.btn_processing, progressPercent), fontWeight = FontWeight.ExtraBold)
                } else if (dsuInstallState == "installing") {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = CyanAccent)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.btn_installing_dsu), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                } else {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (privMode != PrivilegeMode.ADB_ONLY) stringResource(R.string.btn_start_dsu)
                        else stringResource(R.string.btn_connect_and_start),
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.5.sp
                    )
                }
            }
        }

        OutlinedButton(
            onClick = { onCopyAdb(slot) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, CardBorder)
        ) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.btn_copy_adb), fontSize = 12.sp)
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF080C15),
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                lastLog,
                modifier = Modifier.padding(12.dp),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = TextMuted
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun WirelessDebugScreen(
    privMode: PrivilegeMode,
    shizukuAlive: Boolean,
    isBusy: Boolean,
    pairPort: String,
    pairCode: String,
    connectPort: String,
    lastLog: String,
    onPairPortChange: (String) -> Unit,
    onPairCodeChange: (String) -> Unit,
    onConnectPortChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onPairViaNotification: () -> Unit,
    onAutoConnect: () -> Unit,
    onManualPairConnect: () -> Unit,
    onRequestShizuku: () -> Unit
) {
    val connected = privMode != PrivilegeMode.ADB_ONLY
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = CardDark,
            border = BorderStroke(1.5.dp, if (connected) EmeraldOk.copy(alpha = 0.6f) else AmberWarn.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            Icons.Rounded.Wifi,
                            contentDescription = null,
                            tint = if (connected) EmeraldOk else AmberWarn
                        )
                        Text(stringResource(R.string.wireless_screen_title), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = CyanAccent)
                    }
                }
                Text(
                    stringResource(R.string.active_privilege, privMode.label),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (connected) EmeraldOk else AmberWarn
                )
                Text(
                    if (connected) stringResource(R.string.wireless_connected_desc)
                    else stringResource(R.string.wireless_disconnected_desc),
                    fontSize = 12.sp,
                    color = TextMuted
                )
            }
        }

        Button(
            onClick = onPairViaNotification,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = Color(0xFF00141A))
        ) {
            Icon(Icons.Rounded.NotificationsActive, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.btn_pair_notif), fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
        }

        OutlinedButton(
            onClick = onAutoConnect,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.5f))
        ) {
            Icon(Icons.Rounded.Wifi, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.btn_autoconnect), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }

        if (shizukuAlive && !connected) {
            OutlinedButton(
                onClick = onRequestShizuku,
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, AmberWarn)
            ) {
                Icon(Icons.Rounded.Bolt, contentDescription = null, tint = AmberWarn)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.btn_or_shizuku), color = AmberWarn, fontWeight = FontWeight.Bold)
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = CardDark,
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.wireless_manual_title), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = TextMuted)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pairPort,
                        onValueChange = onPairPortChange,
                        label = { Text("Port Pair", fontSize = 11.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = pairCode,
                        onValueChange = onPairCodeChange,
                        label = { Text("Kode 6-Digit", fontSize = 11.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = connectPort,
                    onValueChange = onConnectPortChange,
                    label = { Text("Port Connect (Opsional)", fontSize = 11.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = onManualPairConnect,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = VioletAccent, contentColor = Color.White)
                ) {
                    Text(if (isBusy) "..." else stringResource(R.string.btn_pair_now), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF080C15),
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(lastLog, modifier = Modifier.padding(12.dp), fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = TextMuted)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun CreditScreen(onOpenWebsite: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = CardDark,
            border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Brush.linearGradient(listOf(CyanAccent, VioletAccent))),
                    contentAlignment = Alignment.Center
                ) {
                    Text("DM", fontWeight = FontWeight.ExtraBold, color = Color(0xFF00141A), fontSize = 24.sp)
                }
                Text("DSU Multi Loader", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                Text(stringResource(R.string.credit_version), fontSize = 12.sp, color = CyanAccent, fontFamily = FontFamily.Monospace)
                HorizontalDivider(color = CardBorder, modifier = Modifier.padding(vertical = 4.dp))
                Text(stringResource(R.string.credit_made_by), fontSize = 12.sp, color = TextMuted)
                Text("digipandai.com", fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, color = CyanAccent)
                Text(
                    stringResource(R.string.credit_desc),
                    fontSize = 12.sp,
                    color = TextMuted,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = onOpenWebsite,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = Color(0xFF00141A))
                ) {
                    Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.btn_visit_web), fontWeight = FontWeight.Bold)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = CardDark,
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.credit_oss_title), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("• Android Dynamic System Updates (AOSP DSU / gsid)", fontSize = 12.sp, color = TextMuted)
                Text("• libadb-android & Conscrypt (Wireless Debugging TLS)", fontSize = 12.sp, color = TextMuted)
                Text("• Shizuku API (Apache-2.0)", fontSize = 12.sp, color = TextMuted)
                Text("• Jetpack Compose Material 3", fontSize = 12.sp, color = TextMuted)
            }
        }
    }
}

@Composable
private fun InfoPill(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = BgObsidian,
        border = BorderStroke(1.dp, CardBorder)
    ) {
        Text(text, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp), fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = TextMuted)
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("DSU Multi Loader", text))
}
