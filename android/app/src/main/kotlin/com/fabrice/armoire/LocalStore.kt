package com.fabrice.armoire

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Erreur métier locale (code 404 = code/fiche inconnu, 400 = date invalide). */
class ArmoireException(val code: Int, override val message: String) : Exception(message)

/** Migration v1 → v2 impossible : l'ancienne base est conservée intacte. */
class MigrationException(override val message: String) : Exception(message)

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
        // Migration précédente interrompue (processus tué) : la sauvegarde
        // v1 est prioritaire pour ne jamais perdre l'armoire.
        val sauvegarde = File(cible.path + ".v1.bak")
        val sauvegardeTmp = File(cible.path + ".v1.bak.tmp")
        if (sauvegardeTmp.exists()) sauvegardeTmp.delete()
        if (cible.exists() && sauvegarde.exists()) {
            val version = runCatching { lireVersion(cible) }.getOrDefault(0)
            if (version < VERSION_BASE) {
                runCatching {
                    Files.move(
                        sauvegarde.toPath(),
                        cible.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                }
            } else {
                // Migration terminée mais sauvegarde non supprimée : inutile.
                sauvegarde.delete()
            }
        }
        if (!cible.exists()) {
            copierAssetVers(cible)
        } else if (cible.length() < TAILLE_MINIMALE) {
            // Base tronquée ou corrompue : on ne l'efface pas en silence.
            // L'utilisateur peut au moins récupérer le fichier en cas de besoin.
            val corrompue = File(cible.path + ".corrompue.bak")
            runCatching { cible.renameTo(corrompue) }
            copierAssetVers(cible)
        } else if (lireVersion(cible) < VERSION_BASE) {
            migrerVersV2(cible)
        }
        val ouverte = SQLiteDatabase.openDatabase(
            cible.path,
            null,
            SQLiteDatabase.OPEN_READWRITE,
        )
        assurerColonnesRappel(ouverte)
        assurerColonnesComprimes(ouverte)
        base = ouverte
        return ouverte
    }

    /**
     * Colonnes de rappel ajoutées après la v2.5 : quantité par prise, date de
     * début et durée en jours. ALTER idempotent plutôt qu'une migration de
     * base : l'armoire de l'utilisateur n'est jamais remplacée pour si peu.
     */
    private fun assurerColonnesRappel(db: SQLiteDatabase) {
        val existantes = HashSet<String>()
        db.rawQuery("PRAGMA table_info(boite)", null).use { c ->
            while (c.moveToNext()) {
                c.stringOrNull(1)?.let { existantes.add(it) }
            }
        }
        if ("rappel_quantite" !in existantes) {
            db.execSQL("ALTER TABLE boite ADD COLUMN rappel_quantite TEXT")
        }
        if ("rappel_jours" !in existantes) {
            db.execSQL("ALTER TABLE boite ADD COLUMN rappel_jours INTEGER NOT NULL DEFAULT 0")
        }
        if ("rappel_debut" !in existantes) {
            db.execSQL("ALTER TABLE boite ADD COLUMN rappel_debut TEXT")
        }
        if ("rappel_heures" !in existantes) {
            db.execSQL("ALTER TABLE boite ADD COLUMN rappel_heures TEXT")
        }
    }

    /**
     * Colonnes de suivi du stock de comprimés, ajoutées après la v2.8.
     * Même modèle additif que les colonnes de rappel : ALTER idempotent, aucune
     * table recréée, l'armoire de l'utilisateur reste intacte. Les deux valeurs
     * sont nullables : `NULL` signifie « stock inconnu », pas « zéro ».
     */
    private fun assurerColonnesComprimes(db: SQLiteDatabase) {
        val existantes = HashSet<String>()
        db.rawQuery("PRAGMA table_info(boite)", null).use { c ->
            while (c.moveToNext()) {
                c.stringOrNull(1)?.let { existantes.add(it) }
            }
        }
        if ("comprimes_total" !in existantes) {
            db.execSQL("ALTER TABLE boite ADD COLUMN comprimes_total INTEGER")
        }
        if ("comprimes_restants" !in existantes) {
            db.execSQL("ALTER TABLE boite ADD COLUMN comprimes_restants INTEGER")
        }
    }

    private fun copierAssetVers(cible: File) {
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

    private fun lireVersion(cible: File): Int {
        val db = SQLiteDatabase.openDatabase(cible.path, null, SQLiteDatabase.OPEN_READONLY)
        return try {
            db.version
        } finally {
            db.close()
        }
    }

    /**
     * Migration v1 → v2 : export JSON de l'armoire, remplacement par la base
     * embarquée v2, réimport, puis `user_version = 2`.
     *
     * Une sauvegarde de l'ancienne base est conservée jusqu'au succès complet.
     * En cas d'échec, elle est restaurée : l'armoire de l'utilisateur n'est
     * jamais perdue. L'erreur est remontée avec un message clair et un bouton
     * « Réessayer » côté écran de préparation.
     */
    private fun migrerVersV2(cible: File) {
        val exportFichier = File(context.cacheDir, "armoire_migration_v1.json")
        val sauvegarde = File(cible.path + ".v1.bak")
        val sauvegardeTmp = File(cible.path + ".v1.bak.tmp")
        val nouveau = File(cible.path + ".v2.tmp")
        var remplace = false
        try {
            val donnees = exporterV1(cible)
            exportFichier.writeText(donnees.toString())
            if (donnees.optJSONArray("boites") == null) {
                throw IllegalStateException("Export de l'armoire illisible.")
            }

            // Sauvegarde atomique : un fichier partiel ne doit jamais pouvoir
            // être restauré à la place de la base de l'utilisateur.
            cible.copyTo(sauvegardeTmp, overwrite = true)
            Files.move(
                sauvegardeTmp.toPath(),
                sauvegarde.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )

            context.assets.open(NOM_BASE).use { entree ->
                FileOutputStream(nouveau).use { sortie ->
                    entree.copyTo(sortie, 64 * 1024)
                }
            }
            if (nouveau.length() < TAILLE_MINIMALE) {
                throw IllegalStateException("Copie de la nouvelle base incomplète.")
            }
            // La nouvelle base porte user_version=1 tant que le réimport n'est
            // pas terminé : une coupure brutale permettra de restaurer la
            // sauvegarde au prochain démarrage.
            SQLiteDatabase.openDatabase(
                nouveau.path,
                null,
                SQLiteDatabase.OPEN_READWRITE,
            ).use { baseNeuve ->
                baseNeuve.version = 1
            }

            Files.move(
                nouveau.toPath(),
                cible.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
            remplace = true

            val db = SQLiteDatabase.openDatabase(
                cible.path,
                null,
                SQLiteDatabase.OPEN_READWRITE,
            )
            try {
                db.beginTransaction()
                try {
                    reimporterV1(db, donnees)
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                // Marqueur de succès seulement après le commit complet.
                db.version = VERSION_BASE
            } finally {
                db.close()
            }

            sauvegarde.delete()
            exportFichier.delete()
        } catch (e: Exception) {
            runCatching {
                if (sauvegarde.exists()) {
                    Files.move(
                        sauvegarde.toPath(),
                        cible.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                }
            }
            if (remplace) nouveau.delete()
            throw MigrationException(
                "La migration de votre armoire a échoué. " +
                    "Vos boîtes et vos prises n'ont pas été modifiées. " +
                    "Détail : ${e.message ?: "erreur inconnue"}"
            )
        } finally {
            nouveau.delete()
            sauvegardeTmp.delete()
            exportFichier.delete()
        }
    }

    /** Exporte `boite` et, si elle existe, `prise` de l'ancienne base. */
    private fun exporterV1(cible: File): JSONObject {
        val db = SQLiteDatabase.openDatabase(cible.path, null, SQLiteDatabase.OPEN_READONLY)
        return try {
            JSONObject().apply {
                put("boites", exporterTable(db, "boite"))
                put(
                    "prises",
                    if (tableExiste(db, "prise")) exporterTable(db, "prise") else JSONArray(),
                )
            }
        } finally {
            db.close()
        }
    }

    private fun exporterTable(db: SQLiteDatabase, table: String): JSONArray {
        val lignes = JSONArray()
        db.rawQuery("SELECT * FROM $table", null).use { curseur ->
            val colonnes = curseur.columnNames
            while (curseur.moveToNext()) {
                val ligne = JSONObject()
                for (i in colonnes.indices) {
                    val valeur: Any = when (curseur.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                        Cursor.FIELD_TYPE_INTEGER -> curseur.getLong(i)
                        Cursor.FIELD_TYPE_FLOAT -> curseur.getDouble(i)
                        else -> curseur.getString(i) ?: JSONObject.NULL
                    }
                    ligne.put(colonnes[i], valeur)
                }
                lignes.put(ligne)
            }
        }
        return lignes
    }

    private fun tableExiste(db: SQLiteDatabase, table: String): Boolean =
        db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name=? LIMIT 1",
            arrayOf(table),
        ).use { it.moveToFirst() }

    private fun reimporterV1(db: SQLiteDatabase, donnees: JSONObject) {
        db.delete("boite", null, null)
        db.delete("prise", null, null)
        insererTable(db, "boite", donnees.optJSONArray("boites"))
        insererTable(db, "prise", donnees.optJSONArray("prises"))
    }

    private fun insererTable(db: SQLiteDatabase, table: String, lignes: JSONArray?) {
        if (lignes == null) return
        val colonnes = colonnesTable(db, table)
        for (i in 0 until lignes.length()) {
            val ligne = lignes.optJSONObject(i) ?: continue
            val valeurs = ContentValues()
            for (cle in ligne.keys()) {
                if (cle !in colonnes) continue
                when (val valeur = ligne.opt(cle)) {
                    null, JSONObject.NULL -> valeurs.putNull(cle)
                    is Int -> valeurs.put(cle, valeur)
                    is Long -> valeurs.put(cle, valeur)
                    is Double -> valeurs.put(cle, valeur)
                    is Boolean -> valeurs.put(cle, if (valeur) 1 else 0)
                    else -> valeurs.put(cle, valeur.toString())
                }
            }
            db.insertOrThrow(table, null, valeurs)
        }
    }

    private fun colonnesTable(db: SQLiteDatabase, table: String): Set<String> =
        db.rawQuery("PRAGMA table_info($table)", null).use { curseur ->
            val colonnes = mutableSetOf<String>()
            while (curseur.moveToNext()) {
                colonnes.add(curseur.getString(1))
            }
            colonnes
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
                   m.condition_prescription, f.indications, f.posologie, f.source_url,
                   f.moment_prise, f.dose_max, f.classe_pharma, f.atc, f.notice_clair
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
                momentPrise = c.stringOrNull(9),
                doseMax = c.stringOrNull(10),
                classePharma = c.stringOrNull(11),
                atc = c.stringOrNull(12),
                noticeClair = c.stringOrNull(13),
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
                val boiteId = db.rawQuery(
                    "SELECT id FROM boite WHERE cis=? " +
                        "ORDER BY peremption IS NULL, peremption, id LIMIT 1",
                    arrayOf(cis),
                ).use { ref -> if (ref.moveToFirst()) ref.getInt(0) else null }
                val (derniere, semaine) = if (boiteId != null) {
                    db.rawQuery(
                        """
                        SELECT MAX(pris_le),
                               SUM(CASE WHEN pris_le >= datetime('now','localtime','-7 days')
                                        THEN 1 ELSE 0 END)
                        FROM prise WHERE boite_id=?
                        """.trimIndent(),
                        arrayOf(boiteId.toString()),
                    ).use { p ->
                        if (p.moveToFirst()) {
                            (p.stringOrNull(0) ?: "") to p.getInt(1)
                        } else {
                            "" to 0
                        }
                    }
                } else {
                    "" to 0
                }
                val (stockTotal, stockRestant) = if (boiteId != null) {
                    db.rawQuery(
                        "SELECT comprimes_total, comprimes_restants FROM boite WHERE id=?",
                        arrayOf(boiteId.toString()),
                    ).use { s ->
                        if (s.moveToFirst()) s.intOrNull(0) to s.intOrNull(1) else null to null
                    }
                } else {
                    null to null
                }
                DansBibliotheque(
                    quantite = c.getInt(0),
                    peremption = c.stringOrNull(1),
                    boiteId = boiteId,
                    dernierePrise = derniere.ifBlank { null },
                    prisesSemaine = semaine,
                    comprimesTotal = stockTotal,
                    comprimesRestants = stockRestant,
                )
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
            .filter { it.length >= LONGUEUR_MIN_RECHERCHE && it !in STOPWORDS }
            .distinct()
        if (mots.isEmpty()) {
            return@withContext SearchResponse(emptyList(), false, q, 0)
        }
        val max = limite.coerceIn(1, 100)
        val notices = bibliothequeParCis(db)

        // Le mode « symptôme » se décide sur la présence réelle du mot dans
        // l'index des indications, pas sur une liste fermée de vocabulaire :
        // une expression comme « mal au ventre » (→ « abdominale ») trouvait
        // sinon uniquement dans les noms et ne renvoyait rien.
        val estSymptome = mots.any { symptomeIndexe(db, it) }
        val parSymptome = if (estSymptome) {
            rechercherParSymptome(db, mots, sansOrdonnanceUniquement, max, notices)
        } else {
            emptyList()
        }
        val parNom = if (parSymptome.isEmpty()) {
            rechercherParNom(db, mots, sansOrdonnanceUniquement, max, notices)
        } else {
            emptyList()
        }
        // Filet de sécurité : un symptôme absent de l'index (mais présent dans
        // un nom) reste cherché dans les noms, et inversement.
        val secours = if (!estSymptome && parNom.isEmpty()) {
            rechercherParSymptome(db, mots, sansOrdonnanceUniquement, max, notices)
        } else {
            emptyList()
        }
        val resultats = (parSymptome + parNom + secours).distinctBy { it.cis }.take(max)
        SearchResponse(resultats, parSymptome.isNotEmpty(), q, resultats.size)
    }

    /** Vrai si ce mot (ou son pluriel) figure dans l'index des indications. */
    private fun symptomeIndexe(db: SQLiteDatabase, mot: String): Boolean =
        db.rawQuery(
            "SELECT 1 FROM mots_cles WHERE texte LIKE ? LIMIT 1",
            arrayOf("% $mot%"),
        ).use { it.moveToFirst() }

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

        // L'écran annonce aussi la recherche par substance : on complète par la
        // table composition quand la recherche par nom ne remplit pas la page.
        val parSubstance = if (brutes.size < limite) {
            medicamentsParSubstance(
                db,
                mots,
                sansOrdonnance,
                limite - brutes.size,
                brutes.map { it.first }.toSet(),
            )
        } else {
            emptyList()
        }

        return (brutes + parSubstance).map { (cis, nom, infos) ->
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

    /**
     * Médicaments dont une substance active contient le mot cherché.
     * Une seule substance à la fois : avec plusieurs mots (« paracétamol
     * codéine »), une correspondance partielle renverrait tous les produits
     * de chaque substance.
     */
    private fun medicamentsParSubstance(
        db: SQLiteDatabase,
        mots: List<String>,
        sansOrdonnance: Boolean,
        limite: Int,
        exclus: Set<String>,
    ): List<Triple<String, String, Pair<String?, Boolean>>> {
        if (mots.size != 1 || limite <= 0) return emptyList()
        val mot = mots.first()
        val cis = LinkedHashSet<String>()
        db.rawQuery("SELECT cis, substance FROM composition", null).use { c ->
            while (c.moveToNext() && cis.size < limite * 4) {
                val substance = normaliser(c.stringOrNull(1) ?: "")
                if (substance.isNotBlank() && substance.contains(mot)) {
                    val identifiant = c.stringOrNull(0)
                    if (identifiant != null && identifiant !in exclus) cis.add(identifiant)
                }
            }
        }
        if (cis.isEmpty()) return emptyList()

        val placeholders = cis.joinToString(",") { "?" }
        var sql = "SELECT cis, denomination, forme, sur_ordonnance FROM medicament " +
            "WHERE cis IN ($placeholders)"
        if (sansOrdonnance) sql += " AND sur_ordonnance = 0"
        sql += " ORDER BY sur_ordonnance ASC, denomination LIMIT ?"
        val args = cis.toMutableList()
        args.add(limite.toString())

        return db.rawQuery(sql, args.toTypedArray()).use { c ->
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
    }

    private fun rechercherParSymptome(
        db: SQLiteDatabase,
        mots: List<String>,
        sansOrdonnance: Boolean,
        limite: Int,
        notices: Map<String, DansBibliotheque>,
    ): List<SearchResult> {
        val likes = mots.joinToString(" OR ") { "k.texte LIKE ?" }
        val args = mots.map { "% $it%" }.toTypedArray()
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
                // Correspondance sur le début du mot : « abdominale » doit
                // retrouver « abdominales » dans les indications.
                val motsTexte = ligne.texte.split(" ")
                ligne to mots.count { mot -> motsTexte.any { it.startsWith(mot) } }
            }
            .filter { it.second > 0 }
            // Même règle que la recherche par nom et que le serveur : sans
            // ordonnance d'abord, puis la pertinence, puis l'alphabétique.
            .sortedWith(
                compareBy<Pair<Ligne, Int>> { if (it.first.sansOrdonnance) 0 else 1 }
                    .thenByDescending { it.second }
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
            val index = normalise.indexOf(" $mot")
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
                   COALESCE(m.sur_ordonnance, 1) AS sur_ordonnance,
                   b.rappel_heure, b.rappel_actif,
                   (SELECT MAX(p.pris_le) FROM prise p WHERE p.boite_id = b.id) AS derniere_prise,
                   (SELECT COUNT(*) FROM prise p WHERE p.boite_id = b.id
                      AND p.pris_le >= datetime('now','localtime','-7 days')) AS prises_semaine,
                   b.rappel_quantite, b.rappel_jours, b.rappel_debut, b.rappel_heures,
                   b.comprimes_total, b.comprimes_restants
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
                        rappelHeure = c.stringOrNull(9),
                        rappelActif = c.getInt(10) != 0,
                        dernierePrise = c.stringOrNull(11),
                        prisesSemaine = c.getInt(12),
                        rappelQuantite = c.stringOrNull(13),
                        rappelJours = c.getInt(14),
                        rappelDebut = c.stringOrNull(15),
                        rappelHeures = c.stringOrNull(16)
                            ?.split(",")
                            ?.map { it.trim() }
                            ?.filter { it.isNotBlank() }
                            .orEmpty(),
                        comprimesTotal = c.intOrNull(17),
                        comprimesRestants = c.intOrNull(18),
                    )
                )
            }
            liste
        }
    }

    /** Date de la base de référence installée (AAAA-MM-JJ), null si inconnue. */
    suspend fun baseLe(): String? = withContext(Dispatchers.IO) {
        val db = assurerBase()
        runCatching {
            db.rawQuery("SELECT valeur FROM meta WHERE cle='base_le'", null).use { c ->
                if (c.moveToFirst()) c.stringOrNull(0) else null
            }
        }.getOrNull()
    }

    /** Nombre de médicaments chargés (retour du bandeau de mise à jour de la base). */
    suspend fun nombreMedicaments(): Int = withContext(Dispatchers.IO) {
        val db = assurerBase()
        db.rawQuery("SELECT COUNT(*) FROM medicament", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    /**
     * Corrige le stock restant à la main (erreur de saisie, boîte changée).
     * `null` remet le stock en « inconnu » : on n'invente pas un zéro.
     */
    suspend fun corrigerComprimes(boiteId: Int, restants: Int?): Unit =
        withContext(Dispatchers.IO) {
            val db = assurerBase()
            val valeurs = ContentValues().apply {
                if (restants == null) putNull("comprimes_restants")
                else put("comprimes_restants", restants.coerceAtLeast(0))
            }
            val lignes = db.update("boite", valeurs, "id=?", arrayOf(boiteId.toString()))
            if (lignes == 0) throw ArmoireException(404, "Boîte introuvable.")
        }

    private fun colonnesDe(db: SQLiteDatabase, schema: String, table: String): List<String> {
        val liste = ArrayList<String>()
        db.rawQuery("PRAGMA $schema.table_info($table)", null).use { c ->
            while (c.moveToNext()) c.stringOrNull(1)?.let { liste.add(it) }
        }
        return liste
    }

    /**
     * Remplace les tables de référence (médicaments, présentations, fiches) par
     * celles d'une base téléchargée. L'armoire de l'utilisateur n'est pas
     * touchée : seules les tables de référence sont vidées puis rechargées,
     * dans une transaction, après vérification que les schémas sont identiques.
     */
    suspend fun installerBaseReference(nouvelle: File): Unit = withContext(Dispatchers.IO) {
        val db = assurerBase()
        db.execSQL("ATTACH DATABASE ? AS neuve", arrayOf(nouvelle.path))
        try {
            TABLES_REFERENCE.forEach { table ->
                val locales = colonnesDe(db, "main", table)
                val neuves = colonnesDe(db, "neuve", table)
                if (locales.isEmpty() || neuves.isEmpty() || locales != neuves) {
                    throw ArmoireException(
                        500,
                        "Base incompatible (table $table). Réinstalle l'application.",
                    )
                }
            }
            db.beginTransaction()
            try {
                TABLES_REFERENCE.forEach { table ->
                    val cols = colonnesDe(db, "main", table).joinToString(",")
                    db.execSQL("DELETE FROM main.$table")
                    db.execSQL("INSERT INTO main.$table ($cols) SELECT $cols FROM neuve.$table")
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            if (colonnesDe(db, "neuve", "meta").isNotEmpty()) {
                db.execSQL("CREATE TABLE IF NOT EXISTS meta (cle TEXT PRIMARY KEY, valeur TEXT)")
                db.execSQL("DELETE FROM meta")
                db.execSQL("INSERT INTO meta(cle, valeur) SELECT cle, valeur FROM neuve.meta")
            }
        } finally {
            runCatching { db.execSQL("DETACH DATABASE neuve") }
        }
    }

    /**
     * Ajoute une boîte depuis une ordonnance : le CIS vient de la lecture, la
     * date de péremption n'est pas connue (l'utilisateur la complétera dans
     * l'armoire). On ne fabrique pas une date pour remplir le champ.
     */
    suspend fun ajouterBoiteOrdonnance(
        cis: String?,
        libelle: String,
        peremption: String? = null,
        quantite: Int = 1,
        note: String? = null,
    ): AddedBoite = withContext(Dispatchers.IO) {
        val db = assurerBase()
        val valeurs = ContentValues().apply {
            if (cis != null) put("cis", cis)
            put("libelle", libelle)
            put("peremption", peremption)
            put("quantite", quantite)
            put("note", note)
        }
        val id = db.insertOrThrow("boite", null, valeurs)
        AddedBoite(id.toInt(), cis, null, peremption.orEmpty())
    }

    suspend fun ajouterBoite(
        code: String,
        peremption: String,
        quantite: Int = 1,
        note: String? = null,
        comprimesTotal: Int? = null,
        comprimesRestants: Int? = null,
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
            // Stock facultatif : null = non suivi, jamais 0 par défaut.
            if (comprimesTotal != null) put("comprimes_total", comprimesTotal.coerceAtLeast(0))
            if (comprimesRestants != null) {
                put("comprimes_restants", comprimesRestants.coerceAtLeast(0))
            }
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

    suspend fun mettreAJourRappel(
        boiteId: Int,
        heure: String?,
        actif: Boolean,
        quantite: String? = null,
        jours: Int = 0,
        debut: String? = null,
        heures: List<String> = emptyList(),
    ): Unit = withContext(Dispatchers.IO) {
        val db = assurerBase()
        val valeurs = ContentValues().apply {
            put("rappel_heure", heure)
            put("rappel_actif", if (actif) 1 else 0)
            put("rappel_quantite", quantite)
            put("rappel_jours", jours)
            put("rappel_debut", debut)
            put("rappel_heures", heures.joinToString(",").ifBlank { null })
        }
        val modifiees = db.update("boite", valeurs, "id=?", arrayOf(boiteId.toString()))
        if (modifiees == 0) throw ArmoireException(404, "Boîte introuvable.")
    }

    /** Vrai si le rappel de cette boîte est encore actif (course avec une désactivation). */
    suspend fun rappelActif(boiteId: Int): Boolean = withContext(Dispatchers.IO) {
        val db = assurerBase()
        db.rawQuery(
            "SELECT rappel_actif FROM boite WHERE id=?",
            arrayOf(boiteId.toString()),
        ).use { c -> c.moveToFirst() && c.getInt(0) != 0 }
    }

    /** Boîtes avec un rappel actif, pour la reprogrammation au démarrage. */
    suspend fun rappelsActifs(): List<Boite> =
        library().filter { it.rappelActif && !it.rappelHeure.isNullOrBlank() }

    suspend fun enregistrerPrise(boiteId: Int, cis: String? = null): Prise =
        withContext(Dispatchers.IO) {
            val db = assurerBase()
            val cisBoite = db.rawQuery(
                "SELECT cis FROM boite WHERE id=?",
                arrayOf(boiteId.toString()),
            ).use { c ->
                if (!c.moveToFirst()) {
                    throw ArmoireException(404, "Boîte introuvable.")
                }
                c.stringOrNull(0)
            }
            val horodatage = SimpleDateFormat(FORMAT_DATE, Locale.US).format(Date())
            val valeurs = ContentValues().apply {
                put("boite_id", boiteId)
                put("cis", cis ?: cisBoite)
                put("pris_le", horodatage)
            }
            // Prise et décrément dans la même transaction : jamais une prise
            // enregistrée sans que le stock suive (ou l'inverse).
            var id = 0L
            db.beginTransaction()
            try {
                id = db.insertOrThrow("prise", null, valeurs)
                db.rawQuery(
                    "SELECT comprimes_restants FROM boite WHERE id=?",
                    arrayOf(boiteId.toString()),
                ).use { c ->
                    if (c.moveToFirst()) {
                        // Même logique testée en JVM : plancher à zéro, null reste null.
                        val nouveau = Comprimes.apresPrise(c.intOrNull(0))
                        if (nouveau != null) {
                            db.execSQL(
                                "UPDATE boite SET comprimes_restants=? WHERE id=?",
                                arrayOf<Any>(nouveau, boiteId),
                            )
                        }
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            Prise(id.toInt(), boiteId, cis ?: cisBoite, horodatage)
        }

    suspend fun historiquePrises(boiteId: Int, limite: Int = 10): List<Prise> =
        withContext(Dispatchers.IO) {
            val db = assurerBase()
            db.rawQuery(
                "SELECT id, boite_id, cis, pris_le FROM prise WHERE boite_id=? " +
                    "ORDER BY pris_le DESC, id DESC LIMIT ?",
                arrayOf(boiteId.toString(), limite.coerceIn(1, 50).toString()),
            ).use { c ->
                val liste = ArrayList<Prise>()
                while (c.moveToNext()) {
                    liste.add(
                        Prise(
                            id = c.getInt(0),
                            boiteId = c.getInt(1),
                            cis = c.stringOrNull(2),
                            prisLe = c.stringOrNull(3),
                        )
                    )
                }
                liste
            }
        }

    suspend fun supprimerPrise(id: Int): Unit = withContext(Dispatchers.IO) {
        val db = assurerBase()
        val supprimees = db.delete("prise", "id=?", arrayOf(id.toString()))
        if (supprimees == 0) throw ArmoireException(404, "Prise introuvable.")
    }

    suspend fun supprimerBoite(id: Int): Unit = withContext(Dispatchers.IO) {
        val db = assurerBase()
        db.beginTransaction()
        try {
            val supprimees = db.delete("boite", "id=?", arrayOf(id.toString()))
            if (supprimees == 0) throw ArmoireException(404, "Boîte introuvable.")
            db.delete("prise", "boite_id=?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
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
            .replace(NON_ALNUM, " ")
            .trim()
            .replace(ESPACES, " ")
    }

    companion object {
        /** Seuil partagé avec l'écran de recherche (SearchScreen). */
        const val LONGUEUR_MIN_RECHERCHE = 2

        private val NON_ALNUM = Regex("[^a-z0-9]+")
        private val ESPACES = Regex(" +")

        private const val NOM_BASE = "armoire.db"

        /** Tables de référence remplacées lors d'une mise à jour de la base. */
        private val TABLES_REFERENCE =
            listOf("medicament", "presentation", "composition", "fiche", "mots_cles")
        private const val TAILLE_MINIMALE = 1_000_000L
        private const val VERSION_BASE = 3
        private const val FORMAT_DATE = "yyyy-MM-dd HH:mm:ss"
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
    }
}

// ---------------------------------------------------------------- curseur

private fun android.database.Cursor.stringOrNull(index: Int): String? {
    return if (isNull(index)) null else getString(index)?.takeIf { it.isNotBlank() }
}

private fun android.database.Cursor.intOrNull(index: Int): Int? {
    return if (isNull(index)) null else getInt(index)
}
