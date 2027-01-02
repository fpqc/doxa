/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
package io.github.fpqc.doxa

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import io.github.fpqc.doxa.feedback.FeedbackScreen
import io.github.fpqc.doxa.feedback.SupportProjectScreen
import io.github.fpqc.doxa.shared.ReaderFeatureSurface
import io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination
import io.github.fpqc.doxa.shared.ui.rememberReaderMotionPolicy
import io.github.fpqc.doxa.shared.ui.sharedScreenEnter
import io.github.fpqc.doxa.shared.ui.sharedScreenExit
import kotlinx.coroutines.delay
import timber.log.Timber

fun shouldInterceptAppNavBack(
    currentRoute: String?,
    hasPreviousBackStackEntry: Boolean,
    isCurrentEntryResumed: Boolean
): Boolean {
    if (!hasPreviousBackStackEntry) return false
    val isNonMainBackStackRoute = currentRoute != null &&
        SharedMobileAppDestination.fromRoute(currentRoute) != SharedMobileAppDestination.MAIN
    if (!isCurrentEntryResumed) return isNonMainBackStackRoute
    return isNonMainBackStackRoute
}

fun shouldSyncSelectedFileRoute(currentRoute: String?): Boolean {
    return currentRoute == null ||
        SharedMobileAppDestination.fromRoute(currentRoute)?.participatesInSelectedFileSync == true
}

private fun NavHostController.isReadyForBackStackChange(): Boolean {
    return currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED
}

private suspend fun NavHostController.awaitReadyForBackStackChange() {
    while (!isReadyForBackStackChange()) {
        delay(32)
    }
}

private fun NavHostController.navigateSingleTopTo(destination: SharedMobileAppDestination, popUpToStart: Boolean = false) {
    if (!isReadyForBackStackChange()) {
        Timber.d("Skipping navigation to ${destination.route} because the current entry is not resumed yet.")
        return
    }

    try {
        navigate(destination.route) {
            launchSingleTop = true
            if (popUpToStart) {
                popUpTo(graph.startDestinationId) {
                    saveState = false
                }
            }
        }
    } catch (e: IllegalStateException) {
        Timber.w(e, "Navigation to ${destination.route} ignored because the back stack is mid-transition.")
    }
}

private fun NavHostController.navigateToMain() {
    navigateSingleTopTo(SharedMobileAppDestination.MAIN, popUpToStart = true)
}

internal fun NavHostController.navigateIfReady(destination: SharedMobileAppDestination, popUpToStart: Boolean = false) {
    if (currentDestination?.route == destination.route) return
    navigateSingleTopTo(destination, popUpToStart = popUpToStart)
}

private fun NavHostController.popBackStackIfReady(): Boolean {
    if (!isReadyForBackStackChange()) {
        Timber.d("Skipping popBackStack because the current entry is not resumed yet.")
        return false
    }

    return try {
        popBackStack()
    } catch (e: IllegalStateException) {
        Timber.w(e, "popBackStack ignored because the back stack is mid-transition.")
        false
    }
}

