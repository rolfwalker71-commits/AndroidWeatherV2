package ch.rolfwalker.wetter.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.Nav
import ch.rolfwalker.wetter.core.logic.SectionID
import ch.rolfwalker.wetter.core.logic.TopicID
import ch.rolfwalker.wetter.core.model.ThemePreference
import ch.rolfwalker.wetter.notify.NotifySetup
import ch.rolfwalker.wetter.widget.WidgetSetup

/** Shell state that survives configuration changes. */
class ShellViewModel : ViewModel() {
    val ui = UiState()
    var launch by mutableStateOf<LaunchRequest?>(null)
}

class MainActivity : ComponentActivity() {
    private val shell: ShellViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = WetterApp.instance
        NotifySetup.onAppStart(applicationContext)
        registerBundleListener(app)
        app.weatherStore.start()
        if (savedInstanceState == null) shell.launch = parseLaunch(intent)

        setContent {
            WetterRoot(shell.ui, shell.launch, onLaunchHandled = { shell.launch = null })
            SystemBars(app.settings.theme)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        parseLaunch(intent)?.let { shell.launch = it }
    }

    /** Status / navigation bar icons follow the app theme, not only the system one. */
    @androidx.compose.runtime.Composable
    private fun SystemBars(theme: ThemePreference) {
        val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
        val dark = when (theme) {
            ThemePreference.DARK -> true
            ThemePreference.LIGHT -> false
            ThemePreference.SYSTEM -> systemDark
        }
        DisposableEffect(dark) {
            val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            onDispose {}
        }
    }

    companion object {
        private var listenerRegistered = false

        /** Widgets and the ongoing notification follow every successful load (once per process). */
        private fun registerBundleListener(app: WetterApp) {
            if (listenerRegistered) return
            listenerRegistered = true
            app.weatherStore.addBundleListener { _, isOwnPlace ->
                if (isOwnPlace) NotifySetup.onBundleLoaded(app)
                WidgetSetup.refreshAll(app)
            }
        }

        /**
         * Debug start arguments like iOS `DebugLaunch`:
         * `adb shell am start -n ch.rolfwalker.wetter/.ui.MainActivity --es section woche --es topic wind --ei day 2 --ez moon true`,
         * plus deep links (`wetter://luft`, `…/#jetzt`) from notifications and widgets.
         */
        fun parseLaunch(intent: Intent?): LaunchRequest? {
            intent ?: return null
            val extras = intent.extras
            val routeSection = intent.dataString?.let { Nav.parseRoute(it).section }
            val section = extras?.getString("section")?.let { SectionID.from(it.lowercase()) ?: Nav.parseRouteHash(it).section } ?: routeSection
            val topic = extras?.getString("topic")?.let { TopicID.from(it.lowercase()) }
            val day = if (extras?.containsKey("day") == true) extras.getInt("day", -1).takeIf { it >= 0 } ?: extras.getString("day")?.toIntOrNull() else null
            val moon = extras?.getBoolean("moon", false) == true || extras?.getString("moon") == "true"
            if (section == null && topic == null && day == null && !moon) return null
            return LaunchRequest(section, topic, day, moon)
        }
    }
}
