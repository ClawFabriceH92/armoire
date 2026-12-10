# Armoire

Application personnelle de gestion des médicaments : scan du code-barres d'une boîte,
fiche issue de la **Base de données publique des médicaments** (BDPM, ANSM), suivi des
péremptions.

## Fonctions

- **Scan** : code-barres EAN-13 (CIP13) ou CIP7 → médicament, forme, dosage, prix.
- **À quoi ça sert** : indications thérapeutiques (rubrique 4.1 du RCP).
- **Posologie** : rubrique 4.2 du RCP.
- **Notice** : lien direct vers la fiche officielle.
- **Sans ordonnance** : filtre officiel, 2 083 médicaments commercialisés sans condition de prescription.
- **Recherche par nom** : dénomination et substance active.
- **Recherche par symptôme** : index des indications, avec traduction des
  expressions courantes (« brûlures d'estomac » → pyrosis, reflux).
- **Armoire** : boîtes enregistrées avec péremption, statut `ok` / `bientot` / `perime`,
  et croisement automatique avec les résultats de recherche.

## Architecture

L'application Android est **autonome** : la base BDPM est embarquée dans l'APK
(`android/app/src/main/assets/armoire.db`). Elle n'appelle aucun serveur.

```
Android (Kotlin/Compose, ML Kit hors ligne) ──► SQLite embarquée
        │                                        ├─ medicament / presentation (BDPM)
        │                                        ├─ fiche (indications, posologie)
        │                                        ├─ mots_cles (recherche symptôme)
        │                                        └─ boite / prise (armoire)
        └─ Internet : mise à jour de l'APK et de la base, repli Open Food Facts
```

`tools/` et `server/` forment l'**atelier de fabrication de la base** :
`tools/build_android_db.py` produit l'asset embarqué. L'API FastAPI de
`server/app.py` n'a aucun client dans l'application : elle n'est pas nécessaire
au fonctionnement de l'APK et reste optionnelle.

## Atelier de fabrication de la base

```bash
python3 -m venv venv && ./venv/bin/pip install fastapi "uvicorn[standard]"
python3 server/build_db.py            # import BDPM (fichiers officiels)
python3 server/crawl_indications.py   # indications + posologie (14 620 CIS)
python3 tools/build_android_db.py     # base embarquée dans l'APK
```

## API optionnelle (LAN)

```bash
ARMOIRE_API_KEYS="fabrice:clé" ./venv/bin/uvicorn server.app:app --host 0.0.0.0 --port 8807
```

La clé est **obligatoire** (`X-API-Key`) : sans clé configurée l'API répond 503,
et une requête sans clé ou avec une clé fausse répond 401. Les clés vivent dans
`/root/.secrets/armoire.env` (`ARMOIRE_API_KEYS=utilisateur:clé`). Le CORS est
fermé par défaut ; renseigner `ARMOIRE_CORS_ORIGINS` si une page web doit
appeler l'API.

## Endpoints

| Méthode | Route | Rôle |
|---|---|---|
| GET | `/health` | état et volumétrie |
| GET | `/scan/{code}` | CIP13, CIP7 ou CIS → fiche complète |
| GET | `/medicament/{cis}` | fiche par CIS |
| GET | `/search?q=&sans_ordonnance=` | nom ou symptôme |
| GET | `/library` | armoire et péremptions |
| GET | `/library/expiring` | boîtes périmées ou proches |
| POST | `/library` | ajouter une boîte |
| DELETE | `/library/{id}` | retirer une boîte |

## Données

BDPM, mise à jour quotidienne, gratuite : https://base-donnees-publique.medicaments.gouv.fr
Les textes d'indications et de posologie proviennent du RCP publié par l'ANSM.

> Cette application est un outil personnel de lecture de données publiques. Elle ne
> remplace ni l'avis d'un médecin ni celui d'un pharmacien.
