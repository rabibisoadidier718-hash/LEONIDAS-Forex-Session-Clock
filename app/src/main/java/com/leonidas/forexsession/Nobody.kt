package com.leonidas.forexsession

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Liaison hors ligne avec les analyses NOBODY (format "nobody-leonidas", version 1). */
object Nobody {

    private val currencies =
        setOf("USD", "EUR", "GBP", "JPY", "CHF", "CAD", "AUD", "NZD", "XAU", "XAG", "BTC")

    fun symbol(raw: String): String {
        val s = raw.uppercase(Locale.US).filter { it.isLetterOrDigit() }
        if (s == "GOLD" || s == "XAU" || s == "OR") return "XAUUSD"
        if (s == "BTC" || s == "BITCOIN") return "BTCUSD"
        // Retire les suffixes de courtier : XAUUSDm, EURUSD.pro
        if (s.length > 6 && s.substring(0, 3) in currencies && s.substring(3, 6) in currencies) {
            return s.substring(0, 6)
        }
        return s
    }

    fun millis(iso: String): Long? {
        val value = iso.trim()
            .replace(Regex("Z$"), "+0000")
            .replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
        return try {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)
                .apply { isLenient = false }
                .parse(value)?.time
        } catch (_: Exception) {
            null
        }
    }

    fun localMillis(date: String, time: String): Long? {
        if (!Regex("\\d{4}-\\d{2}-\\d{2}").matches(date)) return null
        if (!Regex("\\d{2}:\\d{2}").matches(time)) return null
        return try {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("Indian/Antananarivo")
            }.parse("$date $time")?.time
        } catch (_: Exception) {
            null
        }
    }

    /** Lance IllegalArgumentException avec un message précis si le texte est invalide. */
    fun parse(text: String): List<JSONObject> {
        val root = try {
            JSONObject(text.trim())
        } catch (_: Exception) {
            throw IllegalArgumentException("Le texte n'est pas un JSON valide.")
        }
        require(root.optString("format") == "nobody-leonidas") {
            "Format inconnu : \"nobody-leonidas\" attendu."
        }
        require(root.optInt("version") == 1) { "Version non prise en charge." }
        val list = root.optJSONArray("analyses")
        require(list != null && list.length() > 0) { "Aucune analyse dans le fichier." }

        return (0 until list.length()).map { i ->
            val a = list.optJSONObject(i)
                ?: throw IllegalArgumentException("Analyse ${i + 1} illisible.")
            val n = "Analyse ${i + 1} : "
            require(a.optString("id").isNotBlank()) { n + "\"id\" manquant." }
            require(a.optString("actif").isNotBlank()) { n + "\"actif\" manquant." }
            require(a.optString("biais") in listOf("BUY", "SELL", "WAIT")) {
                n + "\"biais\" doit être BUY, SELL ou WAIT."
            }
            require(a.optInt("importance") in 0..5) { n + "\"importance\" doit aller de 0 à 5." }
            val start = millis(a.optString("date"))
            val end = millis(a.optString("valide_jusqu_a"))
            require(start != null) { n + "\"date\" invalide." }
            require(end != null && end >= start) { n + "\"valide_jusqu_a\" invalide." }
            a
        }
    }

    /** Ajoute les analyses dont l'id est nouveau ; renvoie le nombre ajouté. */
    fun merge(store: JSONArray, incoming: List<JSONObject>): Int {
        val ids = (0 until store.length())
            .mapNotNull { store.optJSONObject(it)?.optString("id") }
            .toMutableSet()
        var added = 0
        incoming.forEach {
            if (ids.add(it.optString("id"))) {
                store.put(it)
                added++
            }
        }
        return added
    }

    /** Dernière analyse du même actif, publiée avant l'entrée et encore valide. */
    fun find(store: JSONArray, asset: String, at: Long): JSONObject? {
        val wanted = symbol(asset)
        var best: JSONObject? = null
        var bestDate = Long.MIN_VALUE
        for (i in 0 until store.length()) {
            val a = store.optJSONObject(i) ?: continue
            if (symbol(a.optString("actif")) != wanted) continue
            val start = millis(a.optString("date")) ?: continue
            val end = millis(a.optString("valide_jusqu_a")) ?: continue
            if (at in start..end && start > bestDate) {
                best = a
                bestDate = start
            }
        }
        return best
    }

    /** Devises seules d'une paire, sans fabriquer de signal. */
    fun legs(store: JSONArray, asset: String, at: Long): List<JSONObject> {
        val s = symbol(asset)
        if (s.length != 6) return emptyList()
        return listOfNotNull(find(store, s.substring(0, 3), at), find(store, s.substring(3), at))
    }

    fun alignment(direction: String, analysis: JSONObject?): String {
        if (analysis == null) return "SANS ANALYSE"
        val bias = analysis.optString("biais")
        return when (bias) {
            "WAIT" -> "WAIT"
            direction -> "ALIGNÉ"
            else -> "CONTRAIRE"
        }
    }

    /** Annonces fortes (4 ou 5) des devises de l'actif, à moins de [minutes] de l'entrée. */
    fun newsNear(store: JSONArray, asset: String, at: Long, minutes: Int): List<String> {
        val s = symbol(asset)
        val wanted = when {
            s == "DXY" -> listOf("USD")
            s.length == 6 -> listOf(s.substring(0, 3), s.substring(3))
            else -> listOf(s)
        }
        val found = linkedSetOf<String>()
        for (i in 0 until store.length()) {
            val a = store.optJSONObject(i) ?: continue
            val events = a.optJSONArray("annonces") ?: continue
            for (j in 0 until events.length()) {
                val e = events.optJSONObject(j) ?: continue
                if (e.optInt("importance") < 4 || e.optString("devise") !in wanted) continue
                val time = eventMillis(e.optString("heure"), a.optString("date")) ?: continue
                if (kotlin.math.abs(time - at) <= minutes * 60_000L) {
                    found.add("${e.optString("heure")} ${e.optString("devise")} ${e.optString("titre")}")
                }
            }
        }
        return found.toList()
    }

    /** "AAAA-MM-JJ HH:MM", ISO, ou "HH:MM" le jour de l'analyse (heure de Madagascar). */
    fun eventMillis(value: String, analysisDate: String): Long? {
        millis(value)?.let { return it }
        val parts = value.trim().split(" ")
        return when {
            parts.size == 2 -> localMillis(parts[0], parts[1])
            analysisDate.length >= 10 -> localMillis(analysisDate.substring(0, 10), value.trim())
            else -> null
        }
    }

    fun stars(a: JSONObject): String = "★".repeat(a.optInt("importance").coerceIn(0, 5))
}
