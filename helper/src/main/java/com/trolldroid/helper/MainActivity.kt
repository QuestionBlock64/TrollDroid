package com.trolldroid.helper

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.trolldroid.common.ipc.HelperClient
import com.trolldroid.helper.ipc.HelperBinderHolder
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TROLLDROID_PACKAGE = "com.qb.trolldroid"

private enum class RootType(val label: String) {
    NONE("None"),
    TEMPORARY("Temporary"),
    PERMANENT("Permanent")
}

private enum class HelperPage(val title: String) {
    MAIN("TrollDroid Helper"),
    ADB_LOOPBACK("ADB LoopBack"),
    TEMPORARY_ROOT("Temporary root")
}

internal interface TemporaryRootProvider {
    val isAvailable: Boolean
    suspend fun isActive(): Boolean
    suspend fun requestTemporaryRoot(log: (String) -> Unit): Boolean
}

private data class RootProviderInfo(val title: String, val selectionReason: String)

private fun rootProviderForDevice(isSamsung: Boolean): RootProviderInfo =
    if (isSamsung) RootProviderInfo("Sesame (GhostLock) Temporary Root", "Samsung device")
    else RootProviderInfo("DFRoot Temporary Root", "Non-Samsung device")

private val HelperLightColorScheme = lightColorScheme(
    primary = Color(0xFF405F91),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8E2FF),
    onPrimaryContainer = Color(0xFF001A42),
    background = Color(0xFFF9F9FF),
    onBackground = Color(0xFF191B23),
    surface = Color(0xFFF9F9FF),
    onSurface = Color(0xFF191B23),
    surfaceVariant = Color(0xFFE1E2EC),
    onSurfaceVariant = Color(0xFF444650)
)

private val HelperDarkColorScheme = darkColorScheme(
    primary = Color(0xFFB1C6FF),
    onPrimary = Color(0xFF082F60),
    primaryContainer = Color(0xFF254777),
    onPrimaryContainer = Color(0xFFD8E2FF),
    background = Color(0xFF111318),
    onBackground = Color(0xFFE2E2EA),
    surface = Color(0xFF111318),
    onSurface = Color(0xFFE2E2EA),
    surfaceVariant = Color(0xFF444650),
    onSurfaceVariant = Color(0xFFC4C5D0)
)

