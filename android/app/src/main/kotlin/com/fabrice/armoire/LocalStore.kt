package com.fabrice.armoire

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.Normalizer
import java.util.Calendar
import java.util.Locale

/** Erreur métier locale (code 404 = code/fiche inconnu, 400 = date invalide). */
class ArmoireException(val code: Int, override val message: String) : Exception(message)

/**
 * Accès 100 % local à la base embarquée.
 *
 * L'asset `armoire.db` est copié une seule fois vers
 * `context.getDatabasePath("armoire.db")` au premier lancement, puis ouvert
 * en lecture-écriture. Aucun serveur, aucune clé.
 */
class LocalStore(private val context: Context) {

    @Volatile
    private var base: SQLiteDatabase? = null

    /** Prépare (copie si besoin) et ouvre la base. Idempotent. */
    suspend fun initialiser() = withContext(Dispatchers.IO) {
        assurerBase()
        Unit
    }

    @Synchronized
    private fun assurerBase(): SQLiteDatabase {
        base?.let { if (it.isOpen) return it }
        val cible = context.getDatabasePath(NOM_BASE)
        if (!cible.exists() || cible.length() < TAILLE_MINIMALE) {
            cible.parentFile?.mkdirs()
            val temporaire = File(cible.path + ".tmp")
            context.assets.open(NOM_BASE).use { entree ->
                FileOutputStream(temporaire).use { sortie ->
                    entree.copyTo(sortie, 64 * 1024)
                }
            }
            if (cible.exists()) cible.delete()
            if (!temporaire.renameTo(cible)) {
                temporaire.copyTo(cible, overwrite = true)
                temporaire.delete()
            }
        }
        val ouverte = SQLiteDatabase.openDatabase(
            cible.path,
            null,
            SQLiteDatabase.OPEN_READWRITE,
        )
        base = ouverte
        return ouverte
    }

    // ------------------------------------------------------------ fiches

    /** Retrouve une fiche par CIP13 (13 chiffres), CIP7 (7) ou CIS. */
    suspend fun ficheParCode(code: String): Medicament = withContext(Dispatchers.IO) {
        val propre = code.filter { it.isDigit() }
        if (propre.isBlank()) throw ArmoireException(0, "Code-barres illisible.")
        val db = assurerBase()
        val cis = db.rawQuery(
            "SELECT cis FROM presentation WHERE cip13=? OR cip7=? LIMIT 1",
            arrayOf(propre, propre),
        ).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: db.rawQuery(
            "SELECT cis FROM medicament WHERE cis=? LIMIT 1",
            arrayOf(propre),
        ).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: throw ArmoireException(
            404,
            "Produit absent de la base des médicaments.",
        )
        chargerFiche(db, cis)
    }

    suspend fun ficheParCis(cis: String): Medicament = withContext(Dispatchers.IO) {
        val propre = cis.filter { it.isDigit() }
        chargerFiche(assurerBase(), propre)
    }

