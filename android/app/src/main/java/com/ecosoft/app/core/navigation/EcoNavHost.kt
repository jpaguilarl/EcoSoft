package com.ecosoft.app.core.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navDeepLink
import androidx.navigation.navigation
import com.ecosoft.app.domain.model.SessionState
import com.ecosoft.app.domain.model.UserRole
import com.ecosoft.app.ui.auth.LoginScreen
import com.ecosoft.app.ui.auth.WelcomeScreen
import com.ecosoft.app.ui.capture.CameraScreen
import com.ecosoft.app.ui.capture.ConfirmReportScreen
import com.ecosoft.app.ui.capture.SuccessScreen
import com.ecosoft.app.ui.auth.PrivacyScreen
import com.ecosoft.app.ui.categories.CategoriesScreen
import com.ecosoft.app.ui.reports.MyReportsScreen
import com.ecosoft.app.ui.pending.PendingScreen
import com.ecosoft.app.ui.common.rememberMapFocusHolder
import com.ecosoft.app.ui.auth.RegisterScreen
import com.ecosoft.app.ui.common.CitizenDestinations
import com.ecosoft.app.ui.common.MunicipalDestinations
import com.ecosoft.app.ui.debug.galleryGraph
import com.ecosoft.app.ui.home.HomeScreen
import com.ecosoft.app.ui.info.InfoScreen
import com.ecosoft.app.ui.map.MapScreen
import com.ecosoft.app.ui.municipal.MunicipalInboxScreen
import com.ecosoft.app.ui.municipal.MunicipalReportDetailScreen
import com.ecosoft.app.ui.notifications.NotificationsScreen
import com.ecosoft.app.ui.zones.ZonesScreen
import com.ecosoft.app.ui.profile.ProfileScreen
import com.ecosoft.app.ui.reports.ReportDetailScreen
import com.ecosoft.app.ui.splash.AppViewModel
import com.ecosoft.app.ui.splash.SplashScreen

/**
 * Root navigation shell driven by [SessionState] (D2-T11):
 * `splash` → welcome or the role graph. Deep links to reports received
 * before login are parked in the SessionManager and resolved afterwards.
 */
