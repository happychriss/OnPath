package com.onpath.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.graphics.vector.ImageVector
import com.onpath.app.domain.OfflineReady

/** The offline state's sign, one for the pill top right and the line its tap opens. Null = all there (each has its own tick). */
object OfflineSign {
    fun of(state: OfflineReady.State?): ImageVector? = when (state) {
        OfflineReady.State.LOADING -> Icons.Filled.Sync
        OfflineReady.State.MISSING -> Icons.Filled.Warning
        OfflineReady.State.READY, null -> null
    }
}