    private fun chargerFiche(db: SQLiteDatabase, cis: String): Medicament {
        val med = db.rawQuery(
            """
            SELECT m.cis, m.denomination, m.forme, m.voie, m.sur_ordonnance,
                   m.condition_prescription, f.indications, f.posologie, f.source_url
            FROM medicament m
            LEFT JOIN fiche f ON f.cis = m.cis
            WHERE m.cis = ?
            """.trimIndent(),
            arrayOf(cis),
        ).use { c ->
            if (!c.moveToFirst()) null else Medicament(
                cis = c.getString(0),
                denomination = c.getString(1) ?: "Médicament",
                forme = c.stringOrNull(2),
                voie = c.stringOrNull(3),
                titulaire = null,
                surveillance = null,
                surOrdonnance = c.getInt(4) != 0,
                sansOrdonnance = c.getInt(4) == 0,
                conditionPrescription = c.stringOrNull(5),
                indications = c.stringOrNull(6),
                posologie = c.stringOrNull(7),
                noticeUrl = c.stringOrNull(8) ?: URL_NOTICE.replace("{cis}", c.getString(0)),
                presentations = emptyList(),
                composition = emptyList(),
                ficheDisponible = !c.stringOrNull(6).isNullOrBlank() ||
                    !c.stringOrNull(7).isNullOrBlank(),
                dansBibliotheque = null,
            )
        } ?: throw ArmoireException(404, "Ce médicament est absent de la base.")

        val presentations = db.rawQuery(
            "SELECT cip13, cip7, libelle, prix FROM presentation WHERE cis=? ORDER BY cip13",
            arrayOf(cis),
        ).use { c ->
            val liste = ArrayList<Presentation>()
            while (c.moveToNext()) {
                liste.add(
                    Presentation(
                        cip13 = c.stringOrNull(0),
                        cip7 = c.stringOrNull(1),
                        libelle = reparerEncodage(c.stringOrNull(2)),
                        prix = if (c.isNull(3)) null else c.getDouble(3),
                    )
                )
            }
            liste
        }

        val composition = db.rawQuery(
            "SELECT substance, dosage FROM composition WHERE cis=?",
            arrayOf(cis),
        ).use { c ->
            val liste = ArrayList<Composition>()
            while (c.moveToNext()) {
                liste.add(Composition(c.stringOrNull(0), c.stringOrNull(1)))
            }
            liste
        }

        val dansArmoire = db.rawQuery(
            "SELECT COUNT(*), MIN(peremption) FROM boite WHERE cis=?",
            arrayOf(cis),
        ).use { c ->
            if (c.moveToFirst() && c.getInt(0) > 0) {
                DansBibliotheque(c.getInt(0), c.stringOrNull(1))
            } else {
                null
            }
        }

        return med.copy(
            presentations = presentations,
            composition = composition,
            dansBibliotheque = dansArmoire,
        )
    }

    // ------------------------------------------------------------ recherche

    suspend fun rechercher(
        q: String,
        sansOrdonnanceUniquement: Boolean,
        limite: Int = 25,
    ): SearchResponse = withContext(Dispatchers.IO) {
        val db = assurerBase()
        var requete = normaliser(q)
        if (requete.isBlank()) {
            return@withContext SearchResponse(emptyList(), false, q, 0)
        }
        // Expressions courantes traduites AVANT le découpage en mots.
        for ((expression, remplacement) in SYNONYMES.entries.sortedByDescending { it.key.length }) {
            if (requete.contains(expression)) {
                requete = requete.replace(expression, remplacement)
            }
        }
        val mots = requete.split(" ")
            .filter { it.length >= 3 && it !in STOPWORDS }
            .distinct()
        if (mots.isEmpty()) {
            return@withContext SearchResponse(emptyList(), false, q, 0)
        }
        val estSymptome = mots.any { it in MOTS_SYMPTOMES }
        val max = limite.coerceIn(1, 100)
        val notices = bibliothequeParCis(db)

        val resultats = if (estSymptome) {
            rechercherParSymptome(db, mots, sansOrdonnanceUniquement, max, notices)
        } else {
            rechercherParNom(db, mots, sansOrdonnanceUniquement, max, notices)
        }
        SearchResponse(resultats, estSymptome, q, resultats.size)
    }

