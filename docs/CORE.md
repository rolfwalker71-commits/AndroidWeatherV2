# Core-API (`ch.rolfwalker.wetter.core`)

Fundament für UI, Widgets und Hintergrundjobs. Port der iOS-Schichten `Core/{Models,Services,Logic}`, `State/` und
der Logik aus `Shared/` bzw. `WeatherWidget/WeatherCore.swift`. Verhalten, Schwellwerte und Texte 1:1 wie iOS/PWA.

## Grundregeln

- **Ortszeiten:** Provider-Zeiten sind Strings der Ortszeit (`"2026-10-02T14:00"`). Nie über die Gerätezeitzone
  umrechnen, immer `PlaceTime` / `Format` (z. B. `Format.time(iso)`, `PlaceTime.date(iso, PlaceTime.zoneId(bundle))`).
- **Texte** sind fertige deutsche Anzeigetexte (de-CH, `’` als Tausendertrenner, `.` als Dezimalpunkt).
- **Icons/Stimmungen** sind Enums, keine Ressourcennamen: `WeatherGlyph` (Material-Symbol-Name in `materialSymbol`),
  `WeatherMood`, `HeroAtmosphere`, `SkyScene` (Farben in `ui/theme`), `AppIconName`, `ScaleTone`, `AccentTone`.
- **Threads:** `core.api` ist `suspend` und hauptthread-sicher (OkHttp asynchron). `PlaceStore`-Bundle-Cache macht
  Datei-I/O → aus `Dispatchers.IO` aufrufen. Die Stores in `core.store` (Compose-State) nur auf dem Main-Thread.
- **Init:** `WetterApp.onCreate` ruft `CoreEnv.init(this)`; danach funktionieren Preferences, Caches und Stores
  überall (Activity, Glance-Widget, Worker, Receiver).

## `core.model` (Models.kt)

kotlinx.serialization, JSON-Feldnamen wie Open-Meteo/iOS (`@SerialName`), dekodieren mit `CoreJson`.

| Typ | Inhalt |
|---|---|
| `Place` | `name, latitude, longitude, country, countryCode, admin1, timezone`; `key` (3 Dezimalen), `Place.BERN` |
| `WeatherBundle` | `place, timezone, current, hours` (24 h ab jetzt), `allHours` (10 Tage), `minutes` (6 h à 15 Min.), `days` (10), `air, pollen, airTrend, elevations, lakes, station, fetchedAt` (ISO UTC) |
| `ForecastCurrent` | `temperature, apparentTemperature, weatherCode, windSpeed/Direction/Gusts, isDay` (0/1), `precipitation, pressure, cloudCover, humidity` |
| `HourPoint` / `MinutePoint` / `DayPoint` | normierte Punkte (`time`/`date` als Provider-String) |
| `AlertItem` (+`Severity.level`), `AvalancheBulletin`, `PassObservation`, `StationObservation`, `LakeSnapshot`, `ElevationSnapshot`, `AirTrendPoint`, `PollenLevels` | |
| `NotifyPrefs`, `ThemePreference`, `WindUnit` | Einstellungen |

## `core.api` (Netz, alles `suspend`)

| Funktion | Zweck |
|---|---|
| `WeatherApi.fetchWeather(place)` | volles Bundle (Prognose + Luft/Pollen + Höhen + Seen + Station); wirft nur, wenn die Prognose fehlt |
| `WeatherApi.fetchWeatherHero(place)` | leicht: Prognose + Station (max. 3.5 s) – Favoriten |
| `WeatherApi.fetchWeatherLite(place)` | nur Prognose – Pendelziel, **Widgets, Worker** |
| `WeatherApi.searchPlaces(q)`, `reverseGeocode(lat, lon)` | Suche (≥ 2 Zeichen), Ortsname (Fallback «Aktueller Standort») |
| `WeatherApi.emptyExtras(bundle)` | Cache-Bundle bereinigen |
| `StationApi.fetchNearestStation(place)`, `fetchPassObservations(lat, lon)` | MeteoSchweiz (CH) / METAR, Pässe |
| `Lakes.nearest(place)`, `Lakes.fetchBafuTemps(ids)` | Seen |
| `RadarApi.fetchCatalog()` → `RadarCatalog(host, frames, infrared)`; `radarTileUrl/infraredTileUrl(host, path)` (Template `{z}/{x}/{y}`, `fillTemplate`), `lastObservedIndex`, `ticks`, `fetchWindGrid(bounds)`, `windTone`, `capeTone`, `LightningWms.tileUrl(x, y, z)` | Radar für osmdroid |
| `PushApi.fetchAlerts(lat, lon, place)` (nie Fehler), `loadAlerts(...)` (wirft), `fetchAvalanche(lat, lon)` | Meteoalarm/SLF über push-api (nur GET) |
| `Http`, `QueryUrl`, `ServiceTime`, `GeoDistance` | Hilfen; `Http.client` austauschbar |

