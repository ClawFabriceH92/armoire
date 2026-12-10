#!/usr/bin/env python3
"""API Armoire — scan de médicaments (BDPM) et gestion des péremptions.

Lancement :
    uvicorn server.app:app --host 0.0.0.0 --port 8807

Authentification : en-tête X-API-Key. Les clés vivent dans ARMOIRE_API_KEYS
(format "utilisateur:clé,utilisateur2:clé2") ou dans /root/.secrets/armoire.env.
"""
from __future__ import annotations

import os
import re
import sqlite3
import unicodedata
from datetime import date
from pathlib import Path
from typing import Optional

from fastapi import Depends, FastAPI, Header, HTTPException, Query
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

ROOT = Path(__file__).resolve().parent.parent
DB = os.environ.get("ARMOIRE_DB", str(ROOT / "data" / "armoire.db"))
SECRET = Path("/root/.secrets/armoire.env")


def load_keys() -> dict[str, str]:
    raw = os.environ.get("ARMOIRE_API_KEYS", "")
    if not raw and SECRET.exists():
        for line in SECRET.read_text(encoding="utf-8").splitlines():
            if line.startswith("ARMOIRE_API_KEYS="):
                raw = line.split("=", 1)[1].strip().strip('"').strip("'")
    keys: dict[str, str] = {}
    for item in raw.split(","):
        if ":" in item:
            user, key = item.split(":", 1)
            keys[key.strip()] = user.strip()
    return keys


API_KEYS = load_keys()

app = FastAPI(
    title="Armoire API",
    version="1.0.0",
    description="Base publique des médicaments (BDPM) + armoire personnelle avec péremptions.",
)
app.add_middleware(
    CORSMiddleware,
    # Aucune page web n'a besoin d'appeler l'API : par défaut, aucune origine
    # n'est autorisée. Pour un usage web ponctuel, renseigner
    # ARMOIRE_CORS_ORIGINS (liste séparée par des virgules).
    allow_origins=[
        origine.strip()
        for origine in os.environ.get("ARMOIRE_CORS_ORIGINS", "").split(",")
        if origine.strip()
    ],
    allow_methods=["GET", "POST", "DELETE"],
    allow_headers=["X-API-Key", "Content-Type"],
)


def conn() -> sqlite3.Connection:
    c = sqlite3.connect(DB, timeout=30, check_same_thread=False)
    c.row_factory = sqlite3.Row
    return c


def auth(x_api_key: Optional[str] = Header(default=None)) -> str:
    """Clé obligatoire : l'API lit et modifie des données de santé.

    L'absence de clé n'est plus un compte par défaut. Le serveur n'écoute
    qu'en LAN/VPN, mais tout appareil du réseau pouvait sinon lire et modifier
    l'armoire. Une clé absente ou fausse est refusée.
    """
    if not API_KEYS:
        raise HTTPException(
            status_code=503,
            detail="Aucune clé API configurée (ARMOIRE_API_KEYS)",
        )
    if not x_api_key:
        raise HTTPException(status_code=401, detail="Clé API manquante")
    if x_api_key in API_KEYS:
        return API_KEYS[x_api_key]
    raise HTTPException(status_code=401, detail="Clé API invalide")


# ---------------------------------------------------------------- recherche

STOPWORDS = {
    "j", "ai", "jai", "je", "tu", "il", "elle", "on", "nous", "vous", "ils",
    "le", "la", "les", "un", "une", "des", "du", "de", "d", "au", "aux",
    "a", "et", "ou", "en", "pour", "par", "avec", "sans", "sur", "dans",
    "mon", "ma", "mes", "qui", "que", "quoi", "est", "sont", "suis", "ai",
    "mal", "douleur", "douleurs", "probleme", "problemes", "symptome", "symptomes",
    "traitement", "medicament", "medicaments", "contre", "quand", "comment",
}

