package com.hermessu.app.manager.ui.screen.kpm

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hermessu.app.manager.ui.LocalUiMode
import com.hermessu.app.manager.ui.UiMode
import com.hermessu.app.manager.ui.navigation3.Navigator
import com.hermessu.app.manager.ui.viewmodel.KpmDetailViewModel

@Composable
fun KpmDetailScreen(navigator: Navigator, moduleId: String) {
    val viewModel = viewModel<KpmDetailViewModel>(key = moduleId)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(moduleId) { viewModel.bind(moduleId) }
    LaunchedEffect(state.finished) {
        if (state.finished) navigator.pop()
    }
    when (LocalUiMode.current) {
        UiMode.Miuix -> KpmDetailMiuix(navigator, viewModel, state)
        UiMode.Material -> KpmDetailMaterial(navigator, viewModel, state)
    }
}