## `core.logic` (rein, testbar)

- **Zeit/Format:** `PlaceTime` (parse/parts/addDays/addingMinutes/midnight/isoString …), `Format` (temp, tempExact,
  wind(unit), windValue, mm, percent, hpa, time, hourLabel, weekday(Long), dayMonth, updatedRelative,
  refreshStatus, placeLabel/Short, windDirection, alertValidity, fixed, plain), `Geo`.
- **Codes/Skalen:** `WMO.info/label/glyph/mood/heroAtmosphere/skyScene`, `SkyScene.of(code, isDay)`, `AQI.europeanAqi/uvLevel/pollenLevel` → `ScaleLevel(label, hint, ratio, tone)`.
- **Texte/Insights:** `Insights` (insightLine, precipNowSummary, clothingLine, snowFrost, nowcast30Bars, windBars …),
  `Comfort.advice`, `DaySummary.make`, `Lifestyle.skyWatch/commuteHint`, `WindSituation.namedWind`,
  `EventWeather.summary(start, end, bundle)`, `IntentAnswers.now/umbrella` (App-Shortcuts).
- **Kartenmodelle** (`X.of(...)`): `CurrentHeroModel`, `HourlyForecastModel`, `HourListModel`, `DailyForecastModel`,
  `DayDetailModel`, `HourDetailModel`, `VerlaufChartsModel`, `AirCardModel`, `AlpsCardModel`, `LakesCardModel`,
  `PassesCardModel`, `WindCardModel`, `MetricGridModel`, `PlaceSummary`, `CommuteSummary`, `DayArc.of(bundle)`,
  `MoonViewModel.make/calendar/upcomingPhases`, `MoonPhaseShape.of(cycle).litPath` (SVG-Pfad, `PathParser`),
  `WarningsLogic`, `HeaderLogic`, `SearchLogic`, `SettingsMeta`.
- **Mond:** `Moon.info/times/dayEvents/nextMainPhases/nextPhase`, `MoonInfo.icon` (`MoonPhaseIcon`, Widgets).
- **Frische:** `DataFreshness.status(fetchedAt, stale, offline)` → `Status(level, label, icon)`.
- **Regen kurzfristig (Widgets/Mitteilungen):** `NowcastOutlook.of(bundle, now)` → `headline` («Regen ab 14:25»),
  `values`, `rainingNow`, `firstWet`, `dryFrom`; `null` wenn < 1 h Daten → `RainOutlook.summary(bundle)`.
- **Pollen:** `SwissPollen.nearestStation`, `report(station, km, hourlyCsv, dailyCsv)` → `PollenReport.active/readings`, `PollenClass.label/tone`.
- **Wetteränderung:** `Proactivity.applyProactivity(place, bundle)` (speichert Snapshot, gibt `ProactivityNotice`),
  `buildForecastSnapshot` + `diffForecastSnapshots` → `ProactivityChange(title, body)` für die lokale Mitteilung.
- **Navigation:** `Nav.navItems/railItems/topicChips/mehrGroups`, `Nav.parseRoute(url)` für Deep Links, `SectionID`, `TopicID`, `MehrID`.
- **Radar-Labels:** `RadarLogic.frameLabel/rangeLabel`.

## `core.store` (Zustand und Persistenz)

Singletons über `WetterApp.instance`: `weatherStore`, `settings`, `commuteStore`, `pollenStore`.

**`WeatherStore`** (Compose-State, Main-Thread)
- Zustand: `place, bundle, favorites, recents, loading, locating, error, stale, proactivity, now` (tickt alle 30 s im
  Vordergrund), `favoriteBundles/favoriteErrors` (Map nach `PlaceStore.favoriteKey`), `favoritesLoading`,
  `ownPlace, ownIsGPS, placeRole` (`GPS/HOME/OTHER/UNKNOWN`), `isOffline, isLocationDenied`.
