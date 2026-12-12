# LeVa Pensionsplaner

Planer für die LeVa Katzenpension: Anfragen einlesen, Kostenaufstellung für WhatsApp, Aufgaben, Belegungskalender.

**App öffnen:** https://lehnerde1986-collab.github.io/leva-planer/

- Auf dem Handy in Chrome öffnen → Menü ⋮ → „App installieren“ bzw. „Zum Startbildschirm hinzufügen“.
- Synchronisation zwischen Geräten über den Sync-Code (Einstellungen → „Daten & Sync“).
- Kundendaten liegen nur im Gerät und in Firebase, **nicht** in diesem Repository.

## Android-App
Echte Android-App (WebView-Hülle) im Ordner `android/`. Wird bei jeder Änderung dort automatisch über GitHub Actions gebaut und unter Releases als `LeVa-Planer.apk` veröffentlicht, sobald die Secrets `ANDROID_KEYSTORE` und `ANDROID_KEYSTORE_PASS` hinterlegt sind.
