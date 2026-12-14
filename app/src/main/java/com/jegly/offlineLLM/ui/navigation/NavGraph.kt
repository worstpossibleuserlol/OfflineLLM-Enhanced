package com.jegly.offlineLLM.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.jegly.offlineLLM.ui.screens.AboutScreen
import com.jegly.offlineLLM.ui.screens.ChatScreen
import com.jegly.offlineLLM.ui.screens.HelpScreen
import com.jegly.offlineLLM.ui.screens.OnboardingScreen
import com.jegly.offlineLLM.ui.screens.ModelCatalogScreen
import com.jegly.offlineLLM.ui.screens.SpeechStudioScreen
import com.jegly.offlineLLM.ui.screens.SettingsScreen

@Composable
fun NavGraph(
    navController: NavHostController,
    startDestination: String,
) {
    NavHost(
        navController = navController,
        startDestination = startDestination,
    ) {
        composable(Routes.Onboarding.route) {
            OnboardingScreen(
                onComplete = {
                    navController.navigate(Routes.Chat.route) {
                        popUpTo(Routes.Onboarding.route) { inclusive = true }
                    }
                }
            )
        }

        composable(Routes.Chat.route) {
            ChatScreen(
                onNavigateToSettings = {
                    navController.navigate(Routes.Settings.route)
                }
            )
        }

        composable(
            route = Routes.Settings.route,
            enterTransition = { fadeIn(animationSpec = tween(durationMillis = 260)) },
            exitTransition = { fadeOut(animationSpec = tween(durationMillis = 160)) },
            popEnterTransition = { fadeIn(animationSpec = tween(durationMillis = 220)) },
            popExitTransition = { fadeOut(animationSpec = tween(durationMillis = 160)) },
        ) {
            SettingsScreen(
                onNavigateBack = { navController.popBackStack() },
                onNavigateToAbout = { navController.navigate(Routes.About.route) },
                onNavigateToHelp = { navController.navigate(Routes.Help.route) },
                onNavigateToModelCatalog = { navController.navigate(Routes.ModelCatalog.route) },
                onNavigateToSpeechStudio = { navController.navigate(Routes.SpeechStudio.route) },
            )
        }

        composable(Routes.About.route) {
            AboutScreen(onNavigateBack = { navController.popBackStack() })
        }

        composable(Routes.Help.route) {
            HelpScreen(onNavigateBack = { navController.popBackStack() })
        }

        composable(Routes.ModelCatalog.route) {
            ModelCatalogScreen(onNavigateBack = { navController.popBackStack() })
        }

        composable(Routes.SpeechStudio.route) {
            SpeechStudioScreen(onNavigateBack = { navController.popBackStack() })
        }
    }
}
