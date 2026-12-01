package ch.rolfwalker.wetter.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import ch.rolfwalker.wetter.core.logic.SectionID
import ch.rolfwalker.wetter.core.logic.TopicID
import ch.rolfwalker.wetter.core.model.DayPoint

/** Navigation and sheet state of the shell (iOS `UIState`): page, topic sheet, day sheet, moon sheet. */
@Stable
class UiState {
    var section: SectionID by mutableStateOf(SectionID.JETZT)
        private set
    var topic: TopicID? by mutableStateOf(null)
        private set
    var selectedDay: DayPoint? by mutableStateOf(null)
    var moonOpen: Boolean by mutableStateOf(false)
    var onboarding: Boolean by mutableStateOf(false)

    fun goSection(next: SectionID) {
        topic = null
        section = next
    }

    /** Topics that are really the Einstellungen page open it instead of a sheet. */
    fun openTopic(next: TopicID) {
        if (next.opensEinstellungen) goSection(SectionID.EINSTELLUNGEN) else topic = next
    }

    fun closeTopic() {
        topic = null
    }

    /** Sheets close when another place becomes active. */
    fun clearSelection() {
        selectedDay = null
        topic = null
    }

    /** Pages reached from Mehr go back to Mehr, everything else to Jetzt; false when already on Jetzt. */
    fun back(): Boolean {
        val parent = when (section) {
            SectionID.JETZT -> return false
            SectionID.RADAR, SectionID.FAVORITEN, SectionID.VERGLEICH, SectionID.EINSTELLUNGEN, SectionID.WIDGET -> SectionID.MEHR
            else -> SectionID.JETZT
        }
        section = parent
        return true
    }
}

val LocalUi = staticCompositionLocalOf<UiState> { error("UiState not provided") }