    private fun rechercherParNom(
        db: SQLiteDatabase,
        mots: List<String>,
        sansOrdonnance: Boolean,
        limite: Int,
        notices: Map<String, DansBibliotheque>,
    ): List<SearchResult> {
        val conditions = mots.joinToString(" AND ") { "nom_normalise LIKE ?" }
        val args = mots.map { "%$it%" }.toMutableList()
        var sql = "SELECT cis, denomination, forme, sur_ordonnance FROM medicament " +
            "WHERE $conditions"
        if (sansOrdonnance) sql += " AND sur_ordonnance = 0"
        sql += " ORDER BY sur_ordonnance ASC, denomination LIMIT ?"
        args.add(limite.toString())

        val brutes = db.rawQuery(sql, args.toTypedArray()).use { c ->
            val liste = ArrayList<Triple<String, String, Pair<String?, Boolean>>>()
            while (c.moveToNext()) {
                liste.add(
                    Triple(
                        c.getString(0),
                        c.getString(1) ?: "Médicament",
                        (c.stringOrNull(2) to (c.getInt(3) == 0)),
                    )
                )
            }
            liste
        }

        return brutes.map { (cis, nom, infos) ->
            SearchResult(
                cis = cis,
                denomination = nom,
                forme = infos.first,
                sansOrdonnance = infos.second,
                extrait = extraitPour(db, cis, mots),
                dansBibliotheque = notices[cis],
            )
        }
    }

    private fun rechercherParSymptome(
        db: SQLiteDatabase,
        mots: List<String>,
        sansOrdonnance: Boolean,
        limite: Int,
        notices: Map<String, DansBibliotheque>,
    ): List<SearchResult> {
        val likes = mots.joinToString(" OR ") { "k.texte LIKE ?" }
        val args = mots.map { "% $it %" }.toTypedArray()
        var sql = """
            SELECT m.cis, m.denomination, m.forme, m.sur_ordonnance, k.texte
            FROM mots_cles k
            JOIN medicament m ON m.cis = k.cis
            WHERE ($likes)
        """.trimIndent()
        if (sansOrdonnance) sql += " AND m.sur_ordonnance = 0"

        data class Ligne(
            val cis: String,
            val nom: String,
            val forme: String?,
            val sansOrdonnance: Boolean,
            val texte: String,
        )

        val lignes = db.rawQuery(sql, args).use { c ->
            val liste = ArrayList<Ligne>()
            while (c.moveToNext()) {
                liste.add(
                    Ligne(
                        cis = c.getString(0),
                        nom = c.getString(1) ?: "Médicament",
                        forme = c.stringOrNull(2),
                        sansOrdonnance = c.getInt(3) == 0,
                        texte = c.getString(4) ?: "",
                    )
                )
            }
            liste
        }

        return lignes
            .map { ligne ->
                ligne to mots.count { ligne.texte.contains(" $it ") }
            }
            .filter { it.second > 0 }
            .sortedWith(
                compareByDescending<Pair<Ligne, Int>> { it.second }
                    .thenBy { if (it.first.sansOrdonnance) 0 else 1 }
                    .thenBy { it.first.nom }
            )
            .take(limite)
            .map { (ligne, _) ->
                SearchResult(
                    cis = ligne.cis,
                    denomination = ligne.nom,
                    forme = ligne.forme,
                    sansOrdonnance = ligne.sansOrdonnance,
                    extrait = fenetre(ligne.texte, mots),
                    dansBibliotheque = notices[ligne.cis],
                )
            }
    }

    private fun extraitPour(db: SQLiteDatabase, cis: String, mots: List<String>): String? {
        val cles = db.rawQuery(
            "SELECT texte FROM mots_cles WHERE cis=? LIMIT 1",
            arrayOf(cis),
        ).use { c -> if (c.moveToFirst()) c.getString(0) else null }
        fenetre(cles, mots)?.let { return it }
        return db.rawQuery(
            "SELECT indications FROM fiche WHERE cis=? LIMIT 1",
            arrayOf(cis),
        ).use { c ->
            if (c.moveToFirst()) {
                val texte = c.getString(0)?.replace(Regex("\\s+"), " ")?.trim()
                if (!texte.isNullOrBlank()) {
                    if (texte.length <= 200) texte else texte.take(200).trimEnd() + "…"
                } else {
                    null
                }
            } else {
                null
            }
        }
    }

