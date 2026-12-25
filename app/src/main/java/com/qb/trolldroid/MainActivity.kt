package com.qb.trolldroid

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color as PlatformColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.datastore.preferences.preferencesDataStore
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.qb.trolldroid.ui.theme.TrollDroidTheme
import com.qb.trolldroid.shell.ShellExecutor
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect
import androidx.lifecycle.lifecycleScope

private val Context.pmsdDataStore by preferencesDataStore(name = "pmsd_state")

private const val SETTINGS_FILE = "trolldroid_settings"
private const val URL_SCHEME_ENABLED = "url_scheme_enabled"
private const val PENDING_RELAUNCH_KEY = "pending_launcher_refresh"
private const val TRACKED_PACKAGES_KEY = "trolldroid_installed_packages"
private const val HELPER_PACKAGE = "com.trolldroid.helper"
private const val HELPER_APK_ASSET = "trolldroid-helper.apk"
private const val LOG_TAG = "TrollDroid"

private data class InstalledApp(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
    val versionName: String,
    val versionCode: Long,
    val executionIdentity: String,
    val permissions: List<InstalledPermission>
)

private data class InstalledPermission(
    val name: String,
    val label: String,
    val granted: Boolean
)

private enum class MainTab(val title: String) {
    Apps("Apps"),
    Settings("Settings")
}

private object RelaunchQueueSession {
    private var initialized = false
    private var eligibleToRun = false
    private var wasBackgrounded = false

    fun initialize(pendingAtOpen: Boolean): Boolean {
        if (!initialized) {
            initialized = true
            eligibleToRun = pendingAtOpen
        }
        return eligibleToRun
    }

    fun onBackground() {
        wasBackgrounded = true
    }

    fun onForeground(hasPendingWork: Boolean): Boolean {
        if (wasBackgrounded) {
            if (hasPendingWork) eligibleToRun = true
            wasBackgrounded = false
        }
        return eligibleToRun
    }

    fun complete() {
        eligibleToRun = false
        wasBackgrounded = false
    }
}

