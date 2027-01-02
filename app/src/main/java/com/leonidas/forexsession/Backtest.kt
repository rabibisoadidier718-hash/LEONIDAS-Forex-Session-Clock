package com.leonidas.forexsession

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Trades reçus de l'application Backtest FX (format "backtest-leonidas", version 1). Séparés du journal réel. */
object Backtest {

    fun isBacktest(text: String) = text.length < 900_000 && text.contains("\"backtest-leonidas\"")

    fun parse(text: String): List<JSONObject> {
        val root = try { JSONObject(text) } catch (_: Exception) {
            throw IllegalArgumentException("Données illisibles.")
        }
        require(root.optString("format") == "backtest-leonidas" && root.optInt("version") == 1) {
            "Format non pris en charge."
        }
        val list = root.optJSONArray("trades")
        require(list != null && list.length() > 0) { "Aucun trade reçu." }
        return (0 until list.length()).map { i ->
            val t = list.optJSONObject(i) ?: throw IllegalArgumentException("Trade ${i + 1} illisible.")
            require(t.optString("id").isNotBlank() && t.optString("asset").isNotBlank() &&
                t.optString("direction") in listOf("BUY", "SELL") &&
                t.optDouble("entry").isFinite() && t.optLong("opened") > 0) {
                "Trade ${i + 1} incomplet."
            }
            t
        }
    }

    /** Ajoute les nouveaux trades et met à jour ceux déjà reçus (même id). Renvoie le nombre de nouveaux. */
    fun merge(store: JSONArray, incoming: List<JSONObject>): Int {
        var added = 0
        incoming.forEach { t ->
            val at = (0 until store.length()).firstOrNull {
                store.optJSONObject(it)?.optString("id") == t.optString("id")
            }
            if (at == null) { store.put(t); added++ } else store.put(at, t)
        }
        return added
    }

    fun closed(t: JSONObject) = t.optString("status") == "ferme" && t.optDouble("exit").isFinite()

    /** Résultat en prix, dans le sens du trade. */
    fun move(t: JSONObject): Double =
        (t.optDouble("exit") - t.optDouble("entry")) * (if (t.optString("direction") == "BUY") 1 else -1)

    /** Résultat en multiple du risque initial ; null sans stop loss. */
    fun r(t: JSONObject): Double? {
        if (!closed(t)) return null
        val risk = kotlin.math.abs(t.optDouble("entry") - t.optDouble("stop", 0.0))
        if (t.optDouble("stop", 0.0) <= 0 || risk == 0.0) return null
        return move(t) / risk
    }

    /** Paire sans dollar (ex. EUR/JPY) : son montant n'est pas en USD, il ne peut pas être additionné. */
    fun isCross(t: JSONObject) = t.optString("asset").let { it.contains("/") && !it.contains("USD") }

    /** Trade de backtest fermé, au format du journal, pour les statistiques du tableau de bord. */
    fun toJournal(t: JSONObject): JSONObject {
        val money = t.optDouble("money", 0.0)
        val r = r(t)
        return JSONObject()
            .put("date", date(t, "yyyy-MM-dd"))
            .put("time", date(t, "HH:mm"))
            .put("created", t.optLong("opened"))
            .put("asset", t.optString("asset"))
            .put("direction", t.optString("direction"))
            .put("entry", t.optDouble("entry", 0.0))
            .put("stop", t.optDouble("stop", 0.0))
            .put("target", t.optDouble("target", 0.0))
            .put("pnl", money)
            .put("riskMoney", if (r != null && r != 0.0) kotlin.math.abs(money / r) else 0.0)
    }

    fun summary(list: List<JSONObject>): String {
        val done = list.filter { closed(it) }
        if (done.isEmpty()) return "aucun trade fermé"
        val wins = done.count { move(it) > 0 }
        val rs = done.mapNotNull { r(it) }
        val total = if (rs.isEmpty()) "" else String.format(Locale.US, " · %+.2f R", rs.sum())
        return String.format(Locale.US, "%d trades · %.0f %% gagnants", done.size, wins * 100.0 / done.size) + total
    }

    fun profitFactorR(list: List<JSONObject>): String {
        val rs = list.mapNotNull { r(it) }
        val loss = -rs.filter { it < 0 }.sum()
        return if (loss == 0.0) "—" else String.format(Locale.US, "%.2f", rs.filter { it > 0 }.sum() / loss)
    }

    fun date(t: JSONObject, pattern: String): String =
        SimpleDateFormat(pattern, Locale.FRENCH).apply {
            timeZone = TimeZone.getTimeZone("Indian/Antananarivo")
        }.format(Date(t.optLong("opened") * 1000))
}
