# WRNchat

Twitch-Chat für unterwegs: eine Android-App für IRL-Streams, nach dem Vorbild von
[Chatterino 2](https://github.com/Chatterino/chatterino2).

Chatterino ist ein C++/Qt-Programm für den Desktop und läuft nicht auf Android. WRNchat ist deshalb
neu in Kotlin geschrieben und übernimmt die Chat-Logik (Emotes, Abzeichen, Verlauf, Namensfarben,
Hervorhebungen). Es ist kein offizielles Chatterino.

## Funktionen

- Mehrere Kanäle in Tabs, mitlesen ohne Anmeldung
- Emotes von Twitch, BetterTTV, FrankerFaceZ und 7TV, auch bewegt und übereinander
- Verlauf beim Öffnen; nach einem Funkloch werden verpasste Nachrichten nachgeladen
- Schreiben, antworten, Emote-Auswahl, Vorschläge mit `:emote` und `@name`
- Moderieren: Nachricht antippen für Löschen, Timeout und Bann
- Für IRL: Chat vorlesen, Vibration bei Erwähnungen, kleines Fenster über der Streaming-App,
  Weiterlaufen im Hintergrund, große Schrift

Befehle: `/timeout`, `/ban`, `/unban`, `/clear`, `/announce`, `/shoutout`, `/slow`, `/followers`,
`/subscribers`, `/emoteonly` (Ausschalten jeweils mit `off`, z. B. `/slowoff`).

Noch nicht dabei: Filter, Plugins, Flüstern, Umfragen, AutoMod-Warteschlange, geteilte Ansicht,
Live-Aktualisierung von Emotes.

## Installieren (Android 8 oder neuer)

Auf GitHub unter **Actions** den neuesten Lauf öffnen, `wrnchat-apk` herunterladen, entpacken und die
APK auf dem Handy öffnen. Android fragt dabei, ob Apps aus dieser Quelle erlaubt sind.

Jeder Lauf signiert mit einem anderen Test-Schlüssel. Meldet Android beim Aktualisieren einen Konflikt,
die alte Version vorher deinstallieren.

## Anmelden

Zum Schreiben und Moderieren braucht die App eine eigene Twitch-Client-ID (kostenlos):

1. Auf <https://dev.twitch.tv/console/apps> „Anwendung registrieren" (Twitch verlangt dafür 2FA).
2. Name frei wählen (ohne „Twitch"), OAuth-Redirect-URL `http://localhost`, Kategorie „Chat Bot", Client-Typ **Öffentlich**.
3. Die Client-ID in der App unter Einstellungen > Twitch-Konto eintragen und den Code auf Twitch bestätigen.

Die Client-ID ist nicht geheim und kann auch fest in `gradle.properties` (`twitchClientId`) stehen.
Ein Client-Secret wird nicht gebraucht und gehört nicht ins Repo.

## Fremde Dienste

Für Emotes und Verlauf fragt die App BetterTTV, FrankerFaceZ, 7TV und recent-messages.robotty.de ab.
Diese erfahren dabei den Kanal und die IP-Adresse.

## Bauen

`./gradlew testDebugUnitTest assembleDebug` mit JDK 17+ und Android SDK 35.
