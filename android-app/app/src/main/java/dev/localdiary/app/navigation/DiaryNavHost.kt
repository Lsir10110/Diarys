package dev.localdiary.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.R
import dev.localdiary.app.data.backup.BackupManager
import dev.localdiary.app.data.backup.TxtManager
import dev.localdiary.app.data.files.AssetStore
import dev.localdiary.app.data.reader.MemoryReaderPreferences
import dev.localdiary.app.data.reader.ReaderPreferences
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.feature.book.BookCreateRoute
import dev.localdiary.app.feature.book.BookDetailRoute
import dev.localdiary.app.feature.book.ShelfRoute
import dev.localdiary.app.feature.data.DataManagementRoute
import dev.localdiary.app.feature.editor.EditorSessions
import dev.localdiary.app.BuildConfig
import dev.localdiary.app.feature.detail.DetailRoute
import dev.localdiary.app.feature.drafts.DraftsRoute
import dev.localdiary.app.feature.editor.EditorRoute
import dev.localdiary.app.feature.reader.TurnLabScreen
import dev.localdiary.app.feature.reader.ReaderRoute
import dev.localdiary.app.feature.review.DiaryRoots
import dev.localdiary.app.feature.review.FavoritesRoute
import dev.localdiary.app.feature.review.SearchRoute
import dev.localdiary.app.feature.settings.PrivacyScreen
import dev.localdiary.app.feature.settings.ReaderSettingsRoute
import dev.localdiary.app.feature.trash.TrashRoute

