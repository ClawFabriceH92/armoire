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
- **Recherche par nom** : dénomination et substance active, tolérante aux fautes.
- **Recherche par symptôme** : index plein texte des indications, avec traduction des
  expressions courantes (« brûlures d'estomac » → pyrosis, reflux).
- **Armoire** : boîtes enregistrées avec péremption, statut `ok` / `bientot` / `perime`,
  et croisement automatique avec les résultats de recherche.

## Architecture

```
Android (Kotlin/Compose, ML Kit hors ligne)
   │  scan EAN-13
   ▼
API FastAPI (port 8807)  ──►  SQLite (data/armoire.db)
   │                              ├─ medicament / presentation (BDPM)
   │                              ├─ fiche (indications, posologie)
   │                              ├─ recherche (FTS5)
   │                              └─ boite (armoire + péremptions)
   ▼
BDPM (base-donnees-publique.medicaments.gouv.fr) — import quotidien
```

## Serveur

```bash
python3 -m venv venv && ./venv/bin/pip install fastapi "uvicorn[standard]"
python3 server/build_db.py            # import BDPM (fichiers officiels)
python3 server/crawl_indications.py   # indications + posologie (14 620 CIS)
./venv/bin/uvicorn server.app:app --host 0.0.0.0 --port 8807
```

Clé API : `/root/.secrets/armoire.env` (`ARMOIRE_API_KEYS=utilisateur:clé`), transmise
dans l'en-tête `X-API-Key`. Plusieurs utilisateurs = plusieurs paires séparées par des virgules.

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
