package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.outlined.ScreenShare
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.AppLanguage
import com.example.ui.ConnectionStage
import com.example.ui.MirrorBridgeViewModel
import com.example.ui.screens.ConnectDashboardScreen
import com.example.ui.screens.DiagnosticsAndGuideScreen
import com.example.ui.screens.MirrorStageScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.strings.stringsFor
import com.example.ui.theme.MirrorBridgeTheme
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SuccessMint

private object Routes {
    const val CONNECT = "connect"
    const val MIRROR = "mirror"
    const val DIAGNOSTICS = "diagnostics"
    const val SETTINGS = "settings"
}

private data class NavItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
)

@Composable
private fun NavIcon(item: NavItem, selected: Boolean, showLiveBadge: Boolean) {
    val icon = if (selected) item.selectedIcon else item.unselectedIcon
    if (showLiveBadge) {
        BadgedBox(badge = { Badge(containerColor = SuccessMint) }) {
            Icon(imageVector = icon, contentDescription = item.label)
        }
    } else {
        Icon(imageVector = icon, contentDescription = item.label)
    }
}

class MainActivity : ComponentActivity() {

    private val viewModel: MirrorBridgeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(ObsidianCanvas.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(ObsidianCanvas.toArgb())
        )
        viewModel.handleAttachedIntent(intent)

        setContent {
            MirrorBridgeTheme {
                MirrorBridgeApp(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleAttachedIntent(intent)
    }
}

@Composable
private fun MirrorBridgeApp(viewModel: MirrorBridgeViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = stringsFor(state.settings.language)
    val layoutDirection = if (state.settings.language == AppLanguage.PERSIAN) {
        LayoutDirection.Rtl
    } else {
        LayoutDirection.Ltr
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Routes.CONNECT

    val navItems = listOf(
        NavItem(Routes.CONNECT, strings.navConnect, Icons.Filled.Usb, Icons.Outlined.Usb, "nav_connect"),
        NavItem(Routes.MIRROR, strings.navMirror, Icons.Filled.ScreenShare, Icons.Outlined.ScreenShare, "nav_mirror"),
        NavItem(Routes.DIAGNOSTICS, strings.navDiagnostics, Icons.Filled.Security, Icons.Outlined.Security, "nav_diagnostics"),
        NavItem(Routes.SETTINGS, strings.navSettings, Icons.Filled.Settings, Icons.Outlined.Settings, "nav_settings")
    )

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (!useNavigationRail) {
                        Column {
                            HorizontalDivider(color = HairlineBorder)
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface
                            ) {
                                navItems.forEach { item ->
                                    val selected = currentRoute == item.route
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { navigateTo(item.route) },
                                        icon = {
                                            NavIcon(
                                                item = item,
                                                selected = selected,
                                                showLiveBadge = item.route == Routes.MIRROR &&
                                                    state.connectionStage == ConnectionStage.CONNECTED
                                            )
                                        },
                                        label = { Text(item.label, style = MaterialTheme.typography.labelLarge) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = SignalCyan,
                                            selectedTextColor = SignalCyan,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        modifier = Modifier.testTag(item.tag)
                                    )
                                }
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
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            navItems.forEach { item ->
                                val selected = currentRoute == item.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTo(item.route) },
                                    icon = {
                                        NavIcon(
                                            item = item,
                                            selected = selected,
                                            showLiveBadge = item.route == Routes.MIRROR &&
                                                state.connectionStage == ConnectionStage.CONNECTED
                                        )
                                    },
                                    label = { Text(item.label, style = MaterialTheme.typography.labelLarge) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = SignalCyan,
                                        selectedTextColor = SignalCyan,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag(item.tag)
                                )
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = Routes.CONNECT,
                        modifier = Modifier.weight(1f),
                        enterTransition = { fadeIn(tween(220)) },
                        exitTransition = { fadeOut(tween(120)) },
                        popEnterTransition = { fadeIn(tween(220)) },
                        popExitTransition = { fadeOut(tween(120)) }
                    ) {
                        composable(Routes.CONNECT) {
                            ConnectDashboardScreen(
                                state = state,
                                strings = strings,
                                onScanUsb = viewModel::scanUsbDevices,
                                onConnectDevice = viewModel::connectToDevice,
                                onDisconnect = viewModel::disconnect,
                                onOpenMirror = { navigateTo(Routes.MIRROR) },
                                onDismissError = viewModel::dismissError,
                                onToggleLanguage = viewModel::toggleLanguage
                            )
                        }
                        composable(Routes.MIRROR) {
                            MirrorStageScreen(
                                state = state,
                                strings = strings,
                                onAttachSurface = viewModel::attachVideoSurface,
                                onTap = viewModel::onMirrorTap,
                                onSwipe = viewModel::onMirrorSwipe,
                                onMotionDown = viewModel::onMirrorMotionDown,
                                onMotionMove = viewModel::onMirrorMotionMove,
                                onMotionUp = viewModel::onMirrorMotionUp,
                                onSendKey = viewModel::sendRemoteKey,
                                onSendText = viewModel::sendRemoteText,
                                onRescueUnlock = viewModel::performRescueUnlock,
                                onSwipeUpUnlock = viewModel::swipeUpToUnlock,
                                onSnapshot = viewModel::triggerInstantSnapshot,
                                onToggleCaptureMode = viewModel::toggleCaptureMode,
                                onToggleRescuePad = viewModel::toggleRescuePad,
                                onDisconnect = viewModel::disconnect,
                                onGoToConnect = { navigateTo(Routes.CONNECT) }
                            )
                        }
                        composable(Routes.DIAGNOSTICS) {
                            DiagnosticsAndGuideScreen(
                                state = state,
                                strings = strings,
                                onRotateRsaKey = viewModel::rotateRsaKey,
                                onClearLogs = viewModel::clearLogs
                            )
                        }
                        composable(Routes.SETTINGS) {
                            SettingsScreen(
                                settings = state.settings,
                                strings = strings,
                                onSetCaptureMode = viewModel::setCaptureMode,
                                onSetResolution = viewModel::setResolution,
                                onSetBitrate = viewModel::setBitrate,
                                onSetMotionEventStream = viewModel::setMotionEventStream,
                                onSetTouchFeedback = viewModel::setTouchFeedback,
                                onSetKeepAwake = viewModel::setKeepAwake,
                                onSetAutoRescue = viewModel::setAutoRescue,
                                onSetLanguage = viewModel::setLanguage
                            )
                        }
                    }
                }
            }
        }
    }
}
