package ch.rolfwalker.wetter.ui.screens.onboarding

import androidx.compose.runtime.Composable

/** Setup flow (Ort, Hinweise, Widgets, Fertig). Owned by screens-B. */
object Onboarding {
    /** True until the user finished or skipped the setup once. */
    fun shouldShow(): Boolean = false
}

@Composable
fun OnboardingScreen(onDone: () -> Unit) {}
