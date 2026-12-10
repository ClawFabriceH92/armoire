# Armoire — application Android

Scanner le code-barres d'une boîte de médicament, consulter sa fiche (indications,
posologie, notice) et suivre les péremptions de l'armoire personnelle.

**Application 100 % autonome pour les médicaments** : la base BDPM est embarquée
dans l'APK. Aucun serveur, aucune clé API. Internet sert à trois choses : la
vérification de mise à jour de l'APK, le téléchargement d'une nouvelle base de
médicaments, et le repli Open Food Facts quand un code scanné n'est pas un
médicament. La reconnaissance de texte sur photo (OCR) est entièrement hors ligne.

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
   cadre de visée, torche. Si le code n'est pas un médicament : message neutre
   puis repli Open Food Facts (produit non médicamenteux) ou ajout manuel.
   Deux boutons complètent le scan : **« Photo de la boîte »** (capture CameraX)
   et **« Choisir une image »** (galerie), avec OCR ML Kit hors ligne.
2. **Fiche** — nom en 22 sp, forme et dosage, badge d'ordonnance, carte
   « En pratique » (moment de prise et dose maximale, verbatim du RCP) puis deux
   cartes « À quoi ça sert » et « Posologie ». Le texte RCP est mis en forme
   (puces, sous-titres, libellés) sans perdre de mot ; les rubriques de plus de
   2 500 caractères sont coupées sur une fin de phrase et signalées par
   « […] » (le lien « Voir la notice » donne le texte intégral). Repli à
   8 lignes avec « Lire la suite » quand la rubrique est longue. Barre d'actions
   fixe en bas : « Voir la notice » et « Ajouter à mon armoire ». Bouton
   « J'ai pris » quand le médicament est dans l'armoire, avec dernière prise et
   compteur de la semaine.
3. **Recherche** — nom, substance active (`composition`), symptôme via
   `mots_cles`, expressions courantes traduites (« brûlures d'estomac » →
   pyrosis reflux), filtre « sans ordonnance uniquement », extraits avec le
   terme en gras.
4. **Armoire** — boîtes triées par péremption, couleurs (périmé / < 2 mois / valide),
   appui long pour retirer après confirmation. Bouton « + Ajouter » pour un
   produit hors base (parapharmacie, vétérinaire, boîte étrangère) : nom
   obligatoire, code facultatif, péremption obligatoire. Les boîtes sans CIS
   affichent leur libellé et le badge « Hors BDPM ». Chaque boîte propose
   « J'ai pris », « Historique » (10 dernières prises, suppression possible) et
   une cloche de rappel quotidien avec heure ; la cloche est pleine quand le
   rappel est actif.
5. **Réglages** — version, source des données (BDPM/ANSM), vérification des mises
   à jour, mention « Données embarquées, aucune connexion nécessaire ».

## Repli Open Food Facts

Uniquement lorsqu'un code scanné est absent de la base médicament, l'application
interroge `https://world.openfoodfacts.org/api/v2/product/{code}.json`
(User-Agent `Armoire/<versionName> (Android)`, timeout 5 s). Si le produit existe, une carte
affiche nom, marque, quantité, le badge « Complément alimentaire ou produit non
médicamenteux » et le bandeau **« Donnée non issue de la BDPM »**. L'ajout crée
une boîte avec `cis = NULL`, `cip13 = code`, `libelle = "<nom> <marque>"`.

Si le produit est inconnu ou si le réseau échoue : « Produit non référencé » avec
« Réessayer » et « Ajouter manuellement » (nom libre + mois/année).

## OCR photo (hors ligne)

Quand le code-barres est absent ou illisible, une photo de la face avant peut
être prise ou choisie dans la galerie. L'image est réduite à 1600 px de large
(maximum), l'orientation EXIF est appliquée, puis ML Kit
(`com.google.mlkit:text-recognition:16.0.1`, modèle latin embarqué) extrait le
texte. Le matching se fait sur la base locale :

- mots de 4 lettres et plus, stopwords et bruit de notice retirés ;
- dénominations contenant le plus de mots distincts ;
- bonus pour les substances présentes dans `composition` ;
- bonus pour la forme galénique reconnue (pommade / lotion / comprimé…).

L'écran « Correspondances » affiche jusqu'à 3 propositions avec
« N mots reconnus sur M », les mots trouvés et le texte OCR replié. Aucune fiche
ne s'ouvre automatiquement : l'utilisateur valide toujours. Aucun appel réseau.

## Journal de prise et rappels

Chaque boîte permet d'enregistrer une prise (« J'ai pris »), de consulter les
10 dernières prises (avec suppression d'une erreur de saisie) et de programmer
un rappel quotidien par une cloche + sélecteur d'heure. Les rappels utilisent
`AlarmManager.setExactAndAllowWhileIdle` (repli `setAndAllowWhileIdle` si
l'alarme exacte n'est pas autorisée), une notification avec les actions
« J'ai pris » et « Reporter 15 min », et sont reprogrammés au redémarrage
(`BOOT_COMPLETED`).

## Migration de la base locale

À l'ouverture, `PRAGMA user_version` est comparé à `VERSION_BASE` (3). Si la base
locale est plus ancienne, l'application exporte `boite` et `prise` en JSON,
remplace la base par l'asset courant, réimporte les lignes avec leurs
identifiants, puis écrit `user_version = VERSION_BASE`. Une sauvegarde de
l'ancienne base (`.v1.bak`) est conservée jusqu'au succès ; en cas d'échec elle
est restaurée et l'écran de préparation affiche une erreur avec « Réessayer ».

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
