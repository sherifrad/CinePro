package com.example.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.CineReelApplication
import com.example.ui.camera.CameraScreen
import com.example.ui.colorlab.ColorLabScreen
import com.example.ui.studio.StudioGalleryScreen
import com.example.ui.theme.ChalkWhite
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CinemaAmberContainer
import com.example.ui.theme.CoolTitanium
import com.example.ui.theme.DarkroomSlate
import com.example.ui.theme.OpticalBlack
import com.example.viewmodel.CameraViewModel
import com.example.viewmodel.ColorLabViewModel
import com.example.viewmodel.StudioGalleryViewModel

const val ROUTE_CAMERA = "camera"
const val ROUTE_COLOR_LAB = "color_lab"
const val ROUTE_STUDIO = "studio"

private data class StudioNavDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val studioDestinations = listOf(
    StudioNavDestination(ROUTE_CAMERA, "Camera", Icons.Default.CameraAlt),
    StudioNavDestination(ROUTE_COLOR_LAB, "Color Lab", Icons.Default.AutoAwesome),
    StudioNavDestination(ROUTE_STUDIO, "Projects", Icons.Default.FolderCopy)
)

@Composable
fun CineReelApp(application: CineReelApplication) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_CAMERA

    val cameraViewModel: CameraViewModel = viewModel(
        factory = CameraViewModel.Factory(
            repository = application.repository,
            cameraEngine = application.cameraEngine,
            audioMonitorEngine = application.audioMonitorEngine,
            horizonSensorEngine = application.horizonSensorEngine,
            lutColorEngine = application.lutColorEngine,
            mediaProbe = application.mediaProbe
        )
    )
    val colorLabViewModel: ColorLabViewModel = viewModel(
        factory = ColorLabViewModel.Factory(
            repository = application.repository,
            lutColorEngine = application.lutColorEngine
        )
    )
    val studioGalleryViewModel: StudioGalleryViewModel = viewModel(
        factory = StudioGalleryViewModel.Factory(
            repository = application.repository,
            driveAuthManager = application.driveAuthManager
        )
    )

    val cameraUiState by cameraViewModel.uiState.collectAsStateWithLifecycle()

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val showChromeNav = currentRoute != ROUTE_CAMERA

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp && showChromeNav

        Scaffold(
            containerColor = OpticalBlack,
            bottomBar = {
                if (showChromeNav && !useRail) {
                    NavigationBar(containerColor = DarkroomSlate) {
                        studioDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = { Icon(dest.icon, contentDescription = dest.label) },
                                label = { Text(dest.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CinemaAmber,
                                    selectedTextColor = CinemaAmber,
                                    indicatorColor = CinemaAmberContainer,
                                    unselectedIconColor = CoolTitanium,
                                    unselectedTextColor = CoolTitanium
                                ),
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(modifier = Modifier.fillMaxSize()) {
                if (useRail) {
                    NavigationRail(containerColor = DarkroomSlate) {
                        studioDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = { Icon(dest.icon, contentDescription = dest.label) },
                                label = { Text(dest.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = CinemaAmber,
                                    selectedTextColor = CinemaAmber,
                                    indicatorColor = CinemaAmberContainer,
                                    unselectedIconColor = CoolTitanium,
                                    unselectedTextColor = ChalkWhite
                                )
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_CAMERA,
                    modifier = Modifier
                        .weight(1f)
                        .let { mod -> if (showChromeNav) mod.padding(innerPadding) else mod }
                ) {
                    composable(ROUTE_CAMERA) {
                        CameraScreen(
                            viewModel = cameraViewModel,
                            onOpenColorLab = { navigateTo(ROUTE_COLOR_LAB) },
                            onOpenStudioGallery = { navigateTo(ROUTE_STUDIO) }
                        )
                    }
                    composable(ROUTE_COLOR_LAB) {
                        ColorLabScreen(
                            viewModel = colorLabViewModel,
                            activeCameraLutId = cameraUiState.activeLutId,
                            onApplyLutToCamera = { lutId, intensity ->
                                cameraViewModel.applyLut(lutId, intensity)
                                navigateTo(ROUTE_CAMERA)
                            },
                            onNavigateBack = { navigateTo(ROUTE_CAMERA) }
                        )
                    }
                    composable(ROUTE_STUDIO) {
                        StudioGalleryScreen(
                            viewModel = studioGalleryViewModel,
                            onNavigateBack = { navigateTo(ROUTE_CAMERA) }
                        )
                    }
                }
            }
        }
    }
}
