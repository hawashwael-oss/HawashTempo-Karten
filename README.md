# HawashTempo-Karten

Kartenpakete mit Straßen und Tempolimits für die private App „Hawash Tempo“, je Bundesland, Land oder Region eine Datei. Sie liegen unter „Releases“.

- Daten: © OpenStreetMap-Mitwirkende, Lizenz [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/), bezogen über [Geofabrik](https://download.geofabrik.de)
- Der Ablauf „Kartenpakete“ baut sie einmal im Monat neu.
- Ein Paket ist ein ZIP mit Feldern von 0,05° × 0,08°. Den Aufbau eines Feldes beschreibt `Cell.java`.
- Welche Länder gebaut werden, steht in `laender.json`.
- Der Ablauf „Blitzer“ liest feste Blitzer für neun Länder aus. Er läuft nur von Hand.