# « mal de tête » ne doit pas devenir « tete » : les expressions figées sont
# traduites en vocabulaire médical AVANT le découpage.
SYNONYMES = {
    "mal de tete": "cephalee migraine",
    "maux de tete": "cephalee migraine",
    "mal a la tete": "cephalee migraine",
    "mal de gorge": "pharyngite angine gorge",
    "mal a la gorge": "pharyngite angine gorge",
    "brulure d estomac": "pyrosis reflux",
    "brulures d estomac": "pyrosis reflux",
    "remontees acides": "reflux pyrosis",
    "nez bouche": "rhinite congestion",
    "nez qui coule": "rhinorrhee rhinite",
    "mal au ventre": "douleur abdominale",
    "mal de ventre": "douleur abdominale",
    "maux de ventre": "douleur abdominale",
    "mal au dos": "lombalgie douleur dorsale",
    "mal de dos": "lombalgie douleur dorsale",
    "mal aux dents": "odontalgie dentaire",
    "mal aux oreilles": "otalgie oreille",
    "mal de pieds": "pied",
    "jambes lourdes": "insuffisance veineuse jambes lourdes",
    "bouche seche": "xerostomie secheresse buccale",
    "yeux secs": "secheresse oculaire",
    "peau seche": "xerose secheresse cutanee",
    "demangeaison": "prurit demangeaison",
    "demangeaisons": "prurit demangeaison",
    "coup de soleil": "erytheme solaire coup de soleil",
    "piece de monnaie": "brulure",
    "toux grasse": "toux productive expectorant",
    "toux seche": "toux seche antitussif",
    "nez qui saigne": "epistaxis",
    "regles douloureuses": "dysmenorrhee menstruation",
    "regle douloureuse": "dysmenorrhee menstruation",
    "cystite": "cystite infection urinaire",
    "brulures urinaires": "cystite infection urinaire",
    "diarrhee": "diarrhee",
    "constipation": "constipation laxatif",
    "nausee": "nausee vomissement",
    "nausees": "nausee vomissement",
    "vomissement": "vomissement nausee",
    "insomnie": "insomnie sommeil",
    "angoisse": "anxiete angoisse",
    "stress": "anxiete stress",
    "allergie": "allergie rhinite allergique",
    "rhume": "rhume rhinopharyngite",
    "grippe": "grippe etat grippal",
    "fievre": "fievre hyperthermie",
    "aphte": "aphte buccal",
    "aphtes": "aphte buccal",
    "hemorroide": "hemorroide",
    "hemorroides": "hemorroide",
    "verrue": "verrue",
    "mycose": "mycose antifongique",
    "acne": "acne",
    "crampe": "crampe",
    "crampes": "crampe",
    "fatigue": "fatigue asthenie",
    "vertige": "vertige",
}

MOTS_SYMPTOMES = {
    "cephalee", "migraine", "pharyngite", "angine", "pyrosis", "reflux", "rhinite",
    "rhinorrhee", "toux", "fievre", "diarrhee", "constipation", "nausee", "vomissement",
    "insomnie", "anxiete", "angoisse", "allergie", "prurit", "cystite", "dysmenorrhee",
    "lombalgie", "otalgie", "odontalgie", "aphte", "hemorroide", "mycose", "acne",
    "crampe", "asthenie", "vertige", "insuffisance", "veineuse", "secheresse", "xerose",
    "conjonctivite", "gastrite", "aigreur", "ballonnement", "flatulence", "colique",
    "bronchite", "sinusite", "eczema", "dermite", "erytheme", "brulure", "plaie",
}


def normaliser(txt: str) -> str:
    txt = "".join(
        c for c in unicodedata.normalize("NFD", txt.lower()) if unicodedata.category(c) != "Mn"
    )
    txt = re.sub(r"[^a-z0-9]+", " ", txt)
    return " ".join(txt.split())


def construire_requete(q: str) -> tuple[str, bool]:
    """Retourne (requête FTS5, est_probablement_un_symptome)."""
    n = normaliser(q)
    for expr, remplacement in sorted(SYNONYMES.items(), key=lambda x: -len(x[0])):
        if normaliser(expr) in n:
            n = n.replace(normaliser(expr), remplacement)
    mots = [m for m in n.split() if len(m) >= 3 and m not in STOPWORDS]
    if not mots:
        return "", False
    # Un mot de symptôme active le mode « indications » : on classe par
    # pertinence dans le texte des indications, pas dans le nom commercial.
    symptome = any(m in MOTS_SYMPTOMES for m in mots)
    if symptome:
        expr = " OR ".join(f'"{m}"*' for m in mots)
    else:
        expr = " AND ".join(f'"{m}"*' for m in mots)
    return expr, symptome


def bibliotheque(utilisateur: str) -> dict[str, dict]:
    """CIS -> {quantite, peremption la plus proche} pour cet utilisateur."""
    c = conn()
    try:
        rows = c.execute(
            "SELECT cis, COUNT(*) n, MIN(peremption) p FROM boite"
            " WHERE utilisateur=? AND cis IS NOT NULL GROUP BY cis",
            (utilisateur,),
        ).fetchall()
    finally:
        c.close()
    return {r["cis"]: {"quantite": r["n"], "peremption": r["p"]} for r in rows}


