package ch.rolfwalker.wetter.notify

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import ch.rolfwalker.wetter.BuildConfig
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.notify.push.PushDiagnostics
import ch.rolfwalker.wetter.notify.push.PushRegistrar
import ch.rolfwalker.wetter.core.api.Http
import ch.rolfwalker.wetter.core.api.WeatherApi
import ch.rolfwalker.wetter.core.logic.SettingsMeta
import ch.rolfwalker.wetter.core.store.NotifyPrefKey
import ch.rolfwalker.wetter.core.store.PlaceStore
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.ui.theme.WxPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault())

private fun clock(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)

private enum class Permission { GRANTED, DENIED, NOT_ASKED }

private fun permission(context: Context, asked: Boolean): Permission {
    if (Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return if (asked) Permission.DENIED else Permission.NOT_ASKED
    return if (Notifier.canPost(context)) Permission.GRANTED else Permission.DENIED
}

private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

/** "Meldungen" section of Einstellungen (rain soon, warnings, pollen, live notification, diagnostics). Owned by the notify agent. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotificationSettingsSection() {
    val context = LocalContext.current
    val settings = WetterApp.instance.settings
    val scope = rememberCoroutineScope()

    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    var asked by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var busy by remember { mutableStateOf(false) }

    var warningLevel by remember { mutableIntStateOf(NotifySettings.warningMinLevel) }
    var briefMinute by remember { mutableIntStateOf(NotifySettings.briefMinute) }
    var quiet by remember { mutableStateOf(NotifySettings.quiet) }
    var editTime by remember { mutableStateOf<String?>(null) }

    val perm = remember(refresh, asked) { permission(context, asked) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        asked = true
        refresh++
        if (!granted) message = "Mitteilungen sind aus. In den Systemeinstellungen → Apps → Wetter CH → Benachrichtigungen erlauben." to false
        NotifySetup.settingsChanged(context)
    }

    /** Switching something on: ask for permission (Android 13+) when undecided. */
    fun ensurePermission() {
        if (perm == Permission.GRANTED) return
        if (Build.VERSION.SDK_INT >= 33 && perm == Permission.NOT_ASKED) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        else message = "Mitteilungen sind blockiert. In den Systemeinstellungen erlauben." to false
    }

    fun changed(on: Boolean) {
        if (on) ensurePermission()
        NotifySetup.settingsChanged(context)
        refresh++
    }

    val serverPush = remember(refresh) { PushRegistrar.isServerActive() }

    WxPanel {
        WxCardTitle(
            "Meldungen",
            icon = Icons.Outlined.Notifications,
            subtitle = if (serverPush) {
                "Der Server prüft alle 10 Minuten für deinen Standort und schickt Meldungen per Push (Firebase)."
            } else {
                "Die App prüft etwa alle 15 Minuten im Hintergrund für deinen Standort und meldet sich lokal."
            },
        )

        PermissionBanner(perm, onAsk = { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }, onOpen = { openNotificationSettings(context) })

        // Topics
        val prefs = settings.notifyPrefs
        ToggleRow(NotifyPrefKey.RAIN_SOON.label, NotifyPrefKey.RAIN_SOON.hint, prefs.rainSoon) {
            settings.updateNotify(NotifyPrefKey.RAIN_SOON, it); changed(it)
        }
        ToggleRow(NotifyPrefKey.WARNINGS.label, NotifyPrefKey.WARNINGS.hint, prefs.warnings) {
            settings.updateNotify(NotifyPrefKey.WARNINGS, it); changed(it)
        }
        if (prefs.warnings) {
            WarningLevelPicker(warningLevel) {
                warningLevel = it
                NotifySettings.warningMinLevel = it
            }
        }
        ToggleRow("Tagesbericht", "Kurzer Überblick über den Tag zur gewählten Zeit", prefs.dailyBrief) {
            settings.updateNotify(NotifyPrefKey.DAILY_BRIEF, it); changed(it)
        }
        if (prefs.dailyBrief) {
            if (serverPush) {
                Text(
                    "Per Server-Push kommt der Tagesbericht morgens zwischen 06:00 und 09:00.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp),
                )
            } else {
                TimeRow("Uhrzeit", clock(briefMinute)) { editTime = "brief" }
            }
        }
        ToggleRow(
            "Pollenwarnung",
            if (serverPush) "Meldung vom Server ab «Mässig» an der nächsten Messstation (tagsüber, einmal pro Tag und Stufe)."
            else "Lokale Meldung, sobald eine Pollenart «Stark» erreicht (höchstens einmal pro Art und Tag).",
            settings.pollenAlerts,
        ) {
            settings.updatePollenAlerts(it); changed(it)
        }

        HorizontalDivider()
        Text("Laufende Mitteilung", style = MaterialTheme.typography.titleMedium)
        Text(
            if (Build.VERSION.SDK_INT >= 36) "Als Live-Update in der Statusleiste und auf dem Sperrbildschirm, für deinen Standort."
            else "Als laufende Mitteilung in der Benachrichtigungsleiste, für deinen Standort.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val live = settings.liveActivities
        for (option in SettingsMeta.liveActivityOptions) {
            val on = if (option.id == "rain") live.rain else live.warning
            ToggleRow(option.label, option.hint, on) { value ->
                val next = if (option.id == "rain") live.copy(rain = value) else live.copy(warning = value)
                settings.updateLiveActivities(next)
                if (!value) LiveUpdates.end(context, if (option.id == "rain") LiveKind.RAIN else LiveKind.WARNING, linger = false)
                changed(value)
            }
        }

        HorizontalDivider()
        var lockScreen by remember { mutableStateOf(NotifySettings.lockScreen) }
        ToggleRow(
            "Auf dem Sperrbildschirm anzeigen",
            "Gilt für Meldungen und die laufende Mitteilung. Die Android-Einstellungen für den Sperrbildschirm haben Vorrang.",
            lockScreen,
        ) {
            lockScreen = it
            NotifySettings.lockScreen = it
        }
        TextButton(onClick = { openNotificationSettings(context) }) { Text("Android-Mitteilungseinstellungen öffnen") }

        HorizontalDivider()
        ToggleRow(
            "Ruhezeiten",
            "Keine Meldungen in dieser Zeit, ausser orangen und roten Unwetterwarnungen und Gewittern. Zurückgehaltene Meldungen folgen danach, solange sie noch gültig sind.",
            quiet.enabled,
        ) {
            quiet = quiet.copy(enabled = it)
            NotifySettings.quiet = quiet
        }
        if (quiet.enabled) {
            TimeRow("Von", clock(quiet.start)) { editTime = "quietStart" }
            TimeRow("Bis", clock(quiet.end)) { editTime = "quietEnd" }
        }

        HorizontalDivider()
        Diagnostics(perm, refresh)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    message = sendTest(context)
                    busy = false
                    refresh++
                }
            }) {
                Icon(Icons.Outlined.NotificationsActive, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (BuildConfig.HAS_FIREBASE) "Testmitteilung (lokal)" else "Testmitteilung")
            }
            if (BuildConfig.HAS_FIREBASE) {
                Button(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        message = runCatching { withContext(Dispatchers.Default) { PushDiagnostics.sendServerTest(context) } }
                            .getOrElse { "Fehler: ${it.message}" to false }
                        busy = false
                        refresh++
                    }
                }) {
                    Icon(Icons.Outlined.CloudQueue, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Testmitteilung vom Server")
                }
                OutlinedButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        val result = runCatching { withContext(Dispatchers.Default) { PushRegistrar.sync(context, force = true) } }
                            .getOrElse { "Fehler: ${it.message}" }
                        message = "Server-Anmeldung: $result" to (!result.contains("fehlgeschlagen") && !result.startsWith("Kein"))
                        busy = false
                        refresh++
                    }
                }) { Text("Neu anmelden") }
            }
            OutlinedButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    val result = runCatching { withContext(Dispatchers.Default) { NotifyCheck.run(context) } }.getOrElse { "Fehler: ${it.message}" }
                    message = "Prüfung: $result" to true
                    busy = false
                    refresh++
                }
            }) {
                Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Jetzt prüfen")
            }
            if (live.rain && perm == Permission.GRANTED) {
                TextButton(onClick = {
                    LiveUpdates.preview(context, PlaceStore.loadWidgetPlace().name)
                    message = "Beispiel «Regen im Anmarsch» angezeigt (endet nach 10 Minuten)." to true
                }) { Text("Laufende Mitteilung zeigen") }
            }
        }
        message?.let { (text, ok) ->
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            )
        }
    }

    editTime?.let { which ->
        val initial = when (which) {
            "brief" -> briefMinute
            "quietStart" -> quiet.start
            else -> quiet.end
        }
        TimeDialog(
            title = when (which) {
                "brief" -> "Tagesbericht"
                "quietStart" -> "Ruhezeit von"
                else -> "Ruhezeit bis"
            },
            minute = initial,
            onDismiss = { editTime = null },
            onConfirm = { m ->
                when (which) {
                    "brief" -> { briefMinute = m; NotifySettings.briefMinute = m }
                    "quietStart" -> { quiet = quiet.copy(start = m); NotifySettings.quiet = quiet }
                    else -> { quiet = quiet.copy(end = m); NotifySettings.quiet = quiet }
                }
                editTime = null
            },
        )
    }
}

