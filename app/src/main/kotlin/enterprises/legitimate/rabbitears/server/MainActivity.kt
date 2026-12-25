package enterprises.legitimate.rabbitears.server

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The server's address, state and log, with Start or Stop and the boot setting. */
class MainActivity : ComponentActivity() {
    private var allFiles by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { Status(allFiles, ::askAllFiles) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        allFiles = Environment.isExternalStorageManager()
    }

    // Android TV builds may lack the per-app screen, or both; the screen then shows the adb
    // command.
    private fun askAllFiles() {
        val app =
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                "package:$packageName".toUri(),
            )
        for (intent in listOf(app, Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))) {
            try {
                startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {}
        }
    }
}

@Composable
private fun Status(allFiles: Boolean, askAllFiles: () -> Unit) {
    val context = LocalContext.current
    val state by Server.state.collectAsStateWithLifecycle()
    val health by Server.health.collectAsStateWithLifecycle()
    val lines by Server.log.lines.collectAsStateWithLifecycle()
    val prefs = remember { Prefs(context) }
    var onBoot by remember { mutableStateOf(prefs.startOnBoot) }
    val log = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) log.scrollToItem(lines.lastIndex) }

    Column(Modifier.padding(48.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
        Text(
            address(context) ?: stringResource(R.string.no_network),
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            stringResource(
                when (state) {
                    ServerState.STOPPED -> R.string.state_stopped
                    ServerState.STARTING -> R.string.state_starting
                    ServerState.RUNNING -> R.string.state_running
                    ServerState.FAILED -> R.string.state_failed
                },
            ) +
                " · " +
                stringResource(
                    R.string.server_version,
                    health?.version ?: BuildConfig.SERVER_VERSION,
                ),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state == ServerState.STOPPED || state == ServerState.FAILED) {
                Button(onClick = { ServerService.start(context) }) {
                    Text(stringResource(R.string.start))
                }
            } else {
                Button(onClick = { ServerService.stop(context) }) {
                    Text(stringResource(R.string.stop))
                }
            }
            OutlinedButton(
                onClick = {
                    prefs.startOnBoot = !onBoot
                    onBoot = prefs.startOnBoot
                },
            ) {
                Text(
                    stringResource(R.string.start_on_boot) +
                        ": " +
                        stringResource(if (onBoot) R.string.on else R.string.off),
                )
            }
            if (!allFiles) {
                OutlinedButton(onClick = askAllFiles) { Text(stringResource(R.string.all_files)) }
            }
        }
        if (!allFiles) {
            Text(
                stringResource(
                    R.string.all_files_help,
                    "adb shell appops set ${context.packageName} MANAGE_EXTERNAL_STORAGE allow",
                ),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text(stringResource(R.string.log), style = MaterialTheme.typography.titleMedium)
        LazyColumn(state = log) {
            items(lines) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
        }
    }
}
