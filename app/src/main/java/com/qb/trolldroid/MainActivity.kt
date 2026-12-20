package com.qb.trolldroid

import android.app.Activity
import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.qb.trolldroid.ui.theme.TrollDroidTheme
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SETTINGS_FILE = "trolldroid_settings"
private const val URL_SCHEME_ENABLED = "url_scheme_enabled"
private const val TRACKED_PACKAGES_KEY = "trolldroid_installed_packages"
private const val LOG_TAG = "TrollDroid"

private data class InstalledApp(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?
)

private enum class MainTab(val title: String) {
    Apps("Apps"),
    Settings("Settings")
}

class MainActivity : ComponentActivity() {
    private var incomingUrl by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applySystemBarStyle()
        incomingUrl = intent.installUrlIfEnabled()

        setContent {
            TrollDroidTheme {
                var showSplash by remember { mutableStateOf(true) }
                LaunchedEffect(Unit) {
                    kotlinx.coroutines.delay(1_350)
                    showSplash = false
                }
                AnimatedContent(
                    targetState = showSplash,
                    transitionSpec = {
                        (fadeIn(tween(220)) + scaleIn(initialScale = 0.985f, animationSpec = tween(220))) togetherWith
                            fadeOut(tween(180))
                    },
                    label = "launch-transition"
                ) { splash ->
                    if (splash) SplashScreen() else TrollDroidScreen(incomingUrl)
                }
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

@Composable
private fun SplashScreen() {
    Box(modifier = Modifier.fillMaxSize()) {
        Image(
            painter = painterResource(R.drawable.troll_splash),
            contentDescription = "TrollDroid splash image",
            modifier = Modifier.fillMaxSize(),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrollDroidScreen(initialUrl: String?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember(context) { context.getSharedPreferences(SETTINGS_FILE, Activity.MODE_PRIVATE) }

    var selectedTab by remember { mutableStateOf(MainTab.Apps) }
    var query by remember { mutableStateOf("") }
    var url by remember { mutableStateOf(initialUrl.orEmpty()) }
    var schemeEnabled by remember { mutableStateOf(prefs.getBoolean(URL_SCHEME_ENABLED, true)) }
    var trackedPackages by remember {
        mutableStateOf<Set<String>>(prefs.getStringSet(TRACKED_PACKAGES_KEY, null)?.toSet() ?: emptySet())
    }
    var menuExpanded by remember { mutableStateOf(false) }
    var showUrlDialog by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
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

    fun rememberTrollDroidInstall(packageName: String) {
        trackedPackages = trackedPackages + packageName
        prefs.edit().putStringSet(TRACKED_PACKAGES_KEY, trackedPackages).apply()
        log("Recorded TrollDroid-installed package $packageName.")
    }

    val installerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val packageName = pendingInstalledPackage
        pendingInstalledPackage = null
        if (result.resultCode == Activity.RESULT_OK && packageName != null) {
            rememberTrollDroidInstall(packageName)
        }
        log(if (result.resultCode == Activity.RESULT_OK) "Android installer finished." else "Android installer closed.")
        scope.launch { refreshInstalledApps() }
    }

    fun openInstaller(file: File) {
        try {
            pendingInstalledPackage = reviewDetails?.packageName
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                data = uri
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(Intent.EXTRA_RETURN_RESULT, true)
            }
            log("Opening Android installer for ${file.name}.")
            installerLauncher.launch(intent)
        } catch (error: Exception) {
            log("Could not open Android installer: ${error.message ?: "unknown error"}")
        }
    }

    val permissionSettingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        installerPermissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()
        val file = pendingInstall
        pendingInstall = null
        if (installerPermissionGranted) {
            file?.let(::openInstaller)
        } else if (file != null) {
            log("Install permission was not enabled. The APK is ready to open later.")
        }
    }

    fun requestInstall(file: File) {
        installerPermissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()
        if (!installerPermissionGranted) {
            pendingInstall = file
            log("Allow installs from TrollDroid in Android Settings to continue.")
            permissionSettingsLauncher.launch(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            )
        } else {
            openInstaller(file)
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
                    onOpenApp = { packageName ->
                        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
                        if (launchIntent != null) context.startActivity(launchIntent)
                    }
                )
                MainTab.Settings -> SettingsScreen(
                    schemeEnabled = schemeEnabled,
                    onSchemeEnabledChange = { enabled ->
                        schemeEnabled = enabled
                        prefs.edit().putBoolean(URL_SCHEME_ENABLED, enabled).apply()
                        log(if (enabled) "Install URL links enabled." else "Install URL links disabled.")
                    },
                    onManageInstallPermission = {
                        permissionSettingsLauncher.launch(
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        )
                    },
                    installPermissionGranted = installerPermissionGranted,
                    onRelaunch = {
                        context.startActivity(
                            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    },
                    onRefreshApps = { scope.launch { refreshInstalledApps() } },
                    onOpenAdvancedSettings = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                        )
                    },
                    onUninstall = {
                        context.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${context.packageName}")))
                    }
                )
            }
        }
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
}

@Composable
private fun AppsScreen(
    query: String,
    onQueryChange: (String) -> Unit,
    apps: List<InstalledApp>,
    loading: Boolean,
    downloading: Boolean,
    progress: Float,
    progressKnown: Boolean,
    onOpenApp: (String) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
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
                    Card(
                        modifier = Modifier.fillMaxWidth().animateContentSize(tween(180)).clickable { onOpenApp(app.packageName) },
                        colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceContainerLow)
                    ) {
                        ListItem(
                            headlineContent = { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(app.packageName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingContent = {
                                if (app.icon != null) {
                                    Image(app.icon, contentDescription = null, modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.medium))
                                } else {
                                    Icon(Icons.Default.Apps, contentDescription = null, modifier = Modifier.size(36.dp))
                                }
                            },
                            trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = "Open ${app.label}") },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                        )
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
    }

