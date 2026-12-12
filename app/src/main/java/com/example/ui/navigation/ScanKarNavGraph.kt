package com.example.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.data.model.ScanStudioMode
import com.example.ui.main.MainShellScreen
import com.example.ui.scan.ScanStudioScreen
import com.example.ui.settings.MoreSettingsScreen
import com.example.ui.tools.PdfToolsScreen
import com.example.ui.viewer.DocumentViewerScreen
import kotlinx.serialization.Serializable

@Serializable
data object MainRoute

@Serializable
data class DocumentViewerRoute(val documentId: Long)

@Serializable
data object MoreSettingsRoute

@Serializable
data object PdfToolsRoute

@Serializable
data class ScanStudioRoute(val initialMode: String = ScanStudioMode.SINGLE.name)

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
                },
                onOpenPdfTools = {
                    navController.navigate(PdfToolsRoute)
                },
                onOpenScanStudio = { mode ->
                    navController.navigate(ScanStudioRoute(mode.name))
                }
            )
        }

        composable<PdfToolsRoute> {
            PdfToolsScreen(
                onNavigateBack = { navController.popBackStack() },
                onOpenDocument = { docId ->
                    navController.navigate(DocumentViewerRoute(docId))
                }
            )
        }

        composable<ScanStudioRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<ScanStudioRoute>()
            ScanStudioScreen(
                initialModeName = route.initialMode,
                onNavigateBack = { navController.popBackStack() },
                onOpenDocument = { docId ->
                    navController.navigate(DocumentViewerRoute(docId)) {
                        popUpTo<ScanStudioRoute> { inclusive = true }
                    }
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
