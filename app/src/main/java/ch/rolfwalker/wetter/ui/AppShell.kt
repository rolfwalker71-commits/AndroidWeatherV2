package ch.rolfwalker.wetter.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.DataFreshness
import ch.rolfwalker.wetter.core.logic.HeaderLogic
import ch.rolfwalker.wetter.core.logic.Nav
import ch.rolfwalker.wetter.core.logic.SectionID
import ch.rolfwalker.wetter.core.logic.SkyScene
import ch.rolfwalker.wetter.core.logic.TopicID
import ch.rolfwalker.wetter.core.model.ThemePreference
import ch.rolfwalker.wetter.core.store.LocationService
import ch.rolfwalker.wetter.ui.components.PlaceBadge
import ch.rolfwalker.wetter.ui.components.PlaceSearchField
import ch.rolfwalker.wetter.ui.components.WxPage
import ch.rolfwalker.wetter.ui.components.WxSheet
import ch.rolfwalker.wetter.ui.components.isPlaceBound
import ch.rolfwalker.wetter.ui.components.navTone
import ch.rolfwalker.wetter.ui.components.vector
import ch.rolfwalker.wetter.ui.screens.jetzt.JetztScreen
import ch.rolfwalker.wetter.ui.screens.jetzt.MoonDetailSheet
import ch.rolfwalker.wetter.ui.screens.luft.LuftScreen
import ch.rolfwalker.wetter.ui.screens.mehr.MehrScreen
import ch.rolfwalker.wetter.ui.screens.onboarding.Onboarding
import ch.rolfwalker.wetter.ui.screens.onboarding.OnboardingScreen
import ch.rolfwalker.wetter.ui.screens.orte.FavoritenScreen
import ch.rolfwalker.wetter.ui.screens.orte.VergleichScreen
import ch.rolfwalker.wetter.ui.screens.prognose.PrognoseScreen
import ch.rolfwalker.wetter.ui.screens.radar.RadarScreen
import ch.rolfwalker.wetter.ui.screens.settings.EinstellungenScreen
import ch.rolfwalker.wetter.ui.screens.topics.TopicContent
import ch.rolfwalker.wetter.ui.screens.woche.DayDetailSheet
import ch.rolfwalker.wetter.ui.screens.woche.WocheScreen
import ch.rolfwalker.wetter.ui.theme.LocalPanelTint
import ch.rolfwalker.wetter.ui.theme.LocalWx
import ch.rolfwalker.wetter.ui.theme.ThemeMode
import ch.rolfwalker.wetter.ui.theme.WetterTheme
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.ui.theme.WxPanel
import ch.rolfwalker.wetter.ui.theme.panelTint
import ch.rolfwalker.wetter.ui.theme.stops
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Pages that carry the sky's colour (wash at the top, tinted panels). */
private val skySections = setOf(SectionID.JETZT, SectionID.VERLAUF, SectionID.WOCHE)

/** Start arguments for screenshots / verification (iOS `DebugLaunch`), from intent extras or a deep link. */
data class LaunchRequest(
    val section: SectionID? = null,
    val topic: TopicID? = null,
    val day: Int? = null,
    val moon: Boolean = false,
)

fun ThemePreference.toMode(): ThemeMode = when (this) {
    ThemePreference.LIGHT -> ThemeMode.LIGHT
    ThemePreference.DARK -> ThemeMode.DARK
    ThemePreference.SYSTEM -> ThemeMode.SYSTEM
}

/** Whole app: theme, onboarding or the shell with header, pages, navigation and sheets. */
@Composable
fun WetterRoot(ui: UiState, launch: LaunchRequest?, onLaunchHandled: () -> Unit) {
    val settings = WetterApp.instance.settings
    WetterTheme(mode = settings.theme.toMode()) {
        CompositionLocalProvider(LocalUi provides ui) {
            LaunchedEffect(Unit) { if (Onboarding.shouldShow()) ui.onboarding = true }
            if (ui.onboarding) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    OnboardingScreen(onDone = {
                        ui.onboarding = false
                        val store = WetterApp.instance.weatherStore
                        if (store.locationService.hasPermission) store.locate()
                    })
                }
            } else {
                AppShell(ui)
            }
            LaunchedEffect(launch) {
                if (launch != null) {
                    applyLaunch(ui, launch)
                    onLaunchHandled()
                }
            }
        }
    }
}

