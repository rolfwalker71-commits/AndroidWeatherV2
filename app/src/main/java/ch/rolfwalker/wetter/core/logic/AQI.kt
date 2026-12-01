package ch.rolfwalker.wetter.core.logic

/** One band of a scale (air quality, UV, pollen). */
data class ScaleLevel(
    val label: String,
    val hint: String,
    /** 0 … 1 fill of the scale bar. */
    val ratio: Double,
    val tone: ScaleTone,
)

/** Scale bands for European AQI, UV index and pollen (`aqi.ts`). */
object AQI {
    fun europeanAqi(value: Double?): ScaleLevel = when {
        value == null || value.isNaN() -> ScaleLevel("Keine Daten", "Luftqualität derzeit nicht verfügbar.", 0.0, ScaleTone.NEUTRAL)
        value <= 20 -> ScaleLevel("Gut", "Frische Luft — ideal für draussen.", value / 100, ScaleTone.GOOD)
        value <= 40 -> ScaleLevel("Mässig", "Für die meisten unproblematisch.", value / 100, ScaleTone.FAIR)
        value <= 60 -> ScaleLevel("Heikel", "Sensible Personen sollten Anstrengung dosieren.", value / 100, ScaleTone.WARN)
        value <= 80 -> ScaleLevel("Ungesund", "Lange Outdoor-Belastung vermeiden.", value / 100, ScaleTone.BAD)
        value <= 100 -> ScaleLevel("Sehr ungesund", "Aktivität im Freien einschränken.", 1.0, ScaleTone.EXTREME)
        else -> ScaleLevel("Extrem", "Draussen nur wenn nötig.", 1.0, ScaleTone.EXTREME)
    }

    fun uvLevel(value: Double?): ScaleLevel = when {
        value == null || value.isNaN() -> ScaleLevel("Keine Daten", "", 0.0, ScaleTone.NEUTRAL)
        value < 3 -> ScaleLevel("Niedrig", "Schutz in der Regel nicht nötig.", value / 11, ScaleTone.GOOD)
        value < 6 -> ScaleLevel("Mässig", "Sonnenschutz um die Mittagszeit.", value / 11, ScaleTone.FAIR)
        value < 8 -> ScaleLevel("Hoch", "Hut, Creme und Schatten empfohlen.", value / 11, ScaleTone.WARN)
        value < 11 -> ScaleLevel("Sehr hoch", "Mittags möglichst im Schatten bleiben.", value / 11, ScaleTone.BAD)
        else -> ScaleLevel("Extrem", "Aufenthalt in der Sonne minimieren.", 1.0, ScaleTone.EXTREME)
    }

    fun pollenLevel(value: Double?): ScaleLevel = when {
        value == null || value.isNaN() -> ScaleLevel("Keine Daten", "", 0.0, ScaleTone.NEUTRAL)
        value < 10 -> ScaleLevel("Kein", "Kaum Pollenflug.", 0.08, ScaleTone.GOOD)
        value < 50 -> ScaleLevel("Schwach", "Leichter Pollenflug.", 0.28, ScaleTone.FAIR)
        value < 100 -> ScaleLevel("Mässig", "Für Allergiker spürbar.", 0.55, ScaleTone.WARN)
        value < 300 -> ScaleLevel("Stark", "Fenster zu, Medikamente bereithalten.", 0.8, ScaleTone.BAD)
        else -> ScaleLevel("Sehr stark", "Belastung hoch — draussen vorsichtig.", 1.0, ScaleTone.EXTREME)
    }
}
