# FN-jukeboxen på TV'et

Guide til værten: sådan kører observatør-skærmen på TV'et, så musikken fra FN-jukeboxen spiller af sig selv hele
aftenen, uden at nogen skal klikke.

## Sådan virker jukeboxen

- TV'et (observatør-skærmen) spiller én sang ad gangen fra YouTube. Nederst på skærmen står hvad der spiller nu,
  og de 4 sange man kan stemme på som næste nummer, med stemmetal.
- Spillerne stemmer under **UN → UN · JUKEBOX** på deres egen skærm. Én stemme pr. nation, og man kan skifte mening.
- Afstemningen lukker 15 sekunder før sangen slutter. Flest stemmer vinder; står det lige, trækkes der lod; har
  ingen stemt, vælges en af de 4 tilfældigt.
- De 4 forslag er altid fra 4 forskellige kategorier (jul, rock, dansk, dance osv.), og de seneste 20 spillede
  sange bliver ikke foreslået igen. Mindst hver 4. gang er en af de 4 en march.
- Musikken kører i lobbyen, under spillet og når spillet er sat på pause. Den stopper, når spillet er slut.
- Sanglisten ligger i `game-engine/src/main/resources/jukebox-songs.json`.

## Det du skal bruge

- En PC eller bærbar med **Microsoft Edge** eller **Google Chrome**, sluttet til TV'et med HDMI.
- Internet (musikken kommer fra YouTube).
- En konto i spillet til TV'et, fx `tv`, som **ikke** spiller med.

## Opsætning (én gang)

1. Kopiér `docs/kiosk/start-jukebox-tv.bat` til TV-PC'ens skrivebord.
2. Højreklik på filen → **Rediger** (eller åbn den i Notesblok), og ret linjen
   `set GAME_URL=http://localhost:8080/` til adressen på spillets server. Gem filen.
3. Dobbeltklik på filen. Browseren åbner i fuld skærm.
4. Log ind med TV-kontoen, og tryk **WATCH** ud for spillet under Open games.

Næste gang du dobbeltklikker, husker browseren login og spil og går direkte til observatør-skærmen.

**Luk skærmen igen:** tryk `Alt + F4`.

**Fortryd det hele:** slet genvejen, og slet mappen `%LOCALAPPDATA%\xmas-jukebox-tv` (skriv det i Stifinderens
adresselinje). Genvejen ændrer ikke din almindelige browser, PATH eller registreringsdatabasen.

### Hvorfor en særlig genvej?

Browsere må normalt ikke spille lyd, før nogen har klikket på siden. Genvejen starter browseren med indstillingen
`--autoplay-policy=no-user-gesture-required`, som slår den regel fra for netop dette vindue. Den bruger sin egen
browserprofil, så indstillingen virker, selvom browseren allerede er åben, og din almindelige browser er urørt.

## Reklamer på YouTube

YouTube lader ikke en side springe reklamer over. Jukeboxen gør i stedet dette:

- Hver sang starter **uden lyd**, og lyden kommer først på, når selve sangen spiller. En reklame før sangen kører
  derfor lydløst, og skærmen viser **ADVERT · SONG SOON**.
- Står sangen stille midt i (en reklame midt i videoen), slås lyden fra, til sangen går videre.
- Er sangen ikke startet efter 45 sekunder, springer jukeboxen videre til næste nummer.
- Kan en video slet ikke afspilles (fjernet eller blokeret), springes den over resten af aftenen.

Vil du helt slippe for reklamer, kan du installere en reklameblokker, fx **uBlock Origin Lite**, i
TV-browserens profil: åbn browseren via genvejen, tryk `Alt + F4`, start den samme browser med kun
`--user-data-dir="%LOCALAPPDATA%\xmas-jukebox-tv"` (uden `--kiosk`), og installér udvidelsen fra browserens
udvidelsesbutik. Det er dit valg; jukeboxen virker også uden.

## Hvis du hellere vil bruge TV'ets egen browser

Det virker også: log ind som TV-kontoen og tryk WATCH. Men TV'ets browser kan ikke startes med lyd slået til, så
skærmen viser **TAP FOR SOUND** ved den første sang. Klik eller tryk én gang et vilkårligt sted på skærmen, og så
kører musikken resten af aftenen.

## Flere observatør-skærme

Kun én skærm bør spille musik. Fjern fluebenet i **PLAY MUSIC ON THIS SCREEN** nederst på de andre skærme; de viser
stadig hvad der spiller og afstemningen.

## Stadion-speakeren

Når en spiller melder sig til i lobbyen, fylder navnet hele TV'et, et lufthorn og et publikum brøler, og en dyb
stadion-stemme byder velkommen, med en af 13 forskellige indledninger ("Give a hand to player NAVN...", "Make some
noise for NAVN!!!" osv.), aldrig den samme to gange i træk. Stemmen kommer fra ElevenLabs og kræver
en ElevenLabs-nøgle: enten serverens egen (miljøvariablen `ELEVENLABS_API_KEY`), eller din egen, som du indsætter
under **VOICE KEY** på observatørskærmen. Din nøgle gemmes kun i denne browser og sendes med hver velkomst videre til
ElevenLabs; serveren gemmer den aldrig. Uden nøgle (eller hvis ElevenLabs fejler) springes velkomsten helt over.
Lyden følger **PLAY MUSIC ON THIS SCREEN**. Knappen **TEST ANNOUNCER** byder den seneste spiller velkommen igen, så man
kan prøve lyden af inden festen.

## Fejlfinding

| Problem | Løsning |
|---|---|
| Der står "No music: YouTube cannot be reached" | TV-PC'en har ikke internet, eller YouTube er blokeret på netværket. |
| Der står TAP FOR SOUND | Browseren blev ikke startet via genvejen. Klik én gang på skærmen, eller start via genvejen. |
| Ingen lyd, men tiden løber | Tjek TV'ets lydstyrke og at PC'en sender lyd via HDMI (højreklik på højttaler-ikonet i Windows). |
| Den samme sang hænger | Den springes automatisk over efter 45 sekunder. Ellers genindlæs med `F5`. |