private suspend fun applyLaunch(ui: UiState, launch: LaunchRequest) {
    val store = WetterApp.instance.weatherStore
    launch.section?.let { ui.goSection(it) }
    if (launch.topic == null && launch.day == null && !launch.moon) return
    // Sheets need the bundle: wait for the first load.
    withTimeoutOrNull(20_000) {
        snapshotFlow { store.bundle != null && !store.loading && !store.locating }.first { it }
    }
    launch.topic?.let { ui.openTopic(it) }
    launch.day?.let { index -> store.bundle?.days?.getOrNull(index)?.let { ui.selectedDay = it } }
    if (launch.moon) ui.moonOpen = true
}

@Composable
private fun AppShell(ui: UiState) {
    val store = WetterApp.instance.weatherStore
    val location = store.locationService
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        location.markPermissionAsked()
        if (result.values.any { it }) store.locate()
    }
    val requestLocation = {
        permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
    }
    LaunchedEffect(Unit) {
        if (location.status == LocationService.Status.NOT_DETERMINED) requestLocation()
    }
    var lastPlace by remember { mutableIntStateOf(0) }
    LaunchedEffect(store.place.key) {
        if (lastPlace++ > 0) ui.clearSelection()
    }
    BackHandler(enabled = ui.section != SectionID.JETZT) { ui.back() }

    val bundle = store.bundle
    val scene = bundle?.current?.let { SkyScene.of(it.weatherCode, it.isDay == 1) }
    val skyPage = ui.section in skySections && scene != null
    val dark = LocalWx.current.isDark

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val rail = maxWidth >= 600.dp
        Row(Modifier.fillMaxSize()) {
            if (rail) NavRail(ui)
            Box(Modifier.weight(1f).fillMaxHeight()) {
                SkyWash(if (skyPage) scene else null, dark)
                CompositionLocalProvider(LocalPanelTint provides if (skyPage) scene?.panelTint else null) {
                    ShellContent(ui, rail, onLocate = {
                        if (location.hasPermission) store.locate() else requestLocation()
                    })
                }
            }
        }
    }

    ui.selectedDay?.let { day ->
        DayDetailSheet(day, onSelect = { ui.selectedDay = it }, onDismiss = { ui.selectedDay = null })
    }
    if (ui.moonOpen) MoonDetailSheet(onDismiss = { ui.moonOpen = false })
    ui.topic?.let { topic ->
        WxSheet(title = topic.title, onDismiss = { ui.closeTopic() }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (topic.isPlaceBound) PlaceBadge(showsReturn = false)
                TopicContent(topic)
            }
        }
    }
}

/** Soft glow of the current sky at the top of Jetzt / Prognose / Woche, fading into the background. */
@Composable
private fun SkyWash(scene: SkyScene?, dark: Boolean) {
    val stops = scene?.stops
    val top by animateColorAsState(stops?.get(1)?.copy(alpha = if (dark) 0.45f else 0.55f) ?: Color.Transparent, tween(600), label = "wash")
    val mid by animateColorAsState(stops?.get(2)?.copy(alpha = if (dark) 0.18f else 0.22f) ?: Color.Transparent, tween(600), label = "wash2")
    Box(
        Modifier
            .fillMaxWidth()
            .height(560.dp)
            .background(Brush.verticalGradient(0f to top, 0.45f to mid, 1f to Color.Transparent)),
    )
}

@Composable
private fun ShellContent(ui: UiState, rail: Boolean, onLocate: () -> Unit) {
    val store = WetterApp.instance.weatherStore
    // Search and place badge slide away while the page scrolls down and come back on the way up.
    var collapsibleHeight by remember { mutableFloatStateOf(0f) }
    var offset by remember { mutableFloatStateOf(0f) }
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0) return Offset.Zero
                val next = (offset + available.y).coerceIn(-collapsibleHeight, 0f)
                val used = next - offset
                offset = next
                return Offset(0f, used)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0) {
                    if (consumed.y > 0) offset = (offset + consumed.y).coerceIn(-collapsibleHeight, 0f)
                    return Offset.Zero
                }
                val next = (offset + available.y).coerceIn(-collapsibleHeight, 0f)
                val used = next - offset
                offset = next
                return Offset(0f, used)
            }
        }
    }
    LaunchedEffect(ui.section) { offset = 0f }

    Column(Modifier.fillMaxSize().nestedScroll(connection)) {
        Header(
            onLocate = onLocate,
            collapsible = {
                Column(
                    Modifier
                        .onSizeChanged { collapsibleHeight = it.height.toFloat() }
                        .padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PlaceSearchField(onSelect = { store.select(it) }, showFavoriteStar = true)
                    if (ui.section.isPlaceBound) PlaceBadge()
                    store.error?.let { ErrorBanner(it) }
                }
            },
            offset = offset,
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Crossfade(ui.section, label = "page") { section -> Page(section, ui) }
        }
        if (!rail) BottomBar(ui)
    }
}

