package com.onpath.app.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * POC only (branch poc/tour-limit-500-phone, never main): the two wording variants for refusing the 501st tour at
 * „Speichern“ in the plan panel – drawn with the app's Material 3 AlertDialog as SaveNameDialog is. Texts are
 * proposals, hard-coded here on purpose (no strings resource).
 */
class TourLimitProposalScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 1024, screenHeight = 2400, xdpi = 428, ydpi = 428, density = Density.create(420)),
        showSystemUi = false,
    )

    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    /** A: the owner's pairing sentence, one OK – the plan stays on the map. */
    @Test fun variantA() = paparazzi.snapshot {
        OnPathTheme {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Tour nicht gespeichert") },
                text = {
                    DialogText("OnPath verwaltet bis zu 500 Touren für dich. Lösche eine Tour im Browser oder auf dem Handy, " +
                        "um diese zu speichern.\n\nDein Plan bleibt auf der Karte.")
                },
                confirmButton = { TextButton(onClick = {}, modifier = Modifier.heightIn(min = 48.dp)) { Text("OK") } },
            )
        }
    }

    /** B: shorter, with the way out as the button („Meine Touren“; „Meine Touren öffnen“ stacked the two buttons), Cancel beside it. */
    @Test fun variantB() = paparazzi.snapshot {
        OnPathTheme {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("500 Touren erreicht") },
                text = { DialogText("Lösche erst eine Tour, um diese zu speichern. Dein Plan bleibt auf der Karte.") },
                confirmButton = { TextButton(onClick = {}, modifier = Modifier.heightIn(min = 48.dp)) { Text("Meine Touren") } },
                dismissButton = { TextButton(onClick = {}, modifier = Modifier.heightIn(min = 48.dp)) { Text("Abbrechen") } },
            )
        }
    }
}
