# CLAUDE.md

Diese Datei gibt Claude Code (claude.ai/code) Hinweise für die Arbeit mit dem Code in diesem Repository.

**Wetter CH für Android** (`AndroidWeatherV2`): native Android-App (Kotlin, Jetpack Compose, Material 3, minSdk 28, compileSdk 37.1, targetSdk 36). Nachbau der iOS-App `../../iOS/iosweather` (SwiftUI) mit gleicher Funktionalität: Jetzt, Prognose, Woche, Luft, Radar, Mehr (Favoriten, Vergleich, Themen Wind/Berge/Seen/Draussen/Pendeln/Termine, Einstellungen), Einrichtung, Widgets, Benachrichtigungen und laufende Mitteilung (Live Update) statt Live Activity. Optik: Material 3 mit dem Himmels-Hero und den Wetterfarben der iOS-App. Repo `rolfwalker71-commits/AndroidWeatherV2`.

## Befehle

Gradle-Projekt ohne Android Studio. Java 21 (Temurin), Android-SDK unter `~/Library/Android/sdk` (`local.properties`).

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
./gradlew assembleDebug                          # Debug-APK
./gradlew testDebugUnitTest                      # Logik-Tests (JVM)
sh scripts/build-apk.sh 2026120102               # signierte Release-APK nach ../androidWeather-<Version>-<Build>.apk
sh scripts/release.sh 2026120102 "Was ist neu"   # bauen, APK nach apk/, committen, taggen, pushen, GitHub-Release mit APK + icon.png
```

## Entscheide

- **Kein Server-Push** (Entscheid des Nutzers): Der `push-api` kann nur APNs/Web-Push. Regen, Warnungen und Pollen prüft die App selbst per WorkManager im Hintergrund und meldet lokal. FCM kann später dazukommen.
- **Live Activity → laufende Mitteilung**, ab Android 16 als Live Update (promoted ongoing), lokal aktualisiert.
- **Karte:** osmdroid (OpenStreetMap, ohne API-Schlüssel) mit den Radar-Kacheln wie in iOS (`Radar.swift`).
- **Standort:** `LocationManager`, keine Google-Play-Dienste.
- **Siri-Kurzbefehle** → App-Shortcuts.

## Konventionen

- Referenz für Verhalten, Schwellwerte, Texte: die iOS-App (`../../iOS/iosweather`, API-Notizen in `docs/api/`) und die PWA `../../Web/weatherapp` (nur lesen, nie ändern).
- Paket `ch.rolfwalker.wetter`, ein Modul. Ortszeiten nie über die Geräte-Zeitzone, immer `PlaceTime`.
- UI-Sprache Deutsch (de-CH, Schweizer Schreibweise, kein «ß»); Datum `dd.MM.yyyy`, Zeit `HH:mm`, Zahlen mit `'` als Tausendertrenner. Code-Kommentare und Commit-Messages Englisch.
- Version: `versionName` 2.0, `versionCode` `yyyymmddNN` in `app/build.gradle.kts`.
- Signierung: `wetter-release.jks` + `keystore.properties` lokal, in `.gitignore`. Schlüssel sichern, sonst lassen sich installierte Apps nicht mehr aktualisieren.

## Architektur

Paket `ch.rolfwalker.wetter`, ein Modul. Details zur Datenschicht in `docs/CORE.md`.

- `core/`: `model` (Port von `Models.swift`), `api` (Open-Meteo, MeteoSchweiz, BAFU-Seen, RainViewer-Radar, push-api nur GET für Warnungen/Lawinen), `logic` (gesamte iOS-Logik inkl. Kartenmodelle, `PlaceTime`, `Format`, `SkyScene`), `store` (`WeatherStore`, `AppSettings`, `PlaceStore`, `Preferences`, Standort, Kalender). Stores als Singletons auf `WetterApp.instance`.
- `ui/`: `MainActivity` (singleTop, Extras `section/topic/day/moon` von Widgets und Mitteilungen), `AppShell`, `components/`, `theme/` (Material 3, Himmelsfarben, `SkyBackdrop`), `screens/` (jetzt, prognose, woche, luft, radar (osmdroid), orte, mehr, topics, settings, onboarding).
- `widget/`: Glance-Widgets Wetter (klein/mittel/gross, Schwerpunkt, Orte durchblättern), Mond, Sperrbildschirm; `WidgetConfigActivity`; Debug-Helfer `WidgetDebugActivity` nur im Debug-Build.
- `notify/`: WorkManager-Prüfung alle 15 Min (Regen bald, Warnungen, Tagesbericht, Pollen, Ruhezeiten), Bild-Mitteilungen (`NoticeRenderer`), laufende Mitteilung/Live Update (`LiveUpdates`), Abschnitt «Meldungen».
- `update/`: In-App-Update aus den GitHub-Releases.
- Tests: `app/src/test` (JVM), Erwartungswerte aus den iOS-LogicTests.
