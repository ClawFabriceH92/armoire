# Armoire — application Android

Scanner le code-barres d'une boîte de médicament, consulter sa fiche (indications,
posologie, notice) et suivre les péremptions de l'armoire personnelle.

- Package : `com.fabrice.armoire`
- minSdk 26 · compileSdk/targetSdk 35 · Kotlin + Jetpack Compose (Material 3)
- Dépendances : CameraX, ML Kit barcode-scanning (hors ligne), OkHttp, `org.json`
- Pas de Retrofit, pas de Room : `SharedPreferences` pour les réglages, cache JSON
  sur disque pour les dernières fiches consultées.

## Écrans

1. **Scan** — aperçu CameraX plein cadre, code-barres EAN-13 / EAN-8 / CODE-128,
   cadre de visée, torche, messages explicites (produit absent, hors ligne).
2. **Fiche** — nom, forme, badges d'ordonnance, indications, posologie, notice
   officielle, ajout à l'armoire avec sélecteur mois/année.
3. **Recherche** — nom, substance ou symptôme, filtre « sans ordonnance uniquement »,
   extraits avec le terme en gras, badge « dans mon armoire ».
4. **Armoire** — boîtes triées par péremption, couleurs (périmé / < 2 mois / valide),
   appui long pour retirer après confirmation.
5. **Réglages** — URL du serveur, clé API (masquée), test de connexion, vérification
   des mises à jour, version.

## API

Toutes les requêtes portent `X-API-Key`. URL par défaut :
`http://192.168.0.191:8807` (modifiable dans l'application).

## Compiler

```bash
./gradlew assembleRelease copyReleaseApk
```

L'APK signé est produit dans `app/build/outputs/apk/release/` :
`app-release.apk`, puis copié en `Armoire-v1.0.0.apk`.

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