- Aktionen: `start()` (einmal aus der Activity: Cache laden, orten, Auto-Refresh alle 15 Min. via
  ProcessLifecycle), `select(place)` / `suspend loadPlace(place, recent)`, `suspend refresh()`, `locate()` /
  `suspend locateUser()`, `suspend showOwnPlace()`, `toggleFavorite`, `isFavorite`, `suspend loadFavoriteHeroes()`.
- `addBundleListener { bundle, isOwnPlace -> }` nach jedem erfolgreichen Laden (Widgets aktualisieren, laufende Mitteilung).
- `scope` (Main) für eigene Starts aus der UI.

**`AppSettings`** (Compose-State): `theme, windUnit, showDaySummary, showTermineHint, showMoon, heroDetailsOpen,
pollenAlerts, liveActivities (rain/warning), notifyPrefs, onboardingDone`; Setter `updateX(...)`, `cycleTheme()`,
`updateNotify(NotifyPrefKey, Boolean)` – alle persistieren sofort.

**Persistenz (thread-sicher, ohne Compose):**
- `Preferences` – SharedPreferences `wetter`, iOS-Schlüssel: `weather.windUnit`, `theme`, `weather.<flag>`
  (`showDaySummary`, `showTermineHint`, `showMoon` Default an; `heroDetailsOpen` optional), `weather.pollenAlerts`
  (Default aus), `weather.liveActivities`, `weather.onboardingDone`.
- `NotifyPrefsStore.load()/save()`, `NotifyPrefKey` (Label/Hinweis), `NotifyPrefs[key]`, `prefs.with(key, v)`.
- `PlaceStore` – Favoriten (max. 8), Zuletzt (max. 6), Home-Ort, letzter Ort, Pendelziel, `samePlace`, `favoriteKey`,
  **`loadWidgetPlace()`** (eigener Ort für Widgets/Worker, Bern als Fallback), Bundle-Cache
  `loadCachedBundle(place)/loadCachedBundles()/saveCachedBundle` (6 Orte, `noBackupFilesDir/WeatherCache`).
- `LocationService` – `status` (`NOT_DETERMINED/GRANTED/DENIED`), `hasPermission`, `isLocationEnabled`,
  `suspend requestOnce()` (8 s, Fix ≤ 5 Min. alt), `markPermissionAsked()` nach dem Berechtigungsdialog der UI.
- `CalendarService` – `access`, `markPermissionAsked()`, `suspend upcoming(days)` → `CalendarEvent` (ohne Koordinaten).
- `CommuteStore` – `destination, bundle, loading, error`, `updateDestination`, `clear`, `suspend load(origin)`.
- `PollenStore` – `report, loading`, `suspend load(place)`; `PollenStore.fetchReport(place)` zustandslos für Worker.

## Rezepte

```kotlin
// Compose-Screen
val store = WetterApp.instance.weatherStore
val settings = WetterApp.instance.settings
val bundle = store.bundle ?: return  // Ladezustand: store.loading / store.error
val hero = CurrentHeroModel.of(bundle, store.place, settings.windUnit, store.stale, store.isOffline,
    proactivity = store.proactivity, now = store.now)

// Glance-Widget / Worker (kein UI-State)
val wp = PlaceStore.loadWidgetPlace()
val bundle = runCatching { WeatherApi.fetchWeatherLite(wp.place) }.getOrNull()
    ?: withContext(Dispatchers.IO) { PlaceStore.loadCachedBundle(wp.place) }
val line = bundle?.let { NowcastOutlook.of(it)?.headline ?: RainOutlook.summary(it) }

// Hintergrundprüfung (Warnungen, Pollen, Wetteränderung)
val prefs = NotifyPrefsStore.load()
val alerts = PushApi.loadAlerts(wp.latitude, wp.longitude, wp.place)
val change = Proactivity.diffForecastSnapshots(Proactivity.loadForecastSnapshot(wp.place),
    Proactivity.buildForecastSnapshot(bundle), bundle.timezone)
```

## Nicht portiert / Unterschiede zu iOS

- APNs und Live-Activity-Tokens. Server-Push läuft über FCM (`notify/push/`, Vertrag `docs/server/FCM.md`); `core.api.PushApi` bleibt GET-only, die FCM-Endpunkte liegen in `notify.push.FcmApi`.
- `WidgetBridge` entfällt: Widgets lesen `PlaceStore.loadWidgetPlace()`, `Preferences.windUnit` und die Favoriten direkt.
- Kalendertermine haben unter Android keine aufgelösten Koordinaten (`latitude/longitude` = `null`).
- Farben der Himmelsszenen (`SkyScene`-Palette) liegen in `ui/theme`.