@Composable
private fun Header(onLocate: () -> Unit, collapsible: @Composable () -> Unit, offset: Float) {
    val store = WetterApp.instance.weatherStore
    val status = HeaderLogic.status(store.bundle, store.stale, store.isOffline, store.now)
    Column(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(top = 6.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    when (status?.icon) {
                        DataFreshness.Icon.OFFLINE -> Icon(Icons.Rounded.CloudOff, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        DataFreshness.Icon.WARNING -> Icon(Icons.Rounded.Warning, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        null -> {}
                    }
                    Text(
                        status?.label ?: "Wetter",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    "Schweiz & Welt",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.semantics { heading() },
                )
            }
            BarButton(busy = store.locating, label = "Standort", onClick = onLocate) {
                Icon(Icons.Rounded.MyLocation, "Standort")
            }
            BarButton(busy = store.loading, label = "Aktualisieren", onClick = { store.scope.launch { store.refresh() } }) {
                Icon(Icons.Rounded.Refresh, "Aktualisieren")
            }
        }
        Box(
            Modifier
                .clipToBounds()
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val h = (placeable.height + offset).toInt().coerceAtLeast(0)
                    layout(placeable.width, h) { placeable.place(0, offset.toInt()) }
                },
        ) { collapsible() }
    }
}

@Composable
private fun BarButton(busy: Boolean, label: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    FilledTonalIconButton(
        onClick = onClick,
        enabled = !busy,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            icon()
        }
    }
}

@Composable
private fun ErrorBanner(text: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.Info, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Page(section: SectionID, ui: UiState) {
    when (section) {
        SectionID.JETZT -> JetztScreen()
        SectionID.VERLAUF -> PrognoseScreen()
        SectionID.WOCHE -> WocheScreen()
        SectionID.LUFT -> LuftScreen()
        SectionID.RADAR -> RadarScreen()
        SectionID.MEHR -> MehrScreen(onOpenSection = { ui.goSection(it) }, onOpenTopic = { ui.openTopic(it) })
        SectionID.FAVORITEN -> FavoritenScreen(onOpenPlace = { ui.goSection(SectionID.JETZT) })
        SectionID.VERGLEICH -> VergleichScreen()
        SectionID.EINSTELLUNGEN -> EinstellungenScreen(onRestartSetup = { ui.onboarding = true })
        SectionID.WIDGET -> WidgetHint()
    }
}

/** The widget page of iOS previews widgets; on Android they are added from the home screen. */
@Composable
private fun WidgetHint() {
    WxPage {
        WxPanel {
            WxCardTitle("Widgets")
            Text(
                "Lange auf eine freie Stelle des Startbildschirms tippen, «Widgets» wählen und «Wetter CH» suchen. " +
                    "Die Widgets zeigen deinen Standort oder einen Favoriten.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun BottomBar(ui: UiState) {
    val dark = LocalWx.current.isDark
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Nav.navItems.forEach { item ->
            val current = Nav.isCurrent(item.id, ui.section, Nav.Surface.DOCK)
            val tone = item.id.navTone.color(dark)
            NavigationBarItem(
                selected = current,
                onClick = { ui.goSection(item.id) },
                icon = { Icon(item.icon.vector(current), null) },
                label = { Text(item.label, maxLines = 1) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = tone,
                    unselectedIconColor = tone.copy(alpha = 0.8f),
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = tone.copy(alpha = 0.18f),
                ),
            )
        }
    }
}

@Composable
private fun NavRail(ui: UiState) {
    val dark = LocalWx.current.isDark
    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.widthIn(min = 88.dp)) {
        Column(Modifier.fillMaxHeight().navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
            Nav.railItems.forEach { item ->
                val current = Nav.isCurrent(item.id, ui.section, Nav.Surface.RAIL)
                val tone = item.id.navTone.color(dark)
                NavigationRailItem(
                    selected = current,
                    onClick = { ui.goSection(item.id) },
                    icon = { Icon(item.icon.vector(current), null) },
                    label = { Text(item.railLabel, maxLines = 1) },
                    colors = NavigationRailItemDefaults.colors(
                        selectedIconColor = tone,
                        unselectedIconColor = tone.copy(alpha = 0.8f),
                        indicatorColor = tone.copy(alpha = 0.18f),
                    ),
                )
            }
        }
    }
}
