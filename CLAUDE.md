# Paper XC40: istruzioni per Claude Code

Fork di Paper Launcher (Matteo Lobello, MIT) con un riquadro nativo nella home che mostra lo stato
della Volvo XC40 di Diego e offre comandi rapidi tramite le API ufficiali Volvo.
Specifica completa: `../PROMPT_CLAUDE_CODE.md` (fuori dal repository). Rispondere sempre in italiano.

## Regole

- Procedere per fasi, in ordine. Fine fase: build verde, commit, resoconto di 3-5 righe a Diego.
  Fermarsi solo ai CHECKPOINT o quando serve una decisione o un'azione di Diego.
- **Segreti**: VCC API key, client ID, client secret, token e VIN mai nel codice, nel repository,
  nei log, nei commenti o nelle pagine web. Si inseriscono solo dalla schermata di configurazione
  sul telefono. Non chiedere a Diego di incollarli in chat.
- **Auto reale**: nessun test automatico chiama le API Volvo reali (MockWebServer). Un comando
  reale parte solo con l'ok esplicito di Diego, uno per volta.
- Token di prova (`VOLVO_TEST_TOKEN`, `VOLVO_API_KEY` in variabili d'ambiente locali): solo GET
  reali con curl per verificare il parsing. Mai salvarli su file.
- Commit piccoli con messaggi chiari. Aggiornare questo file a ogni fase.
- Pubblicare (repo pubblico, push, GitHub Pages) solo dopo l'ok di Diego in chat.
- Commit con l'email noreply di GitHub (impostata in `.git/config` del repo): l'email personale
  di Diego non deve finire nella storia pubblica.

## Ambiente di build (PC di Diego, Windows)

- SDK: quello di Visual Studio, `C:\Program Files (x86)\Android\android-sdk` (platform 34/35,
  build-tools 35.0.0, platform-tools). **Non è scrivibile** e non ha la cartella `licenses`:
  Gradle non deve scaricare componenti, per questo `buildToolsVersion '35.0.0'` è fissato.
  `local.properties` (non versionato) contiene `sdk.dir`.
- JDK per Gradle: `C:\Program Files (x86)\Android\openjdk\jdk-17.0.12`. Il `JAVA_HOME` di sistema
  punta a un JDK 8, quindi va impostato a ogni comando:
  `$env:JAVA_HOME="C:\Program Files (x86)\Android\openjdk\jdk-17.0.12"; .\gradlew.bat assembleDebug`
- adb: `C:\Program Files (x86)\Android\android-sdk\platform-tools\adb.exe` (non è nel PATH).
- `gh` autenticato come `DiegoLeva`.

## Scelte tecniche

- Gradle 8.9, AGP 8.7.3, Kotlin 2.0.21, compileSdk 35, targetSdk 34, minSdk 26, Java/Kotlin 17.
- `namespace` = `com.matteolobello.launcher`, `applicationId` = `it.diegoleva.paperlauncher`.
- Repository solo `google()` e `mavenCentral()`, niente Jetifier.
- AndroidSlidingUpPanel 3.4.0 dipende da `com.android.support:*:26.0.2`: i sorgenti (dal
  sources jar di Maven Central, verificato con SHA-1) sono copiati in
  `app/src/main/java/com/sothree/slidinguppanel` e migrati ad AndroidX. Licenza in
  `third_party/AndroidSlidingUpPanel`, crediti in `NOTICE`.
- Con AGP 8 gli `R.id` non sono costanti: niente `switch` sugli id.
- SlidingUpPanel: `Canvas.save(CLIP_SAVE_FLAG)` (rimosso in API 28) sostituito da `canvas.save()`.
- Lint: `ExpiredTargetSdkVersion` e `OldTargetApi` disattivati (app personale, targetSdk 34 voluto).
- Home: `ACTION_CLOSE_SYSTEM_DIALOGS` è deprecato; la pressione di Home è gestita anche in
  `LauncherActivity.onNewIntent` (criterio di Launcher3) con un debounce di 500 ms.

## Modulo Volvo (`com.matteolobello.launcher.volvo`)

- `VolvoModule`: service locator unico (scope app `SupervisorJob + Main.immediate`).
- `auth/`: PKCE S256, `TokenClient` (Basic auth, ripiego su credenziali nel body dopo
  `invalid_client`, modalità salvata), `AuthManager` (refresh con Mutex e rotazione,
  `invalid_grant` = sessione scaduta), `LoginFlow` (Custom Tab o WebView), `OAuthRedirectActivity`
  (schema `paperxc40://oauth`, chiamato dalla pagina `docs/callback/`).
- `data/SecureStore`: AES-256-GCM con chiave nel Keystore (`paperxc40_secure`). Config, token e
  VIN solo lì. Prefs e cache esclusi dal backup (`res/xml/backup_rules.xml`,
  `data_extraction_rules.xml`).
- `api/VolvoApiClient`: 401 = un refresh e un nuovo tentativo; 403/404 = sezione non supportata,
  si riprova dopo 24 h; 429 = pausa (Retry-After o 60 s); 5xx/rete = dati vecchi segnati come
  non aggiornati. Contatore chiamate giornaliero (limite morbido 8000), 10 comandi al minuto.
  Log solo in debug e con il VIN mascherato (`RedactingLogger`).
- `data/VolvoRepository`: livelli FAST 3 min, SLOW 30 min, DAILY 24 h, massimo 6 richieste
  insieme. La cache `filesDir/volvo_state.json` passa da `VehicleSnapshot.sanitize`: niente VIN
  (anche dentro gli `href` di `/commands`).
- Test JVM con MockWebServer e fixture finte (VIN `TESTVIN0000000001`); `org.json:json` serve solo
  ai test perché `android.jar` nei test JVM ha `JSONObject` vuoto.

## Riquadro nella home (`volvo/ui`)

- `CardStateMapper` (Kotlin puro, testato su JVM): da `CardInput` (config, login, snapshot, esito
  ultimo aggiornamento, ora) a `CardUi`. I testi in italiano nascono qui o in `Formats`.
- `VolvoCardView` (CardView) sopra `WorkspaceLayout` in `content_launcher.xml`. Raccoglie i flow
  del repository con `repeatOnLifecycle(STARTED)` e un tick di 30 s. Gesti: swipe su = drawer,
  swipe giù = tendina, pressione lunga su area vuota = menu (Aggiorna, Impostazioni Volvo, Esci).
- Altezza: sotto 520dp niente immagine, sotto 420dp niente dettagli; se non basta ancora spariscono
  posizione e riga stati, così i pulsanti restano interi (niente scroll interno).
- Comandi: `HoldCommandButton` (700 ms, anello, vibrazione), `CommandRunner` (avviso se l'auto non
  è raggiungibile, BiometricPrompt per Sblocca, Avvio motore e allarme ridotto).
- `VolvoSettingsActivity` («Account Volvo», FLAG_SECURE): chiavi, login, prova connessione, scelta
  auto, VIN, aggiornamento in background (WorkManager, 30 min, spento di base). Grafica in
  `AccountScreen` (codice, niente XML): scura come il widget, pannello di stato con spia e righe
  tecniche. Tema `VolvoWidgetScreen`, stesso task di «Widget Volvo» (`taskAffinity`). Dopo il
  login `LoginFlow.complete` riapre questa schermata con l'esito (`loginResultIntent`), non la
  home del fork. `AccountScreenRenderTest` la disegna in `app/build/volvo-account/`.
- Icona: vettoriale `drawable/ic_launcher_fg` («XC40», barretta rossa, linea ramata) su fondo
  `#191816`, anche monocroma. Nessun logo Volvo. `AppIconRenderTest` → `app/build/volvo-icon/`.
- `VolvoCardRenderTest` (Robolectric, grafica nativa) disegna il riquadro nei vari stati in
  `app/build/volvo-card/*.png`: serve a controllare il layout senza telefono.

## Widget (`volvo/widget`)

- Per la home di Diego (Paper Launcher 1.20 dal Play Store, `com.paperlauncher`): i widget stanno in
  un riquadro «WIDGET APP» che ha già il suo bordo, quindi gli stili 1 e 3 non hanno cornice esterna.
  Paper Launcher non supporta `requestPinAppWidget`: il widget si aggiunge dalla home.
- `WidgetContentMapper` (Kotlin puro): da `CardInput` a `WidgetContent` in maiuscolo, orari
  assoluti («AGG. 08:30») perché il widget non si ridisegna ogni minuto.
- `WidgetRenderer`: disegna su bitmap i tre stili della tela delle proposte (1 Manifesto,
  2 Tessere, 3 Quadro strumenti), larghezza di riferimento 384dp. Se manca altezza spariscono
  dettagli, barra batteria, stati OK, posizione, stati; poi rimpicciolisce (minimo 0,55).
  Icone a tratto da path SVG (`WidgetIcons`, `PathParser`).
- `WidgetFonts`: Bebas Neue e Oswald via `FontsContract` (provider di Play Services), copiati
  in `filesDir/widget_fonts`; ripiego `sans-serif-condensed`. Nessun font nel repository.
- `VolvoWidgetProvider` + `WidgetUpdater`: RemoteViews con immagine e zone trasparenti; le
  altezze delle zone si impostano con `setViewLayoutHeight` (API 31+), `hit_body` assorbe le
  differenze. Sotto Android 12 un tocco apre il menu. Bitmap entro 12 MB. Si ridisegna sui
  flow del repository (agganciati in `VolvoModule.get`), niente `updatePeriodMillis`.
- `VolvoWidgetActionActivity`: conferma dei comandi (tieni premuto, BiometricPrompt).
- `VolvoWidgetSettingsActivity` («Widget Volvo» nel drawer, anche configure/reconfigure): stile,
  temi rapidi, 4 colori hex, aggiornamento ogni 30 min, `requestPinAppWidget`. Prefs normali.
- `WidgetRenderTest` salva i PNG in `app/build/volvo-widget/`; `anteprima_selettore.png` è
  copiata in `res/drawable-nodpi/volvo_widget_preview.png`.

## Stato delle fasi

- [x] Fase 0: prerequisiti verificati (git, JDK 17, SDK 35, adb, gh).
- [x] Fase 1: fork e modernizzazione. `assembleDebug` verde. Non provata su telefono (nessun
  dispositivo collegato via adb): da verificare home, drawer, dock, icon pack.
- [x] Fase 2: repo pubblico https://github.com/DiegoLeva/paper-launcher-xc40 (ramo `main`), Pages da
  `main:/docs` su https://diegoleva.github.io/paper-launcher-xc40/ (index, terms, callback: 200).
- [x] Fase 3: modulo Volvo (login e API). 55 test JVM verdi. Mai provato con l'auto vera.
- [x] Fase 4: riquadro, comandi e impostazioni. 82 test JVM verdi (anche il rendering in PNG).
  Non provato su telefono: gesti, BiometricPrompt, vibrazione e Maps da verificare sul dispositivo.
- [x] Fase 5: APK release firmato (schema v2) e guida al primo avvio nel README. Keystore
  `%USERPROFILE%\.android\paper-xc40.jks`, alias `paperxc40`, password solo in
  `keystore.properties` (non versionato). Installato il 17/12/2026 sul telefono di Diego
  (Galaxy S25 Ultra SM-S938B, Android 17 / API 37, 1080x2340, 450 dpi; adb serve il debug USB).
  Verificato: avvio senza crash, riquadro «Collega la tua Volvo» allineato (8/12dp), swipe su =
  drawer, swipe giù = tendina, pressione lunga sul riquadro = menu, pressione lunga sulla home =
  personalizzazione con «Impostazioni Volvo», «Configura» apre le impostazioni. Le impostazioni
  hanno FLAG_SECURE: per controllarle si usa `uiautomator dump`, non `screencap`.
  La home predefinita di Diego è ancora il Paper Launcher originale (`com.paperlauncher`).
- [x] Widget (18/12/2026): 3 stili e 4 colori scelti nell'app. Provato sul telefono: caratteri
  scaricati, widget in Paper Launcher (misura 252x349 dp), tocco in stato «Collega la tua Volvo» =
  account. Da provare dopo il login: zone di intestazione, posizione e comandi.
- [x] Portale Volvo (18/12/2026): app pubblicata da Diego, chiavi inserite sul telefono, login con
  Volvo ID e prova connessione riusciti. Il campo Business purpose ha un limite di 256 caratteri.
- [x] Correzioni del 19/12/2026: `/commands` passa da DAILY a SLOW (30 min) e si riscarica con
  l'aggiornamento manuale, dopo ogni comando motore (anche rifiutato) e all'apertura del pannello
  del widget, perché Volvo cambia l'elenco con lo stato dell'auto (Avvia/Spegni motore).
  `CardStateMapper` nasconde «Spegni motore» se `engine-status` è STOPPED e «Avvia motore» se è
  RUNNING. La pagina `docs/callback` è scura e tecnica (`callback.css`, colori del widget, font
  di sistema: nessun font esterno per via della CSP). Custom Tab con barra scura.
  Scritte senza SDK Android, poi compilate e provate sul PC.
- [x] Correzioni del 19/12/2026 (2): «Account Volvo» scuro e tecnico; dopo il login si torna lì
  invece che alla home del fork (riquadro chiaro). «Spegni motore» solo se il motore gira: stato
  RUNNING recente (meno di 20 min) o avvio partito dall'app entro la durata scelta più 1 minuto
  (`engine_started_window` nelle prefs, cancellato da Spegni anche se rifiutato); altrimenti
  «Avvia motore». Nuova icona dell'app. 112 test JVM verdi.
- [ ] Fase 6: verifica finale.