/** «Testmitteilung»: real current weather of the own place, posted at once (no quiet hours, no dedupe). */
private suspend fun sendTest(context: Context): Pair<String, Boolean> {
    if (!Notifier.canPost(context)) return "Mitteilungen sind aus. In den Systemeinstellungen erlauben." to false
    return try {
        val wp = withContext(Dispatchers.IO) { PlaceStore.loadWidgetPlace() }
        val bundle = withContext(Dispatchers.IO) { PlaceStore.loadCachedBundle(wp.place) } ?: WeatherApi.fetchWeatherLite(wp.place)
        val notice = NotifyEngine.testNotice(bundle, wp.name, Instant.now())
        val ok = withContext(Dispatchers.Default) { Notifier.post(context.applicationContext, notice) }
        if (ok) "Testmitteilung gesendet." to true else "Testmitteilung konnte nicht angezeigt werden." to false
    } catch (e: Exception) {
        if (Http.isCancellation(e)) throw e
        "Wetterdaten nicht erreichbar — Testmitteilung nicht gesendet." to false
    }
}

@Composable
private fun PermissionBanner(perm: Permission, onAsk: () -> Unit, onOpen: () -> Unit) {
    if (perm == Permission.GRANTED) return
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (perm == Permission.NOT_ASKED) "Mitteilungen noch nicht erlaubt" else "Mitteilungen blockiert",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                if (perm == Permission.NOT_ASKED) "Erlaube Mitteilungen, damit Regen, Warnungen und Pollen gemeldet werden."
                else "Wetter CH darf keine Mitteilungen zeigen. In den Systemeinstellungen erlauben.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (perm == Permission.NOT_ASKED && Build.VERSION.SDK_INT >= 33) {
                Button(onClick = onAsk) { Text("Erlauben") }
            } else {
                Button(onClick = onOpen) { Text("Einstellungen öffnen") }
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun TimeRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = onClick) { Text(value, style = MaterialTheme.typography.titleMedium) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WarningLevelPicker(level: Int, onChange: (Int) -> Unit) {
    val options = listOf(2 to "Gelb", 3 to "Orange", 4 to "Rot")
    Column(Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Melden ab Stufe", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, (value, label) ->
                SegmentedButton(
                    selected = level == value,
                    onClick = { onChange(value) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                ) { Text("$label ($value)") }
            }
        }
        Text(
            when (level) {
                2 -> "Gefahr mässig, erheblich und gross"
                3 -> "Gefahr erheblich und gross"
                else -> "Nur Gefahr gross"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(title: String, minute: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    val state = rememberTimePickerState(initialHour = minute / 60, initialMinute = minute % 60, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimePicker(state = state) },
        confirmButton = { TextButton(onClick = { onConfirm(state.hour * 60 + state.minute) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun Diagnostics(perm: Permission, refresh: Int) {
    val context = LocalContext.current
    val rows = remember(refresh, perm) {
        val list = mutableListOf<Triple<String, String, Boolean>>()
        list += Triple(
            "Mitteilungen",
            when (perm) {
                Permission.GRANTED -> "Erlaubt"
                Permission.DENIED -> "Blockiert"
                Permission.NOT_ASKED -> "Noch nicht gefragt"
            },
            perm == Permission.GRANTED,
        )
        LiveUpdates.canPromote(context)?.let { list += Triple("Live-Updates", if (it) "Erlaubt" else "Aus — in den App-Benachrichtigungen erlauben", it) }
        list += PushDiagnostics.localRows()
        val needed = NotifySettings.needsBackgroundCheck()
        val serverPush = PushRegistrar.isServerActive()
        list += Triple(
            "Hintergrundprüfung",
            when {
                needed && serverPush -> "Etwa alle 15 Minuten, nur laufende Mitteilung"
                needed -> "Etwa alle 15 Minuten"
                serverPush -> "Aus (Server-Push)"
                else -> "Aus (nichts eingeschaltet)"
            },
            true,
        )
        val last = NotifySettings.lastCheckAt
        list += Triple(
            "Letzte Prüfung",
            last?.let { "${STAMP.format(it)} · ${NotifySettings.lastCheckResult ?: ""}".trimEnd(' ', '·') } ?: "Noch keine",
            last == null || !needed || Instant.now().epochSecond - last.epochSecond < 3 * 3600,
        )
        list += Triple("Letzte Meldung", NotifySettings.lastPostedAt?.let { STAMP.format(it) } ?: "Noch keine", true)
        list += Triple("Ort", PlaceStore.loadWidgetPlace().name, true)
        val pm = context.getSystemService(PowerManager::class.java)
        val unrestricted = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        list += Triple("Akku", if (unrestricted) "Nicht eingeschränkt" else "Optimiert — Prüfungen können sich verzögern", true)
        list
    }
    var server by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    LaunchedEffect(refresh) {
        server = if (BuildConfig.HAS_FIREBASE) Triple("Server", "Wird abgefragt …", true) else null
        if (BuildConfig.HAS_FIREBASE) server = withContext(Dispatchers.IO) { PushDiagnostics.serverRow() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Zustellung prüfen", style = MaterialTheme.typography.titleMedium)
        for ((title, value, ok) in rows) DiagnosticRow(title, value, ok)
        server?.let { (title, value, ok) -> DiagnosticRow(title, value, ok) }
    }
}

@Composable
private fun DiagnosticRow(title: String, value: String, ok: Boolean) {
    val icon: ImageVector = if (ok) Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber
    val tint = if (ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(18.dp).padding(top = 2.dp), tint = tint)
        Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(120.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
    }
}