class MainActivity : ComponentActivity() {
    private var incomingUrl by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applySystemBarStyle()
        incomingUrl = intent.installUrlIfEnabled()
        setContent {
            TrollDroidTheme {
                TrollDroidScreen(incomingUrl)
            }
        }
    }

    private fun applySystemBarStyle() {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                lightScrim = PlatformColor.TRANSPARENT,
                darkScrim = PlatformColor.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.auto(
                lightScrim = PlatformColor.TRANSPARENT,
                darkScrim = PlatformColor.TRANSPARENT
            )
        )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applySystemBarStyle()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingUrl = intent.installUrlIfEnabled()
    }

    private fun Intent.installUrlIfEnabled(): String? {
        val enabled = getSharedPreferences(SETTINGS_FILE, MODE_PRIVATE)
            .getBoolean(URL_SCHEME_ENABLED, true)
        if (!enabled || data?.scheme != "trolldroid" || data?.host != "install") return null
        return data?.getQueryParameter("url")?.takeIf(String::isNotBlank)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrollDroidScreen(initialUrl: String?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shellExecutor = remember(context) { ShellExecutor(context) }
    val helperConnected by shellExecutor.isConnected.collectAsState()
    var helperUid by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(shellExecutor, helperConnected) {
        helperUid = if (helperConnected) {
            runCatching { shellExecutor.getUid() }.getOrDefault(-1)
        } else {
            -1
        }
    }
    var helperInstalled by remember { mutableStateOf(isPackageInstalled(context, HELPER_PACKAGE)) }
    LaunchedEffect(shellExecutor, helperInstalled, helperConnected) {
        while (helperInstalled && !shellExecutor.isConnected.value) {
            shellExecutor.connect()
            if (helperInstalled && !shellExecutor.isConnected.value) kotlinx.coroutines.delay(2_000)
        }
    }
    val pmsdManager = remember(context, shellExecutor) {
        PmsdInstallManager(context.pmsdDataStore, shellExecutor, PmsdSigner(context))
    }
    var pmsdState by remember { mutableStateOf<PmsdInstallState>(PmsdInstallState.Ready) }
    var pmsdInstalled by remember { mutableStateOf(false) }
    var showAutoBlockerDialog by remember { mutableStateOf(false) }
    var installAfterAutoBlocker by remember { mutableStateOf<File?>(null) }
    var installAfterPmsd by remember { mutableStateOf<File?>(null) }
    LaunchedEffect(pmsdManager) { pmsdManager.state.collect { pmsdState = it } }
    LaunchedEffect(context) {
        pmsdInstalled = withContext(Dispatchers.IO) { PmsdSigner(context).isHealthy() }
    }
    val prefs = remember(context) { context.getSharedPreferences(SETTINGS_FILE, Activity.MODE_PRIVATE) }
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedTab by remember { mutableStateOf(MainTab.Apps) }
    var query by remember { mutableStateOf("") }
    var url by remember { mutableStateOf(initialUrl.orEmpty()) }
    var schemeEnabled by remember { mutableStateOf(prefs.getBoolean(URL_SCHEME_ENABLED, true)) }
    var pendingRelaunchWork by remember { mutableStateOf(prefs.getBoolean(PENDING_RELAUNCH_KEY, false)) }
    var queuedRefreshEligible by remember {
        mutableStateOf(RelaunchQueueSession.initialize(prefs.getBoolean(PENDING_RELAUNCH_KEY, false)))
    }
    var pendingSchemeChange by remember { mutableStateOf<Boolean?>(null) }
    var relaunchInProgress by remember { mutableStateOf(false) }
    var queuedRefreshAttempted by remember { mutableStateOf(false) }
    var trackedPackages by remember {
        mutableStateOf<Set<String>>(prefs.getStringSet(TRACKED_PACKAGES_KEY, null)?.toSet() ?: emptySet())
    }
    var menuExpanded by remember { mutableStateOf(false) }
    var showUrlDialog by remember { mutableStateOf(false) }
    var showTrollDroidUninstallDialog by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var installingApk by remember { mutableStateOf(false) }
    var installationFailure by remember { mutableStateOf<String?>(null) }
    var managementFailure by remember { mutableStateOf<String?>(null) }
    var uninstallingPackage by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0f) }
    var progressKnown by remember { mutableStateOf(false) }
    var installedApps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    var loadingInstalledApps by remember { mutableStateOf(true) }
    var reviewDetails by remember { mutableStateOf<ApkReviewDetails?>(null) }
    var showReviewDialog by remember { mutableStateOf(false) }
    var pendingInstall by remember { mutableStateOf<File?>(null) }
    var pendingInstalledPackage by remember { mutableStateOf<String?>(null) }
    var installerPermissionGranted by remember {
        mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls())
    }

    DisposableEffect(lifecycleOwner, pendingRelaunchWork) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> RelaunchQueueSession.onBackground()
                Lifecycle.Event.ON_START -> {
                    if (RelaunchQueueSession.onForeground(pendingRelaunchWork)) {
                        queuedRefreshEligible = true
                        queuedRefreshAttempted = false
                    }
                }
                Lifecycle.Event.ON_RESUME -> helperInstalled = isPackageInstalled(context, HELPER_PACKAGE)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun log(message: String) {
        Log.i(LOG_TAG, message)
    }

    suspend fun refreshInstalledApps() {
        loadingInstalledApps = true
        try {
            installedApps = loadLaunchableApps(context).filter { it.packageName in trackedPackages }
        } catch (error: Exception) {
            log("Could not load installed apps: ${error.message ?: "unknown error"}")
        } finally {
            loadingInstalledApps = false
        }
    }

    suspend fun performRelaunch(refreshLauncher: Boolean) {
        check(shellExecutor.connect()) {
            "Persistence Helper is not connected. Open it and choose Start or reconnect, then try again."
        }
        val uid = shellExecutor.getUid()
        check(uid == 2000) {
            if (uid < 0) "Could not verify Persistence Helper's UID. Reconnect and try again."
            else "Relaunch requires UID 2000; Persistence Helper is running as UID $uid."
        }

        if (refreshLauncher) {
            val launcherPackage = defaultHomePackage(context)
                ?: error("Android did not report a default Home app.")
            check(launcherPackage.matches(Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+"))) {
                "Android reported an invalid Home app package name."
            }

            val stopLauncher = shellExecutor.execShell("am force-stop --user current $launcherPackage")
            check(stopLauncher.isSuccess) {
                "Could not stop the Home app.\n\n${stopLauncher.stderr.ifBlank { stopLauncher.stdout }.ifBlank { "Command failed (${stopLauncher.exitCode})." }}"
            }
            val startLauncher = shellExecutor.execShell(
                "am start --user current -a android.intent.action.MAIN -c android.intent.category.HOME -p $launcherPackage"
            )
            check(startLauncher.isSuccess) {
                "Could not restart the Home app.\n\n${startLauncher.stderr.ifBlank { startLauncher.stdout }.ifBlank { "Command failed (${startLauncher.exitCode})." }}"
            }
            log("Restarted default Home app $launcherPackage to refresh its icon cache.")
        }

        val systemUi = shellExecutor.restartSystemUi()
        check(systemUi.isSuccess) {
            "Could not restart System UI.\n\n${systemUi.stderr.ifBlank { systemUi.stdout }.ifBlank { "Command failed (${systemUi.exitCode})." }}"
        }
        log("Requested a System UI restart through Persistence Helper.")
    }

    fun launchRelaunchAction(refreshLauncher: Boolean, onSuccess: (() -> Unit)? = null) {
        if (relaunchInProgress) return
        relaunchInProgress = true
        scope.launch {
            try {
                performRelaunch(refreshLauncher)
                pendingRelaunchWork = false
                prefs.edit().putBoolean(PENDING_RELAUNCH_KEY, false).apply()
                RelaunchQueueSession.complete()
                queuedRefreshEligible = false
                if (refreshLauncher) refreshInstalledApps()
                onSuccess?.invoke()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val detail = error.message ?: error.javaClass.simpleName
                managementFailure = "Could not relaunch.\n\n$detail"
                log("Relaunch failed: $detail")
            } finally {
                relaunchInProgress = false
            }
        }
    }

    fun applySchemeChange(enabled: Boolean, queueLauncherRefresh: Boolean) {
        schemeEnabled = enabled
        prefs.edit()
            .putBoolean(URL_SCHEME_ENABLED, enabled)
            .putBoolean(PENDING_RELAUNCH_KEY, queueLauncherRefresh)
            .apply()
        pendingRelaunchWork = queueLauncherRefresh
        log(if (enabled) "Install URL links enabled." else "Install URL links disabled.")
        if (queueLauncherRefresh) log("Launcher and System UI refresh queued for the next app opening.")
    }

    LaunchedEffect(pendingRelaunchWork, queuedRefreshEligible, helperUid) {
        if (!pendingRelaunchWork) {
            queuedRefreshAttempted = false
            RelaunchQueueSession.complete()
            queuedRefreshEligible = false
        } else if (!queuedRefreshEligible || helperUid != 2000) {
            queuedRefreshAttempted = false
        } else if (!queuedRefreshAttempted) {
            queuedRefreshAttempted = true
            log("Queued launcher and System UI refresh is ready; running it now.")
            launchRelaunchAction(refreshLauncher = true)
        }
    }

    fun rememberTrollDroidInstall(packageName: String) {
        trackedPackages = trackedPackages + packageName
        prefs.edit().putStringSet(TRACKED_PACKAGES_KEY, trackedPackages).apply()
        log("Recorded TrollDroid-installed package $packageName.")
    }

    fun uninstallApp(app: InstalledApp) {
        if (uninstallingPackage != null) return
        uninstallingPackage = app.packageName
        scope.launch {
            try {
                check(app.packageName.matches(Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+"))) {
                    "Invalid application package name."
                }
                check(shellExecutor.connect()) {
                    "Persistence Helper is not connected. Open it and choose Start or reconnect, then try again."
                }
                val uid = shellExecutor.getUid()
                check(uid == 2000) {
                    if (uid < 0) "Could not verify Persistence Helper's UID. Reconnect and try again."
                    else "Uninstall requires UID 2000; Persistence Helper is running as UID $uid."
                }
                val result = shellExecutor.execShell("pm uninstall --user current ${app.packageName}")
                check(result.isSuccess) {
                    result.stderr.ifBlank { result.stdout }.ifBlank { "Package Manager uninstall failed (${result.exitCode})." }
                }
                trackedPackages = trackedPackages - app.packageName
                prefs.edit().putStringSet(TRACKED_PACKAGES_KEY, trackedPackages).apply()
                log("Uninstalled ${app.packageName}: ${result.stdout.trim()}")
                refreshInstalledApps()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val detail = error.message ?: error.javaClass.simpleName
                managementFailure = "Could not uninstall ${app.label}.\n\n$detail"
                log("Could not uninstall ${app.packageName}: $detail")
            } finally {
                uninstallingPackage = null
            }
        }
    }

    val installerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val packageName = pendingInstalledPackage
        pendingInstalledPackage = null
        if (result.resultCode == Activity.RESULT_OK && packageName != null) {
            rememberTrollDroidInstall(packageName)
        }
        log(if (result.resultCode == Activity.RESULT_OK) "Android installer finished." else "Android installer closed.")
        helperInstalled = isPackageInstalled(context, HELPER_PACKAGE)
        scope.launch { refreshInstalledApps() }
    }

    fun launchSystemInstaller(file: File, packageName: String?) {
        pendingInstalledPackage = packageName
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            data = uri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(Intent.EXTRA_RETURN_RESULT, true)
        }
        log("Opening Android installer for ${file.name}.")
        installerLauncher.launch(intent)
    }

    val permissionSettingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        installerPermissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()
        val file = pendingInstall
        val packageName = pendingInstalledPackage
        pendingInstall = null
        if (installerPermissionGranted) {
            file?.let { launchSystemInstaller(it, packageName) }
        } else if (file != null) {
            log("Install permission was not enabled. The APK is ready to open later.")
        }
    }

    fun openInstaller(file: File) {
        scope.launch {
            installingApk = true
            installationFailure = null
            try {
                val signedFile = withContext(Dispatchers.IO) {
                    val output = File(File(context.cacheDir, "pmsd/signed"), file.nameWithoutExtension + "-signed.apk")
                    PmsdSigner(context).sign(file, output)
                    output
                }
                val packageName = reviewDetails?.packageName
                if (shellExecutor.connect()) {
                    val helperUid = shellExecutor.getUid()
                    if (helperUid != 2000) {
                        val detail = when (helperUid) {
                            0 -> "Persistence Helper is running as UID 0. This install requires UID 2000; root installation is disabled."
                            -1 -> "Could not verify the Persistence Helper server UID. Reconnect the Helper and try again."
                            else -> "Persistence Helper is running as UID $helperUid. This install requires UID 2000."
                        }
                        installationFailure = detail
                        log("APK install blocked: $detail")
                        return@launch
                    }
                    log("Streaming ${signedFile.name} to Persistence Helper for PackageInstaller session (UID 2000).")
                    val result = shellExecutor.installApk(signedFile)
                    if (result.isSuccess) {
                        packageName?.let(::rememberTrollDroidInstall)
                        log("Persistence Helper installed ${packageName ?: signedFile.name}. ${result.stdout.trim()}")
                        refreshInstalledApps()
                    } else {
                        val detail = listOf(result.stdout, result.stderr)
                            .filter(String::isNotBlank)
                            .joinToString("\n")
                            .ifBlank { "Package Manager returned no output." }
                        installationFailure = "Package Manager rejected the APK (exit ${result.exitCode}).\n\n${detail.take(1800)}"
                        log("Persistence Helper APK install failed (exit ${result.exitCode}): ${detail.take(1000)}")
                    }
                } else {
                    installationFailure = if (helperInstalled) {
                        "Persistence Helper is not connected. Open it, choose Start or reconnect, then try again."
                    } else {
                        "Persistence Helper is not installed. Install and pair it before using UID 2000 installation."
                    }
                    log(installationFailure!!)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val detail = error.message ?: error.javaClass.simpleName
                installationFailure = "Could not sign or install the APK.\n\n$detail"
                log("Could not sign or install APK: $detail")
            } finally {
                installingApk = false
            }
        }
    }

    fun installBundledHelper() {
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val directory = File(context.cacheDir, "embedded")
                    check(directory.isDirectory || directory.mkdirs()) { "Could not prepare Helper APK cache" }
                    File(directory, HELPER_APK_ASSET).also { output ->
                        context.assets.open(HELPER_APK_ASSET).use { input ->
                            output.outputStream().use { destination -> input.copyTo(destination) }
                        }
                    }
                }
                pendingInstalledPackage = null
                installerPermissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                    context.packageManager.canRequestPackageInstalls()
                if (!installerPermissionGranted) {
                    pendingInstall = file
                    permissionSettingsLauncher.launch(
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    )
                } else {
                    launchSystemInstaller(file, packageName = null)
                }
            } catch (error: Exception) {
                log("Could not prepare Persistence Helper: ${error.message ?: "unknown error"}")
            }
        }
    }

    fun readyInstall(file: File) {
        openInstaller(file)
    }

    fun initializePmsdThenInstall(file: File, samsungAcknowledged: Boolean) {
        installAfterPmsd = file
        scope.launch {
            pmsdManager.initializeIfNeeded(samsungAutoBlockerAcknowledged = samsungAcknowledged)
            pmsdInstalled = withContext(Dispatchers.IO) { PmsdSigner(context).isHealthy() }
            when (val state = pmsdManager.state.value) {
                PmsdInstallState.Ready, PmsdInstallState.Success -> {
                    installAfterPmsd = null
                    readyInstall(file)
                }
                is PmsdInstallState.Failed -> log("pmsd setup failed: ${state.reason}")
                else -> Unit
            }
        }
    }

    fun requestInstall(file: File) {
        if (Build.MANUFACTURER.equals("samsung", ignoreCase = true)) {
            installAfterAutoBlocker = file
            showAutoBlockerDialog = true
        } else {
            initializePmsdThenInstall(file, samsungAcknowledged = true)
        }
    }

    fun openHelperForPairing() {
        val intent = context.packageManager.getLaunchIntentForPackage("com.trolldroid.helper")
        if (intent != null) context.startActivity(intent)
        else log("Install Persistence Helper first.")
    }

    fun uninstallTrollDroid() {
        showTrollDroidUninstallDialog = false
        scope.launch {
            try {
                val helperUid = try {
                    if (shellExecutor.connect()) shellExecutor.getUid() else -1
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    -1
                }
                if (helperUid == 2000) {
                    val result = try {
                        shellExecutor.execShell("pm uninstall --user current ${context.packageName}")
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        log("UID 2000 TrollDroid uninstall failed: ${error.message ?: error.javaClass.simpleName}")
                        null
                    }
                    if (result?.isSuccess == true) {
                        log("TrollDroid uninstall requested through Persistence Helper.")
                        return@launch
                    }
                    if (result != null) {
                        log("UID 2000 TrollDroid uninstall failed: ${result.stderr.ifBlank { result.stdout }}")
                    }
                }

                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                managementFailure = "Could not open TrollDroid's uninstall screen.\n\n${error.message ?: error.javaClass.simpleName}"
            }
        }
    }

    suspend fun inspectAndReview(file: File) {
        reviewDetails = ApkInspector.inspect(context, file)
        showReviewDialog = true
    }

    fun downloadFromUrl(value: String) {
        val requestedUrl = value.trim()
        if (requestedUrl.isEmpty()) return
        showUrlDialog = false
        selectedTab = MainTab.Apps
        scope.launch {
            downloading = true
            progress = 0f
            progressKnown = false
            try {
                log("Starting download: $requestedUrl")
                val file = ApkDownloader(context.cacheDir).download(requestedUrl) { received, total ->
                    withContext(Dispatchers.Main) {
                        progressKnown = total != null && total > 0L
                        if (progressKnown) progress = (received.toFloat() / total!!.toFloat()).coerceIn(0f, 1f)
                    }
                }
                log("APK header verified. Reading package details…")
                inspectAndReview(file)
                log("Review details are ready for ${file.name}.")
            } catch (error: Exception) {
                log("APK preparation failed: ${error.message ?: "unknown error"}")
            } finally {
                downloading = false
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            log("File selection canceled.")
        } else {
            scope.launch {
                downloading = true
                try {
                    log("Reading selected APK…")
                    val file = stagePickedApk(context, uri)
                    log("APK header verified. Reading package details…")
                    inspectAndReview(file)
                    log("Review details are ready for ${file.name}.")
                } catch (error: Exception) {
                    log("APK preparation failed: ${error.message ?: "invalid APK"}")
                } finally {
                    downloading = false
                }
            }
        }
    }

    LaunchedEffect(initialUrl) {
        if (!initialUrl.isNullOrBlank()) {
            url = initialUrl
            log("Install link received. Review the URL before downloading.")
        }
    }

    LaunchedEffect(Unit) {
        refreshInstalledApps()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(selectedTab.title, style = MaterialTheme.typography.titleLarge) },
                actions = {
                    if (selectedTab == MainTab.Apps) {
                        Box {
                            IconButton(onClick = { menuExpanded = true }, enabled = !downloading) {
                                Icon(Icons.Default.Add, contentDescription = "Add APK")
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Install APK file") },
                                    leadingIcon = { Icon(Icons.Default.InsertDriveFile, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        filePicker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream"))
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Install from URL") },
                                    leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        showUrlDialog = true
                                    }
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        },
        bottomBar = { MainNavigationBar(selected = selectedTab, onSelect = { selectedTab = it }) }
    ) { innerPadding ->
        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = {
                val direction = if (targetState == MainTab.Settings) 1 else -1
                (slideInHorizontally(tween(260)) { width -> direction * width } + fadeIn(tween(180))) togetherWith
                    (slideOutHorizontally(tween(260)) { width -> -direction * width } + fadeOut(tween(180)))
            },
            label = "main-tabs",
            modifier = Modifier.padding(innerPadding).fillMaxSize()
        ) { tab ->
            when (tab) {
                MainTab.Apps -> AppsScreen(
                    query = query,
                    onQueryChange = { query = it },
                    apps = installedApps,
                    loading = loadingInstalledApps,
                    downloading = downloading,
                    progress = progress,
                    progressKnown = progressKnown,
                    uninstallingPackage = uninstallingPackage,
                    onUninstall = ::uninstallApp
                )
                MainTab.Settings -> SettingsScreen(
                    pmsdInstalled = pmsdInstalled,
                    helperInstalled = helperInstalled,
                    helperConnected = helperConnected,
                    relaunchPermissionAvailable = helperUid == 2000,
                    relaunchPermissionKnown = helperUid != null,
                    relaunching = relaunchInProgress,
                    relaunchPending = pendingRelaunchWork,
                    onInstallHelper = ::installBundledHelper,
                    onUninstallHelper = {
                        try {
                            context.startActivity(
                                Intent(Intent.ACTION_DELETE, Uri.parse("package:$HELPER_PACKAGE"))
                            )
                        } catch (error: Exception) {
                            managementFailure = "Could not uninstall Persistence Helper.\n\n${error.message ?: error.javaClass.simpleName}"
                        }
                    },
                    schemeEnabled = schemeEnabled,
                    onSchemeEnabledChange = { enabled -> pendingSchemeChange = enabled },
                    onManageInstallPermission = {
                        permissionSettingsLauncher.launch(
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        )
                    },
                    installPermissionGranted = installerPermissionGranted,
                    onRelaunch = { launchRelaunchAction(refreshLauncher = pendingRelaunchWork) },
                    onRebuildIconCache = { launchRelaunchAction(refreshLauncher = true) },
                    onOpenAdvancedSettings = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                        )
                    },
                    onUninstall = { showTrollDroidUninstallDialog = true }
                )
            }
        }
    }

    if (showTrollDroidUninstallDialog) {
        AlertDialog(
            onDismissRequest = { showTrollDroidUninstallDialog = false },
            title = { Text("Uninstall TrollDroid?") },
            text = { Text("This removes TrollDroid for the current Android user.") },
            confirmButton = {
                TextButton(onClick = ::uninstallTrollDroid) { Text("Uninstall") }
            },
            dismissButton = {
                TextButton(onClick = { showTrollDroidUninstallDialog = false }) { Text("Cancel") }
            }
        )
    }

    pendingSchemeChange?.let { enabled ->
        AlertDialog(
            onDismissRequest = { pendingSchemeChange = null },
            title = { Text("Apply URL scheme change") },
            text = {
                Text("Restart the Home app and System UI now, or queue that refresh for the next Relaunch?")
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingSchemeChange = null
                    launchRelaunchAction(refreshLauncher = true) {
                        applySchemeChange(enabled, queueLauncherRefresh = false)
                    }
                }) { Text("Now") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        pendingSchemeChange = null
                        applySchemeChange(enabled, queueLauncherRefresh = true)
                    }) { Text("Later") }
                    TextButton(onClick = { pendingSchemeChange = null }) { Text("Cancel") }
                }
            }
        )
    }

    if (showUrlDialog) {
        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            title = { Text("Install from URL") },
            text = {
                Column {
                    Text("Enter a direct link to an APK file.", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        singleLine = true,
                        label = { Text("APK URL") },
                        placeholder = { Text("https://example.com/app.apk") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Android will show its own confirmation before installation.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = { downloadFromUrl(url) }, enabled = url.isNotBlank()) { Text("Download") }
            },
            dismissButton = { TextButton(onClick = { showUrlDialog = false }) { Text("Cancel") } }
        )
    }

    if (showReviewDialog && reviewDetails != null) {
        ApkReviewDialog(
            details = reviewDetails!!,
            onCancel = {
                showReviewDialog = false
                log("Install review canceled.")
            },
            onInstall = {
                val details = reviewDetails!!
                showReviewDialog = false
                log("Install review accepted for ${details.packageName}.")
                requestInstall(details.file)
            }
        )
    }

    if (showAutoBlockerDialog) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Samsung Auto Blocker") },
            text = {
                Text(
                    "Disable Auto Blocker before installing this APK. Maximum Restrictions can turn it back on, so check it for each installation."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showAutoBlockerDialog = false
                    installAfterAutoBlocker?.let { initializePmsdThenInstall(it, samsungAcknowledged = true) }
                    installAfterAutoBlocker = null
                }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { SamsungPreFlightHelper.openSecuritySettings(context) }) { Text("Open Settings") }
            }
        )
    }

    if (pmsdState is PmsdInstallState.Installing) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Installing pmsd") },
            text = {
                Column {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text((pmsdState as PmsdInstallState.Installing).step)
                }
            },
            confirmButton = {}
        )
    }

    if (installingApk) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Installing APK") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(12.dp))
                    Text("Signing and installing through Persistence Helper.")
                }
            },
            confirmButton = {}
        )
    }

    installationFailure?.let { failure ->
        AlertDialog(
            onDismissRequest = { installationFailure = null },
            title = { Text("Installation failed") },
            text = { Text(failure) },
            confirmButton = {
                TextButton(onClick = { installationFailure = null }) { Text("OK") }
            }
        )
    }

    managementFailure?.let { failure ->
        AlertDialog(
            onDismissRequest = { managementFailure = null },
            title = { Text("Action failed") },
            text = { Text(failure) },
            confirmButton = { TextButton(onClick = { managementFailure = null }) { Text("OK") } }
        )
    }

    if (pmsdState is PmsdInstallState.Failed && installAfterPmsd != null) {
        val failedState = pmsdState as PmsdInstallState.Failed
        AlertDialog(
            onDismissRequest = {},
            title = { Text("pmsd setup failed") },
            text = {
                Text(
                    "${failedState.reason}. Make sure Persistence Helper is installed, open it once to pair Wireless Debugging, then retry."
                )
            },
            confirmButton = {
                Button(onClick = {
                    installAfterPmsd?.let { initializePmsdThenInstall(it, samsungAcknowledged = true) }
                }) { Text("Retry") }
            },
            dismissButton = { TextButton(onClick = ::openHelperForPairing) { Text("Open Helper") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppsScreen(
    query: String,
    onQueryChange: (String) -> Unit,
    apps: List<InstalledApp>,
    loading: Boolean,
    downloading: Boolean,
    progress: Float,
    progressKnown: Boolean,
    uninstallingPackage: String?,
    onUninstall: (InstalledApp) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    var selectedApp by remember { mutableStateOf<InstalledApp?>(null) }
    var detailsApp by remember { mutableStateOf<InstalledApp?>(null) }
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            singleLine = true,
            placeholder = { Text("Search installed apps") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = if (query.isNotEmpty()) {
                { IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Default.Close, contentDescription = "Clear search") } }
            } else null,
            shape = MaterialTheme.shapes.extraLarge
        )

        AnimatedVisibility(
            visible = downloading,
            enter = fadeIn(tween(180)) + expandVertically(tween(180)),
            exit = fadeOut(tween(140)) + shrinkVertically(tween(140))
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text("Preparing APK…", style = MaterialTheme.typography.labelMedium, color = colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                if (progressKnown) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        val visibleApps = apps.filter {
            it.label.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true)
        }
        when {
            loading && apps.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            visibleApps.isNotEmpty() -> LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(visibleApps, key = { it.packageName }) { app ->
                    val dismissState = rememberSwipeToDismissBoxState(
                        confirmValueChange = { value ->
                            if (value == SwipeToDismissBoxValue.EndToStart) onUninstall(app)
                            false
                        }
                    )
                    SwipeToDismissBox(
                        state = dismissState,
                        modifier = Modifier.fillMaxWidth(),
                        enableDismissFromStartToEnd = false,
                        backgroundContent = {
                            Box(
                                Modifier.fillMaxSize()
                                    .clip(MaterialTheme.shapes.extraLarge)
                                    .background(colorScheme.errorContainer)
                                    .padding(horizontal = 20.dp),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Uninstall ${app.label}",
                                    tint = colorScheme.onErrorContainer
                                )
                            }
                        }
                    ) {
                        Card(
                            modifier = Modifier.fillMaxWidth().animateContentSize(tween(180)).clickable {
                                if (uninstallingPackage == null) selectedApp = app
                            },
                            colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceContainerLow)
                        ) {
                            ListItem(
                                headlineContent = { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingContent = {
                                    if (app.icon != null) {
                                        Image(app.icon, contentDescription = null, modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.medium))
                                    } else {
                                        Icon(Icons.Default.Apps, contentDescription = null, modifier = Modifier.size(36.dp))
                                    }
                                },
                                trailingContent = {
                                    if (uninstallingPackage == app.packageName) {
                                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Default.ChevronRight, contentDescription = "Manage ${app.label}")
                                    }
                                },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                            )
                        }
                    }
                }
            }
            query.isNotBlank() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No matching apps", color = colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                }
            }
        }

    selectedApp?.let { app ->
        ModalBottomSheet(onDismissRequest = { selectedApp = null }) {
            Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                ListItem(
                    headlineContent = { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingContent = {
                        if (app.icon != null) {
                            Image(app.icon, contentDescription = null, modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.medium))
                        } else {
                            Icon(Icons.Default.Apps, contentDescription = null, modifier = Modifier.size(36.dp))
                        }
                    }
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("Show Details") },
                    leadingContent = { Icon(Icons.Default.Info, contentDescription = null) },
                    modifier = Modifier.clickable {
                        detailsApp = app
                        selectedApp = null
                    }
                )
                ListItem(
                    headlineContent = { Text("Uninstall App", color = colorScheme.error) },
                    leadingContent = { Icon(Icons.Default.Delete, contentDescription = null, tint = colorScheme.error) },
                    modifier = Modifier.clickable {
                        selectedApp = null
                        onUninstall(app)
                    }
                )
            }
        }
    }

    detailsApp?.let { app ->
        AlertDialog(
            onDismissRequest = { detailsApp = null },
            title = { Text(app.label) },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AppDetailLine("Bundle ID", app.packageName)
                    AppDetailLine("Version", "${app.versionName} (${app.versionCode})")
                    AppDetailLine("Sandboxing / execution identity", app.executionIdentity)
                    Text(
                        "Whether this app obtains or uses root depends on runtime behavior and the device's root provider; APK metadata alone can't determine that.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant
                    )
                    Text("Permissions & capabilities", style = MaterialTheme.typography.titleSmall)
                    if (app.permissions.isEmpty()) {
                        Text("No permissions declared.", color = colorScheme.onSurfaceVariant)
                    } else {
                        app.permissions.forEach { permission ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "${permission.label} · ${if (permission.granted) "Granted" else "Not granted"}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(permission.name, style = MaterialTheme.typography.labelSmall, color = colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { detailsApp = null }) { Text("Close") } }
        )
    }
    }

@Composable
private fun AppDetailLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SettingsScreen(
    pmsdInstalled: Boolean,
    helperInstalled: Boolean,
    helperConnected: Boolean,
    relaunchPermissionAvailable: Boolean,
    relaunchPermissionKnown: Boolean,
    relaunching: Boolean,
    relaunchPending: Boolean,
    onInstallHelper: () -> Unit,
    onUninstallHelper: () -> Unit,
    schemeEnabled: Boolean,
    onSchemeEnabledChange: (Boolean) -> Unit,
    onManageInstallPermission: () -> Unit,
    installPermissionGranted: Boolean,
    onRelaunch: () -> Unit,
    onRebuildIconCache: () -> Unit,
    onOpenAdvancedSettings: () -> Unit,
    onUninstall: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SettingsSectionTitle("UTILITIES") }
        item {
            SettingsGroup {
                SettingsRow(
                    title = "Relaunch",
                    description = "",
                    value = when {
                        relaunching -> "Working…"
                        relaunchPending && relaunchPermissionKnown && !relaunchPermissionAvailable -> "Refresh queued"
                        else -> ""
                    },
                    icon = Icons.Default.Refresh,
                    onClick = onRelaunch
                )
                HorizontalDivider(color = DividerDefaults.color)
                SettingsRow(
                    title = "Rebuild icon cache",
                    description = "",
                    value = "",
                    icon = Icons.Default.Apps,
                    onClick = onRebuildIconCache
                )
            }
        }
        item {
            Text(
                "If an app does not immediately appear after installation, relaunch here and it should appear afterwards.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }

        item { SettingsSectionTitle("SIGNING") }
        item {
            SettingsGroup {
                SettingsRow(
                    title = "Signing tool",
                    description = if (pmsdInstalled) "pmsd: Installed [v ${PmsdSigner.VERSION}]" else "pmsd: Not installed. It will initialize before the first APK install.",
                    value = "",
                    icon = Icons.Default.Lock
                )
            }
        }

        item {
            Text(
                if (pmsdInstalled) {
                    "pmsd is installed and allows TrollDroid to install raw, modded, or unverified APK files."
                } else {
                    "pmsd is not installed, restart TrollDroid to install it."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }

        item { SettingsSectionTitle("INSTALLATION & PERSISTENCE") }
        item {
            SettingsGroup {
                SettingsRow(
                    title = if (helperInstalled) "Persistence Helper" else "Install Persistence Helper",
                    value = if (helperInstalled) {
                        if (helperConnected) "Connected" else "Not Connected"
                    } else "",
                    icon = Icons.Default.Settings,
                    showIcon = !helperInstalled,
                    onClick = if (helperInstalled) null else onInstallHelper
                )
                HorizontalDivider(color = DividerDefaults.color)
                SettingsRow(
                    title = "Unknown app access",
                    description = "",
                    value = if (installPermissionGranted) "Allowed" else "Manage",
                    icon = Icons.Default.Settings,
                    onClick = onManageInstallPermission
                )
                if (helperInstalled) {
                    HorizontalDivider(color = DividerDefaults.color)
                    SettingsRow(
                        title = "Uninstall Persistence Helper",
                        showIcon = false,
                        centered = true,
                        titleColor = MaterialTheme.colorScheme.error,
                        onClick = onUninstallHelper
                    )
                }
            }
        }

        item { SettingsSectionTitle("SECURITY") }
        item {
            SettingsGroup {
                ListItem(
                    headlineContent = { Text("URL Scheme Enabled") },
                    leadingContent = { Icon(Icons.Default.Link, contentDescription = null) },
                    trailingContent = {
                        Switch(
                            checked = schemeEnabled,
                            onCheckedChange = onSchemeEnabledChange,
                            enabled = !relaunching
                        )
                    }
                )
                HorizontalDivider(color = DividerDefaults.color)
                SettingsRow(
                    title = "Show Install Confirmation Alert",
                    description = "",
                    value = "Always Enabled",
                    icon = Icons.Default.Lock
                )
            }
        }
        item {
            Text(
                "When enabled, the URL scheme lets apps and websites trigger TrollDroid installations using trolldroid://install?url=<APK_URL>, while Android manages JIT automatically through its own built-in Android Runtime (ART).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }
        item {
            SettingsGroup {
                SettingsRow(
                    title = "Advanced",
                    description = "",
                    value = "",
                    icon = Icons.Default.Settings,
                    onClick = onOpenAdvancedSettings
                )
            }
        }
        item {
            SettingsGroup {
                SettingsRow(
                    title = "Uninstall TrollDroid",
                    description = "",
                    value = "",
                    showIcon = false,
                    centered = true,
                    titleColor = MaterialTheme.colorScheme.error,
                    onClick = onUninstall
                )
            }
        }

    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 0.dp)
    )
}

@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(content = content)
    }
}

@Composable
private fun SettingsRow(
    title: String,
    description: String = "",
    value: String = "",
    icon: ImageVector = Icons.Default.ChevronRight,
    showIcon: Boolean = true,
    centered: Boolean = false,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: (() -> Unit)? = null
) {
    ListItem(
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        headlineContent = {
            Text(
                title,
                color = titleColor,
                modifier = if (centered) Modifier.fillMaxWidth() else Modifier,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start
            )
        },
        supportingContent = if (description.isNotEmpty()) ({ Text(description) }) else null,
        leadingContent = if (showIcon && !centered) ({ Icon(icon, contentDescription = null) }) else null,
        trailingContent = {
            if (!centered) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (value.isNotEmpty()) {
                        Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (onClick != null) {
                        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
}

@Composable
private fun MainNavigationBar(selected: MainTab, onSelect: (MainTab) -> Unit) {
    NavigationBar {
        val navigationColors = NavigationBarItemDefaults.colors(
            selectedIconColor = Color(0xFF1683FF),
            selectedTextColor = Color(0xFF1683FF)
        )
        NavigationBarItem(
            selected = selected == MainTab.Apps,
            onClick = { onSelect(MainTab.Apps) },
            icon = { Icon(Icons.Default.Apps, contentDescription = null) },
            label = { Text("Apps") },
            colors = navigationColors
        )
        NavigationBarItem(
            selected = selected == MainTab.Settings,
            onClick = { onSelect(MainTab.Settings) },
            icon = { Icon(Icons.Default.Settings, contentDescription = null) },
            label = { Text("Settings") },
            colors = navigationColors
        )
    }
}

@Composable
private fun ApkReviewDialog(details: ApkReviewDetails, onCancel: () -> Unit, onInstall: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        icon = {
            if (details.icon != null) {
                Image(details.icon, contentDescription = null, modifier = Modifier.size(52.dp).clip(MaterialTheme.shapes.medium))
            } else {
                Icon(Icons.Default.InsertDriveFile, contentDescription = null, modifier = Modifier.size(40.dp))
            }
        },
        title = {
            Column {
                Text(details.appName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(details.file.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                ReviewSection(
                    title = "Metadata",
                    body = "Package: ${details.packageName}\nVersion: ${details.versionName} (${details.versionCode})\nSize: ${formatBytes(details.file.length())}"
                )
                ReviewSection(
                    title = "Android sandbox",
                    body = "Android runs this app in an isolated app sandbox. Access to protected features depends on permissions granted by Android."
                )
                ReviewSection(
                    title = "Android compatibility",
                    body = "Minimum API: ${details.minSdk ?: "Unknown"}\nTarget API: ${details.targetSdk ?: "Unknown"}"
                )
                val permissions = if (details.permissions.isEmpty()) {
                    "No permissions declared in the APK manifest."
                } else {
                    details.permissions.take(12).joinToString("\n") +
                        if (details.permissions.size > 12) "\n… and ${details.permissions.size - 12} more" else ""
                }
                ReviewSection("Requested permissions", permissions)
                Text("Android will show its own install confirmation next.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = onInstall) { Text("Install") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    )
}

@Composable
private fun ReviewSection(title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(3.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Suppress("DEPRECATION")
private suspend fun loadLaunchableApps(context: Context): List<InstalledApp> = withContext(Dispatchers.IO) {
    val packageManager = context.packageManager
    val launcherQuery = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

    packageManager.queryIntentActivities(launcherQuery, 0)
        .mapNotNull { resolveInfo ->
            val packageName = resolveInfo.activityInfo?.packageName ?: return@mapNotNull null
            val packageInfo = runCatching {
                packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
            }.getOrNull() ?: return@mapNotNull null
            val appInfo = packageInfo.applicationInfo ?: return@mapNotNull null

            val label = resolveInfo.loadLabel(packageManager)?.toString()?.trim().orEmpty().ifBlank { packageName }
            val icon = runCatching {
                resolveInfo.loadIcon(packageManager).toBitmap(96, 96).asImageBitmap()
            }.getOrNull()
            val permissions = packageInfo.requestedPermissions.orEmpty().distinct().map { permissionName ->
                val permissionLabel = runCatching {
                    packageManager.getPermissionInfo(permissionName, 0).loadLabel(packageManager).toString()
                }.getOrNull()?.takeIf(String::isNotBlank) ?: permissionName
                InstalledPermission(
                    name = permissionName,
                    label = permissionLabel,
                    granted = packageManager.checkPermission(permissionName, packageName) == PackageManager.PERMISSION_GRANTED
                )
            }
            InstalledApp(
                packageName = packageName,
                label = label,
                icon = icon,
                versionName = packageInfo.versionName ?: "Unknown",
                versionCode = packageInfo.longVersionCode,
                executionIdentity = when {
                    appInfo.uid == 0 -> "UID 0 (root)"
                    packageInfo.sharedUserId != null -> "Shared Android UID ${packageInfo.sharedUserId} (UID ${appInfo.uid})"
                    appInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 -> "System app UID ${appInfo.uid}"
                    else -> "Application UID ${appInfo.uid}"
                },
                permissions = permissions
            )
        }
        .distinctBy(InstalledApp::packageName)
        .sortedBy { it.label.lowercase(Locale.getDefault()) }
}

@Suppress("DEPRECATION")
private fun isPackageInstalled(context: Context, packageName: String): Boolean =
    runCatching { context.packageManager.getApplicationInfo(packageName, 0) }.isSuccess

private fun defaultHomePackage(context: Context): String? = runCatching {
    val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    context.packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        ?.activityInfo?.packageName
}.getOrNull()

private suspend fun stagePickedApk(context: android.content.Context, uri: Uri): File = withContext(Dispatchers.IO) {
    val directory = File(context.cacheDir, "downloads").apply { mkdirs() }
    val staged = File.createTempFile("selected-", ".part", directory)
    try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            staged.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Could not read the selected file")
        require(isApkZip(staged)) { "The selected file does not have an APK ZIP header" }
        val apk = File(directory, "selected-${System.currentTimeMillis()}.apk")
        check(staged.renameTo(apk)) { "Could not save selected APK" }
        apk
    } catch (error: Exception) {
        staged.delete()
        throw error
    }
}

private fun isApkZip(file: File): Boolean = file.inputStream().use { input ->
    val header = ByteArray(4)
    input.read(header) == 4 && header.contentEquals(byteArrayOf(0x50, 0x4b, 0x03, 0x04))
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024f)
    else -> "$bytes B"
}
