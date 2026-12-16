package dev.localdiary.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.localdiary.app.AppContainer
import dev.localdiary.app.BuildConfig
import dev.localdiary.app.feature.detail.DetailRoute
import dev.localdiary.app.feature.drafts.DraftsRoute
import dev.localdiary.app.feature.editor.EditorRoute
import dev.localdiary.app.feature.reader.TurnLabScreen
import dev.localdiary.app.feature.timeline.TimelineRoute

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
            TimelineRoute(
                repository = container.diaryRepository,
                clockProvider = container.clockProvider,
                onOpenEntry = { entryId -> navController.navigate(Routes.detail(entryId)) },
                onWrite = { navController.navigate(Routes.editor()) },
                onOpenDrafts = { navController.navigate(Routes.DRAFTS) },
                onOpenTurnLab = { navController.navigate(Routes.TURN_LAB) },
            )
        }
        composable(Routes.DRAFTS) {
            DraftsRoute(
                repository = container.diaryRepository,
                clockProvider = container.clockProvider,
                onBack = { navController.popBackStack() },
                onOpenDraft = { draftId ->
                    navController.navigate(Routes.editor(draftId = draftId))
                },
            )
        }
        composable(
            route = Routes.DETAIL,
            arguments = listOf(
                navArgument("entryId") {
                    type = NavType.StringType
                },
            ),
        ) { backStackEntry ->
            val entryId = backStackEntry.arguments?.getString("entryId").orEmpty()
            DetailRoute(
                repository = container.diaryRepository,
                entryId = entryId,
                onBack = { navController.popBackStack() },
                onEdit = {
                    if (entryId.isNotBlank()) {
                        navController.navigate(Routes.editor(entryId = entryId))
                    } else {
                        navController.popBackStack()
                    }
                },
            )
        }
        composable(
            route = Routes.EDITOR,
            arguments = listOf(
                navArgument("entryId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("draftId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("date") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { backStackEntry ->
            val entryId = backStackEntry.arguments?.getString("entryId")?.takeIf { it.isNotBlank() }
            val draftId = backStackEntry.arguments?.getString("draftId")?.takeIf { it.isNotBlank() }
            val date = backStackEntry.arguments?.getString("date")?.takeIf { it.isNotBlank() }
            EditorRoute(
                repository = container.diaryRepository,
                clockProvider = container.clockProvider,
                entryId = entryId,
                draftId = draftId,
                initialDate = date,
                sessions = container.editorSessions,
                onBack = { navController.popBackStack() },
                onOpenEntry = { originalId ->
                    navController.navigate(Routes.detail(originalId))
                },
                onSaved = { savedId ->
                    navController.navigate(Routes.detail(savedId)) {
                        popUpTo(Routes.HOME)
                        launchSingleTop = true
                    }
                },
            )
        }
        if (BuildConfig.DEBUG) composable(Routes.TURN_LAB) {
            TurnLabScreen(onBack = { navController.popBackStack() })
        }
    }
}