    /** Fenêtre de texte autour du premier mot trouvé, avec marqueurs << >>. */
    private fun fenetre(texte: String?, mots: List<String>): String? {
        if (texte.isNullOrBlank()) return null
        val normalise = texte.replace(Regex("\\s+"), " ")
        for (mot in mots) {
            val index = normalise.indexOf(" $mot ")
            if (index < 0) continue
            val debut = index + 1
            val fenetreDebut = (debut - 60).coerceAtLeast(0)
            val fenetreFin = (debut + mot.length + 100).coerceAtMost(normalise.length)
            val avant = normalise.substring(fenetreDebut, debut)
            val apres = normalise.substring(debut + mot.length, fenetreFin)
            val prefixe = if (fenetreDebut > 0) "…" else ""
            val suffixe = if (fenetreFin < normalise.length) "…" else ""
            return prefixe + avant + "<<" + mot + ">>" + apres + suffixe
        }
        return null
    }

    private fun bibliothequeParCis(db: SQLiteDatabase): Map<String, DansBibliotheque> {
        return db.rawQuery(
            "SELECT cis, COUNT(*), MIN(peremption) FROM boite WHERE cis IS NOT NULL GROUP BY cis",
            null,
        ).use { c ->
            val map = HashMap<String, DansBibliotheque>()
            while (c.moveToNext()) {
                map[c.getString(0)] = DansBibliotheque(c.getInt(1), c.stringOrNull(2))
            }
            map
        }
    }

    // ------------------------------------------------------------ OCR photo

    /**
     * Retrouve les médicaments les plus probables à partir du texte OCR d'une
     * photo de boîte. Aucun réseau : tout se fait sur la base embarquée.
     */
    suspend fun rechercherParTexte(texte: String, limite: Int = 3): List<CorrespondanceOcr> =
        withContext(Dispatchers.IO) {
            val db = assurerBase()
            val mots = normaliser(texte)
                .split(" ")
                .filter { it.length >= 4 && it !in STOPWORDS && it !in BRUIT_OCR }
                .distinct()
                .take(60)
            if (mots.isEmpty()) return@withContext emptyList()

            data class Candidat(
                val denomination: String,
                val forme: String?,
                val mots: MutableSet<String> = mutableSetOf(),
            )

            val candidats = HashMap<String, Candidat>()
            for (mot in mots) {
                db.rawQuery(
                    "SELECT cis, denomination, forme FROM medicament WHERE nom_normalise LIKE ?",
                    arrayOf("%$mot%"),
                ).use { curseur ->
                    while (curseur.moveToNext()) {
                        val cis = curseur.getString(0)
                        val candidat = candidats.getOrPut(cis) {
                            Candidat(
                                denomination = curseur.getString(1) ?: "Médicament",
                                forme = curseur.stringOrNull(2),
                            )
                        }
                        candidat.mots.add(mot)
                    }
                }
            }
            if (candidats.isEmpty()) return@withContext emptyList()

            val meilleurScoreNom = candidats.values.maxOf { it.mots.size }
            val formesOcr = mots.filter { it in FORMES_OCR }.toSet()

            candidats.entries
                .filter { it.value.mots.size == meilleurScoreNom }
                .sortedBy { it.value.denomination }
                .take(300)
                .map { (cis, candidat) ->
                    val motsComposition = mutableSetOf<String>()
                    db.rawQuery(
                        "SELECT substance FROM composition WHERE cis=?",
                        arrayOf(cis),
                    ).use { curseur ->
                        while (curseur.moveToNext()) {
                            val substance = normaliser(curseur.getString(0) ?: "")
                            if (substance.isNotBlank()) {
                                for (mot in mots) {
                                    if (substance.contains(mot)) motsComposition.add(mot)
                                }
                            }
                        }
                    }
                    val formeReconnue = formesOcr.any { forme ->
                        normaliser(candidat.forme ?: "").contains(forme)
                    }
                    CorrespondanceOcr(
                        cis = cis,
                        denomination = candidat.denomination,
                        forme = candidat.forme,
                        motsTrouves = (candidat.mots + motsComposition).sorted(),
                        motsTotal = mots.size,
                        score = candidat.mots.size * 10 +
                            motsComposition.size * 3 +
                            if (formeReconnue) 5 else 0,
                    )
                }
                .sortedWith(
                    compareByDescending<CorrespondanceOcr> { it.score }
                        .thenByDescending { it.motsTrouves.size }
                        .thenBy { it.denomination }
                )
                .take(limite)
        }

