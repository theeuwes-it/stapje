# Stapje

Stap voor stap bijhouden hoe het gaat tijdens de opbouw na ziekte.

Compose Multiplatform-app (Android + web) om per werkdag bij te houden:

- **Gewerkt**: hele dag / ochtend / middag / niet gewerkt, plus het aantal uren (stappen van een half uur)
- **Wat gedaan**: activiteiten om aan te tikken, elk met uren en een optionele omschrijving (Labwerk is er daar één van). De lijst pas je zelf aan bij *Instellingen*: toevoegen, hernoemen, verwijderen en terugzetten.
- **Rust**: hoe lang je overdag hebt gelegen of geslapen (stappen van een half uur)
- **Hoe gaat het**: per dagdeel (ochtend, middag, avond) een cijfer van 0 tot 10 per vraag, met één tik. Standaard zijn dat pijn algemeen, rugpijn, energie en gevoel; bij *Instellingen* voeg je vragen toe, wijzig je ze (naam, tekst bij 0 en 10, of hoog goed of slecht is), zet je ze in een andere volgorde of verwijder je ze. Een verwijderde vraag verdwijnt uit het formulier, maar oude antwoorden blijven bewaard en zichtbaar. Een dagdeel mag leeg blijven en later worden aangevuld.
- **Herinnering** op een zelf gekozen tijdstip, alleen op werkdagen die nog niet zijn ingevuld
- **Grafieken** op het startscherm: per vraag het gemiddelde van de laatste 6 weken, deze week per dagdeel (groen = goed, oranje = slecht), en de afgelopen 30 dagen met een lijn voor het gemiddelde over 7 dagen plus de gewerkte uren. Tik op een grafiek voor de waarden.

## Zo snel mogelijk invullen

- Het startscherm toont meteen een grote knop **Vandaag invullen**.
- Dagdeel en uren worden voorgevuld met wat je de vorige keer koos. Een dagdeel kiezen vult automatisch de bijbehorende uren in.
- Alles staat op één scherm: geen extra stappen of menu's.
- De opslaan-knop laat zien hoeveel vragen er nog openstaan.
- Vergeten dagen uit de laatste 7 werkdagen staan bovenaan, met een knop **Invullen** erbij. Een eerdere dag vul je in door in het formulier op de datum te tikken.
- Tik op de melding en het formulier van vandaag gaat direct open. Met **Over 1 uur** stel je de herinnering een uur uit.

## Projectstructuur

```
composeApp/src/          gedeelde Kotlin Multiplatform-module
  commonMain/   model, opslag (JSON), herinneringslogica, alle schermen
  commonTest/   tests (draaien met ./gradlew :composeApp:testAndroidHostTest)
  androidMain/  Android-specifieke stukjes van de gedeelde code (terugknop)
  wasmJsMain/   web-ingang, localStorage, browsermeldingen, index.html
androidApp/src/main/     Android-app
                MainActivity, SharedPreferences, AlarmManager, meldingen, herstart-receiver
```

## Bouwen en draaien

Je hebt JDK 21 of nieuwer en de Android SDK nodig. Android Studio (met de Kotlin Multiplatform-plugin) of IntelliJ IDEA werkt het makkelijkst.

```bash
# Android: debug-APK installeren op een aangesloten telefoon/emulator
./gradlew :androidApp:installDebug

# Web: ontwikkelserver met live reload (opent http://localhost:8080)
./gradlew :composeApp:wasmJsBrowserDevelopmentRun

# Web: productieversie (statische bestanden)
./gradlew :composeApp:wasmJsBrowserDistribution
# -> composeApp/build/dist/wasmJs/productionExecutable/  (upload naar elke statische host)
```

### GitHub
`.github/workflows/build.yml` bouwt bij elke push naar `main` de APK (als downloadbaar artifact) en zet de website op GitHub Pages. Zet daarvoor in de repository bij *Settings → Pages* de bron op **GitHub Actions**.

### Google Play

De job `play-store` in dezelfde workflow bouwt een ondertekende release-bundle (`.aab`) en uploadt die naar Google Play:

- bij een push naar `main` naar de track **internal** (interne test);
- via *Actions → Build → Run workflow* naar een track naar keuze (internal, alpha, beta of production).

Het versienummer gaat vanzelf: `versionCode` is het runnummer van de workflow, `versionName` wordt `1.0.<runnummer>`.

**Eenmalig instellen**

1. **Uploadsleutel maken** (bewaar het bestand en de wachtwoorden goed, bijvoorbeeld in een wachtwoordmanager):
   ```bash
   keytool -genkeypair -keystore upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
   ```