@Composable
private fun TrollDroidHelperTheme(content: @Composable () -> Unit) {
    val darkTheme = isSystemInDarkTheme()
    val context = LocalContext.current
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> HelperDarkColorScheme
        else -> HelperLightColorScheme
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TrollDroidHelperTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    HelperScreen(::openWirelessDebugging)
                }
            }
        }
    }

    private fun openWirelessDebugging() {
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HelperScreen(onOpenDeveloperOptions: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by HelperAdbMonitorService.status.collectAsState()
    val running by HelperBinderHolder.isRunning.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    val preferences = remember(context) { context.getSharedPreferences("wireless_adb", Context.MODE_PRIVATE) }
    val isSamsungDevice = Build.MANUFACTURER.equals("samsung", ignoreCase = true) ||
            Build.BRAND.equals("samsung", ignoreCase = true)
    val selectedRootProvider = remember(isSamsungDevice) { rootProviderForDevice(isSamsungDevice) }
    val temporaryRootProvider: TemporaryRootProvider = remember(context, isSamsungDevice) {
        if (isSamsungDevice) RmgTemporaryRootProvider(context.applicationContext)
        else DfRootTemporaryRootProvider(context.applicationContext)
    }

    fun hasPairingKey(): Boolean =
        preferences.getBoolean("paired", false) && !preferences.getString("adbkey", null).isNullOrBlank()

    suspend fun detectRootType(): RootType = when {
        temporaryRootProvider.isActive() -> RootType.TEMPORARY
        detectPermanentRoot() -> RootType.PERMANENT
        else -> RootType.NONE
    }

    var trollDroidVersion by remember { mutableStateOf(readTrollDroidVersion(context)) }
    var operationMessage by remember { mutableStateOf<String?>(null) }
    var installing by remember { mutableStateOf(false) }
    var showUninstallTrollDroidDialog by remember { mutableStateOf(false) }
    var rootType by remember { mutableStateOf(RootType.NONE) }
    var checkingRootType by remember { mutableStateOf(true) }
    var currentPage by remember { mutableStateOf(HelperPage.MAIN) }
    var isRooting by remember { mutableStateOf(false) }
    val rootLogs = remember { mutableStateListOf<String>() }
    var pairAfterNotificationPermission by remember { mutableStateOf(false) }
    var notificationsAllowed by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }

    BackHandler(enabled = currentPage != HelperPage.MAIN) {
        currentPage = HelperPage.MAIN
    }

    fun refreshAppRegistrations() {
        scope.launch {
            trollDroidVersion = withContext(Dispatchers.IO) { readTrollDroidVersion(context) }
            operationMessage = "Android package information refreshed."
        }
    }

    fun startMonitor() {
        ContextCompat.startForegroundService(
            context,
            Intent(context, HelperAdbMonitorService::class.java).setAction(HelperAdbMonitorService.ACTION_START)
        )
    }

    fun startPairing() {
        HelperAdbMonitorService.stopForPairing(context)
        ContextCompat.startForegroundService(
            context,
            Intent(context, HelperAdbPairingService::class.java).setAction(HelperAdbPairingService.ACTION_START)
        )
        onOpenDeveloperOptions()
    }

    val apkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                installing = true
                operationMessage = null
                try {
                    val apk = withContext(Dispatchers.IO) { stageSelectedApk(context, uri) }
                    val packageName = withContext(Dispatchers.IO) { readArchivePackage(context, apk) }
                    check(packageName == TROLLDROID_PACKAGE) {
                        "Selected APK is for ${packageName ?: "an unknown package"}, not TrollDroid."
                    }

                    val connected = withContext(Dispatchers.IO) { HelperClient.connect(context) }
                    if (connected) {
                        val result = withContext(Dispatchers.IO) { HelperClient.installApk(apk) }
                        check(result.isSuccess) {
                            result.stderr.ifBlank { result.stdout }.ifBlank { "Helper install command failed (${result.exitCode})." }
                        }
                        trollDroidVersion = withContext(Dispatchers.IO) { readTrollDroidVersion(context) }
                        operationMessage = "TrollDroid installed through the Helper server."
                    } else {
                        operationMessage = "Helper server is not connected. Pair with Wireless Debugging and try again."
                    }
                } catch (error: Exception) {
                    operationMessage = error.message ?: "Could not install TrollDroid."
                } finally {
                    installing = false
                }
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsAllowed = granted
        if (granted && pairAfterNotificationPermission) {
            pairAfterNotificationPermission = false
            startPairing()
        } else if (granted && hasPairingKey()) {
            startMonitor()
        } else {
            pairAfterNotificationPermission = false
        }
    }

    fun openTemporaryRoot() {
        currentPage = HelperPage.TEMPORARY_ROOT
        checkingRootType = true
        scope.launch {
            try {
                rootType = detectRootType()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                rootType = RootType.NONE
            } finally {
                checkingRootType = false
            }
        }
    }

    fun startTemporaryRoot() {
        if (isRooting || !temporaryRootProvider.isAvailable) return
        isRooting = true
        rootLogs.clear()
        scope.launch {
            rootLogs += "Starting ${selectedRootProvider.title}..."
            val output = Channel<String>(Channel.UNLIMITED)
            val logJob = launch {
                for (message in output) rootLogs += message
            }
            try {
                val acquired = temporaryRootProvider.requestTemporaryRoot { message ->
                    output.trySend(message)
                }
                output.close()
                logJob.join()
                if (acquired) {
                    rootType = RootType.TEMPORARY
                    rootLogs += "Temporary root was issued."
                } else {
                    rootLogs += "Temporary root was not issued."
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                rootLogs += "Rooting failed: ${error.message ?: error.javaClass.simpleName}"
            } finally {
                output.close()
                isRooting = false
            }
        }
    }

    fun uninstallTrollDroid() {
        showUninstallTrollDroidDialog = false
        scope.launch {
            operationMessage = null
            try {
                val helperUid = withContext(Dispatchers.IO) {
                    if (HelperClient.connect(context)) HelperClient.getUid() else -1
                }
                if (helperUid == 2000) {
                    val result = withContext(Dispatchers.IO) {
                        HelperClient.execShell("pm uninstall --user current $TROLLDROID_PACKAGE")
                    }
                    if (result.isSuccess) {
                        trollDroidVersion = null
                        return@launch
                    }
                    operationMessage = "UID 2000 uninstall failed: ${result.stderr.ifBlank { result.stdout }}"
                }

                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:$TROLLDROID_PACKAGE")
                    )
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                operationMessage = error.message ?: "Could not uninstall TrollDroid."
            }
        }
    }

    LaunchedEffect(Unit) {
        scope.launch {
            checkingRootType = true
            try {
                rootType = detectRootType()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                rootType = RootType.NONE
            } finally {
                checkingRootType = false
            }
        }
        if (Build.VERSION.SDK_INT >= 33 && !notificationsAllowed) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (hasPairingKey()) {
            startMonitor()
        }
    }

    DisposableEffect(lifecycleOwner, preferences) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                trollDroidVersion = readTrollDroidVersion(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(currentPage.title) },
                navigationIcon = {
                    if (currentPage != HelperPage.MAIN) {
                        IconButton(onClick = { currentPage = HelperPage.MAIN }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        AnimatedContent(
            targetState = currentPage,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val goingBack = targetState == HelperPage.MAIN
                (slideInHorizontally(
                    animationSpec = tween(260),
                    initialOffsetX = { width -> if (goingBack) -width else width }
                ) + fadeIn(animationSpec = tween(220))) togetherWith
                        (slideOutHorizontally(
                            animationSpec = tween(260),
                            targetOffsetX = { width -> if (goingBack) width else -width }
                        ) + fadeOut(animationSpec = tween(180)))
            },
            label = "helper_page_transition"
        ) { page ->
            when (page) {
                HelperPage.MAIN -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = innerPadding.calculateTopPadding() + 8.dp,
                        bottom = innerPadding.calculateBottomPadding() + 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item { SectionTitle("INFO") }
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                            Column {
                                ListItem(
                                    headlineContent = { Text("TrollDroid") },
                                    trailingContent = {
                                        Text(
                                            trollDroidVersion ?: "Not Installed",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                ListItem(
                                    headlineContent = { Text("Root Type") },
                                    trailingContent = {
                                        Text(
                                            if (checkingRootType) "Checking..." else rootType.label,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                                )
                            }
                        }
                    }
                    item {
                        if (trollDroidVersion == null) {
                            TextButton(
                                onClick = { apkPicker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream")) },
                                enabled = !installing,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (installing) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                else Text("Install TrollDroid")
                            }
                        } else {
                            Column {
                                TextButton(onClick = ::refreshAppRegistrations, modifier = Modifier.fillMaxWidth()) {
                                    Text("Refresh App Registrations")
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                TextButton(
                                    onClick = { showUninstallTrollDroidDialog = true },
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Uninstall TrollDroid")
                                }
                            }
                        }
                    }
                    operationMessage?.let { message ->
                        item { Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    item { SectionTitle("ACCESS") }
                    item {
                        Button(onClick = { currentPage = HelperPage.ADB_LOOPBACK }, modifier = Modifier.fillMaxWidth()) {
                            Text("ADB LoopBack")
                        }
                    }
                    item {
                        OutlinedButton(onClick = ::openTemporaryRoot, modifier = Modifier.fillMaxWidth()) {
                            Text("Temporary Root")
                        }
                    }
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "Powered by diabl0w DFRoot, Haoyu-UT Sesame (GhostLock) & ADB Shell Bootstrap",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "© 2026 QuestionBlock64",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                HelperPage.ADB_LOOPBACK -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        ListItem(
                            headlineContent = { Text("Server status") },
                            supportingContent = {
                                Text(if (running) "Connected as UID 2000" else status)
                            },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                        )
                    }
                    Text(
                        "Connect your phone to itself to get Shell (UID 2000) entitlements via Wireless Debugging" +
                                if (isSamsungDevice) ", make sure Auto Blocker is disabled for Wireless Debugging to be on." else ".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (hasPairingKey() || running) {
                        Button(onClick = ::startMonitor, modifier = Modifier.fillMaxWidth()) {
                            Text("Start or reconnect")
                        }
                    } else {
                        Button(
                            onClick = {
                                if (notificationsAllowed) startPairing()
                                else {
                                    pairAfterNotificationPermission = true
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Pair") }
                    }
                }

                HelperPage.TEMPORARY_ROOT -> {
                    val rootLogState = rememberLazyListState()
                    LaunchedEffect(rootLogs.size) {
                        if (rootLogs.isNotEmpty()) rootLogState.animateScrollToItem(rootLogs.lastIndex)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    selectedRootProvider.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                        Button(
                            onClick = ::startTemporaryRoot,
                            enabled = !isRooting && temporaryRootProvider.isAvailable,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(if (isRooting) "Exploiting..." else "Root")
                                if (isRooting) {
                                    Spacer(Modifier.weight(1f))
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                }
                            }
                        }
                        if (!temporaryRootProvider.isAvailable) {
                            Text(
                                "Selected for: ${selectedRootProvider.selectionReason}. Device compatibility is unverified. Provider integration is unavailable in this build.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        SectionTitle("ROOT LOG")
                        Card(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                        ) {
                            LazyColumn(
                                state = rootLogState,
                                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (rootLogs.isEmpty()) {
                                    item { Text("Root activity will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                } else {
                                    items(rootLogs) { line ->
                                        Text(line, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        Text(
                            text = buildAnnotatedString {
                                append("Powered by ")
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                    append("CVE-2026-43284 & CVE-2026-43499")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showUninstallTrollDroidDialog) {
        AlertDialog(
            onDismissRequest = { showUninstallTrollDroidDialog = false },
            title = { Text("Uninstall TrollDroid?") },
            text = { Text("This will remove TrollDroid from the system. Apps installed with it may misbehave.") },
            confirmButton = {
                TextButton(onClick = ::uninstallTrollDroid) { Text("Uninstall") }
            },
            dismissButton = {
                TextButton(onClick = { showUninstallTrollDroidDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp)
    )
}

@Suppress("DEPRECATION")
private fun readTrollDroidVersion(context: Context): String? = try {
    val info: PackageInfo = context.packageManager.getPackageInfo(TROLLDROID_PACKAGE, 0)
    info.versionName?.let { "Installed, $it" } ?: "Installed"
} catch (_: PackageManager.NameNotFoundException) {
    null
}

private suspend fun detectPermanentRoot(): Boolean = withContext(Dispatchers.IO) {
    if (android.os.Process.myUid() == 0) return@withContext true
    val process = try {
        ProcessBuilder("su", "-c", "id -u").redirectErrorStream(true).start()
    } catch (_: Exception) {
        return@withContext false
    }
    try {
        if (!process.waitFor(4, TimeUnit.SECONDS)) return@withContext false
        val output = process.inputStream.bufferedReader().use { it.readText() }
        process.exitValue() == 0 && output.lineSequence().any { it.trim() == "0" }
    } finally {
        if (process.isAlive) process.destroyForcibly()
    }
}

private suspend fun stageSelectedApk(context: Context, uri: Uri): File = withContext(Dispatchers.IO) {
    val folder = File(context.cacheDir, "imports")
    check(folder.isDirectory || folder.mkdirs()) { "Could not prepare APK cache." }
    val file = File(folder, "selected-trolldroid.apk")
    val source = context.contentResolver.openInputStream(uri) ?: error("Could not read selected APK.")
    source.use { input -> file.outputStream().use { output -> input.copyTo(output) } }
    check(file.isFile && file.length() > 0L) { "Selected APK is empty." }
    file
}

@Suppress("DEPRECATION")
private fun readArchivePackage(context: Context, file: File): String? =
    context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)?.packageName