private suspend fun NavHostController.syncRouteTo(destination: SharedMobileAppDestination) {
    awaitReadyForBackStackChange()
    if (currentDestination?.route != destination.route) {
        if (destination == SharedMobileAppDestination.MAIN) {
            navigateToMain()
        } else {
            navigateSingleTopTo(destination)
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@Composable
fun AppNavigation(
    navController: NavHostController,
    windowSizeClass: WindowSizeClass,
    viewModel: MainViewModel
) {
    Timber.d("AppNavigation composable invoked.")
    val state = viewModel.uiState.collectAsStateWithLifecycle()
    val uiState by state
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStackEntry?.destination?.route
    val currentDestination = SharedMobileAppDestination.fromRoute(currentRoute)
    val shouldInterceptBack = shouldInterceptAppNavBack(
        currentRoute = currentRoute,
        hasPreviousBackStackEntry = navController.previousBackStackEntry != null,
        isCurrentEntryResumed = currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED
    )
    val shouldHandleReaderBack = shouldInterceptBack ||
        (currentDestination == SharedMobileAppDestination.PDF_VIEWER && uiState.pdfSplitWorkspace.isOpen)

    LaunchedEffect(currentRoute, uiState.selectedFileType, uiState.isLoading, uiState.selectedEpubBook, uiState.selectedPdfUri) {
        if (!uiState.isLoading && shouldSyncSelectedFileRoute(currentRoute)) {
            when (uiState.selectedFileType?.readerSurfaceOnAndroid()) {
                ReaderFeatureSurface.PDF_VIEWER -> {
                    if (uiState.selectedPdfUri != null) {
                        if (currentDestination != SharedMobileAppDestination.PDF_VIEWER) {
                            navController.syncRouteTo(SharedMobileAppDestination.PDF_VIEWER)
                        }
                    }
                }
                ReaderFeatureSurface.EPUB_READER,
                ReaderFeatureSurface.TEXT_READER -> {
                    if (uiState.selectedEpubBook != null) {
                        if (currentDestination != SharedMobileAppDestination.EPUB_READER) {
                            navController.syncRouteTo(SharedMobileAppDestination.EPUB_READER)
                        }
                    }
                }
                null -> {
                    if (currentDestination?.isReader == true) {
                        navController.syncRouteTo(SharedMobileAppDestination.MAIN)
                    }
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        BackHandler(enabled = shouldHandleReaderBack) {
            when (currentDestination) {
                SharedMobileAppDestination.PDF_VIEWER -> {
                    if (uiState.pdfSplitWorkspace.isOpen) {
                        viewModel.closePdfSplitWorkspace()
                    } else {
                        viewModel.clearSelectedFile()
                    }
                }
                SharedMobileAppDestination.EPUB_READER -> viewModel.clearSelectedFile()
                else -> navController.popBackStackIfReady()
            }
        }

        AppRoutes(navController, windowSizeClass, viewModel, state)

        AppPlaybackOverlay(viewModel, uiState, currentDestination)
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private fun androidx.navigation.NavGraphBuilder.settingsDestinations(
    navController: NavHostController,
    viewModel: MainViewModel,
) {
    composable(route = SharedMobileAppDestination.FEEDBACK.route) {
        FeedbackScreen(
            onNavigateBack = { navController.popBackStackIfReady() }
        )
    }

    composable(route = SharedMobileAppDestination.SUPPORT_PROJECT.route) {
        SupportProjectScreen(
            onNavigateBack = { navController.popBackStackIfReady() }
        )
    }

    composable(route = SharedMobileAppDestination.FONTS.route) {
        FontsScreen(
            viewModel = viewModel,
            onBackClick = { navController.popBackStackIfReady() }
        )
    }

    composable(route = SharedMobileAppDestination.AI_SETTINGS.route) {
        AiSettingsScreen(
            onBackClick = { navController.popBackStackIfReady() }
        )
    }

    composable(route = SharedMobileAppDestination.SETTINGS.route) {
        SettingsScreen(
            viewModel = viewModel,
            navController = navController,
            onBackClick = { navController.popBackStackIfReady() },
        )
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@Composable
private fun AppRoutes(
    navController: NavHostController,
    windowSizeClass: WindowSizeClass,
    viewModel: MainViewModel,
    state: androidx.compose.runtime.State<ReaderScreenState>,
) {
    // The framework default (fade + 0.92x scale) is what made every exit look like the screen
    // shrinking into the middle. A shared-axis slide says where the content went instead: a
    // push arrives from the reading-direction end, a pop leaves towards it. The specs come from
    // the shared motion tokens, so the hub's internal page changes and the route changes use
    // the same durations and easing, and predictive back can seek them.
    val navLayoutDirection = LocalLayoutDirection.current
    val rtl = navLayoutDirection == LayoutDirection.Rtl
    // Route changes are app-authored, so they are outside MaterialTheme's motion scheme:
    // without this an e-ink panel would still slide every screen across the display.
    val routeMotionEnabled = rememberReaderMotionPolicy().animationsEnabled
    NavHost(
        navController = navController,
        startDestination = SharedMobileAppDestination.MAIN.route,
        enterTransition = { sharedScreenEnter(rtl = rtl, forward = true, animationsEnabled = routeMotionEnabled) },
        exitTransition = { sharedScreenExit(rtl = rtl, forward = true, animationsEnabled = routeMotionEnabled) },
        popEnterTransition = { sharedScreenEnter(rtl = rtl, forward = false, animationsEnabled = routeMotionEnabled) },
        popExitTransition = { sharedScreenExit(rtl = rtl, forward = false, animationsEnabled = routeMotionEnabled) },
        // Predictive back has its own defaults, and its pop exit is `scaleOut(0.7f)` — the
        // reported "shrinks towards the centre" exit. targetSdk 36 turns predictive back on by
        // default, so these must match the pop transitions or the gesture preview and the
        // finish animation would disagree with each other.
        predictivePopEnterTransition = { sharedScreenEnter(rtl = rtl, forward = false, animationsEnabled = routeMotionEnabled) },
        predictivePopExitTransition = { sharedScreenExit(rtl = rtl, forward = false, animationsEnabled = routeMotionEnabled) },
        sizeTransform = null
    ) {
    composable(SharedMobileAppDestination.MAIN.route) {
        Timber.d("Navigating to Main Screen (${SharedMobileAppDestination.MAIN.route}).")
        if (state.value.isTemporaryExternalOpen) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            MainScreen(
                viewModel = viewModel,
                windowSizeClass = windowSizeClass,
                navController = navController,
                nowListeningHost = viewModel.nowListeningHost,
            )
        }
    }

    composable(route = SharedMobileAppDestination.PDF_VIEWER.route) {
            AppPdfRoute(viewModel, state.value)
        }
    composable(route = SharedMobileAppDestination.EPUB_READER.route) {
            AppEpubRoute(viewModel, navController, state.value)
        }
    settingsDestinations(navController, viewModel)
    }
}
