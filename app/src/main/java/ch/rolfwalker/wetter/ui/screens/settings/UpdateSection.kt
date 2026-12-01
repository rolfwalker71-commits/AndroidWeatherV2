package ch.rolfwalker.wetter.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.PlaceTime
import ch.rolfwalker.wetter.ui.screens.topics.MutedText
import ch.rolfwalker.wetter.ui.screens.topics.PillButton
import ch.rolfwalker.wetter.ui.screens.topics.PillKind
import ch.rolfwalker.wetter.ui.theme.IconTone
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.update.Updater
import kotlinx.coroutines.launch

/** "App-Update": latest GitHub release, download and install through the PackageInstaller. */
@Composable
fun UpdateSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { Updater.check() }

    WxCardTitle("App-Update", Icons.Rounded.SystemUpdate, IconTone.WEEK, subtitle = "Installiert: Version ${Updater.currentVersion}")
    when (val state = Updater.state) {
        Updater.State.Idle, Updater.State.Checking -> {
            CircularProgressIndicator(strokeWidth = 2.dp)
            MutedText("Suche nach Updates …")
        }
        Updater.State.UpToDate -> {
            Text("Wetter CH ist aktuell.", style = MaterialTheme.typography.bodyLarge)
            PillButton("Erneut prüfen", { scope.launch { Updater.check(force = true) } }, kind = PillKind.OUTLINE)
        }
        is Updater.State.Available -> {
            val r = state.release
            Text("Neue Version verfügbar: ${r.name}", style = MaterialTheme.typography.bodyLarge)
            MutedText(releaseLine(r))
            if (r.notes.isNotBlank()) Text(r.notes.trim().take(600), style = MaterialTheme.typography.bodyMedium)
            if (Updater.canInstall(context)) {
                PillButton("Herunterladen und installieren", { scope.launch { Updater.downloadAndInstall(context.applicationContext, r) } }, kind = PillKind.PRIMARY)
            } else {
                MutedText("Android muss die Installation aus dieser App einmal erlauben.")
                PillButton("Installation erlauben", { Updater.openInstallPermission(context) }, kind = PillKind.PRIMARY)
            }
        }
        is Updater.State.Downloading -> {
            Text("Version ${state.release.name} wird geladen …", style = MaterialTheme.typography.bodyLarge)
            LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            MutedText("${(state.progress * 100).toInt()} %")
        }
        is Updater.State.Installing -> {
            Text("Installation wird gestartet …", style = MaterialTheme.typography.bodyLarge)
            MutedText("Android fragt nach einer Bestätigung.")
        }
        is Updater.State.Failed -> {
            Text(state.message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Nochmals versuchen", { scope.launch { Updater.downloadAndInstall(context.applicationContext, state.release) } }, kind = PillKind.PRIMARY)
            }
        }
    }
}

/** "Veröffentlicht 01.12.2026 · 12.4 MB" */
private fun releaseLine(r: Updater.Release): String {
    val parts = ArrayList<String>()
    r.publishedAt?.let { PlaceTime.parseInstant(it) }?.let { at ->
        val p = PlaceTime.parts(at, null)
        parts += "Veröffentlicht ${PlaceTime.twoDigits(p.day)}.${PlaceTime.twoDigits(p.month)}.${p.year}"
    }
    if (r.size > 0) parts += "${Format.fixed(r.size / 1_048_576.0, 1)} MB"
    return parts.joinToString(" · ").ifEmpty { r.tag }
}