@Composable
private fun SettingsScreen(
    schemeEnabled: Boolean,
    onSchemeEnabledChange: (Boolean) -> Unit,
    onManageInstallPermission: () -> Unit,
    installPermissionGranted: Boolean,
    onRelaunch: () -> Unit,
    onRefreshApps: () -> Unit,
    onOpenAdvancedSettings: () -> Unit,
    onUninstall: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SettingsSectionTitle("SYSTEM") }
        item {
            SettingsGroup {
                SettingsRow(
                    title = "Relaunch",
                    description = "Relaunches your launcher and SystemUI.",
                    value = "",
                    icon = Icons.Default.Refresh,
                    onClick = onRelaunch
                )
                HorizontalDivider(color = DividerDefaults.color)
                SettingsRow(
                    title = "Rebuild icon cache",
                    description = "",
                    value = "",
                    icon = Icons.Default.Apps,
                    onClick = onRefreshApps
                )
            }
        }

        item { SettingsSectionTitle("INSTALLATION") }
        item {
            SettingsGroup {
                SettingsRow(
                    title = "Unknown app access",
                    description = "",
                    value = if (installPermissionGranted) "Allowed" else "Manage",
                    icon = Icons.Default.Settings,
                    onClick = onManageInstallPermission
                )
            }
        }

        item { SettingsSectionTitle("SIGNING") }
        item {
            SettingsGroup {
                SettingsRow(
                    title = "Signing tool",
                    description = "No signing tool is installed. Relaunch TrollDroid to install it.",
                    value = "Unavailable",
                    icon = Icons.Default.Lock
                )
            }
        }

        item { SettingsSectionTitle("SECURITY") }
        item {
            SettingsGroup {
                ListItem(
                    headlineContent = { Text("URL Scheme Enabled") },
                    leadingContent = { Icon(Icons.Default.Link, contentDescription = null) },
                    trailingContent = {
                        Switch(checked = schemeEnabled, onCheckedChange = onSchemeEnabledChange)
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

            val label = resolveInfo.loadLabel(packageManager)?.toString()?.trim().orEmpty().ifBlank { packageName }
            val icon = runCatching {
                resolveInfo.loadIcon(packageManager).toBitmap(96, 96).asImageBitmap()
            }.getOrNull()
            InstalledApp(packageName = packageName, label = label, icon = icon)
        }
        .distinctBy(InstalledApp::packageName)
        .sortedBy { it.label.lowercase(Locale.getDefault()) }
}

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
