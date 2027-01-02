package com.leonidas.forexsession

import org.json.JSONObject
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Analyse commune des trades réels (journal) et des trades de backtest.
 * Les résultats sont comparés en R (multiple du risque) : les montants simulés ne changent jamais le capital.
 */
object Combined {

    private class Row(val real: Boolean, val won: Boolean, val r: Double?,
                      val pair: String, val session: String, val day: String, val direction: String)

    private fun pair(value: String) = value.uppercase(Locale.US).filter { it.isLetterOrDigit() }

    private fun session(value: String): String {
        val text = Normalizer.normalize(value.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
        val words = text.split(Regex("[^a-z]+")).toSet()
        val found = mutableListOf<String>()
        if (words.any { it in listOf("asie", "asia", "asiatique", "tokyo") }) found.add("Asie")
        if (words.any { it in listOf("europe", "europeenne", "londres", "london") }) found.add("Europe")
        if (words.any { it in listOf("us", "york", "americaine") }) found.add("US")
        return when {
            found.isNotEmpty() -> found.joinToString(" + ")
            value.isBlank() -> "Non notée"
            else -> value.trim()
        }
    }

    private fun weekDay(date: String): String = try {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date)!!
        SimpleDateFormat("EEEE", Locale.FRENCH).format(parsed)
    } catch (_: Exception) {
        "Non daté"
    }

    private fun realRow(t: JSONObject): Row {
        val pnl = t.optDouble("pnl", 0.0)
        val risk = t.optDouble("riskMoney", 0.0)
        return Row(true, pnl > 0, if (risk > 0) pnl / risk else null, pair(t.optString("asset")),
            session(t.optString("session")), weekDay(t.optString("date")), t.optString("direction"))
    }

    private fun testRow(t: JSONObject) = Row(false, Backtest.move(t) > 0, Backtest.r(t), pair(t.optString("asset")),
        session(t.optString("session")), Backtest.date(t, "EEEE"), t.optString("direction"))

    private fun stats(rows: List<Row>): String {
        if (rows.isEmpty()) return "aucun trade"
        val rs = rows.mapNotNull { it.r }
        val loss = -rs.filter { it < 0 }.sum()
        var text = String.format(Locale.US, "%d tr. · %.0f %% gagnants", rows.size,
            rows.count { it.won } * 100.0 / rows.size)
        if (rs.isNotEmpty()) {
            text += String.format(Locale.US, " · %+.2f R (moy. %+.2f)", rs.sum(), rs.average())
            if (loss > 0) text += String.format(Locale.US, " · PF %.2f", rs.filter { it > 0 }.sum() / loss)
        }
        return text
    }

    private fun conclusions(rows: List<Row>): List<String> {
        val lines = mutableListOf<String>()
        val real = rows.filter { it.real }
        val test = rows.filter { !it.real }
        if (rows.size < 30) lines.add("Moins de 30 trades au total : tendance à confirmer, pas encore une règle.")
        if (real.size >= 10 && test.size >= 10) {
            val a = real.count { it.won } * 100.0 / real.size
            val b = test.count { it.won } * 100.0 / test.size
            lines.add(when {
                b - a > 10 -> "Tu gagnes moins en réel qu'en test : regarde l'exécution et les émotions."
                a - b > 10 -> "Ton réel dépasse ton test : continue de tester pour confirmer."
                else -> "Ton réel et ton test donnent un taux de réussite proche."
            })
        } else {
            lines.add("Il faut au moins 10 trades réels et 10 trades de test pour les comparer.")
        }
        listOf<Pair<String, (Row) -> String>>("Paire" to { it.pair }, "Session" to { it.session },
            "Jour" to { it.day }).forEach { (name, key) ->
            val groups = rows.filter { it.r != null }.groupBy(key).filter { it.value.size >= 10 }
                .mapValues { g -> g.value.mapNotNull { it.r }.average() }
            val best = groups.maxByOrNull { it.value }
            val worst = groups.minByOrNull { it.value }
            if (best != null && best.value > 0) {
                lines.add(String.format(Locale.US, "%s la plus solide : %s (%+.2f R en moyenne).", name, best.key, best.value))
            }
            if (worst != null && worst.value < 0) {
                lines.add(String.format(Locale.US, "%s à travailler ou éviter : %s (%+.2f R en moyenne).", name, worst.key, worst.value))
            }
        }
        return lines
    }

    /** Sections (titre, lignes) ; vide tant qu'aucun backtest n'a été reçu. */
    fun report(journal: List<JSONObject>, backtests: List<JSONObject>): List<Pair<String, List<String>>> {
        val closed = backtests.filter { Backtest.closed(it) }
        if (closed.isEmpty()) return emptyList()
        val rows = journal.map { realRow(it) } + closed.map { testRow(it) }
        val out = mutableListOf(
            "Réel et backtest" to listOf(
                "Réel : ${stats(rows.filter { it.real })}",
                "Backtest : ${stats(rows.filter { !it.real })}",
                "Ensemble : ${stats(rows)}"
            ),
            "Ce que ça dit" to conclusions(rows)
        )
        listOf<Pair<String, (Row) -> String>>("Par paire" to { it.pair }, "Par session" to { it.session },
            "Par jour" to { it.day }, "Par sens" to { it.direction }).forEach { (title, key) ->
            out.add(title to rows.groupBy(key).entries.sortedByDescending { it.value.size }.take(8).map { (name, items) ->
                "$name\n   réel : ${stats(items.filter { it.real })}\n   test : ${stats(items.filter { !it.real })}"
            })
        }
        return out
    }
}
