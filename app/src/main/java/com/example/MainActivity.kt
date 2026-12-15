package com.example

import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.configureAppCheck
import androidx.compose.ui.platform.LocalContext
import com.example.cloud.SyncStatusKind
import com.example.ui.components.AkmBottomNavBar
import com.example.ui.components.AkmTopAppBar
import com.example.ui.components.AppLockOverlay
import com.example.ui.components.AppNavTab
import com.example.ui.components.QuickActionsFab
import com.example.ui.screens.*
import com.example.ui.theme.AkMotorsTheme
import com.example.ui.theme.LocalGlassTheme
import com.example.ui.theme.ThemeColorHelper
import com.example.ui.theme.ThemesScreen
import com.example.viewmodel.GarageViewModel
import com.example.viewmodel.Screen

class MainActivity : FragmentActivity() {

    private val viewModel: GarageViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()

        setContent {
            val context = LocalContext.current
            val currentTheme by viewModel.themeMode.collectAsStateWithLifecycle()
            val themeConfig by viewModel.themeCustomConfig.collectAsStateWithLifecycle()
            val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
            val isAppLocked by viewModel.isAppLocked.collectAsStateWithLifecycle()
            val isBiometricEnabled by viewModel.isBiometricEnabled.collectAsStateWithLifecycle()
            val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
            val isSigningIn by viewModel.isSigningIn.collectAsStateWithLifecycle()
            val authError by viewModel.authError.collectAsStateWithLifecycle()
            val cloudSyncStatus by viewModel.cloudSyncStatus.collectAsStateWithLifecycle()
            val lifecycleOwner = LocalLifecycleOwner.current

            LaunchedEffect(currentUser?.uid) {
                if (currentUser == null) {
                    viewModel.attemptAutoSignIn(context)
                }
            }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_STOP -> viewModel.onAppBackgrounded()
                        Lifecycle.Event.ON_START -> viewModel.onAppForegrounded()
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            AkMotorsTheme(
                themeMode = currentTheme,
                customConfig = themeConfig
            ) {
                val glass = LocalGlassTheme.current
                val isDarkUi = glass.isDark
                val barTintArgb = if (themeConfig.tintSystemBars) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f).toArgb()
                } else {
                    android.graphics.Color.TRANSPARENT
                }

                DisposableEffect(isDarkUi, barTintArgb, themeConfig.tintSystemBars) {
                    val barStyle = if (themeConfig.tintSystemBars) {
                        if (ThemeColorHelper.isDarkColor(barTintArgb.toLong() and 0xFFFFFFFFL)) {
                            SystemBarStyle.dark(barTintArgb)
                        } else {
                            SystemBarStyle.light(barTintArgb, barTintArgb)
                        }
                    } else {
                        if (isDarkUi) {
                            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        } else {
                            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                        }
                    }
                    enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
                    onDispose {}
                }

