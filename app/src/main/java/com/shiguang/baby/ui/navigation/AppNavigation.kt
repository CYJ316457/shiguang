package com.shiguang.baby.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.shiguang.baby.ui.home.HomeScreen
import com.shiguang.baby.ui.home.HomeViewModel
import com.shiguang.baby.ui.p2p.FaceToFaceSyncScreen
import com.shiguang.baby.ui.preview.MediaPreviewScreen
import com.shiguang.baby.ui.settings.AvatarPickerScreen
import com.shiguang.baby.ui.settings.SettingsScreen
import com.shiguang.baby.ui.settings.SettingsViewModel
import com.shiguang.baby.ui.share.ShareTimelineScreen
import com.shiguang.baby.ui.sync.BaiduSyncScreen
import com.shiguang.baby.ui.theme.ShiGuangMotion

object Routes {
    const val HOME = "home"
    const val ONBOARDING = "onboarding"
    const val SETTINGS = "settings"
    const val AVATAR_PICKER = "avatarPicker"
    const val PREVIEW = "preview/{mediaId}"
    const val SHARE_TIMELINE = "shareTimeline"
    const val BAIDU_SYNC = "baiduSync"
    const val FACE_TO_FACE = "faceToFaceSync"

    fun preview(mediaId: Long) = "preview/$mediaId"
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
        startDestination = Routes.HOME,
        enterTransition = { pageEnter(returning = false) },
        exitTransition = { pageExit(returning = false) },
        popEnterTransition = { pageEnter(returning = true) },
        popExitTransition = { pageExit(returning = true) }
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
                onOpenBaiduSync = {
                    navController.navigate(Routes.BAIDU_SYNC)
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
                onOpenFaceToFaceSync = { navController.navigate(Routes.FACE_TO_FACE) },
                onOpenAvatarPicker = { navController.navigate(Routes.AVATAR_PICKER) },
                isImporting = { homeViewModel.uiState.value.isImporting },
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

        composable(Routes.FACE_TO_FACE) {
            FaceToFaceSyncScreen(onBack = { navController.popBackStack() })
        }
    }
}

/** 同一次导航的两端共用判断，避免预览淡入时首页仍横向移动。 */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.fadeDuration(): Int? {
    val from = initialState.destination.route
    val to = targetState.destination.route
    return when {
        from == Routes.ONBOARDING || to == Routes.ONBOARDING -> ShiGuangMotion.OnboardingMillis
        from == Routes.PREVIEW || to == Routes.PREVIEW -> ShiGuangMotion.PreviewMillis
        else -> null
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.pageEnter(returning: Boolean): EnterTransition {
    fadeDuration()?.let { return fadeIn(tween(it)) }
    return slideInHorizontally(tween(ShiGuangMotion.NavigationMillis, easing = FastOutSlowInEasing)) {
        if (returning) -it / 4 else it
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.pageExit(returning: Boolean): ExitTransition {
    fadeDuration()?.let { return fadeOut(tween(it)) }
    return slideOutHorizontally(tween(ShiGuangMotion.NavigationMillis, easing = FastOutSlowInEasing)) {
        if (returning) it else -it / 4
    }
}
