# Server-Patch «Android-Push» (`push-api-fcm.patch`)

Erweitert den Push-Server (`weatherapp/push-api`) um Firebase Cloud Messaging für die Android-App. Vertrag: `FCM.md`.
Web-Push und iPhone-Push bleiben unverändert. Ohne Dienstkonto ist FCM einfach aus (`hasFcm: false`).

## Was der Patch macht

1. **Neue Tabelle `fcm_devices`** (Migration `010_fcm_devices.sql`, läuft beim Start automatisch), gleiche Spalten wie `apns_devices`
   (`last_success_at`, `failures`, `last_error`, `last_error_at`).
2. **Endpunkte:** `POST`/`DELETE /v1/fcm-devices`, `POST /v1/fcm-devices/status`, `POST /v1/fcm-devices/test`; `GET /v1/status` meldet `hasFcm`.
3. **`src/fcm.js`:** liest das Dienstkonto aus `FCM_SERVICE_ACCOUNT`, holt das OAuth2-Zugriffstoken per selbst signiertem JWT
   (RS256, `node:crypto`, ohne neue npm-Pakete) und cacht es bis 5 Minuten vor Ablauf. Versand als reine Datennachricht
   (`data.payload` = `noticePayload()` als JSON), `HIGH` bei dringenden Meldungen, sonst `NORMAL`, `ttl` und `collapse_key` aus der Meldung.
4. **Worker:** Android-Geräte bekommen dieselben Meldungen nach denselben Regeln und Cooldowns wie Browser und iPhones (keine Live Activities).
   Tote Tokens (`UNREGISTERED`, ungültiges Token) werden gelöscht, andere Fehler im Gerätestatus vermerkt.
5. **`docker-compose.yml`:** Variable `FCM_SERVICE_ACCOUNT` und Volume `./fcm:/run/fcm:ro`, analog zum APNs-Schlüssel.
6. **Tests:** `npm test` in `push-api/` → 37 Tests grün (12 neu, u. a. echter Server gegen einen lokalen Google-Ersatz).

## Einspielen

```bash
cd /Volumes/INT_SSD_VOL2/DEVELOPMENT/Web/weatherapp
git apply /Volumes/INT_SSD_VOL2/DEVELOPMENT/Android/AndroidWeatherV2/docs/server/push-api-fcm.patch
cd push-api && npm test          # 37 Tests müssen grün sein
cd .. && git add -A && git commit -m "Android push via Firebase Cloud Messaging" && git push   # die GitHub Action baut das Image
```

## Dienstkonto auf dem Server

1. Firebase-Konsole → Projekt `multiple-c08d8` → Projekteinstellungen → Dienstkonten → «Neuen privaten Schlüssel generieren».
2. Die JSON-Datei auf dem Server **neben die `docker-compose.yml`** legen, wie `./apns/AuthKey.p8`:

   ```bash
   mkdir -p fcm && mv ~/multiple-c08d8-*.json fcm/service-account.json
   chmod 600 fcm/service-account.json
   ```

   Die Compose-Datei bindet `./fcm` schreibgeschützt nach `/run/fcm` ein; `FCM_SERVICE_ACCOUNT` zeigt standardmässig auf
   `/run/fcm/service-account.json` (anderer Pfad über `.env`). Die Datei gehört nicht ins Git-Repo und nicht ins Image.
   Läuft der Stack über Portainer, muss die aktualisierte `docker-compose.yml` (Variable + Volume) dort übernommen werden.

## Neu starten und prüfen

```bash
docker compose pull && docker compose up -d
docker compose logs weather | grep -i android     # «Android-Push aktiv (FCM, Projekt multiple-c08d8).»
curl -s https://myweather.rolfwalker.ch/api/push/v1/status
```

Im Status muss `"hasFcm":true` stehen. Danach in der Android-App «Testmitteilung» auslösen; `POST /v1/fcm-devices/status`
zeigt `lastSuccessAt`. Steht im Log «FCM-Dienstkonto ungültig …», fehlt die Datei oder sie ist beschädigt.

## Zurücknehmen

`git revert` des Commits und Image neu bauen. Die Tabelle `fcm_devices` bleibt ungenutzt in der Datenbank, das schadet nicht.
