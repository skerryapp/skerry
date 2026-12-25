package dev.nfckey.applock

import android.app.UiModeManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** Android remembers the choice and uses it for every screen of this app. For an app, "auto" means whatever the phone uses. */
enum class Look(val label: String, val mode: Int) {
    SYSTEM("Follow system", UiModeManager.MODE_NIGHT_AUTO), LIGHT("Light", UiModeManager.MODE_NIGHT_NO), DARK("Dark", UiModeManager.MODE_NIGHT_YES)
}

@Composable
fun AppearanceRow() {
    val state by Repo.state.collectAsState()
    val sleep = state.asleep(SteadyClock.now(), Repo.zone())
    var look by remember { mutableStateOf(Repo.look) }
    var open by remember { mutableStateOf(false) }
    Row2("Appearance", look.label, if (sleep == null) "Light or dark colors" else "Dark in ${sleep.spoken}") { open = true }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Appearance") },
        text = {
            Column {
                Look.entries.forEach { l ->
                    Row(
                        Modifier.fillMaxWidth().selectable(look == l, role = Role.RadioButton) { look = l; Repo.look = l; open = false }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(look == l, null)
                        Text(l.label, Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
    )
}
