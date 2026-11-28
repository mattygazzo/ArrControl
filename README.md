<div align="center">

# Arr Control

**Il tuo media server di casa, in tasca.**

App Android nativa per gestire da un'unica schermata **Radarr**, **Sonarr**, **Prowlarr**, **qBittorrent** e **Seerr**.

Progettata e sviluppata con [Claude Code](https://claude.com/claude-code).

![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
![Versione](https://img.shields.io/badge/versione-1.5.1-4E9BFF)
![Licenza](https://img.shields.io/badge/licenza-MIT-lightgrey)
[![Claude Code](https://img.shields.io/badge/sviluppata%20con-Claude%20Code-D97757?logo=claude&logoColor=white)](https://claude.com/claude-code)

<img src="docs/screenshots/01-home.jpg" width="200" alt="Home" />&nbsp;
<img src="docs/screenshots/02-film.jpg" width="200" alt="Film" />&nbsp;
<img src="docs/screenshots/06-scheda.jpg" width="200" alt="Scheda film" />

</div>

---

## Cosa fa

Arr Control mette insieme in un'app sola tutti i servizi dello stack *arr: invece di aprire cinque interfacce web dal browser del telefono, hai una Home con lo stato di tutto, la libreria sfogliabile con le locandine e i download in tempo reale.

### 🏠 Home
- Stato di ogni servizio (online/offline, versione, tempo di risposta)
- Pannello **qBittorrent live** con velocità e torrent attivi
- **Stasera cosa guardo?** pesca un film a caso dalla libreria
- **Statistiche** della libreria: spazio, qualità, generi

### 🧭 Scopri
- Tendenze, film e serie popolari, generi e **piattaforme di streaming italiane** (via Seerr)
- Pagine di attori e registi, saghe complete, ricerca unificata
- Richiesta di film e serie a Seerr, scegliendo anche le singole stagioni

### 🎬 Film e 📺 Serie
- Libreria Radarr e Sonarr con locandine, filtri (scaricati, mancanti, in corso…) e ricerca
- Scheda dettagliata: file, qualità, codec, audio, lingue e sottotitoli
- **Ricerca automatica** o **interattiva** delle release, per film, stagione o singolo episodio
- Colori della scheda presi dalla locandina, con transizione animata poster → scheda

### ⬇️ Download
- Tutti i torrent di qBittorrent con avanzamento, velocità, seed/peer ed ETA
- Pausa e ripresa (singolo o tutti), eliminazione con o senza file
- Interruttore per i **limiti di velocità alternativi**

### 📱 Integrazione con Android
- **Notifica di download** con avanzamento live (Live Update di Android 16, compare nella Now Bar)
- Notifiche per download completati e servizi offline
- **Widget** per la schermata home e **riquadro rapido** per i limiti di velocità
- **Scorciatoie** sull'icona dell'app
- **Condividi verso l'app** link da IMDb, TMDB, YouTube o Letterboxd per trovare subito il titolo
- **Guarda in salotto**: apre il film sulla TV LG webOS (Plex o Jellyfin)
- Blocco con impronta digitale; credenziali salvate cifrate sul dispositivo

<div align="center">

<img src="docs/screenshots/05-scopri.jpg" width="200" alt="Scopri" />&nbsp;
<img src="docs/screenshots/04-serie.jpg" width="200" alt="Serie TV" />&nbsp;
<img src="docs/screenshots/03-download.jpg" width="200" alt="Download" />

</div>

## Installazione

Scarica l'APK dall'ultima [Release](../../releases/latest) e installalo sul telefono (serve consentire l'installazione da origini sconosciute).

Requisiti: Android 8.0 o superiore, e il telefono deve poter raggiungere i servizi (stessa rete di casa, VPN tipo Tailscale/WireGuard, oppure reverse proxy).

## Configurazione

Al primo avvio apri **Impostazioni** (l'ingranaggio in Home) e inserisci per ogni servizio l'indirizzo e la chiave:

| Servizio | Porta predefinita | Dove trovi la chiave |
|---|---|---|
| Radarr | 7878 | Settings › General › API Key |
| Sonarr | 8989 | Settings › General › API Key |
| Prowlarr | 9696 | Settings › General › API Key |
| qBittorrent | 8080 | utente e password della Web UI |
| Seerr | 5055 | Impostazioni › Generale › Chiave API |

Ogni servizio è facoltativo: le sezioni dei servizi non configurati restano semplicemente vuote.

## Compilare dal codice

Serve il JDK 17 e l'Android SDK (compileSdk 36).

```bash
git clone https://github.com/mattygazzo/ArrControl.git
cd ArrControl
./gradlew assembleRelease
```

L'APK finisce in `app/build/outputs/apk/release/`. Senza la cartella `keystore/` (non inclusa nel repository) la build viene firmata con la chiave di debug.

## Tecnologie

Kotlin · Jetpack Compose · Material 3 · Navigation Compose · OkHttp · kotlinx.serialization · Coil · WorkManager · EncryptedSharedPreferences

## Note importanti

- **App non ufficiale.** Arr Control non è affiliata né approvata dai progetti Radarr, Sonarr, Prowlarr, qBittorrent, Seerr o da LG. I nomi sono usati solo per indicare con quali servizi funziona.
- **Nessun contenuto incluso.** L'app è solo un'interfaccia verso servizi che installi e gestisci tu: non contiene, non cerca da sé e non distribuisce alcun contenuto multimediale. Sei responsabile di come usi i tuoi servizi e di rispettare le leggi sul diritto d'autore del tuo Paese.
- **Nessuna garanzia.** Il software è fornito "così com'è", senza garanzie di alcun tipo (vedi [LICENSE](LICENSE)). Azioni come l'eliminazione di torrent e file agiscono davvero sui tuoi server: usale con attenzione.
- **Sicurezza.** Le credenziali restano sul telefono, cifrate con Android Keystore, e vengono inviate solo ai tuoi server. Evita di esporre i servizi su Internet senza protezione: preferisci una VPN verso casa.

## Crediti

<img src="https://www.themoviedb.org/assets/2/v4/logos/v2/blue_short-8e7b30f73a4020692ccca9c88bafe5dcb6f8a62a4c6bc55cd9ba82bb2cd95f6c.svg" width="120" alt="TMDB" />

Dati e immagini di film e serie forniti da [TMDB](https://www.themoviedb.org/) tramite Seerr. Questo prodotto usa l'API di TMDB ma non è approvato né certificato da TMDB.

- Font [Inter](https://github.com/rsms/inter) e [Space Grotesk](https://github.com/floriankarsten/space-grotesk), sotto SIL Open Font License 1.1 (testi in [`licenses/`](licenses/))
- Librerie AndroidX, Jetpack Compose, Kotlin, kotlinx, OkHttp e Coil, sotto Apache License 2.0

## Licenza

Distribuita con licenza [MIT](LICENSE): puoi usarla, modificarla e ridistribuirla liberamente, mantenendo l'avviso di copyright.

---

<sub>Gli screenshot usano dati e locandine di fantasia generati per la demo.</sub>
