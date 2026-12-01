package ch.rolfwalker.wetter.ui.screens.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLocation
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PinDrop
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.SkyScene
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.store.NotifyPrefKey
import ch.rolfwalker.wetter.core.store.PlaceStore
import ch.rolfwalker.wetter.core.store.Preferences
import ch.rolfwalker.wetter.core.store.get
import ch.rolfwalker.wetter.notify.NotifySetup
import ch.rolfwalker.wetter.ui.screens.orte.PlaceSearchField
import ch.rolfwalker.wetter.ui.screens.topics.MutedText
import ch.rolfwalker.wetter.ui.screens.topics.PillButton
import ch.rolfwalker.wetter.ui.screens.topics.ToggleRow
import ch.rolfwalker.wetter.ui.theme.LocalPanelTint
import ch.rolfwalker.wetter.ui.theme.WxPanel
import ch.rolfwalker.wetter.ui.theme.panelTint
import kotlinx.coroutines.launch

/** Setup flow (Ort, Hinweise, Widgets, Fertig). */
object Onboarding {
    /** True until the user finished or skipped the setup once. */
    fun shouldShow(): Boolean = !Preferences.onboardingDone
}

private enum class Page { WELCOME, LOCATION, NOTIFICATIONS, WIDGETS, DONE }

/**
 * Setup flow (first launch, repeatable from Einstellungen → «Einrichtung wiederholen»; iOS `OnboardingView`):
 * place, notifications, widgets, done. Every permission is optional; nothing is requested before the user taps
 * the button on that page. [onDone] is called after the flow was finished or skipped (the flag is already set).
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val store = WetterApp.instance.weatherStore
    val settings = WetterApp.instance.settings
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pages = Page.entries
    val pager = rememberPagerState { pages.size }
    var busy by remember { mutableStateOf(false) }
    var locationDone by rememberSaveable { mutableStateOf(false) }
    var notificationsDone by rememberSaveable { mutableStateOf(false) }
    var notificationsMessage by rememberSaveable { mutableStateOf<String?>(null) }

    fun advance() = scope.launch { pager.animateScrollToPage(minOf(pager.currentPage + 1, pages.size - 1)) }
    fun finish() {
        settings.updateOnboardingDone(true)
        onDone()
    }

    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        store.locationService.markPermissionAsked()
        scope.launch {
            busy = true
            try {
                store.locateUser()
            } finally {
                busy = false
                locationDone = true
            }
            advance()
        }
    }

    fun notificationsResult(granted: Boolean) {
        notificationsDone = true
        NotifySetup.onAppStart(context.applicationContext)
        if (granted) {
            advance()
        } else {
            notificationsMessage = "Mitteilungen sind für Wetter CH blockiert. Du kannst sie in den Android-Einstellungen erlauben."
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notificationsResult(it) }

    BackHandler(enabled = pager.currentPage > 0) {
        scope.launch { pager.animateScrollToPage(pager.currentPage - 1) }
    }

    val tint = store.bundle?.current?.let { SkyScene.of(it.weatherCode, it.isDay == 1).panelTint }
    val page = pages[pager.currentPage]
    val primaryTitle = when (page) {
        Page.WELCOME -> "Los geht's"
        Page.LOCATION -> if (locationDone) "Weiter" else "Standort erlauben"
        Page.NOTIFICATIONS -> if (notificationsDone) "Weiter" else "Hinweise erlauben"
        Page.WIDGETS -> "Weiter"
        Page.DONE -> "Fertig"
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        CompositionLocalProvider(LocalPanelTint provides tint) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { index ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                            when (pages[index]) {
                                Page.WELCOME -> WelcomePage()
                                Page.LOCATION -> LocationPage(locationDone)
                                Page.NOTIFICATIONS -> NotificationsPage(notificationsMessage)
                                Page.WIDGETS -> WidgetsPage()
                                Page.DONE -> DonePage()
                            }
                        }
                    }
                }
                PageDots(pages.size, pager.currentPage)
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Button(
                        onClick = {
                            when (page) {
                                Page.WELCOME, Page.WIDGETS -> advance()
                                Page.LOCATION -> if (locationDone) {
                                    advance()
                                } else {
                                    locationLauncher.launch(
                                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                                    )
                                }
                                Page.NOTIFICATIONS -> when {
                                    notificationsDone -> advance()
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    else -> notificationsResult(NotificationManagerCompat.from(context).areNotificationsEnabled())
                                }
                                Page.DONE -> finish()
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp).heightIn(min = 52.dp),
                    ) { Text(primaryTitle) }
                    if (page != Page.DONE) {
                        TextButton(onClick = ::finish, modifier = Modifier.heightIn(min = 44.dp)) {
                            Text("Überspringen", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        Spacer(Modifier.height(44.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PageDots(count: Int, current: Int) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        repeat(count) { i ->
            Box(
                Modifier
                    .size(if (i == current) 9.dp else 7.dp)
                    .background(
                        if (i == current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                        CircleShape,
                    ),
            )
        }
    }
}

// region Pages

@Composable
private fun PageColumn(icon: ImageVector, title: String, text: String?, centered: Boolean = false, content: @Composable () -> Unit = {}) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = if (centered) Arrangement.spacedBy(20.dp, Alignment.CenterVertically) else Arrangement.spacedBy(20.dp),
    ) {
        Icon(icon, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        if (text != null) {
            Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        content()
    }
}

@Composable
private fun WelcomePage() = PageColumn(
    Icons.Rounded.WbCloudy, "Wetter CH",
    "Das Wetter für die Schweiz und die Welt: Prognose, Regenradar, Luft, Berge und Seen — ohne Konto und ohne Tracking.",
    centered = true,
)

@Composable
private fun LocationPage(done: Boolean) {
    val store = WetterApp.instance.weatherStore
    var home by remember { mutableStateOf(PlaceStore.loadHomePlace()) }
    fun pin(place: Place) {
        PlaceStore.saveHomePlace(place)
        home = place
    }
    PageColumn(
        Icons.Rounded.LocationOn, "Dein Ort",
        "Mit der Standortfreigabe zeigt die App das Wetter dort, wo du bist. Der Standort wird nur für die Abfrage verwendet.",
    ) {
        if (done) Text("Erledigt: ${store.ownPlace?.name ?: store.place.name}.", style = MaterialTheme.typography.bodyMedium)
        WxPanel {
            Text("Mein Standort oder gewählter Ort", style = MaterialTheme.typography.titleMedium)
            MutedText(
                "«Mein Standort» folgt dir per GPS. Wählst du in der App einen anderen Ort, bleibt er so lange sichtbar, " +
                    "bis du zurückwechselst. Der Home-Ort gilt, wenn kein GPS verfügbar ist, und für Widgets und Hinweise ohne Standort.",
            )
            Text(
                home?.let { "Home-Ort: ${it.name}" } ?: "Noch kein Home-Ort (Fallback: Bern).",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            PlaceSearchField(placeholder = "Home-Ort suchen", onSelect = ::pin, showRecents = true)
            PillButton("Aktuellen Ort als Home", { pin(store.ownPlace ?: store.place) }, icon = Icons.Rounded.PinDrop)
        }
    }
}

@Composable
private fun NotificationsPage(message: String?) {
    val settings = WetterApp.instance.settings
    PageColumn(
        Icons.Rounded.NotificationsActive, "Hinweise, wenn es zählt",
        "Wähle, wovor dich die App warnen soll. Weitere Meldungen wie Frost, UV, Pollenflug oder ein Morgenbriefing " +
            "schaltest du später in den Einstellungen ein.",
    ) {
        WxPanel {
            val rain = NotifyPrefKey.RAIN_SOON
            val warnings = NotifyPrefKey.WARNINGS
            ToggleRow(rain.label, settings.notifyPrefs[rain], { settings.updateNotify(rain, it) }, rain.hint)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ToggleRow(warnings.label, settings.notifyPrefs[warnings], { settings.updateNotify(warnings, it) }, warnings.hint)
        }
        MutedText("Die App prüft Regen und Warnungen selbst im Hintergrund und meldet sich lokal — ohne Server und ohne Konto.")
        if (message != null) Text(message, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun WidgetsPage() = PageColumn(Icons.Rounded.Widgets, "Widgets", null) {
    WxPanel {
        Tip(Icons.Rounded.AddLocation, "Widget hinzufügen", "Halte den Startbildschirm gedrückt, tippe auf «Widgets» und suche «Wetter CH». Ziehe das Widget an die gewünschte Stelle.")
        Tip(Icons.Rounded.Tune, "Wetter und Mond", "Es gibt Widgets für das Wetter und für den Mond. Halte ein Widget gedrückt, um seine Grösse oder Einstellungen zu ändern.")
        Tip(Icons.Rounded.NotificationsActive, "Laufende Mitteilung", "Kommt Regen oder gilt eine Unwetterwarnung, zeigt die App eine laufende Mitteilung — ab Android 16 als Live-Update in der Statusleiste.")
    }
}

@Composable
private fun DonePage() = PageColumn(
    Icons.Rounded.CheckCircle, "Alles bereit",
    "Die Einrichtung findest du später unter Einstellungen → «Einrichtung wiederholen».",
) {
    WxPanel {
        Tip(Icons.Rounded.CalendarMonth, "Termine", "Unter Mehr → Termine siehst du das Wetter zu deinen Kalender-Terminen.")
        Tip(Icons.Rounded.Settings, "Meldungen", "Frost, UV, Pollenflug, Morgenbriefing und Wetteränderungen schaltest du in den Einstellungen unter «Meldungen» ein.")
    }
}

@Composable
private fun Tip(icon: ImageVector, title: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            MutedText(text)
        }
    }
}

// endregion
