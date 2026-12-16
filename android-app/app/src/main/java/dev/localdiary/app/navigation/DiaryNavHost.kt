package dev.localdiary.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.localdiary.app.AppContainer
import dev.localdiary.app.feature.reader.TurnLabScreen
import dev.localdiary.app.feature.timeline.TimelineScreen

@Composable
fun DiaryNavHost(
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    NavHost(
        navController = navController,
        startDestination = Routes.HOME,
        modifier = modifier,
    ) {
        composable(Routes.HOME) {
            TimelineScreen(
                clockProvider = container.clockProvider,
                onOpenTurnLab = { navController.navigate(Routes.TURN_LAB) },
            )
        }
        composable(Routes.TURN_LAB) {
            TurnLabScreen(onBack = { navController.popBackStack() })
        }
    }
}
