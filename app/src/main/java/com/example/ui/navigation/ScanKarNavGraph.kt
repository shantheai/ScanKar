package com.example.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.main.MainShellScreen
import com.example.ui.settings.MoreSettingsScreen
import com.example.ui.viewer.DocumentViewerScreen
import kotlinx.serialization.Serializable

@Serializable
data object MainRoute

@Serializable
data class DocumentViewerRoute(val documentId: Long)

@Serializable
data object MoreSettingsRoute

@Composable
fun ScanKarNavGraph(
    navController: NavHostController = rememberNavController()
) {
    NavHost(
        navController = navController,
        startDestination = MainRoute
    ) {
        composable<MainRoute> {
            MainShellScreen(
                onOpenDocument = { docId ->
                    navController.navigate(DocumentViewerRoute(docId))
                },
                onOpenMoreSettings = {
                    navController.navigate(MoreSettingsRoute)
                }
            )
        }

        composable<DocumentViewerRoute> {
            DocumentViewerScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable<MoreSettingsRoute> {
            MoreSettingsScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
