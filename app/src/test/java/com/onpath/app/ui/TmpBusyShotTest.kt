package com.onpath.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.onpath.strings.*
import org.junit.Rule
import org.junit.Test
import java.util.Locale

class TmpBusyShotTest {
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 1024, screenHeight = 700, xdpi = 428, ydpi = 428, density = Density.create(420)),
        showSystemUi = false)
    private fun shot(l: Locale) {
        val before = Locale.getDefault(); Locale.setDefault(l)
        try {
            paparazzi.snapshot { OnPathTheme { androidx.compose.material3.Surface(Modifier.fillMaxSize()) { Column(Modifier.padding(16.dp)) {
                AboutSection("0.18.24", false, {}) {
                    UpdateSectionContent(AppViewModel.UpdateState.Failed(Txt.s(Res.string.msg_update_server_busy)), "0.18.24", {}, {}, compact = true) } } } } }
        } finally { Locale.setDefault(before) }
    }
    @Test fun de() = shot(Locale.GERMANY)
    @Test fun en() = shot(Locale.US)
}
