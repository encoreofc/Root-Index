package com.hermessu.app.manager.ui.screen.kpm

import androidx.compose.runtime.Immutable
import com.hermessu.app.manager.data.model.KpmModule

@Immutable
data class KpmDetailUiState(
    val moduleId: String = "",
    val module: KpmModule? = null,
    val configText: String = "",
    val originalConfig: String = "",
    val configExists: Boolean = false,
    val configSupported: Boolean = false,
    val isLoading: Boolean = true,
    val isBusy: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val finished: Boolean = false,
) {
    val configSize: Int get() = configText.toByteArray().size
    val configDirty: Boolean get() = configText != originalConfig
}
