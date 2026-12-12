package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.firebase.ClickPresetRepository
import com.example.data.local.LocalThemeStore
import com.example.data.model.StarterPresets
import com.example.data.model.ThemeMode
import com.example.data.update.UpdateCheckResult
import com.example.ui.auth.attemptAutoSignIn
import com.example.ui.auth.isFirebaseAuthAvailable
import com.example.ui.auth.signOutUser
import com.example.ui.components.OnboardingOverlay
import com.example.ui.screens.PresetsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.screens.UpdateAvailableDialog
import com.example.ui.theme.LingdongTheme
import com.example.ui.viewmodel.ClickerViewModel
import com.example.ui.viewmodel.UiState
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private enum class AppTab(
    val titleRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    STUDIO(R.string.nav_studio, Icons.Rounded.TouchApp, Icons.Outlined.TouchApp, "nav_studio"),
    PRESETS(R.string.nav_presets, Icons.Rounded.Bookmarks, Icons.Outlined.Bookmarks, "nav_presets"),
    SETTINGS(R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val localThemeStore = remember(context) { LocalThemeStore(context.applicationContext) }
            val localThemeMode by localThemeStore.themeModeFlow.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)

            AppRoot(
                localThemeMode = localThemeMode,
                localThemeStore = localThemeStore
            )
        }
    }
}

@Composable
private fun AppRoot(
    localThemeMode: ThemeMode,
    localThemeStore: LocalThemeStore
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val firebaseReady = remember(context) { isFirebaseAuthAvailable(context) }
    var currentUser by remember {
        mutableStateOf(if (firebaseReady) Firebase.auth.currentUser else null)
    }

    DisposableEffect(firebaseReady) {
        if (!firebaseReady) {
            onDispose { }
        } else {
            val listener = FirebaseAuth.AuthStateListener { auth ->
                currentUser = auth.currentUser
            }
            Firebase.auth.addAuthStateListener(listener)
            onDispose { Firebase.auth.removeAuthStateListener(listener) }
        }
    }

    // Silent background auto-sign-in for returning users; never blocks guest access
    LaunchedEffect(firebaseReady) {
        if (firebaseReady) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = { currentUser = Firebase.auth.currentUser },
                onUnauthenticated = { /* Stay in guest/local mode seamlessly */ },
                scope = scope
            )
        }
    }

    val user = currentUser
    val sessionKey = user?.uid ?: "guest_local_session"
    key(sessionKey) {
        ClickerAppShell(
            currentUserId = user?.uid,
            userEmail = user?.email.orEmpty(),
            localThemeMode = localThemeMode,
            localThemeStore = localThemeStore,
            onAuthRefresh = {
                currentUser = if (firebaseReady) Firebase.auth.currentUser else null
            }
        )
    }
}