# ---------------------------------------------------------------- modèle API

class BoiteIn(BaseModel):
    code: str = Field(..., description="CIP13, CIP7 ou CIS scanné")
    peremption: str = Field(..., description="Date de péremption AAAA-MM")
    quantite: int = Field(1, ge=1, le=10_000)
    note: str | None = None


def fiche_complete(c: sqlite3.Connection, cis: str) -> dict:
    m = c.execute("SELECT * FROM medicament WHERE cis=?", (cis,)).fetchone()
    if not m:
        raise HTTPException(404, "Médicament inconnu")
    f = c.execute("SELECT * FROM fiche WHERE cis=?", (cis,)).fetchone()
    pres = c.execute(
        "SELECT cip13, cip7, libelle, prix FROM presentation WHERE cis=? ORDER BY cip13", (cis,)
    ).fetchall()
    compo = c.execute(
        "SELECT substance, dosage FROM composition WHERE cis=? ORDER BY rowid", (cis,)
    ).fetchall()
    cond = c.execute("SELECT condition FROM conditions WHERE cis=?", (cis,)).fetchone()
    return {
        "cis": cis,
        "denomination": m["denomination"],
        "forme": m["forme"],
        "voie": m["voie"],
        "titulaire": m["titulaire"],
        "surveillance": m["surveillance"],
        "sur_ordonnance": bool(m["sur_ordonnance"]),
        "sans_ordonnance": not bool(m["sur_ordonnance"]),
        "condition_prescription": cond["condition"] if cond else None,
        "indications": f["indications"] if f else None,
        "posologie": f["posologie"] if f else None,
        "notice_url": f"https://base-donnees-publique.medicaments.gouv.fr/medicament/{cis}/extrait",
        "presentations": [dict(p) for p in pres],
        "composition": [dict(x) for x in compo],
        "fiche_disponible": bool(f and (f["indications"] or f["posologie"])),
    }


# ---------------------------------------------------------------- endpoints

@app.get("/health")
def health():
    c = conn()
    try:
        n = c.execute("SELECT COUNT(*) FROM medicament").fetchone()[0]
        p = c.execute("SELECT COUNT(*) FROM presentation").fetchone()[0]
        f = c.execute("SELECT COUNT(*) FROM fiche WHERE indications != ''").fetchone()[0]
    finally:
        c.close()
    return {"ok": True, "medicaments": n, "presentations": p, "fiches": f}


@app.get("/scan/{code}")
def scan(code: str, utilisateur: str = Depends(auth)):
    code = re.sub(r"\D", "", code)
    if not code:
        raise HTTPException(400, "Code invalide")
    c = conn()
    try:
        row = c.execute(
            "SELECT cis FROM presentation WHERE cip13=? OR cip7=? LIMIT 1", (code, code)
        ).fetchone()
        cis = row["cis"] if row else None
        if not cis and c.execute("SELECT 1 FROM medicament WHERE cis=?", (code,)).fetchone():
            cis = code
        if not cis:
            raise HTTPException(404, "Code-barres absent de la base des médicaments")
        data = fiche_complete(c, cis)
    finally:
        c.close()
    data["dans_bibliotheque"] = bibliotheque(utilisateur).get(cis)
    return data


@app.get("/medicament/{cis}")
def medicament(cis: str, utilisateur: str = Depends(auth)):
    c = conn()
    try:
        data = fiche_complete(c, cis)
    finally:
        c.close()
    data["dans_bibliotheque"] = bibliotheque(utilisateur).get(cis)
    return data


