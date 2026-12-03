# FCM-Vertrag zwischen App und push-api

Android-Geräte bekommen Server-Push über Firebase Cloud Messaging (Projekt `multiple-c08d8`, App `ch.rolfwalker.wetter`).
Der push-api behandelt sie wie die iPhones (`apns_devices`): Gerät + clientId + Einstellungen + Ort, dieselben Regeln aus `worker.js`.

## Endpunkte (neu im push-api)

| Methode | Pfad | Body | Antwort |
|---|---|---|---|
| POST | `/v1/fcm-devices` | `{ token, clientId, appId: "ch.rolfwalker.wetter", preferences?, place? }` | `{ ok, hasFcm }` |
| DELETE | `/v1/fcm-devices` | `{ token, clientId }` | `{ ok }` |
| POST | `/v1/fcm-devices/status` | `{ token, clientId }` | wie `/v1/apns-devices/status` (`registered`, `lastSuccessAt`, `lastError`, `lastErrorAt`, `failures`, `placeName`) |
| POST | `/v1/fcm-devices/test` | `{ token, clientId }` | `{ ok }` oder Fehler wie bei APNs (404/403/429/502) |

`preferences` und `place` haben dasselbe Format wie bei `/v1/apns-devices` bzw. `PUT /v1/preferences` (siehe iOS `Platform/PushAPI.swift`).
`GET /v1/status` meldet zusätzlich `hasFcm`.

## Nachricht

FCM HTTP v1, **nur Daten** (kein `notification`-Block), damit die App die Mitteilung selbst mit Bild baut:

```json
{ "message": {
    "token": "<fcm token>",
    "android": { "priority": "HIGH", "ttl": "<notice.ttl>s", "collapse_key": "<category>" },
    "data": { "payload": "<JSON.stringify(noticePayload(notice))>" }
} }
```

`payload` ist genau das Objekt aus `send.js` `noticePayload()` (title, body, url, tag, category, timestamp, ios inkl. `wx`-Grafikdaten, urgency, ttl).
`priority` ist immer `HIGH`: jede Meldung wird angezeigt, und `NORMAL` würde im Doze-Modus liegen bleiben und ablaufen.
Tote Tokens (`UNREGISTERED`, `INVALID_ARGUMENT` beim Token) werden gelöscht, sonst Zustellung protokolliert wie bei APNs.

## Server-Konfiguration

Umgebungsvariable `FCM_SERVICE_ACCOUNT`: Pfad zur Dienstkonto-JSON-Datei (Firebase → Projekteinstellungen → Dienstkonten → «Neuen privaten Schlüssel generieren»). Ohne sie ist FCM aus (`hasFcm: false`), alles andere läuft weiter.

## App-Verhalten

- Ist FCM registriert und der Server meldet `hasFcm: true`, prüft die App Regen/Warnungen/Tagesbericht/Pollen **nicht** mehr selbst (keine doppelten Mitteilungen). Sonst (keine Play-Dienste, Server ohne FCM, offline bei der Anmeldung) bleibt die lokale WorkManager-Prüfung aktiv.
- Laufende Mitteilung (Live Update) bleibt lokal; eine Regen-/Warnmeldung vom Server stösst sie an.
- Ruhezeiten gelten weiterhin auf dem Gerät (nicht dringende Server-Meldungen werden in der Ruhezeit nicht angezeigt).