@Composable
private fun ClickerAppShell(
    currentUserId: String?,
    userEmail: String,
    localThemeMode: ThemeMode,
    localThemeStore: LocalThemeStore,
    onAuthRefresh: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val sessionKey = currentUserId ?: "guest_local_session"

    val viewModel: ClickerViewModel = viewModel(
        key = sessionKey,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val repo = if (!currentUserId.isNullOrBlank()) {
                    val databaseId = app.getString(R.string.firestore_database_id)
                    ClickPresetRepository(FirebaseFirestore.getInstance(databaseId))
                } else {
                    null
                }
                ClickerViewModel(
                    repository = repo,
                    localThemeStore = localThemeStore,
                    currentUserId = currentUserId
                )
            }
        }
    )

    val presetsState by viewModel.presetsState.collectAsStateWithLifecycle()
    val prefsState by viewModel.preferencesState.collectAsStateWithLifecycle()
    val activeConfig by viewModel.activeConfig.collectAsStateWithLifecycle()
    val engineState by viewModel.engineState.collectAsStateWithLifecycle()
    val isStealthHidden by viewModel.isStealthHidden.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val showOnboarding by viewModel.showOnboarding.collectAsStateWithLifecycle()
    val hasOverlayPermission by viewModel.hasOverlayPermission.collectAsStateWithLifecycle()
    val isAccessibilityEnabled by viewModel.isAccessibilityEnabled.collectAsStateWithLifecycle()
    val isOverlayRunning by viewModel.isOverlayRunning.collectAsStateWithLifecycle()
    val updateRepoSlug by viewModel.updateRepoSlug.collectAsStateWithLifecycle()
    val updateCheckResult by viewModel.updateCheckResult.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        viewModel.refreshSystemPermissions(context)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSystemPermissions(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val resolvedPrefs = (prefsState as? UiState.Success)?.data
        ?: StarterPresets.defaultPreferences(currentUserId ?: "local").copy(themeMode = localThemeMode.name)
    val effectiveThemeMode = (prefsState as? UiState.Success)?.data?.themeModeEnum ?: localThemeMode

    var currentTab by remember { mutableStateOf(AppTab.STUDIO) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeToast()
        }
    }

    // Back handling for secondary tabs & stealth mode
    BackHandler(enabled = currentTab != AppTab.STUDIO || isStealthHidden) {
        if (isStealthHidden) {
            viewModel.setStealthHidden(false)
        } else {
            currentTab = AppTab.STUDIO
        }
    }

    val savedPresetsList = (presetsState as? UiState.Success)?.data.orEmpty()

    LingdongTheme(themeMode = effectiveThemeMode) {
        Box(modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useNavigationRail = maxWidth >= 600.dp

                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    containerColor = MaterialTheme.colorScheme.background,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    bottomBar = {
                        if (!useNavigationRail) {
                            NavigationBar {
                                AppTab.entries.forEach { tab ->
                                    val selected = currentTab == tab
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { currentTab = tab },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.titleRes)
                                            )
                                        },
                                        label = { Text(stringResource(tab.titleRes)) },
                                        modifier = Modifier.testTag(tab.tag)
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (useNavigationRail) {
                            NavigationRail(modifier = Modifier.fillMaxHeight()) {
                                AppTab.entries.forEach { tab ->
                                    val selected = currentTab == tab
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { currentTab = tab },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.titleRes)
                                            )
                                        },
                                        label = { Text(stringResource(tab.titleRes)) },
                                        modifier = Modifier.testTag(tab.tag)
                                    )
                                }
                            }
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            when (currentTab) {
                                AppTab.STUDIO -> StudioScreen(
                                    activeConfig = activeConfig,
                                    engineState = engineState,
                                    isStealthHidden = isStealthHidden,
                                    preferences = resolvedPrefs,
                                    savedPresets = savedPresetsList,
                                    isSignedIn = viewModel.isSignedIn,
                                    hasOverlayPermission = hasOverlayPermission,
                                    isAccessibilityEnabled = isAccessibilityEnabled,
                                    isOverlayRunning = isOverlayRunning,
                                    onOpenOverlaySettings = { viewModel.openOverlaySettings(context) },
                                    onOpenAccessibilitySettings = { viewModel.openAccessibilitySettings(context) },
                                    onToggleDesktopOverlay = { viewModel.toggleDesktopOverlay(context) },
                                    onToggleRunning = viewModel::toggleClicking,
                                    onResetStats = viewModel::resetSandboxStats,
                                    onUpdateMode = viewModel::updateClickMode,
                                    onUpdateIntervalMs = viewModel::updateIntervalMs,
                                    onUpdateFrequencyCps = viewModel::updateFrequencyCps,
                                    onUpdatePressDurationMs = viewModel::updatePressDurationMs,
                                    onUpdateAntiDetect = viewModel::updateAntiDetect,
                                    onUpdateRandomOffsetPx = viewModel::updateRandomOffsetPx,
                                    onUpdateRandomJitterMs = viewModel::updateRandomJitterMs,
                                    onUpdateStopMode = viewModel::updateStopMode,
                                    onUpdateStopDurationSec = viewModel::updateStopDurationSec,
                                    onUpdateStopCount = viewModel::updateStopCount,
                                    onAddPoint = viewModel::addTargetPoint,
                                    onRemovePoint = viewModel::removeLastTargetPoint,
                                    onSetStealthHidden = viewModel::setStealthHidden,
                                    onSaveAsPreset = viewModel::saveActiveConfigAsPreset,
                                    onOpenGuide = viewModel::openOnboarding
                                )
                                AppTab.PRESETS -> PresetsScreen(
                                    presetsState = presetsState,
                                    activeConfig = activeConfig,
                                    isSignedIn = viewModel.isSignedIn,
                                    userEmail = userEmail,
                                    onApplyPreset = { preset ->
                                        viewModel.applyPreset(preset)
                                        currentTab = AppTab.STUDIO
                                    },
                                    onToggleFavorite = viewModel::toggleFavoritePreset,
                                    onDuplicatePreset = viewModel::duplicatePreset,
                                    onDeletePreset = viewModel::deletePreset,
                                    onSaveCurrentAsNew = viewModel::saveActiveConfigAsPreset,
                                    onExportAllJson = viewModel::exportAllPresetsJson,
                                    onExportSingleJson = viewModel::exportSinglePresetJson,
                                    onImportJson = viewModel::importPresetsFromJson,
                                    onRecordDiagnostic = viewModel::recordDiagnostic,
                                    onAuthSuccess = onAuthRefresh,
                                    onAuthError = viewModel::reportAuthError,
                                    onSyncLocalToCloud = viewModel::syncLocalPresetsToCloud
                                )
                                AppTab.SETTINGS -> SettingsScreen(
                                    preferences = resolvedPrefs,
                                    diagnostics = diagnostics,
                                    isSignedIn = viewModel.isSignedIn,
                                    userEmail = userEmail,
                                    updateRepoSlug = updateRepoSlug,
                                    updateCheckResult = updateCheckResult,
                                    onCheckForUpdates = { repo -> viewModel.checkForUpdates(repo) },
                                    onUpdateTheme = viewModel::updateThemeMode,
                                    onUpdateHaptic = viewModel::updateHapticFeedback,
                                    onUpdateSound = viewModel::updateSoundFeedback,
                                    onUpdatePanelOpacity = viewModel::updateFloatingPanelOpacity,
                                    onUpdateHideTargetsInStealth = viewModel::updateHideTargetsInStealth,
                                    onReplayGuide = {
                                        currentTab = AppTab.STUDIO
                                        viewModel.openOnboarding()
                                    },
                                    onBuildDiagnosticReport = viewModel::buildDiagnosticReport,
                                    onClearDiagnostics = viewModel::clearDiagnostics,
                                    onRestoreDefaults = viewModel::restoreAllDefaults,
                                    onAuthSuccess = onAuthRefresh,
                                    onAuthError = viewModel::reportAuthError,
                                    onSignOut = {
                                        viewModel.stopClicking()
                                        signOutUser(context, credentialManager, scope)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (showOnboarding) {
                OnboardingOverlay(
                    onFinish = viewModel::finishOnboarding
                )
            }

            val availableUpdate = updateCheckResult as? UpdateCheckResult.UpdateAvailable
            if (availableUpdate != null) {
                UpdateAvailableDialog(
                    result = availableUpdate,
                    onDismiss = viewModel::dismissUpdateDialog
                )
            }
        }
    }
}