@app.get("/search")
def search(
    q: str = Query(..., min_length=2),
    sans_ordonnance: bool = False,
    limite: int = Query(25, ge=1, le=100),
    utilisateur: str = Depends(auth),
):
    expr, symptome = construire_requete(q)
    if not expr:
        return {"resultats": [], "symptome": False, "terme": q}
    c = conn()
    try:
        sql = """
            SELECT r.cis, r.nom, m.forme, m.sur_ordonnance,
                   snippet(recherche, 2, '<<', '>>', '…', 24) AS extrait,
                   bm25(recherche) AS score
            FROM recherche r
            JOIN medicament m ON m.cis = r.cis
            WHERE recherche MATCH ?
        """
        params: list = [expr]
        if sans_ordonnance:
            sql += " AND m.sur_ordonnance = 0"
        # La priorité au sans ordonnance doit être appliquée AVANT la troncature :
        # trier en Python après un LIMIT ne verrait que les meilleurs scores bruts.
        # Une seule règle de classement pour les deux modes (et la même que
        # l'app) : sans ordonnance d'abord, puis la pertinence.
        sql += " ORDER BY m.sur_ordonnance ASC, score LIMIT ?"
        params.append(limite)
        rows = c.execute(sql, params).fetchall()
        lib = bibliotheque(utilisateur)
        resultats = []
        for r in rows:
            have = lib.get(r["cis"])
            resultats.append(
                {
                    "cis": r["cis"],
                    "denomination": r["nom"],
                    "forme": r["forme"],
                    "sans_ordonnance": not bool(r["sur_ordonnance"]),
                    "extrait": r["extrait"],
                    "dans_bibliotheque": have,
                }
            )
    finally:
        c.close()
    return {"resultats": resultats, "symptome": symptome, "terme": q, "nombre": len(resultats)}


# ---------------------------------------------------------------- armoire

def statut_peremption(peremption: str | None) -> str:
    if not peremption:
        return "inconnu"
    try:
        an, mois = peremption.split("-")[:2]
        fin = date(int(an), int(mois), 1)
        aujourdhui = date.today()
        if (fin.year, fin.month) < (aujourdhui.year, aujourdhui.month):
            return "perime"
        ecart = (fin.year - aujourdhui.year) * 12 + (fin.month - aujourdhui.month)
        return "bientot" if ecart <= 2 else "ok"
    except Exception:
        return "inconnu"


@app.get("/library")
def library(utilisateur: str = Depends(auth)):
    c = conn()
    try:
        rows = c.execute(
            """
            SELECT b.id, b.cis, b.cip13, b.peremption, b.quantite, b.ajoute_le, b.note,
                   COALESCE(m.denomination, b.libelle) AS denomination, m.sur_ordonnance
            FROM boite b LEFT JOIN medicament m ON m.cis = b.cis
            WHERE b.utilisateur=?
            ORDER BY b.peremption IS NULL, b.peremption
            """,
            (utilisateur,),
        ).fetchall()
    finally:
        c.close()
    out = []
    for r in rows:
        d = dict(r)
        d["statut"] = statut_peremption(r["peremption"])
        out.append(d)
    return {"boites": out, "nombre": len(out)}


@app.get("/library/expiring")
def expiring(jours: int = Query(60, ge=1, le=365), utilisateur: str = Depends(auth)):
    tous = library(utilisateur)["boites"]
    return {
        "boites": [b for b in tous if b["statut"] in ("perime", "bientot")],
        "jours": jours,
    }


@app.post("/library", status_code=201)
def ajouter(payload: BoiteIn, utilisateur: str = Depends(auth)):
    code = re.sub(r"\D", "", payload.code)
    if not re.fullmatch(r"\d{4}-\d{2}", payload.peremption):
        raise HTTPException(400, "Péremption attendue au format AAAA-MM")
    c = conn()
    try:
        row = c.execute(
            "SELECT cis, cip13, libelle FROM presentation WHERE cip13=? OR cip7=? LIMIT 1",
            (code, code),
        ).fetchone()
        if row:
            cis, cip13, libelle = row["cis"], row["cip13"], row["libelle"]
        elif c.execute("SELECT 1 FROM medicament WHERE cis=?", (code,)).fetchone():
            cis, cip13, libelle = code, None, None
        else:
            raise HTTPException(404, "Code inconnu, impossible d'enregistrer la boîte")
        cur = c.execute(
            "INSERT INTO boite(utilisateur,cis,cip13,libelle,peremption,quantite,note)"
            " VALUES (?,?,?,?,?,?,?)",
            (utilisateur, cis, cip13, libelle, payload.peremption, payload.quantite, payload.note),
        )
        c.commit()
        return {"id": cur.lastrowid, "cis": cis, "cip13": cip13, "peremption": payload.peremption}
    finally:
        c.close()


@app.delete("/library/{boite_id}", status_code=204)
def supprimer(boite_id: int, utilisateur: str = Depends(auth)):
    c = conn()
    try:
        cur = c.execute(
            "DELETE FROM boite WHERE id=? AND utilisateur=?", (boite_id, utilisateur)
        )
        c.commit()
        if cur.rowcount == 0:
            raise HTTPException(404, "Boîte introuvable")
    finally:
        c.close()
