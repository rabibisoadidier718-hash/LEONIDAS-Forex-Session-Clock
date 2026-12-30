package com.leonidas.forexsession

import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln

/** Coach intégré : des règles appliquées au journal, sans Internet ni clé. */
object Coach {

    private fun pnl(t: JSONObject) = t.optDouble("pnl", 0.0)
    private fun f(value: Double) = String.format(Locale.US, "%.2f", value)
    private fun broken(t: JSONObject) = t.optString("plan").trim().lowercase(Locale.FRENCH).startsWith("non")

    private fun sample(n: Int) =
        if (n < 30) listOf("Tu n'as que $n trade(s) : ces constats sont encore fragiles (vise 30 au moins).")
        else emptyList()

    fun moneyManagement(trades: List<JSONObject>, p: Perf, balance: Double, dailyLimit: Double, maxPerDay: Int): List<String> {
        val out = mutableListOf<String>()
        if (balance > 0) {
            out.add("Règle de base : risque au plus 1 % par trade, soit ${f(balance / 100)} sur ton solde actuel. " +
                "Au stop, tu ne dois jamais perdre plus que ce montant.")
        }
        val risky = trades.count { it.optDouble("risk", 0.0) > 1.0 }
        if (risky > 0) out.add("Correction : $risky trade(s) sur ${trades.size} risquent plus de 1 %. Réduis le lot.")
        val noStop = trades.count { it.optDouble("stop", 0.0) <= 0 }
        if (noStop > 0) out.add("Correction : $noStop trade(s) sans Stop Loss noté. Pas de stop, pas de trade.")
        val rr = p.realisedRr
        if (rr != null && rr < 1) {
            out.add("Ta perte moyenne dépasse ton gain moyen (RR réalisé 1 : ${f(rr)}). " +
                "Il te faut plus de ${f(100 / (1 + rr))} % de réussite juste pour ne pas perdre. Ne déplace pas ton stop.")
        }
        val overDays = trades.groupBy { it.optString("date") }.count { it.value.size > maxPerDay }
        if (overDays > 0) out.add("Tu as dépassé $maxPerDay trades par jour sur $overDays jour(s).")
        out.add("Arrête la journée à $dailyLimit % de perte. Revenir demain protège ton capital.")
        return out + sample(trades.size)
    }

    fun psychology(trades: List<JSONObject>): List<String> {
        val out = mutableListOf<String>()
        val plan = trades.filter { broken(it) }
        if (plan.isNotEmpty()) {
            out.add("Plan non respecté ${plan.size} fois, résultat : ${f(plan.sumOf { pnl(it) })}. " +
                "Avant d'entrer, relis ta règle. Si elle n'est pas remplie, tu n'entres pas.")
        }
        var revenge = 0
        trades.groupBy { it.optString("date") }.values.forEach { day ->
            day.zipWithNext().forEach { (before, after) ->
                if (pnl(before) < 0 && after.optDouble("risk", 0.0) > before.optDouble("risk", 0.0)) revenge++
            }
        }
        if (revenge > 0) {
            out.add("Signe de revanche : $revenge fois tu as augmenté le risque juste après une perte. " +
                "Après une perte, fais 15 minutes de pause et garde le même risque ou moins.")
        }
        val emotions = trades.filter { it.optString("emotion").isNotBlank() }
            .groupBy { it.optString("emotion").trim().lowercase(Locale.FRENCH) }
        emotions.entries.sortedBy { e -> e.value.sumOf { pnl(it) } }.take(3).forEach { (name, list) ->
            out.add("Émotion « $name » : ${list.size} trade(s), résultat ${f(list.sumOf { pnl(it) })}.")
        }
        if (emotions.isEmpty()) out.add("Note ton émotion avant chaque trade : sans elle, je ne peux pas voir tes pièges.")
        out.add("Un bon trade respecte ton plan, même s'il perd. Juge ta discipline avant ton gain.")
        return out + sample(trades.size)
    }

    fun objective(p: Perf, balance: Double, target: Double): List<String> {
        if (balance <= 0 || target <= 0) return listOf("Saisis ton capital et ton objectif dans Paramètres.")
        if (balance >= target) return listOf("Objectif atteint. Protège ton capital avant de viser plus haut.")
        val multiple = target / balance
        fun months(rate: Double) = ceil(ln(multiple) / ln(1 + rate)).toInt()
        return listOf(
            "Solde ${f(balance)}, objectif ${f(target)} : il faut multiplier par ${f(multiple)}.",
            "Calcul d'hypothèse, sans retrait : à +3 % chaque mois il faudrait ${months(0.03)} mois, " +
                "à +5 % ${months(0.05)} mois. Personne ne gagne tous les mois : ce ne sont pas des résultats attendus.",
            "Vise d'abord l'étape suivante : ${f(minOf(target, balance * 1.1))} (+10 %), sans dépasser 5 % de drawdown.",
            "Augmenter le risque pour aller plus vite est le chemin le plus court vers un compte vide.",
            "Ton P&L actuel : ${f(p.net)} sur ${p.count} trade(s)."
        )
    }

    fun lastTrade(trades: List<JSONObject>): List<String> {
        val t = trades.lastOrNull() ?: return listOf("Aucun trade à corriger pour le moment.")
        return review(t)
    }

    /** Correction d'un trade à partir de tout ce qui a été saisi. */
    fun review(t: JSONObject): List<String> {
        val good = mutableListOf<String>()
        val bad = mutableListOf<String>()
        val entry = t.optDouble("entry", 0.0)
        val stop = t.optDouble("stop", 0.0)
        val target = t.optDouble("target", 0.0)
        if (stop > 0) good.add("Stop Loss défini.") else bad.add("Pas de Stop Loss : fixe-le avant d'entrer.")
        if (entry > 0 && stop > 0 && target > 0 && entry != stop) {
            val rr = abs(target - entry) / abs(entry - stop)
            if (rr >= 1.5) good.add("RR prévu correct : 1 : ${f(rr)}.")
            else bad.add("RR prévu faible (1 : ${f(rr)}). Cherche au moins 1 : 1,5.")
        }
        val risk = t.optDouble("risk", 0.0)
        if (risk > 1.0) bad.add("Risque de $risk % : reste à 1 % au plus.")
        else if (risk > 0) good.add("Risque maîtrisé : $risk %.")
        if (broken(t)) bad.add("Plan non respecté : c'est la première chose à corriger.")
        if (t.optString("alignment") == "CONTRAIRE") bad.add("Trade contraire à l'analyse NOBODY : note pourquoi.")
        if (t.optString("error").isNotBlank() && t.optString("error").lowercase(Locale.FRENCH) != "aucune") {
            bad.add("Erreur notée : ${t.optString("error")}. Écris la règle qui l'empêchera.")
        }
        if (t.optString("notes").isBlank()) bad.add("Aucune note : écris pourquoi tu es entré.")
        return listOf("${t.optString("date")} ${t.optString("asset")} ${t.optString("direction")}, résultat ${f(pnl(t))}.") +
            good.map { "✓ $it" } + bad.map { "✗ $it" }
    }
}