2. **App aanmaken in de [Play Console](https://play.google.com/console)** met pakketnaam `nl.theeuwesit.stapje` en *Play App Signing* aanzetten. Google beheert dan de echte app-sleutel; `upload.jks` is alleen je uploadsleutel.
3. **Eerste versie met de hand uploaden.** De Play API kan pas uploaden als er al één bundle in de Console staat. Bouw die lokaal met dezelfde variabelen als in CI:
   ```bash
   STAPJE_KEYSTORE_FILE=$PWD/upload.jks STAPJE_KEYSTORE_PASSWORD=… STAPJE_KEY_ALIAS=upload STAPJE_KEY_PASSWORD=… \
     ./gradlew :androidApp:bundleRelease
   # -> androidApp/build/outputs/bundle/release/androidApp-release.aab
   ```
   en upload die bij *Testen → Interne test*.
4. **Serviceaccount voor de upload:** maak in Google Cloud een serviceaccount met een JSON-sleutel en nodig het in de Play Console uit (*Gebruikers en rechten*) met rechten om releases te beheren voor deze app.
5. **Secrets in GitHub** (*Settings → Secrets and variables → Actions*):

   | Secret | Inhoud |
   |---|---|
   | `ANDROID_KEYSTORE_BASE64` | uitvoer van `base64 -i upload.jks` |
   | `ANDROID_KEYSTORE_PASSWORD` | wachtwoord van de keystore |
   | `ANDROID_KEY_ALIAS` | `upload` (of de alias die je koos) |
   | `ANDROID_KEY_PASSWORD` | wachtwoord van de sleutel |
   | `PLAY_SERVICE_ACCOUNT_JSON` | de volledige inhoud van het JSON-sleutelbestand |

6. **Aanzetten:** maak onder *Variables* de variabele `PLAY_UPLOAD_ENABLED` met waarde `true`. Zolang die er niet is, slaat de workflow de Play-job over.

Zolang de app in de Play Console nog nooit gepubliceerd is, accepteert Google alleen conceptreleases. Zet dan ook de variabele `PLAY_RELEASE_STATUS` op `draft` en haal die weg na de eerste goedkeuring.

**Privacy en account verwijderen.** De privacyverklaring staat in `composeApp/src/wasmJsMain/resources/privacy.html` en komt met de website mee op `https://theeuwes-it.github.io/stapje/privacy.html`. Vul dat adres in bij *Beleid → App-content → Privacybeleid*. Bij *Gegevensverwijdering* geef je `https://theeuwes-it.github.io/stapje/account-verwijderen.html` op. Op die pagina (`composeApp/src/wasmJsMain/resources/account-verwijderen.html`) log je in met Google en verwijder je je account, ook zonder de app. Daarnaast legt hij uit hoe het in de app gaat (*Instellingen → Account verwijderen*) of per mail. De pagina en de knop in de app roepen allebei de databasefunctie `delete_my_account` aan uit `supabase/migrations/20261211000000_delete_my_account.sql`, dus voer die migratie uit vóór je de nieuwe versie uitrolt.

Voeg bij *Supabase → Authentication → URL Configuration → Redirect URLs* ook `https://theeuwes-it.github.io/stapje/account-verwijderen.html` toe. Anders stuurt Supabase je na het inloggen naar de app in plaats van terug naar de pagina. De pagina haalt de Supabase-gegevens uit `supabase-config.js`, dat de build maakt uit dezelfde variabelen als de app.

De job draait in de GitHub-omgeving `play-store`. **Beperk die omgeving tot `main`:** zet bij *Settings → Environments → play-store → Deployment branches and tags* de keuze op *Selected branches and tags* en voeg `main` toe. De workflow controleert dat zelf ook, maar wie schrijfrechten heeft, kan het workflowbestand op een andere branch aanpassen en die met *Run workflow* starten. Alleen de omgevingsregel voorkomt dat de uploadsleutel en het serviceaccount dan bij die code komen. Wil je elke upload eerst goedkeuren, zet dan ook een *Required reviewer* aan.

De workflow geeft elke job alleen de rechten die hij nodig heeft: `build` (ook voor pull requests) mag alleen lezen, alleen `deploy` mag naar GitHub Pages schrijven.

## Goed om te weten

- **Opslag is lokaal, met synchronisatie als optie.** Zonder Supabase-gegevens werkt de app volledig offline. Met Supabase en Google-login blijven Android en web gelijk (zie hieronder). Ook ingelogd blijft alles offline werken: wijzigingen gaan mee bij de volgende synchronisatie.
- **Herinneringen op web** werken alleen zolang de pagina open staat, omdat een gewone website zonder server geen meldingen kan sturen als hij dicht is. Op Android werkt de herinnering altijd, ook na een herstart.
- **Android 13+** vraagt bij de eerste start om toestemming voor meldingen. Weiger je die, dan opent de knop *Meldingen toestaan* de systeeminstellingen.
- De herinnering gebruikt `setAndAllowWhileIdle`. In de spaarstand kan Android hem een paar minuten later afleveren. Daarvoor is geen extra toestemming voor exacte alarmen nodig.

## Synchronisatie (Supabase + Google-login)

Hoe het werkt: elke dag en de instellingen krijgen een tijdstempel. Bij het synchroniseren wint per dag de nieuwste wijziging, en verwijderde dagen worden op alle apparaten verwijderd.

De gegevens op een apparaat horen bij het account waarmee ze voor het eerst zijn gesynchroniseerd. Logt er op hetzelfde apparaat iemand in met een ander account, dan synchroniseert de app niet. Hij vraagt eerst of de gegevens naar dit account moeten, of het apparaat gewist moet worden, of dat je weer uitlogt. Bij het uitloggen kun je de gegevens op het apparaat laten wissen; de app stuurt dan eerst de laatste wijzigingen naar de server.

Er wordt gesynchroniseerd:
- na inloggen,
- na elke wijziging,
- als de app weer op de voorgrond komt,
- elke 5 minuten,
- op Android ook vlak voor de herinnering, zodat je geen melding krijgt als je de dag al op de website hebt ingevuld.

Eenmalig instellen:

1. **Database.** Voer de bestanden in `supabase/migrations/` op volgorde uit in de SQL-editor van je Supabase-project, of met `supabase db push`. Dit maakt `day_entries` en `user_settings` aan, met Row Level Security: iedereen ziet alleen zijn eigen gegevens. `20261218000000_input_limits.sql` begrenst wat een account kan opslaan (lengte van teksten, scores 0 t/m 10, maximaal 10.000 dagen en 20 MB per account) en zorgt dat de hulpfuncties niet zonder inloggen aan te roepen zijn. Voldoen bestaande rijen niet aan een grens, dan meldt de migratie dat en geldt die grens alleen voor nieuwe wijzigingen.
2. **Google Cloud.** Ga naar *APIs & Services → Credentials* en maak een *OAuth client ID* van het type **Web application** aan.
   - Bij *Authorized redirect URIs* zet je `https://<jouw-project>.supabase.co/auth/v1/callback`.
3. **Supabase → Authentication → Sign In / Providers → Google.** Zet de provider aan en vul het client ID en secret uit stap 2 in.
4. **Supabase → Authentication → URL Configuration.**
   - *Site URL*: het adres van de website, bijvoorbeeld `https://theeuwes-it.github.io/stapje/`.
   - *Redirect URLs*: voeg dat adres toe, `stapje://login` (voor de Android-app) en `https://theeuwes-it.github.io/stapje/account-verwijderen.html` (voor de pagina om je account te verwijderen).
5. **App.** De project-URL en de *publishable key* (of *anon key*) komen uit *Project Settings → API*. Die sleutel is bedoeld om in apps te staan. De gegevens worden beschermd door Row Level Security. De build zet ze in een gegenereerd `SupabaseConfig.kt`:
   - **GitHub Actions:** maak bij *Settings → Secrets and variables → Actions → Variables* de variabelen `SUPABASE_URL` en `SUPABASE_PUBLISHABLE_KEY` aan. De workflow gebruikt ze voor de website, de APK en de Play-bundle.
   - **Lokaal:** zet ze in `local.properties` (staat niet in git):
     ```properties
     supabase.url=https://<jouw-project>.supabase.co
     supabase.publishableKey=sb_publishable_…
     ```
     Omgevingsvariabelen `SUPABASE_URL` en `SUPABASE_PUBLISHABLE_KEY` gaan voor.

   Zonder deze gegevens werkt de app alleen lokaal, zonder inloggen.

### Overstap naar eigen vragen en activiteiten met uren

Versies vanaf december 2026 bewaren scores per vraag en activiteiten met uren en omschrijving. Bestaande gegevens gaan vanzelf mee:

- **In de app** worden de opgeslagen dagen bij de eerste start omgezet. De oude gegevens blijven als reservekopie staan (`entries_v2`).
- **Op de server** zet `supabase/migrations/20261210000000_custom_metrics_activities.sql` de bestaande rijen om. **Voer die migratie uit vóórdat je de nieuwe versie uitrolt**; anders mislukt het synchroniseren tot de migratie er is.
- Oude activiteiten krijgen geen uren (die zijn niet bekend). Labwerk wordt een gewone activiteit, met de uren en omschrijving die er al stonden.
- **Oudere app-versies blijven werken.** De nieuwe app vult ook de oude kolommen, en een trigger zet wijzigingen van een oudere versie om. Wel kan een oudere versie de nieuwe extra's niet zien; past zo'n versie op een dag de activiteiten of scores aan, dan blijven uren, omschrijvingen en antwoorden op eigen vragen zoveel mogelijk behouden, maar een nieuwe activiteit krijgt dan geen uren. Werk dus alle apparaten bij.

## Versies

Kotlin 2.4.21 · Compose Multiplatform 1.12.2 · supabase-kt 3.1.4 · Ktor 3.1.3 · AGP 9.5.1 · Gradle 9.9.1 · minSdk 26 / targetSdk 37.
Pas `gradle/libs.versions.toml` aan als je nieuwere versies wilt gebruiken.
