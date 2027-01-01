// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.preferences

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.SamsungFrost
import helium314.keyboard.latin.FrostSession
import helium314.keyboard.latin.FrostValues
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import kotlin.math.roundToInt

@Composable
internal fun FrostControls() {
    val prefs = LocalContext.current.prefs()
    var values by remember(prefs) { mutableStateOf(FrostValues.read(prefs)) }
    val route by FrostSession.route.collectAsState()
    val reduced = route == FrostSession.Route.REDUCED
    val native = route == FrostSession.Route.SAMSUNG || route == FrostSession.Route.CLEAR ||
        (route == FrostSession.Route.IDLE && SamsungFrost.available && !values.imageMode)
    fun preview(next: FrostValues) {
        if (next == values) return
        values = next
        FrostSession.preview(next)
    }
    fun save() = values.save(prefs)
    DisposableEffect(prefs) {
        onDispose { FrostSession.preview(null) }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.frost_title), Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = {
                preview(FrostValues())
                save()
            }) { Text(stringResource(R.string.frost_reset)) }
        }
        Text(stringResource(when (route) {
            FrostSession.Route.CLEAR -> R.string.frost_clear
            FrostSession.Route.SAMSUNG -> R.string.frost_sem
            FrostSession.Route.IMAGE -> R.string.frost_fallback
            FrostSession.Route.REDUCED -> R.string.frost_reduced
            FrostSession.Route.IDLE -> R.string.frost_idle
        }), style = MaterialTheme.typography.bodySmall)
        FrostSlider(R.string.frost_blur, values.blur, !reduced, ::save) {
            preview(values.copy(blur = it))
        }
        FrostSlider(R.string.frost_transparency, values.transparency, !reduced, ::save) {
            preview(values.copy(transparency = it))
        }
        FrostSlider(R.string.frost_saturation, values.saturation, !reduced && !native, ::save) {
            preview(values.copy(saturation = it))
        }
        if (SamsungFrost.available && !reduced) {
            TextButton(onClick = {
                preview(values.copy(imageMode = !values.imageMode))
                save()
            }) {
                Text(stringResource(if (values.imageMode) R.string.frost_choose_live else R.string.frost_choose_image))
            }
        }
        // A real editor opens the IME above the running app, including Samsung's compositor.
        // Discard input: this is a preview, not an editor with persisted content.
        OutlinedTextField(
            value = "", onValueChange = {}, singleLine = true,
            placeholder = { Text(stringResource(R.string.frost_preview)) },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun FrostSlider(label: Int, value: Int, enabled: Boolean,
                        save: () -> Unit, change: (Int) -> Unit) {
    val title = stringResource(label)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(if (enabled) "$value%" else "—", style = MaterialTheme.typography.labelLarge)
    }
    Slider(
        value = value.toFloat(), onValueChange = { change(it.roundToInt()) },
        valueRange = 0f..100f, enabled = enabled, onValueChangeFinished = save,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = title }
    )
}
