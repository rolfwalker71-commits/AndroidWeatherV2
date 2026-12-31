# CLAUDE.md

Diese Datei gibt Claude Code (claude.ai/code) Hinweise für die Arbeit mit dem Code in diesem Repository.

**Wetter CH für Android** (`AndroidWeatherV2`): native Android-App (Kotlin, Jetpack Compose, Material 3, minSdk 28, compileSdk 37.1, targetSdk 36). Nachbau der iOS-App `../../iOS/iosweather` (SwiftUI) mit gleicher Funktionalität: Jetzt, Prognose, Woche, Luft, Radar, Mehr (Favoriten, Vergleich, Themen Wind/Berge/Seen/Draussen/Pendeln/Termine, Einstellungen), Einrichtung, Widgets, Benachrichtigungen und laufende Mitteilung (Live Update) statt Live Activity. Optik: Material You (dynamische Farben vom Hintergrundbild ab Android 12, Schalter in Einstellungen → Darstellung) mit dem Himmels-Hero der iOS-App; Wetter-Widget standardmässig tonal, «Widgets in Wetterfarbe» bringt den Himmel zurück. Repo `rolfwalker71-commits/AndroidWeatherV2`.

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

- **Server-Push über FCM, lokale Prüfung als Rückfall** (Vertrag `docs/server/FCM.md`): Die App meldet FCM-Token, clientId, Einstellungen und eigenen Ort beim `push-api` an (`notify/push/`). Hat der Server die Anmeldung angenommen und `hasFcm: true` gemeldet, kommen Regen, Warnungen, Tagesbericht und Pollen per Datennachricht vom Server und die WorkManager-Prüfung lässt diese Meldungen weg (die laufende Mitteilung bleibt lokal). Ohne Play-Dienste, ohne Token, bei Server ohne FCM (404 → «Server noch ohne FCM») oder fehlgeschlagener Erstanmeldung prüft die App wie bisher selbst. Ruhezeiten und Warnstufe filtert das Gerät.
- **Firebase-Konfiguration:** `app/google-services.json` (Projekt `multiple-c08d8`) ist gitignored. Fehlt sie (frischer Klon), überspringt `app/build.gradle.kts` das google-services-Plug-in mit Warnung: die App baut, hat `BuildConfig.HAS_FIREBASE = false` und nur die lokale Prüfung. `scripts/build-apk.sh` (und damit `release.sh`) bricht ohne die Datei ab, damit kein Release ohne Server-Push entsteht.
- **FCM-Debug** (nur Debug-Build): `adb shell am broadcast -n ch.rolfwalker.wetter/.notify.push.FcmDebugReceiver --es sample rain` (rain|storm|warning|brief|pollen|test|frost, oder `--es payload '<JSON>'`, `--es sample token` loggt Token + Anmeldung); Log `adb logcat -s WetterFCM`.
- **Live Activity → laufende Mitteilung**, ab Android 16 als Live Update (promoted ongoing), lokal aktualisiert.
- **Karte:** osmdroid (OpenStreetMap, ohne API-Schlüssel) mit den Radar-Kacheln wie in iOS (`Radar.swift`).
- **Standort:** `LocationManager`, keine Google-Play-Dienste.
- **Siri-Kurzbefehle** → App-Shortcuts.

## Konventionen

- Referenz für Verhalten, Schwellwerte, Texte: die iOS-App (`../../iOS/iosweather`, API-Notizen in `docs/api/`) und die PWA `../../Web/weatherapp` (nur lesen, nie ändern).
- Paket `ch.rolfwalker.wetter`, ein Modul. Ortszeiten nie über die Geräte-Zeitzone, immer `PlaceTime`.
- UI-Sprache Deutsch (de-CH, Schweizer Schreibweise, kein «ß»); Datum `dd.MM.yyyy`, Zeit `HH:mm`, Zahlen mit `'` als Tausendertrenner. Code-Kommentare und Commit-Messages Englisch.
- Version: `versionName` 2.2, `versionCode` `yyyymmddNN` in `app/build.gradle.kts`.
- Signierung: `wetter-release.jks` + `keystore.properties` lokal, in `.gitignore`. Schlüssel sichern, sonst lassen sich installierte Apps nicht mehr aktualisieren.

## Architektur

Paket `ch.rolfwalker.wetter`, ein Modul. Details zur Datenschicht in `docs/CORE.md`.

- `core/`: `model` (Port von `Models.swift`), `api` (Open-Meteo, MeteoSchweiz, BAFU-Seen, RainViewer-Radar, push-api nur GET für Warnungen/Lawinen), `logic` (gesamte iOS-Logik inkl. Kartenmodelle, `PlaceTime`, `Format`, `SkyScene`), `store` (`WeatherStore`, `AppSettings`, `PlaceStore`, `Preferences`, Standort, Kalender). Stores als Singletons auf `WetterApp.instance`.
- `ui/`: `MainActivity` (singleTop, Extras `section/topic/day/moon` von Widgets und Mitteilungen), `AppShell`, `components/`, `theme/` (Material 3, Himmelsfarben, `SkyBackdrop`), `screens/` (jetzt, prognose, woche, luft, radar (osmdroid), orte, mehr, topics, settings, onboarding).
- `widget/`: Glance-Widgets Wetter (klein/mittel/gross, Schwerpunkt, Orte durchblättern; mittel bei Schwerpunkt Automatisch/Regen als Temperaturkurve mit Nacht, Sonnenauf-/-untergang, Regenbalken und Windreihe, `CurveMedium` + `WidgetArt.dayCurve`), Mond, Sperrbildschirm; `WidgetConfigActivity`; Debug-Helfer `WidgetDebugActivity` nur im Debug-Build.
- `notify/`: WorkManager-Prüfung alle 15 Min (Regen bald, Warnungen, Tagesbericht, Pollen, Ruhezeiten), Bild-Mitteilungen (`NoticeRenderer`), laufende Mitteilung/Live Update (`LiveUpdates`), Abschnitt «Meldungen» mit «Zustellung prüfen».
- `notify/push/`: FCM — `WetterMessagingService` + `ServerPushHandler` (Payload `noticePayload` → `FcmPayload` → `Notifier`), `PushRegistrar` (Anmeldung, `PushSyncWorker`, `PushStore`), `PushRoute` (Entscheid Server/lokal), `FcmApi` (`/v1/fcm-devices*`), `PushDiagnostics`.
- `update/`: In-App-Update aus den GitHub-Releases.
- Tests: `app/src/test` (JVM), Erwartungswerte aus den iOS-LogicTests.
