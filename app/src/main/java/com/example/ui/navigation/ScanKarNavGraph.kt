package com.example.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.main.MainShellScreen
import com.example.ui.viewer.DocumentViewerScreen
import kotlinx.serialization.Serializable

@Serializable
data object MainRoute

@Serializable
data class DocumentViewerRoute(val documentId: Long)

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
                }
            )
        }

        composable<DocumentViewerRoute> {
            DocumentViewerScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
