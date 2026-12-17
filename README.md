# Paper XC40

Launcher Android personale, derivato da **Paper Launcher** di Matteo Lobello, con un riquadro
nella home che mostra lo stato della mia Volvo XC40 e offre comandi rapidi (blocco, sblocco,
clima, luci) tramite le API ufficiali Volvo Cars.

Progetto personale e non commerciale, non affiliato a Volvo Cars.
Termini d'uso e privacy: <https://diegoleva.github.io/paper-launcher-xc40/terms.html>

![Paper Launcher originale](art/video.gif)

## Crediti e licenze

- **Paper Launcher** © 2017 Matteo Lobello, licenza MIT (vedi [LICENSE](LICENSE)).
  Design originale di Eduardo Pratti. Repository originale:
  <https://github.com/matteolobello/paper-launcher>.
- **AndroidSlidingUpPanel** 3.4.0 di Umano, licenza Apache-2.0: sorgenti incorporati e migrati
  ad AndroidX. Dettagli in [NOTICE](NOTICE) e in `third_party/AndroidSlidingUpPanel/`.
- `BottomSheetBehaviorV2` deriva da codice di The Android Open Source Project (Apache-2.0).

## Cosa fa

- Tutto quello che faceva Paper Launcher: home con barra di ricerca, dock, drawer delle app con
  swipe verso l'alto, tendina con swipe verso il basso, scorciatoie delle app, icon pack.
- Riquadro Volvo: stato delle serrature, batteria e carburante con autonomia, porte e finestrini,
  gomme, luci, tagliando, liquidi, posizione dell'auto, contachilometri e consumi.
- Comandi rapidi con pressione prolungata: blocca, sblocca, clima, lampeggio luci; nel menu
  «…» clacson, blocco con allarme ridotto e avvio motore (se l'auto li supporta).

## Compilare

Servono JDK 17 e Android SDK con platform 35 e build-tools 35.0.0.

```powershell
# Windows (PowerShell), dalla radice del progetto
$env:JAVA_HOME = "C:\percorso\del\jdk-17"
.\gradlew.bat assembleDebug
.\gradlew.bat testDebugUnitTest
```

`local.properties` (non versionato) deve contenere `sdk.dir`. Per la build firmata serve
`keystore.properties` (non versionato) con `storeFile`, `storePassword`, `keyAlias`,
`keyPassword`.

## Configurare la parte Volvo

Le credenziali non sono nel codice: si inseriscono solo nell'app, sul telefono, e restano
cifrate con una chiave dell'Android Keystore.

1. Su <https://developer.volvocars.com> crea e pubblica un'applicazione con indirizzo di ritorno
   `https://diegoleva.github.io/paper-launcher-xc40/callback/` (con la barra finale) e gli scope
   indicati nell'app (Impostazioni Volvo → Avanzate).
2. Nell'app: tieni premuto sul riquadro → **Impostazioni Volvo**, inserisci VCC API key,
   client ID e client secret. Conviene aprire il portale direttamente dal telefono, senza
   passare le chiavi per chat o email.
3. Tocca **Accedi con Volvo ID** e spunta **Ricordami**: senza, l'accesso dura al massimo
   12 ore invece di 180 giorni.

## Avvertenze sui comandi

- I comandi partono solo tenendo premuto il pulsante; sblocco, avvio motore e blocco con allarme
  ridotto chiedono anche impronta o PIN.
- Volvo consente al massimo 10 comandi al minuto e 10.000 chiamate al giorno per API key.
- Clacson e lampeggi ripetuti possono scaricare la batteria a 12 V.
- Lo stato del clima non è fornito dalle API: il riquadro mostra solo quando l'hai avviato.
- Usa i comandi a tuo rischio, come previsto dalla licenza MIT.
