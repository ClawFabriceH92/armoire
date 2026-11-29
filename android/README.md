# Armoire — application Android

Scanner le code-barres d'une boîte de médicament, consulter sa fiche (indications,
posologie, notice) et suivre les péremptions de l'armoire personnelle.

**Application 100 % autonome** : la base des médicaments est embarquée dans l'APK.
Aucun serveur, aucune clé API, aucune connexion nécessaire pour scanner, consulter
ou gérer l'armoire. Seule la vérification de mise à jour utilise Internet.

- Package : `com.fabrice.armoire`
- minSdk 26 · compileSdk/targetSdk 35 · Kotlin + Jetpack Compose (Material 3)
- Dépendances : CameraX, ML Kit barcode-scanning (hors ligne), OkHttp
  (uniquement pour télécharger l'APK de mise à jour), `org.json`
- SQLite natif, sans Room : accès direct à la base embarquée.

## Base embarquée

`app/src/main/assets/armoire.db` (~57 Mo, ~14 Mo compressés dans l'APK) contient :

- `medicament` — CIS, dénomination, nom normalisé, forme, voie, ordonnance
- `presentation` — CIP13, CIP7, libellé, prix
- `composition`, `fiche` (indications, posologie, `source_url`)
- `mots_cles` — mots normalisés des indications pour la recherche par symptôme
- `boite` — l'armoire personnelle, en lecture-écriture

Au premier lancement, l'asset est copié vers `context.getDatabasePath("armoire.db")`
avec un écran « Préparation de la base… », puis ouvert en lecture-écriture.

L'asset n'est pas versionné (57 Mo) : il est généré par `tools/build_android_db.py`
et doit être placé dans `app/src/main/assets/armoire.db` avant la compilation.

## Écrans

1. **Scan** — aperçu CameraX plein cadre, code-barres EAN-13 / EAN-8 / CODE-128,
   cadre de visée, torche, messages explicites (produit absent).
2. **Fiche** — nom, forme, badges d'ordonnance, indications, posologie, notice
   officielle, ajout à l'armoire avec sélecteur mois/année. Si l'ANSM ne publie
   pas de fiche : « Fiche détaillée non publiée par l'ANSM ».
3. **Recherche** — nom (ET entre les mots), symptôme via `mots_cles`, expressions
   courantes traduites (« brûlures d'estomac » → pyrosis reflux), filtre
   « sans ordonnance uniquement », extraits avec le terme en gras.
4. **Armoire** — boîtes triées par péremption, couleurs (périmé / < 2 mois / valide),
   appui long pour retirer après confirmation.
5. **Réglages** — version, source des données (BDPM/ANSM), vérification des mises
   à jour, mention « Données embarquées, aucune connexion nécessaire ».

## Compiler

```bash
./gradlew assembleRelease copyReleaseApk
```

L'APK signé est produit dans `app/build/outputs/apk/release/` :
`app-release.apk`, puis copié en `Armoire-v<version>.apk`.

La signature lit `~/.secrets/armoire-keystore.properties` (ou les variables
`ARMOIRE_KEYSTORE`, `ARMOIRE_STORE_PASSWORD`, `ARMOIRE_KEY_ALIAS`,
`ARMOIRE_KEY_PASSWORD`). En l'absence de secrets, la build release reste non
signée au lieu d'échouer. Aucun mot de passe n'est versionné.

## Mise à jour

`UpdateChecker` interroge `https://api.github.com/repos/ClawFabriceH92/armoire/releases/latest`,
compare les versions, télécharge l'APK dans `cacheDir/updates/`, puis lance
l'installation via `FileProvider` + `Intent.ACTION_VIEW`
(`application/vnd.android.package-archive`). La permission
`REQUEST_INSTALL_PACKAGES` est déclarée ; si elle est refusée, l'application ouvre
le réglage système correspondant.
