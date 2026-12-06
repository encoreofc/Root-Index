package com.hermessu.app.manager.ui.component

import androidx.compose.runtime.Composable
import com.hermessu.app.manager.Natives

@Composable
fun KsuIsValid(
    content: @Composable () -> Unit
) {
    val isManager = Natives.isManager
    val ksuVersion = if (isManager) Natives.version else null

    if (ksuVersion != null) {
        content()
    }
}