@Composable
fun EcoNavHost() {
    val navController = rememberNavController()
    val appViewModel: AppViewModel = hiltViewModel()
    val mapFocusHolder = rememberMapFocusHolder()
    val sessionState by appViewModel.sessionState.collectAsStateWithLifecycle()
    val deepLinkReport by appViewModel.deepLinkReport.collectAsStateWithLifecycle()

    fun roleGraph(role: UserRole): String = when (role) {
        UserRole.CITIZEN -> Destinations.CITIZEN_GRAPH
        UserRole.MUNICIPAL, UserRole.ADMIN -> Destinations.MUNICIPAL_GRAPH
    }

    val onTabSelect: (String) -> Unit = { route ->
        val role = (sessionState as? SessionState.Authenticated)?.user?.role ?: UserRole.CITIZEN
        val graphStart = when (role) {
            UserRole.CITIZEN -> Destinations.CITIZEN_HOME
            UserRole.MUNICIPAL, UserRole.ADMIN -> Destinations.MUNICIPAL_INBOX
        }
        navController.navigate(route) {
            // Keep the role's start destination at the bottom of the back
            // stack, so Back returns to Inicio/Bandeja and tabs never duplicate
            // entries.
            popUpTo(graphStart) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    // Session-state routing: auth screens hand over to the role shell and any
    // state loss (logout, TOKEN_REUSED, SESSION_EXPIRED) returns to welcome.
    LaunchedEffect(sessionState) {
        val currentRoute = navController.currentDestination?.route
        when (val state = sessionState) {
            is SessionState.Authenticated -> {
                if (currentRoute in Destinations.AUTH_ROUTES || currentRoute == Destinations.SPLASH) {
                    navController.navigate(roleGraph(state.user.role)) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                    appViewModel.consumePendingReportId()?.let { reportId ->
                        navController.navigate(Destinations.reportDetail(reportId)) {
                            launchSingleTop = true
                        }
                    }
                }
            }
            SessionState.Unauthenticated -> {
                if (currentRoute != null && currentRoute !in Destinations.AUTH_ROUTES) {
                    navController.navigate(Destinations.WELCOME) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }
            SessionState.Unknown -> Unit
        }
    }

    // D8 warm-app deep links: a notification tapped while the app is already
    // running navigates immediately. Pre-login links stay parked in
    // pendingReportId and are consumed by the effect above.
    LaunchedEffect(deepLinkReport, sessionState) {
        if (deepLinkReport == null) return@LaunchedEffect
        if (sessionState is SessionState.Authenticated) {
            appViewModel.consumeDeepLinkEvent()?.let { reportId ->
                navController.navigate(Destinations.reportDetail(reportId)) {
                    launchSingleTop = true
                }
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = Destinations.SPLASH,
    ) {
        composable(Destinations.SPLASH) {
            SplashScreen(onRestore = appViewModel::restore)
        }

        composable(Destinations.WELCOME) {
            WelcomeScreen(
                onOpenLogin = { navController.navigate(Destinations.LOGIN) { launchSingleTop = true } },
                onOpenRegister = { navController.navigate(Destinations.REGISTER) { launchSingleTop = true } },
                onOpenPrivacy = { navController.navigate(Destinations.PRIVACY) },
            )
        }
        composable(Destinations.LOGIN) {
            LoginScreen(
                onRecoverPassword = { navController.navigate(Destinations.RECOVERY) },
                onOpenRegister = { navController.navigate(Destinations.REGISTER) { launchSingleTop = true } },
                onOpenPrivacy = { navController.navigate(Destinations.PRIVACY) },
            )
        }
        composable(Destinations.RECOVERY) {
            com.ecosoft.app.ui.auth.RecoveryScreen(onBack = { navController.popBackStack() })
        }
        composable(Destinations.REGISTER) {
            RegisterScreen(
                onBackToLogin = {
                    if (navController.previousBackStackEntry?.destination?.route == Destinations.LOGIN) {
                        navController.popBackStack()
                    } else {
                        navController.navigate(Destinations.LOGIN) {
                            popUpTo(Destinations.REGISTER) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                },
                onOpenPrivacy = { navController.navigate(Destinations.PRIVACY) },
            )
        }
        composable(Destinations.PRIVACY) {
            PrivacyScreen(onBack = { navController.popBackStack() })
        }

        navigation(
            startDestination = Destinations.CITIZEN_HOME,
            route = Destinations.CITIZEN_GRAPH,
        ) {
            composable(Destinations.CITIZEN_HOME) {
                HomeScreen(
                    selectedRoute = Destinations.CITIZEN_HOME,
                    onSelect = onTabSelect,
                    onStartCapture = {
                        navController.navigate(Destinations.CAMERA) { launchSingleTop = true }
                    },
                    onContinueDraft = { draftId ->
                        navController.navigate(Destinations.confirm(draftId))
                    },
                    onOpenMap = { onTabSelect(Destinations.CITIZEN_MAP) },
                    onOpenHistory = { onTabSelect(Destinations.MY_REPORTS) },
                    onOpenReport = { reportId ->
                        navController.navigate(Destinations.reportDetail(reportId))
                    },
                    onOpenCategories = {
                        navController.navigate(Destinations.CATEGORIES) { launchSingleTop = true }
                    },
                    onOpenPending = {
                        navController.navigate(Destinations.PENDING) { launchSingleTop = true }
                    },
                    onOpenNotifications = {
                        navController.navigate(Destinations.NOTIFICATIONS) { launchSingleTop = true }
                    },
                )
            }
            composable(Destinations.CITIZEN_MAP) {
                MapScreen(
                    municipal = false,
                    selectedRoute = Destinations.CITIZEN_MAP,
                    destinations = CitizenDestinations,
                    onSelect = onTabSelect,
                    onOpenReport = { reportId ->
                        navController.navigate(Destinations.reportDetail(reportId))
                    },
                    onStartCapture = {
                        navController.navigate(Destinations.CAMERA) { launchSingleTop = true }
                    },
                )
            }
            composable(Destinations.CITIZEN_PROFILE) {
                ProfileScreen(
                    destinations = CitizenDestinations,
                    selectedRoute = Destinations.CITIZEN_PROFILE,
                    onSelect = onTabSelect,
                    onOpenPrivacy = { navController.navigate(Destinations.PRIVACY) },
                    onOpenRewards = { navController.navigate(Destinations.REWARDS) },
                    onOpenReports = {
                        navController.navigate(Destinations.MY_REPORTS) { launchSingleTop = true }
                    },
                    onOpenInfo = { section ->
                        navController.navigate(Destinations.info(section)) { launchSingleTop = true }
                    },
                    onOpenNotifications = {
                        navController.navigate(Destinations.NOTIFICATIONS) { launchSingleTop = true }
                    },
                )
            }
        }

        navigation(
            startDestination = Destinations.MUNICIPAL_INBOX,
            route = Destinations.MUNICIPAL_GRAPH,
        ) {
            composable(Destinations.MUNICIPAL_INBOX) {
                MunicipalInboxScreen(
                    selectedRoute = Destinations.MUNICIPAL_INBOX,
                    onSelect = onTabSelect,
                    onOpenReport = { reportId ->
                        navController.navigate(Destinations.municipalReport(reportId))
                    },
                )
            }
            composable(Destinations.MUNICIPAL_MAP) {
                MapScreen(
                    municipal = true,
                    selectedRoute = Destinations.MUNICIPAL_MAP,
                    destinations = MunicipalDestinations,
                    onSelect = onTabSelect,
                    onOpenReport = { reportId ->
                        navController.navigate(Destinations.municipalReport(reportId))
                    },
                    onStartCapture = {},
                    onOpenZones = if ((sessionState as? SessionState.Authenticated)?.user?.role == UserRole.ADMIN) {
                        { navController.navigate(Destinations.ZONES) { launchSingleTop = true } }
                    } else null,
                )
            }
            composable(Destinations.MUNICIPAL_PROFILE) {
                ProfileScreen(
                    destinations = MunicipalDestinations,
                    selectedRoute = Destinations.MUNICIPAL_PROFILE,
                    onSelect = onTabSelect,
                    onOpenPrivacy = { navController.navigate(Destinations.PRIVACY) },
                    onOpenRewards = { navController.navigate(Destinations.MUNICIPAL_REWARDS) },
                    onOpenZones = if ((sessionState as? SessionState.Authenticated)?.user?.role == UserRole.ADMIN) {
                        { navController.navigate(Destinations.ZONES) { launchSingleTop = true } }
                    } else null,
                    onOpenInfo = { section ->
                        navController.navigate(Destinations.info(section)) { launchSingleTop = true }
                    },
                    onOpenNotifications = {
                        navController.navigate(Destinations.NOTIFICATIONS) { launchSingleTop = true }
                    },
                )
            }
        }

        composable(
            route = Destinations.INFO,
            arguments = listOf(
                androidx.navigation.navArgument("section") {
                    type = androidx.navigation.NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { backStackEntry ->
            InfoScreen(
                onBack = { navController.popBackStack() },
                onOpenCategories = {
                    navController.navigate(Destinations.CATEGORIES) { launchSingleTop = true }
                },
                initialSection = backStackEntry.arguments
                    ?.getString("section")
                    ?.takeIf { it.isNotBlank() },
            )
        }

        composable(Destinations.CAMERA) {
            CameraScreen(
                onClose = { navController.popBackStack() },
                onDraftReady = { draftId ->
                    navController.navigate(Destinations.confirm(draftId)) { launchSingleTop = true }
                },
            )
        }

        composable(Destinations.CONFIRM) { backStackEntry ->
            ConfirmReportScreen(
                onBack = { navController.popBackStack() },
                onRetake = { navController.popBackStack() },
                onCreated = { report ->
                    navController.navigate(
                        Destinations.success(
                            reportId = report.id,
                            priority = when (report.priorityLevel) {
                                com.ecosoft.app.domain.model.Priority.HIGH -> "alta"
                                com.ecosoft.app.domain.model.Priority.LOW -> "baja"
                                else -> "media"
                            },
                            score = String.format(java.util.Locale.US, "%.1f", report.priorityScore),
                            category = report.categoryName,
                            queued = false,
                        ),
                    ) {
                        popUpTo(Destinations.CITIZEN_HOME)
                    }
                },
                onQueued = {
                    navController.navigate(
                        Destinations.success(
                            reportId = "pending",
                            priority = "media",
                            score = "0",
                            category = "Pendiente",
                            queued = true,
                        ),
                    ) {
                        popUpTo(Destinations.CITIZEN_HOME)
                    }
                },
            )
        }

        composable(
            route = Destinations.SUCCESS,
            arguments = listOf(
                androidx.navigation.navArgument("priority") {
                    defaultValue = "media"
                    type = androidx.navigation.NavType.StringType
                },
                androidx.navigation.navArgument("score") {
                    defaultValue = "0"
                    type = androidx.navigation.NavType.StringType
                },
                androidx.navigation.navArgument("category") {
                    defaultValue = ""
                    type = androidx.navigation.NavType.StringType
                },
                androidx.navigation.navArgument("queued") {
                    defaultValue = false
                    type = androidx.navigation.NavType.BoolType
                },
            ),
        ) { backStackEntry ->
            val priority = when (backStackEntry.arguments?.getString("priority")) {
                "alta" -> com.ecosoft.app.domain.model.Priority.HIGH
                "baja" -> com.ecosoft.app.domain.model.Priority.LOW
                else -> com.ecosoft.app.domain.model.Priority.MEDIUM
            }
            SuccessScreen(
                priority = priority,
                score = backStackEntry.arguments?.getString("score")?.toDoubleOrNull() ?: 0.0,
                categoryName = runCatching {
                    java.net.URLDecoder.decode(
                        backStackEntry.arguments?.getString("category").orEmpty(),
                        "UTF-8",
                    )
                }.getOrDefault(""),
                queued = backStackEntry.arguments?.getBoolean("queued") ?: false,
                onBackHome = { navController.popBackStack() },
                onViewPending = { navController.navigate(Destinations.PENDING) { launchSingleTop = true } },
            )
        }

        composable(Destinations.MY_REPORTS) {
            MyReportsScreen(
                onSelect = onTabSelect,
                onOpenNotifications = {
                    navController.navigate(Destinations.NOTIFICATIONS) { launchSingleTop = true }
                },
                onOpenReport = { reportId ->
                    navController.navigate(Destinations.reportDetail(reportId))
                },
                onStartCapture = {
                    navController.navigate(Destinations.CAMERA) { launchSingleTop = true }
                },
                onOpenPending = {
                    navController.navigate(Destinations.PENDING) { launchSingleTop = true }
                },
            )
        }

        composable(Destinations.REWARDS) {
            com.ecosoft.app.ui.rewards.RewardsScreen(municipal = false, onBack = { navController.popBackStack() })
        }

        composable(Destinations.MUNICIPAL_REWARDS) {
            com.ecosoft.app.ui.rewards.RewardsScreen(municipal = true, onBack = { navController.popBackStack() })
        }

        composable(Destinations.PENDING) {
            PendingScreen(
                onBack = { navController.popBackStack() },
                onReview = { draftId ->
                    navController.navigate(Destinations.confirm(draftId))
                },
                onStartCapture = {
                    navController.navigate(Destinations.CAMERA) { launchSingleTop = true }
                },
            )
        }

        composable(Destinations.CATEGORIES) {
            CategoriesScreen(onBack = { navController.popBackStack() })
        }

        composable(Destinations.NOTIFICATIONS) {
            NotificationsScreen(
                onBack = { navController.popBackStack() },
                onOpenReport = { reportId ->
                    navController.navigate(Destinations.reportDetail(reportId)) {
                        launchSingleTop = true
                    }
                },
            )
        }

        composable(
            route = Destinations.MUNICIPAL_REPORT_DETAIL,
            arguments = listOf(androidx.navigation.navArgument("reportId") { type = androidx.navigation.NavType.StringType }),
        ) {
            MunicipalReportDetailScreen(onBack = { navController.popBackStack() })
        }

        composable(Destinations.ZONES) {
            ZonesScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route = Destinations.REPORT_DETAIL,
            deepLinks = listOf(navDeepLink { uriPattern = Destinations.DEEP_LINK_REPORT }),
        ) { backStackEntry ->
            val role = (sessionState as? SessionState.Authenticated)?.user?.role
            val reportId = backStackEntry.arguments?.getString("reportId").orEmpty()
            if (role == UserRole.MUNICIPAL || role == UserRole.ADMIN) {
                LaunchedEffect(reportId) {
                    navController.navigate(Destinations.municipalReport(reportId)) {
                        popUpTo(Destinations.REPORT_DETAIL) { inclusive = true }
                    }
                }
            } else {
                ReportDetailScreen(
                reportId = backStackEntry.arguments?.getString("reportId").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onOpenMap = { latitude, longitude ->
                        mapFocusHolder.set(latitude, longitude)
                        navController.navigate(Destinations.CITIZEN_MAP) {
                            launchSingleTop = true
                        }
                    },
                )
            }
        }

        galleryGraph(navController)
    }
}
