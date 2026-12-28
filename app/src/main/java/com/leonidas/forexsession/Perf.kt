package com.leonidas.forexsession

import org.json.JSONObject
import kotlin.math.abs

/** Indicateurs de performance. Une valeur null signifie « non calculable » : rien n'est inventé. */
class Perf(all: List<JSONObject>, initialCapital: Double, from: String) {

    private fun pnl(t: JSONObject) = t.optDouble("pnl", 0.0)

    /** Trades de la période, dans l'ordre chronologique fourni. */
    val trades = all.filter { it.optString("date") >= from }
    private val startBalance =
        initialCapital + all.filter { it.optString("date") < from }.sumOf { pnl(it) }

    private val wins = trades.map { pnl(it) }.filter { it > 0 }
    private val losses = trades.map { pnl(it) }.filter { it < 0 }

    val count = trades.size
    val winCount = wins.size
    val lossCount = losses.size
    val evenCount = count - winCount - lossCount
    val net = trades.sumOf { pnl(it) }
    val winRate = if (count > 0) winCount * 100.0 / count else null
    val average = if (count > 0) net / count else null
    val averageWin = if (winCount > 0) wins.sum() / winCount else null
    val averageLoss = if (lossCount > 0) losses.sum() / lossCount else null
    val profitFactor = if (lossCount > 0) wins.sum() / -losses.sum() else null

    /** Gain moyen divisé par perte moyenne. */
    val realisedRr =
        if (averageWin != null && averageLoss != null) averageWin / -averageLoss else null

    /** RR prévu : distance au Take Profit / distance au Stop Loss. */
    val plannedRr = trades.mapNotNull {
        val entry = it.optDouble("entry", 0.0)
        val risk = abs(entry - it.optDouble("stop", 0.0))
        val reward = abs(it.optDouble("target", 0.0) - entry)
        if (entry > 0 && risk > 0) reward / risk else null
    }.let { if (it.isEmpty()) null else it.average() }

    val averageR = trades.filter { it.optDouble("riskMoney", 0.0) > 0 }
        .map { pnl(it) / it.optDouble("riskMoney", 0.0) }
        .let { if (it.isEmpty()) null else it.average() }

    /** Courbe d'équité, solde de départ compris. */
    val equity: List<Double> = trades.runningFold(startBalance) { balance, t -> balance + pnl(t) }

    /** Recul depuis le plus haut, en montant (valeurs négatives ou nulles). */
    val drawdown: List<Double>
    val maxDrawdown: Double
    val maxDrawdownPercent: Double?

    init {
        var peak = startBalance
        var worst = 0.0
        var worstPercent: Double? = null
        drawdown = equity.map { value ->
            if (value > peak) peak = value
            val fall = value - peak
            if (fall < worst) worst = fall
            if (peak > 0 && initialCapital > 0) {
                worstPercent = maxOf(worstPercent ?: 0.0, -fall / peak * 100.0)
            }
            fall
        }
        maxDrawdown = -worst
        maxDrawdownPercent = worstPercent
    }

    val currentDrawdown = -(drawdown.lastOrNull() ?: 0.0)

    val days: List<Pair<String, Double>> = trades.groupBy { it.optString("date") }
        .map { (date, list) -> date to list.sumOf { pnl(it) } }.sortedBy { it.first }
    val months: List<Pair<String, Double>> = days.groupBy { it.first.take(7) }
        .map { (month, list) -> month to list.sumOf { it.second } }.sortedBy { it.first }

    val bestWinStreak = streak { it > 0 }
    val bestLossStreak = streak { it < 0 }

    private fun streak(match: (Double) -> Boolean): Int {
        var best = 0
        var run = 0
        trades.forEach {
            run = if (match(pnl(it))) run + 1 else 0
            if (run > best) best = run
        }
        return best
    }
}