    // ------------------------------------------------------------ armoire

    suspend fun library(): List<Boite> = withContext(Dispatchers.IO) {
        val db = assurerBase()
        db.rawQuery(
            """
            SELECT b.id, b.cis, b.cip13, b.peremption, b.quantite, b.ajoute_le, b.note,
                   COALESCE(m.denomination, b.libelle) AS denomination,
                   COALESCE(m.sur_ordonnance, 1) AS sur_ordonnance
            FROM boite b
            LEFT JOIN medicament m ON m.cis = b.cis
            ORDER BY b.peremption IS NULL, b.peremption
            """.trimIndent(),
            null,
        ).use { c ->
            val liste = ArrayList<Boite>()
            while (c.moveToNext()) {
                val peremption = c.stringOrNull(3)
                liste.add(
                    Boite(
                        id = c.getInt(0),
                        cis = c.stringOrNull(1),
                        cip13 = c.stringOrNull(2),
                        peremption = peremption,
                        quantite = c.getInt(4),
                        ajouteLe = c.stringOrNull(5),
                        note = c.stringOrNull(6),
                        denomination = c.getString(7) ?: "Boîte sans nom",
                        surOrdonnance = c.getInt(8) != 0,
                        statut = statutPeremption(peremption),
                    )
                )
            }
            liste
        }
    }

    suspend fun ajouterBoite(
        code: String,
        peremption: String,
        quantite: Int = 1,
        note: String? = null,
    ): AddedBoite = withContext(Dispatchers.IO) {
        if (!Regex("\\d{4}-\\d{2}").matches(peremption)) {
            throw ArmoireException(400, "Péremption attendue au format AAAA-MM")
        }
        val db = assurerBase()
        val propre = code.filter { it.isDigit() }
        var cis: String? = null
        var cip13: String? = null
        var libelle: String? = null

        db.rawQuery(
            "SELECT cis, cip13, libelle FROM presentation WHERE cip13=? OR cip7=? LIMIT 1",
            arrayOf(propre, propre),
        ).use { c ->
            if (c.moveToFirst()) {
                cis = c.getString(0)
                cip13 = c.stringOrNull(1)
                libelle = reparerEncodage(c.stringOrNull(2))
            }
        }
        if (cis == null) {
            db.rawQuery(
                "SELECT denomination FROM medicament WHERE cis=? LIMIT 1",
                arrayOf(propre),
            ).use { c ->
                if (c.moveToFirst()) {
                    cis = propre
                    libelle = c.getString(0)
                }
            }
        }
        val cisFinal = cis ?: throw ArmoireException(
            404,
            "Code inconnu, impossible d'enregistrer la boîte",
        )

        val valeurs = ContentValues().apply {
            put("cis", cisFinal)
            put("cip13", cip13)
            put("libelle", libelle)
            put("peremption", peremption)
            put("quantite", quantite)
            put("note", note)
        }
        val id = db.insertOrThrow("boite", null, valeurs)
        AddedBoite(id.toInt(), cisFinal, cip13, peremption)
    }

    /**
     * Ajout d'un produit hors base médicament (Open Food Facts ou saisie
     * manuelle) : `cis` reste NULL, seul le libellé est conservé.
     */
    suspend fun ajouterHorsBase(
        libelle: String,
        code: String?,
        peremption: String,
        quantite: Int = 1,
        note: String? = null,
    ): AddedBoite = withContext(Dispatchers.IO) {
        val nom = libelle.trim()
        if (nom.isBlank()) {
            throw ArmoireException(400, "Le nom du produit est obligatoire.")
        }
        if (!Regex("\\d{4}-\\d{2}").matches(peremption)) {
            throw ArmoireException(400, "Péremption attendue au format AAAA-MM")
        }
        val codePropre = code?.filter { it.isDigit() }?.takeIf { it.isNotBlank() }
        val db = assurerBase()
        val valeurs = ContentValues().apply {
            putNull("cis")
            put("cip13", codePropre)
            put("libelle", nom)
            put("peremption", peremption)
            put("quantite", quantite)
            put("note", note)
        }
        val id = db.insertOrThrow("boite", null, valeurs)
        AddedBoite(id.toInt(), null, codePropre, peremption)
    }