@Composable
fun DiaryNavHost(
    repository: DiaryRepository,
    clockProvider: ClockProvider,
    sessions: EditorSessions,
    backupManager: BackupManager,
    txtManager: TxtManager,
    modifier: Modifier = Modifier,
    readerPreferences: ReaderPreferences = MemoryReaderPreferences(),
    assetStore: AssetStore? = null,
) {
    val navController = rememberNavController()
    val resources = LocalResources.current
    var homeMessage by remember { mutableStateOf<String?>(null) }
    NavHost(
        navController = navController,
        startDestination = Routes.HOME,
        modifier = modifier,
    ) {
        composable(Routes.HOME) {
            DiaryRoots(
                repository = repository,
                clockProvider = clockProvider,
                onOpenEntry = { entryId -> navController.navigate(Routes.detail(entryId)) },
                onWrite = { date -> navController.navigate(Routes.editor(date = date?.toString())) },
                onSearch = { navController.navigate(Routes.SEARCH) },
                onOpenTrash = { navController.navigate(Routes.TRASH) },
                onOpenDrafts = { navController.navigate(Routes.DRAFTS) },
                onOpenTurnLab = { navController.navigate(Routes.TURN_LAB) },
                onOpenData = { navController.navigate(Routes.DATA) },
                onOpenSettings = { navController.navigate(Routes.READER_SETTINGS) },
                onOpenPrivacy = { navController.navigate(Routes.PRIVACY) },
                onOpenFavorites = { navController.navigate(Routes.FAVORITES) },
                onOpenBook = { bookId -> navController.navigate(Routes.bookDetail(bookId)) },
                onCreateBook = { navController.navigate(Routes.bookCreate()) },
                restoreMessage = homeMessage,
                onRestoreMessageShown = { homeMessage = null },
            )
        }
        composable(Routes.DATA) {
            DataManagementRoute(
                backupManager = backupManager,
                txtManager = txtManager,
                clockProvider = clockProvider,
                onBack = { navController.popBackStack() },
                onOpenDraft = { draftId -> navController.navigate(Routes.editor(draftId = draftId)) },
                onRestoreSuccess = { summary ->
                    homeMessage = resources.getString(
                        R.string.data_restore_success,
                        summary.active,
                        summary.trashed,
                        summary.drafts,
                        summary.images,
                        summary.books,
                    )
                    navController.popBackStack(Routes.HOME, false)
                },
            )
        }
        composable(Routes.READER_SETTINGS) {
            ReaderSettingsRoute(
                preferences = readerPreferences,
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.PRIVACY) {
            PrivacyScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.SEARCH) {
            SearchRoute(repository,
                onBack = { navController.popBackStack() },
                onOpen = { navController.navigate(Routes.detail(it)) })
        }
        composable(Routes.FAVORITES) {
            FavoritesRoute(
                repository = repository,
                onBack = { navController.popBackStack() },
                onOpen = { entryId -> navController.navigate(Routes.detail(entryId)) },
            )
        }
        composable(
            route = Routes.BOOK_RELATED,
            arguments = listOf(
                navArgument("sourceId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { backStackEntry ->
            val sourceId = backStackEntry.arguments?.getString("sourceId")?.takeIf { it.isNotBlank() }
            ShelfRoute(
                repository = repository,
                sourceId = sourceId,
                onBack = { navController.popBackStack() },
                onOpenBook = { bookId -> navController.navigate(Routes.bookDetail(bookId)) },
                onCreateBook = { navController.navigate(Routes.bookCreate()) },
            )
        }
        composable(
            route = Routes.BOOK_DETAIL,
            arguments = listOf(
                navArgument("bookId") {
                    type = NavType.StringType
                },
            ),
        ) { backStackEntry ->
            val bookId = backStackEntry.arguments?.getString("bookId").orEmpty()
            BookDetailRoute(
                repository = repository,
                bookId = bookId,
                onBack = { navController.popBackStack() },
                onRead = { ordinal -> navController.navigate(Routes.reader(bookId, ordinal)) },
            )
        }
        composable(
            route = Routes.READER,
            arguments = listOf(
                navArgument("bookId") {
                    type = NavType.StringType
                },
                navArgument("ordinal") {
                    type = NavType.IntType
                    defaultValue = -1
                },
            ),
        ) { backStackEntry ->
            val bookId = backStackEntry.arguments?.getString("bookId").orEmpty()
            val ordinal = backStackEntry.arguments?.getInt("ordinal") ?: -1
            ReaderRoute(
                repository = repository,
                bookId = bookId,
                initialOrdinal = ordinal.takeIf { it >= 0 },
                preferences = readerPreferences,
                store = assetStore,
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = Routes.BOOK_CREATE,
            arguments = listOf(
                navArgument("entryId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { backStackEntry ->
            val initialEntryId = backStackEntry.arguments?.getString("entryId")?.takeIf { it.isNotBlank() }
            BookCreateRoute(
                repository = repository,
                initialEntryId = initialEntryId,
                onBack = { navController.popBackStack() },
                onCreated = { bookId ->
                    navController.popBackStack()
                    navController.navigate(Routes.bookDetail(bookId))
                },
            )
        }
        composable(Routes.TRASH) {
            TrashRoute(
                repository = repository,
                clock = clockProvider,
                onBack = { navController.popBackStack() },
                onOpenBooks = { sourceId -> navController.navigate(Routes.bookRelated(sourceId)) },
            )
        }
        composable(Routes.DRAFTS) {
            DraftsRoute(
                repository = repository,
                clockProvider = clockProvider,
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
                repository = repository,
                txtManager = txtManager,
                entryId = entryId,
                onBack = { navController.popBackStack() },
                onEdit = {
                    if (entryId.isNotBlank()) {
                        navController.navigate(Routes.editor(entryId = entryId))
                    } else {
                        navController.popBackStack()
                    }
                },
                onAddToBook = {
                    if (entryId.isNotBlank()) {
                        navController.navigate(Routes.bookCreate(entryId = entryId))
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
                repository = repository,
                clockProvider = clockProvider,
                entryId = entryId,
                draftId = draftId,
                initialDate = date,
                sessions = sessions,
                onBack = { navController.popBackStack() },
                onOpenEntry = { originalId ->
                    navController.navigate(Routes.detail(originalId))
                },
                onSaved = { savedId ->
                    navController.navigate(Routes.detail(savedId)) {
                        popUpTo(Routes.EDITOR) { inclusive = true }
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
