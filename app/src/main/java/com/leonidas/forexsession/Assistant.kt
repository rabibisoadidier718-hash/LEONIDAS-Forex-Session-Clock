package com.leonidas.forexsession

import org.json.JSONObject
import java.util.Locale

/** Assistant local : chaque constat cite le nombre de trades qui le soutient. */
object Assistant {

    private fun pnl(t: JSONObject) = t.optDouble("pnl", 0.0)

    private fun summary(list: List<JSONObject>): String {
        val wins = list.count { pnl(it) > 0 } * 100.0 / list.size
        return String.format(
            Locale.US, "%d trade(s), réussite %.0f %%, P&L %+.2f",
            list.size, wins, list.sumOf { pnl(it) }
        )
    }

    private fun groups(trades: List<JSONObject>, field: String): List<String> =
        trades.filter { it.optString(field).isNotBlank() }
            .groupBy { it.optString(field).trim().lowercase(Locale.FRENCH) }
            .entries.sortedByDescending { e -> e.value.sumOf { pnl(it) } }
            .map { "${it.key.replaceFirstChar { c -> c.uppercase() }} : ${summary(it.value)}" }

    fun report(trades: List<JSONObject>, riskLimit: Double): List<Pair<String, List<String>>> {
        val errors = trades.map { it.optString("error").trim().lowercase(Locale.FRENCH) }
            .filter { it.isNotBlank() && it != "aucune" }
            .groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(5)
            .map { "${it.key} : ${it.value} fois" }

        val discipline = mutableListOf<String>()
        val broken = trades.filter { it.optString("plan").trim().lowercase(Locale.FRENCH).startsWith("non") }
        if (broken.isNotEmpty()) discipline.add("Plan non respecté : ${summary(broken)}")
        val risky = trades.filter { it.optDouble("risk", 0.0) > riskLimit }
        if (risky.isNotEmpty()) discipline.add("Risque au-dessus de $riskLimit % : ${summary(risky)}")

        return listOf(
            "Erreurs répétées" to errors,
            "Discipline et risque" to discipline,
            "Stratégies" to groups(trades, "strategy"),
            "Sessions" to groups(trades, "session"),
            "Instruments" to groups(trades, "asset"),
            "Émotions" to groups(trades, "emotion"),
            "Analyses NOBODY" to groups(trades, "alignment")
        ).filter { it.second.isNotEmpty() }
    }
}