    suspend fun supprimerBoite(id: Int): Unit = withContext(Dispatchers.IO) {
        val db = assurerBase()
        val supprimees = db.delete("boite", "id=?", arrayOf(id.toString()))
        if (supprimees == 0) throw ArmoireException(404, "Boîte introuvable.")
    }

    // ------------------------------------------------------------ outils

    private fun statutPeremption(peremption: String?): String {
        if (peremption.isNullOrBlank()) return "inconnu"
        return try {
            val morceaux = peremption.split("-")
            val an = morceaux[0].toInt()
            val mois = morceaux[1].toInt()
            val aujourdhui = Calendar.getInstance()
            val anneeCourante = aujourdhui.get(Calendar.YEAR)
            val moisCourant = aujourdhui.get(Calendar.MONTH) + 1
            if (an < anneeCourante || (an == anneeCourante && mois < moisCourant)) {
                "perime"
            } else {
                val ecart = (an - anneeCourante) * 12 + (mois - moisCourant)
                if (ecart <= 2) "bientot" else "ok"
            }
        } catch (e: Exception) {
            "inconnu"
        }
    }

    /**
     * Certains libellés de présentation de la base fournie sont doublement
     * encodés (« thermoformÃ©e »). On les répare à l'affichage, sans jamais
     * modifier l'asset.
     */
    private fun reparerEncodage(texte: String?): String? {
        if (texte == null) return null
        if (!texte.contains("Ã") && !texte.contains("Â")) return texte
        return runCatching {
            String(texte.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
        }.getOrDefault(texte)
    }

    private fun normaliser(txt: String): String {
        val decompose = Normalizer.normalize(txt.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
        val sansAccents = buildString(decompose.length) {
            for (caractere in decompose) {
                if (Character.getType(caractere) != Character.NON_SPACING_MARK.toInt()) {
                    append(caractere)
                }
            }
        }
        return sansAccents
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .replace(Regex(" +"), " ")
    }

    companion object {
        private const val NOM_BASE = "armoire.db"
        private const val TAILLE_MINIMALE = 1_000_000L
        private const val URL_NOTICE =
            "https://base-donnees-publique.medicaments.gouv.fr/medicament/{cis}/extrait"

        /** Expressions courantes → mots normalisés présents dans la base. */
        private val SYNONYMES = mapOf(
            "mal de tete" to "cephalee migraine",
            "maux de tete" to "cephalee migraine",
            "mal a la tete" to "cephalee migraine",
            "mal de gorge" to "pharyngite angine gorge",
            "mal a la gorge" to "pharyngite angine gorge",
            "brulure d estomac" to "pyrosis reflux",
            "brulures d estomac" to "pyrosis reflux",
            "remontees acides" to "reflux pyrosis",
            "nez bouche" to "rhinite congestion",
            "nez qui coule" to "rhinorrhee rhinite",
            "mal au ventre" to "douleur abdominale",
            "mal de ventre" to "douleur abdominale",
            "maux de ventre" to "douleur abdominale",
            "mal au dos" to "lombalgie douleur dorsale",
            "mal de dos" to "lombalgie douleur dorsale",
            "mal aux dents" to "odontalgie dentaire",
            "mal aux oreilles" to "otalgie oreille",
            "mal de pieds" to "pied",
            "jambes lourdes" to "insuffisance veineuse jambes lourdes",
            "bouche seche" to "xerostomie secheresse buccale",
            "yeux secs" to "secheresse oculaire",
            "peau seche" to "xerose secheresse cutanee",
            "demangeaison" to "prurit demangeaison",
            "demangeaisons" to "prurit demangeaison",
            "coup de soleil" to "erytheme solaire coup de soleil",
            "piece de monnaie" to "brulure",
            "toux grasse" to "toux productive expectorant",
            "toux seche" to "toux seche antitussif",
            "nez qui saigne" to "epistaxis",
            "regles douloureuses" to "dysmenorrhee menstruation",
            "regle douloureuse" to "dysmenorrhee menstruation",
            "cystite" to "cystite infection urinaire",
            "brulures urinaires" to "cystite infection urinaire",
            "diarrhee" to "diarrhee",
            "constipation" to "constipation laxatif",
            "nausee" to "nausee vomissement",
            "nausees" to "nausee vomissement",
            "vomissement" to "vomissement nausee",
            "insomnie" to "insomnie sommeil",
            "angoisse" to "anxiete angoisse",
            "stress" to "anxiete stress",
            "allergie" to "allergie rhinite allergique",
            "rhume" to "rhume rhinopharyngite",
            "grippe" to "grippe etat grippal",
            "fievre" to "fievre hyperthermie",
            "aphte" to "aphte buccal",
            "aphtes" to "aphte buccal",
            "hemorroide" to "hemorroide",
            "hemorroides" to "hemorroide",
            "verrue" to "verrue",
            "mycose" to "mycose antifongique",
            "acne" to "acne",
            "crampe" to "crampe",
            "crampes" to "crampe",
            "fatigue" to "fatigue asthenie",
            "vertige" to "vertige",
        )

        private val STOPWORDS = setOf(
            "j", "ai", "jai", "je", "tu", "il", "elle", "on", "nous", "vous", "ils",
            "le", "la", "les", "un", "une", "des", "du", "de", "d", "au", "aux",
            "a", "et", "ou", "en", "pour", "par", "avec", "sans", "sur", "dans",
            "mon", "ma", "mes", "qui", "que", "quoi", "est", "sont", "suis",
            "mal", "douleur", "douleurs", "probleme", "problemes", "symptome", "symptomes",
            "traitement", "medicament", "medicaments", "contre", "quand", "comment",
        )

        /** Bruit classique d'une notice ou d'une boîte photographiée. */
        private val BRUIT_OCR = setOf(
            "composition", "excipient", "principe", "actif", "boite", "notice",
            "laboratoire", "france", "paris", "posologie", "voie", "orale",
            "mg", "g", "pour", "cent", "ml",
        )

        /** Formes galéniques reconnues dans le texte OCR. */
        private val FORMES_OCR = setOf(
            "pommade", "lotion", "creme", "comprime", "gelule", "sirop",
            "suspension", "suppositoire", "sachet", "collyre", "spray",
            "poudre", "solution",
        )

        /** Mots qui déclenchent la recherche dans les indications (mots_cles). */
        private val MOTS_SYMPTOMES = setOf(
            "cephalee", "migraine", "pharyngite", "angine", "pyrosis", "reflux", "rhinite",
            "rhinorrhee", "toux", "fievre", "diarrhee", "constipation", "nausee", "vomissement",
            "insomnie", "anxiete", "angoisse", "allergie", "prurit", "cystite", "dysmenorrhee",
            "lombalgie", "otalgie", "odontalgie", "aphte", "hemorroide", "mycose", "acne",
            "crampe", "asthenie", "vertige", "insuffisance", "veineuse", "secheresse", "xerose",
            "conjonctivite", "gastrite", "aigreur", "ballonnement", "flatulence", "colique",
            "bronchite", "sinusite", "eczema", "dermite", "erytheme", "brulure", "plaie",
        )
    }
}

// ---------------------------------------------------------------- curseur

private fun android.database.Cursor.stringOrNull(index: Int): String? {
    return if (isNull(index)) null else getString(index)?.takeIf { it.isNotBlank() }
}
