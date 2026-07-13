package com.shiguang.baby.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.shiguang.baby.ui.home.DayDetailScreen
import com.shiguang.baby.ui.home.HomeScreen
import com.shiguang.baby.ui.home.HomeViewModel
import com.shiguang.baby.ui.preview.MediaPreviewScreen
import com.shiguang.baby.ui.settings.AvatarPickerScreen
import com.shiguang.baby.ui.settings.SettingsScreen
import com.shiguang.baby.ui.settings.SettingsViewModel
import com.shiguang.baby.ui.share.ShareTimelineScreen
import com.shiguang.baby.ui.sync.BaiduSyncScreen

object Routes {
    const val HOME = "home"
    const val ONBOARDING = "onboarding"
    const val SETTINGS = "settings"
    const val AVATAR_PICKER = "avatarPicker"
    const val PREVIEW = "preview/{mediaId}"
    const val SHARE_TIMELINE = "shareTimeline"
    const val DAY_DETAIL = "day/{dayKey}"
    const val BAIDU_SYNC = "baiduSync"

    fun preview(mediaId: Long) = "preview/$mediaId"
    fun dayDetail(dayKey: String) = "day/$dayKey"
}

@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    val homeViewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory())
    val settingsViewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory())
    val homeState by homeViewModel.uiState.collectAsState()
    val settingsState by settingsViewModel.uiState.collectAsState()

    // 用状态驱动引导，避免在 composition 中直接导航
    LaunchedEffect(homeState.isLoading, homeState.needsOnboarding) {
        if (homeState.isLoading) return@LaunchedEffect
        val current = navController.currentBackStackEntry?.destination?.route
        if (homeState.needsOnboarding) {
            if (current != Routes.ONBOARDING) {
                navController.navigate(Routes.ONBOARDING) {
                    popUpTo(Routes.HOME) { inclusive = true }
                    launchSingleTop = true
                }
            }
        } else if (current == Routes.ONBOARDING) {
            navController.navigate(Routes.HOME) {
                popUpTo(Routes.ONBOARDING) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = Routes.HOME
    ) {
        composable(Routes.HOME) {
            HomeScreen(
                viewModel = homeViewModel,
                onNavigateToSettings = {
                    navController.navigate(Routes.SETTINGS)
                },
                onOpenPreview = { mediaId ->
                    navController.navigate(Routes.preview(mediaId))
                },
                onOpenShareTimeline = {
                    navController.navigate(Routes.SHARE_TIMELINE)
                },
                onOpenDayDetail = { dayKey ->
                    navController.navigate(Routes.dayDetail(dayKey))
                }
            )
        }

        composable(Routes.ONBOARDING) {
            SettingsScreen(
                isOnboarding = true,
                onNavigateBack = {
                    // 引导完成前不允许返回
                },
                onOnboardingFinished = {
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.ONBOARDING) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onOpenAvatarPicker = { navController.navigate(Routes.AVATAR_PICKER) },
                viewModel = settingsViewModel
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(
                isOnboarding = false,
                onNavigateBack = { navController.popBackStack() },
                onOnboardingFinished = {},
                onOpenShareTimeline = { navController.navigate(Routes.SHARE_TIMELINE) },
                onOpenBaiduSync = { navController.navigate(Routes.BAIDU_SYNC) },
                onOpenAvatarPicker = { navController.navigate(Routes.AVATAR_PICKER) },
                viewModel = settingsViewModel
            )
        }

        composable(Routes.AVATAR_PICKER) {
            AvatarPickerScreen(
                currentAvatarUri = settingsState.avatarUri,
                onBack = { navController.popBackStack() },
                onAvatarSelected = { uri ->
                    settingsViewModel.updateAvatarUri(uri)
                    navController.popBackStack()
                }
            )
        }

        composable(
            route = Routes.PREVIEW,
            arguments = listOf(navArgument("mediaId") { type = NavType.LongType })
        ) { entry ->
            val mediaId = entry.arguments?.getLong("mediaId") ?: return@composable
            MediaPreviewScreen(
                mediaId = mediaId,
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.SHARE_TIMELINE) {
            ShareTimelineScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.BAIDU_SYNC) {
            BaiduSyncScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route = Routes.DAY_DETAIL,
            arguments = listOf(navArgument("dayKey") { type = NavType.StringType })
        ) { entry ->
            val dayKey = entry.arguments?.getString("dayKey") ?: return@composable
            DayDetailScreen(
                dayKey = dayKey,
                onBack = { navController.popBackStack() },
                onOpenPreview = { mediaId ->
                    navController.navigate(Routes.preview(mediaId))
                },
                viewModel = homeViewModel
            )
        }
    }
}
