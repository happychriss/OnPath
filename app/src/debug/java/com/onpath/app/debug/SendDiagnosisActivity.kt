package com.onpath.app.debug

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.lifecycle.ViewModelProvider
import com.onpath.app.R
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.OnPathColors
import com.onpath.app.ui.OnPathShapes
import com.onpath.app.ui.OnPathTheme
import com.onpath.app.ui.ctrlRef
import com.onpath.app.ui.diagnosticsState
import org.json.JSONObject

/**
 * „OnPath Test“ only: „An OnPath senden“, in Android's share sheet for a screenshot and by a long press on the app's icon.
 * Builds the diagnostics export ([Diagnostics.export]) with the picture in it and opens the mail app with the mail filled
 * in; the user sends it there. The screenshot is Android's own, so it shows the page where something went wrong.
 */
class SendDiagnosisActivity : ComponentActivity() {
    private var note by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var error by mutableStateOf<Int?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setContent { OnPathTheme { Page(picture() != null) } }
    }

    /** The shared picture. Only content: links – another app must not name a file of ours. */
    private fun picture(): Uri? = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        ?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }

    @Composable
    private fun Page(withPicture: Boolean) {
        Surface(shape = OnPathShapes.Card, color = OnPathColors.Paper) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.send_diagnosis), style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), enabled = !busy, maxLines = 5,
                    label = { Text(stringResource(R.string.send_diagnosis_note)) })
                Text(stringResource(if (withPicture) R.string.send_diagnosis_with_picture else R.string.send_diagnosis_without_picture),
                    style = MaterialTheme.typography.bodyMedium)
                error?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = OnPathColors.Bad) }
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically) {
                    TextButton(onClick = ::finish) { Text(stringResource(R.string.send_diagnosis_cancel)) }
                    if (busy) CircularProgressIndicator()
                    else Button(onClick = ::prepare) { Text(stringResource(R.string.send_diagnosis_next)) }
                }
            }
        }
    }

    /** The live map and the app state on the main thread, the files beside it, then the mail. */
    private fun prepare() {
        busy = true; error = null
        val main = OpenMainActivity.get()
        val map = ctrlRef.get()?.map
        val metrics = resources.displayMetrics
        val mapPart = Diagnostics.mapSnapshot(map, metrics.widthPixels, metrics.heightPixels)
        val styleJson = try { map?.style?.json } catch (e: Exception) {
            Problems.warn("ui", "Diagnostics: loaded style not readable", e); null
        }
        val state = main?.let { ViewModelProvider(it)[AppViewModel::class.java].diagnosticsState() } ?: JSONObject().put("app", "not open")
        val picture = picture()
        Thread {
            val made = runCatching {
                val zip = Diagnostics.export(this, mapPart, styleJson, state)
                picture?.let { p ->
                    checkNotNull(contentResolver.openInputStream(p)) { "the picture cannot be opened" }
                        .use { SendDiagnosis.addPicture(zip, contentResolver.getType(p), it) }
                }
                FileProvider.getUriForFile(this, "$packageName.files", zip)
            }
            runOnUiThread {
                busy = false
                made.onSuccess(::openMail).onFailure {
                    Problems.error("ui", "Diagnosis mail not prepared", it); error = R.string.send_diagnosis_failed
                }
            }
        }.start()
    }

    private fun openMail(zip: Uri) {
        if (isFinishing || isDestroyed) return // cancelled meanwhile
        val build = BuildName.line(this)
        try {
            startActivity(SendDiagnosis.mail(zip, note, build)); finish()
        } catch (e: Exception) {
            Problems.warn("ui", "No mail app for the diagnosis", e); error = R.string.send_diagnosis_no_mail
        }
    }
}