                val signedInUser = currentUser
                if (signedInUser == null) {
                    AuthScreen(
                        isSigningIn = isSigningIn,
                        authError = authError,
                        onGoogleSignIn = { viewModel.signInWithGoogle(context) },
                        onDismissError = { viewModel.clearAuthError() }
                    )
                } else if (
                    cloudSyncStatus.status == SyncStatusKind.PENDING_APPROVAL ||
                    cloudSyncStatus.status == SyncStatusKind.DEVICE_REVOKED
                ) {
                    WorkspaceAccessGateScreen(
                        syncStatus = cloudSyncStatus,
                        onRetrySync = { viewModel.syncNow() },
                        onSignOut = { viewModel.signOut() }
                    )
                } else {
                    key(signedInUser.uid) {
                        // Back navigation handler
                        BackHandler(enabled = !isAppLocked && currentScreen !is Screen.Dashboard) {
                            viewModel.navigateBack()
                        }

                        // Determine active bottom tab
                        val selectedTab = when (currentScreen) {
                            is Screen.Dashboard -> AppNavTab.HOME
                            is Screen.VehicleList -> AppNavTab.VEHICLES
                            is Screen.PendingParts, is Screen.MultiCarPendingParts -> AppNavTab.PENDING_PARTS
                            is Screen.EstimatesList -> AppNavTab.ESTIMATES
                            is Screen.Settings, is Screen.Themes, is Screen.OemCatalogue, is Screen.PartsControl,
                            is Screen.Suppliers, is Screen.PurchaseOrders, is Screen.Expenses,
                            is Screen.Inventory, is Screen.RecentlyDeleted,
                            is Screen.HelpCenter -> AppNavTab.MORE
                            else -> AppNavTab.HOME
                        }

                        // Show bottom nav on top-level tabs
                        val showBottomNav = currentScreen is Screen.Dashboard ||
                                currentScreen is Screen.VehicleList ||
                                currentScreen is Screen.PendingParts ||
                                currentScreen is Screen.EstimatesList ||
                                currentScreen is Screen.Settings ||
                                currentScreen is Screen.PartsControl

                        val showTopBar = currentScreen is Screen.Dashboard

                        Box(modifier = Modifier.fillMaxSize()) {
                            Scaffold(
                                modifier = Modifier.fillMaxSize(),
                                containerColor = MaterialTheme.colorScheme.background,
                                topBar = {
                                    if (showTopBar) {
                                        AkmTopAppBar(
                                            currentTheme = currentTheme,
                                            cloudSyncStatus = cloudSyncStatus,
                                            onThemeChange = { viewModel.setThemeMode(it) },
                                            onSearchClick = { viewModel.navigateTo(Screen.VehicleList) },
                                            onHelpClick = { viewModel.navigateTo(Screen.HelpCenter) },
                                            onSyncBadgeClick = { viewModel.navigateTo(Screen.Settings) }
                                        )
                                    }
                                },
                                bottomBar = {
                                    if (showBottomNav) {
                                        AkmBottomNavBar(
                                            selectedTab = selectedTab,
                                            onTabSelected = { tab ->
                                                when (tab) {
                                                    AppNavTab.HOME -> viewModel.navigateToTab(Screen.Dashboard)
                                                    AppNavTab.VEHICLES -> viewModel.navigateToTab(Screen.VehicleList)
                                                    AppNavTab.PENDING_PARTS -> viewModel.navigateToTab(Screen.PendingParts)
                                                    AppNavTab.ESTIMATES -> viewModel.navigateToTab(Screen.EstimatesList)
                                                    AppNavTab.MORE -> viewModel.navigateToTab(Screen.Settings)
                                                }
                                            }
                                        )
                                    }
                                },
                                floatingActionButton = {
                                    if (currentScreen is Screen.Dashboard) {
                                        QuickActionsFab(
                                            onAddVehicle = { viewModel.navigateTo(Screen.AddEditVehicle()) },
                                            onCreateEstimate = { viewModel.navigateTo(Screen.EstimateBuilder()) },
                                            onReceiveParts = { viewModel.navigateTo(Screen.PendingParts) },
                                            onAddOemPart = { viewModel.navigateTo(Screen.OemCatalogue) },
                                            onAddExpense = { viewModel.navigateTo(Screen.Expenses) },
                                            onCreatePo = { viewModel.navigateTo(Screen.PurchaseOrders) }
                                        )
                                    }
                                }
                            ) { innerPadding ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(glass.backgroundBrush)
                                        .padding(innerPadding)
                                ) {
                                    AnimatedContent(
                                        targetState = currentScreen,
                                        transitionSpec = {
                                            fadeIn(animationSpec = tween(120)) togetherWith fadeOut(animationSpec = tween(80))
                                        },
                                        label = "ScreenTransition"
                                    ) { screen ->
                                        when (screen) {
                                            is Screen.Dashboard -> DashboardScreen(viewModel = viewModel)
                                            is Screen.VehicleList -> VehicleListScreen(viewModel = viewModel)
                                            is Screen.VehicleDetail -> VehicleDetailScreen(
                                                viewModel = viewModel,
                                                vehicleId = screen.vehicleId,
                                                initialTab = screen.initialTab
                                            )
                                            is Screen.AddEditVehicle -> AddEditVehicleScreen(
                                                viewModel = viewModel,
                                                vehicleId = screen.vehicleId
                                            )
                                            is Screen.EstimateBuilder -> EstimateBuilderScreen(
                                                viewModel = viewModel,
                                                vehicleId = screen.vehicleId,
                                                estimateId = screen.estimateId
                                            )
                                            is Screen.EstimatesList -> EstimatesListScreen(viewModel = viewModel)
                                            is Screen.PartsControl -> PartsControlScreen(viewModel = viewModel)
                                            is Screen.PendingParts -> PendingPartsScreen(viewModel = viewModel)
                                            is Screen.MultiCarPendingParts -> MultiCarPendingPartsScreen(viewModel = viewModel)
                                            is Screen.OemCatalogue -> OemCatalogueScreen(viewModel = viewModel)
                                            is Screen.Suppliers -> SuppliersAndPoScreen(viewModel = viewModel, initialTab = 0)
                                            is Screen.PurchaseOrders -> SuppliersAndPoScreen(viewModel = viewModel, initialTab = 1)
                                            is Screen.Expenses -> ExpensesAndInventoryScreen(viewModel = viewModel, initialTab = 1)
                                            is Screen.Inventory -> ExpensesAndInventoryScreen(viewModel = viewModel, initialTab = 0)
                                            is Screen.RecentlyDeleted -> RecentlyDeletedScreen(viewModel = viewModel)
                                            is Screen.Settings -> SettingsScreen(viewModel = viewModel)
                                            is Screen.Themes -> ThemesScreen(viewModel = viewModel)
                                            is Screen.HelpCenter -> HelpCenterScreen(viewModel = viewModel)
                                            is Screen.PdfPreview -> PdfPreviewScreen(
                                                file = screen.file,
                                                title = screen.title,
                                                viewModel = viewModel
                                            )
                                        }
                                    }
                                }
                            }

                            if (isAppLocked) {
                                AppLockOverlay(
                                    biometricEnabled = isBiometricEnabled,
                                    onVerifyPin = { pin -> viewModel.verifyAppLockPin(pin) },
                                    onUnlocked = { viewModel.unlockApp() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

