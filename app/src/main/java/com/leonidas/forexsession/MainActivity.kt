
package com.leonidas.forexsession

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import java.io.File
import android.os.Build
import android.os.Bundle
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

class MainActivity : Activity() {

    // Couleurs du thème sombre, remplacées par applyTheme() en thème clair.
    private var navy = Color.rgb(5, 9, 20)
    private var panel = Color.rgb(15, 24, 42)
    private var panelLight = Color.rgb(25, 39, 61)
    private var navBar = Color.rgb(10, 18, 32)
    private var border = Color.rgb(35, 65, 90)
    private var gold = Color.rgb(230, 180, 75)
    private var cyan = Color.rgb(30, 205, 230)
    private var white = Color.WHITE
    private var green = Color.rgb(50, 210, 140)
    private var red = Color.rgb(245, 85, 100)
    private var purple = Color.rgb(175, 125, 255)
    private var muted = Color.rgb(155, 170, 190)
    private val onAccent = Color.rgb(5, 9, 20)
    private var lightTheme = false

    /** « white » désigne la couleur du texte principal : sombre en thème clair. */
    private fun applyTheme() {
        lightTheme = prefs.getString("theme", "dark") == "light"
        setTheme(
            if (lightTheme) android.R.style.Theme_Material_Light_NoActionBar
            else android.R.style.Theme_Material_NoActionBar
        )
        if (!lightTheme) return
        navy = Color.rgb(244, 246, 250)
        panel = Color.WHITE
        panelLight = Color.rgb(231, 236, 244)
        navBar = Color.WHITE
        border = Color.rgb(208, 216, 228)
        gold = Color.rgb(156, 108, 0)
        cyan = Color.rgb(0, 112, 140)
        white = Color.rgb(18, 26, 40)
        green = Color.rgb(0, 130, 80)
        red = Color.rgb(196, 40, 60)
        purple = Color.rgb(110, 60, 200)
        muted = Color.rgb(88, 100, 118)
    }

    private val madagascarTimeZone =
        TimeZone.getTimeZone("Indian/Antananarivo")

    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var prefs: android.content.SharedPreferences

    private var trades = JSONArray()
    private var currentPage = "Accueil"

    private var firstName = "TRADER"
    private var currency = "USD"
    private var initialCapital = 0.0
    private var dailyRiskLimit = 3.0
    private var maxTradesPerDay = 4
    private var targetAmount = 1000000.0

    private var selectedTradeDate = today()
    private var analyses = JSONArray()
    private lateinit var store: TradeStore
    private var newsWindow = 30
    private var locked = false
    private var awaitingResult = false
    private var failedPins = 0
    private var blockedUntil = 0L
    private val navButtons = mutableMapOf<String, Button>()
    private val orange = Color.rgb(255, 160, 50)
    private val pickAnalyses = 1
    private val createBackup = 2
    private val openBackup = 3

    private fun today(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = madagascarTimeZone
        }.format(Date())
    }

    private fun madagascarDate(): String {
        return SimpleDateFormat(
            "EEEE dd MMMM yyyy",
            Locale.FRENCH
        ).apply {
            timeZone = madagascarTimeZone
        }.format(Date()).uppercase(Locale.FRENCH)
    }

    private fun newMadagascarCalendar(): Calendar {
        return Calendar.getInstance(madagascarTimeZone, Locale.US)
    }

    private fun parseDate(value: String): Calendar {
        val cal = newMadagascarCalendar()
        try {
            val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                isLenient = false
                timeZone = madagascarTimeZone
            }
            val parsed = format.parse(value)
            if (parsed != null) cal.time = parsed
        } catch (_: Exception) {
            cal.time = Date()
        }
        return cal
    }

    private fun formatDate(cal: Calendar): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = madagascarTimeZone
        }.format(cal.time)
    }

    private fun money(value: Double): String =
        String.format(Locale.US, "%,.2f %s", value, currency)

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("LEONIDAS_DATA", MODE_PRIVATE)
        applyTheme()
        super.onCreate(savedInstanceState)

        window.statusBarColor = navy
        window.navigationBarColor = navy
        window.decorView.systemUiVisibility = when {
            !lightTheme -> 0
            Build.VERSION.SDK_INT >= 26 ->
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            else -> View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }
        // Avant Android 8, les icônes de la barre du bas restent blanches.
        if (lightTheme && Build.VERSION.SDK_INT < 26) window.navigationBarColor = Color.BLACK


        store = TradeStore(this, prefs)
        loadSettings()
        loadTrades()
        loadAnalyses()
        buildApplication()
        showHome()
        if (Pin.isSet(prefs)) showLock()
        if (savedInstanceState == null &&
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) receiveShared(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receiveShared(intent)
    }

    // ---------------------------------------------------------
    // BACKTEST (reçu de Backtest FX)
    // ---------------------------------------------------------

    private var pendingShare: String? = null

    private fun receiveShared(incoming: Intent?) {
        if (incoming?.action != Intent.ACTION_SEND) return
        pendingShare = incoming.getStringExtra(Intent.EXTRA_TEXT) ?: return
        incoming.removeExtra(Intent.EXTRA_TEXT)
        if (!locked) importShared()
    }

    private fun importShared() {
        val text = pendingShare ?: return
        pendingShare = null
        if (!Backtest.isBacktest(text)) {
            message("Partage non reconnu", "Seuls les trades envoyés par Backtest FX sont acceptés.")
            return
        }
        val list = try {
            Backtest.parse(text)
        } catch (e: IllegalArgumentException) {
            message("Import refusé", e.message ?: "Données invalides.")
            return
        }
        val preview = list.takeLast(8).joinToString("\n") {
            "${it.optString("asset")} ${it.optString("direction")} · ${Backtest.date(it, "dd/MM/yyyy HH:mm")}"
        }
        AlertDialog.Builder(this)
            .setTitle("${list.size} trade(s) de backtest")
            .setMessage(preview)
            .setNegativeButton("ANNULER", null)
            .setPositiveButton("AJOUTER") { _, _ ->
                val store = backtests()
                list.forEach { saveShot(it) }
                val added = Backtest.merge(store, list)
                saveBacktests(store)
                showBacktest()
                message("Journal mis à jour", "$added ajouté(s), ${list.size - added} actualisé(s).")
            }
            .show()
    }

    private fun backtests(): JSONArray = try {
        JSONArray(prefs.getString("backtests", "[]") ?: "[]")
    } catch (_: Exception) {
        JSONArray()
    }

    private fun shotFile(id: String) =
        File(File(filesDir, "backtest_img"), id.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".jpg")

    /** Enregistre la capture dans un fichier et la retire du trade. */
    private fun saveShot(t: JSONObject) {
        val data = t.optString("image")
        t.remove("image")
        if (data.isBlank()) return
        try {
            val file = shotFile(t.optString("id"))
            file.parentFile?.mkdirs()
            file.writeBytes(Base64.decode(data, Base64.DEFAULT))
        } catch (_: Exception) {
        }
    }

    private fun addShot(parent: LinearLayout, id: String) {
        val file = shotFile(id)
        if (!file.exists()) return
        val bitmap = BitmapFactory.decodeFile(file.path) ?: return
        fun view() = ImageView(this).apply {
            setImageBitmap(bitmap)
            adjustViewBounds = true
        }
        val small = view().apply {
            maxHeight = dp(260)
            setOnClickListener {
                val scroll = ScrollView(this@MainActivity).apply { addView(view()) }
                AlertDialog.Builder(this@MainActivity).setView(scroll).setPositiveButton("FERMER", null).show()
            }
        }
        parent.addView(small, LinearLayout.LayoutParams(-1, -2))
    }

    private fun saveBacktests(list: JSONArray) {
        prefs.edit().putString("backtests", list.toString()).apply()
    }

    private fun combinedReport(): List<Pair<String, List<String>>> {
        val store = backtests()
        return Combined.report(orderedTrades(), (0 until store.length()).mapNotNull { store.optJSONObject(it) })
    }

    private fun showCombined() {
        combinedReport().forEach { (title, lines) ->
            val section = card()
            cardTitle(section, "ANALYSE COMMUNE · ${title.uppercase(Locale.FRENCH)}", 14f)
            lines.forEach { cardText(section, it, 12f, white) }
        }
    }

    private fun showBacktest() {
        refresh("Backtest")
        val store = backtests()
        val list = (0 until store.length()).mapNotNull { store.optJSONObject(it) }
            .sortedByDescending { it.optLong("opened") }

        val c = card()
        cardTitle(c, "ANALYSE DU BACKTEST", 15f)
        cardText(c, "Trades simulés : ils sont analysés avec ton journal, sans changer ton capital ni ton P&L réel.")
        if (list.isEmpty()) {
            cardText(c, "Aucun trade reçu. Dans Backtest FX, touche « Journal ».")
            return
        }
        line(c, "Résultat", Backtest.summary(list))
        line(c, "Profit factor (en R)", Backtest.profitFactorR(list))
        line(c, "Positions encore ouvertes", list.count { !Backtest.closed(it) }.toString())

        fun group(title: String, key: (JSONObject) -> String) {
            val g = card()
            cardTitle(g, title, 14f)
            list.filter { Backtest.closed(it) }.groupBy(key).forEach { (name, items) ->
                cardText(g, "$name : ${Backtest.summary(items)}", 12f, white)
            }
        }
        group("PAR PAIRE") { it.optString("asset") }
        group("PAR SESSION") { it.optString("session") }
        group("PAR JOUR") { Backtest.date(it, "EEEE") }
        group("PAR MOIS") { Backtest.date(it, "MMMM yyyy") }
        showCombined()

        list.take(50).forEach { t ->
            val item = card()
            cardTitle(item, "${t.optString("asset")} · ${t.optString("direction")} · ${t.optString("tf")}", 14f)
            line(item, "Date (Madagascar)", Backtest.date(t, "dd/MM/yyyy HH:mm"))
            line(item, "Session", t.optString("session"))
            line(item, "Entrée", t.optDouble("entry").toString())
            line(item, "Stop Loss", if (t.optDouble("stop", 0.0) > 0) t.optDouble("stop").toString() else "—")
            line(item, "Take Profit", if (t.optDouble("target", 0.0) > 0) t.optDouble("target").toString() else "—")
            if (Backtest.closed(t)) {
                val r = Backtest.r(t)
                line(item, "Sortie", t.optDouble("exit").toString())
                line(item, "Résultat", if (r != null) String.format(Locale.US, "%+.2f R", r)
                    else if (Backtest.move(t) > 0) "Gain" else "Perte", if (Backtest.move(t) > 0) green else red)
            } else {
                line(item, "Statut", "Ouvert")
            }
            if (t.optDouble("rr", 0.0) > 0) line(item, "RR prévu", "1:" + t.optDouble("rr"))
            addShot(item, t.optString("id"))
            if (t.optString("analysis").isNotBlank()) cardText(item, t.optString("analysis"))
            makeButton(item, "SUPPRIMER") {
                shotFile(t.optString("id")).delete()
                val rest = JSONArray()
                list.filter { it.optString("id") != t.optString("id") }.forEach { rest.put(it) }
                saveBacktests(rest)
                showBacktest()
            }
        }
        if (list.size > 50) addText("Les 50 plus récents sont affichés ; l'analyse porte sur tous.", 12f, muted)
    }

    override fun onStop() {
        super.onStop()
        if (Pin.isSet(prefs) && !awaitingResult && !isChangingConfigurations) locked = true
    }

    override fun onStart() {
        super.onStart()
        if (locked) showLock()
    }

    private fun pinField(hintText: String) = EditText(this).apply {
        hint = hintText
        setTextColor(white)
        setHintTextColor(muted)
        setBackgroundColor(panelLight)
        setPadding(dp(12), dp(12), dp(12), dp(12))
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    private fun showLock() {
        locked = true
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(navy)
            setPadding(dp(32), dp(32), dp(32), dp(32))
        }
        cardText(box, "LEONIDAS SPARTAN GOLD", 20f, gold, true).gravity = Gravity.CENTER
        val field = pinField("Code PIN")
        box.addView(field, LinearLayout.LayoutParams(-1, -2))
        makeButton(box, "DÉVERROUILLER") {
            if (System.currentTimeMillis() < blockedUntil) {
                message("Patiente", "Trop d'essais. Réessaie dans quelques secondes.")
            } else if (Pin.check(prefs, field.text.toString())) {
                failedPins = 0
                locked = false
                setContentView(root)
                importShared()
            } else {
                field.setText("")
                if (++failedPins >= 5) {
                    failedPins = 0
                    blockedUntil = System.currentTimeMillis() + 30_000
                }
                message("Code incorrect", "Réessaie.")
            }
        }
        setContentView(box)
    }

    private fun showPinSettings() {
        refresh("Code PIN")
        val c = card()
        cardTitle(c, "CODE PIN", 15f)
        cardText(c, "4 à 8 chiffres. En cas d'oubli, il n'existe pas de récupération : exporte une sauvegarde d'abord.")
        val current = pinField("Code actuel")
        if (Pin.isSet(prefs)) c.addView(current)
        val first = pinField("Nouveau code")
        val second = pinField("Confirmer le nouveau code")
        c.addView(first)
        c.addView(second)
        fun allowed() = !Pin.isSet(prefs) || Pin.check(prefs, current.text.toString())
        makeButton(c, "ENREGISTRER LE CODE") {
            val pin = first.text.toString()
            if (!allowed() || !Regex("\\d{4,8}").matches(pin) || pin != second.text.toString()) {
                message("Code refusé", "Vérifie le code actuel, la longueur et la confirmation.")
            } else {
                Pin.set(prefs, pin)
                showMenu()
                message("Code PIN", "Code activé.")
            }
        }
        if (Pin.isSet(prefs)) {
            makeButton(c, "DÉSACTIVER LE CODE", red) {
                if (allowed()) {
                    Pin.clear(prefs)
                    showMenu()
                } else {
                    message("Code refusé", "Code actuel incorrect.")
                }
            }
        }
    }

    private fun showAssistant() {
        refresh("Assistant")
        val report = Assistant.report(orderedTrades(), dailyRiskLimit)
        if (report.isEmpty()) addText("Pas encore de trades à analyser.", 13f, muted)
        if (trades.length() in 1..29) {
            addText("Échantillon insuffisant (moins de 30 trades) : constats à confirmer.", 12f, orange)
        }
        report.forEach { (title, lines) ->
            val c = card()
            cardTitle(c, title.uppercase(Locale.FRENCH), 14f)
            lines.forEach { cardText(c, it, 13f, white) }
        }
    }

    private fun loadSettings() {
        newsWindow = prefs.getInt("news_window", 30)
        firstName = prefs.getString("first_name", "TRADER") ?: "TRADER"
        currency = prefs.getString("currency", "USD") ?: "USD"

        initialCapital = prefs.getString("initial_capital", "0")
            ?.toDoubleOrNull() ?: 0.0

        dailyRiskLimit = prefs.getString("daily_risk_limit", "3")
            ?.toDoubleOrNull() ?: 3.0

        maxTradesPerDay = (prefs.getString("max_trades_per_day", "4")
            ?.toIntOrNull() ?: 4).coerceIn(1, 4)

        targetAmount = prefs.getString("target_amount", "1000000")
            ?.toDoubleOrNull() ?: 1000000.0
    }

    private fun saveSettings() {
        prefs.edit()
            .putString("first_name", firstName)
            .putString("currency", currency)
            .putString("initial_capital", initialCapital.toString())
            .putString("daily_risk_limit", dailyRiskLimit.toString())
            .putString("max_trades_per_day", maxTradesPerDay.toString())
            .putString("target_amount", targetAmount.toString())
            .apply()
    }

    private fun loadTrades() {
        trades = store.load()
    }

    private fun saveTrades() {
        store.save(trades)
    }

    private fun buildApplication() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(navy)
            fitsSystemWindows = true
        }

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(18))
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(
                content,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(navBar)
            setPadding(dp(5), dp(5), dp(5), dp(5))
        }

        val pages = listOf(
            "Accueil" to "⌂",
            "Trade" to "＋",
            "Journal" to "▤",
            "Calendrier" to "▦",
            "Menu" to "☰"
        )

        pages.forEach { item ->
            val page = item.first
            val symbol = item.second

            val b = Button(this).apply {
                text = "$symbol\n$page"
                textSize = 11f
                isAllCaps = false
                setTextColor(if (page == currentPage) cyan else white)
                setBackgroundColor(Color.TRANSPARENT)
                minHeight = dp(62)
                minimumHeight = dp(62)
                setPadding(dp(1), dp(3), dp(1), dp(3))
                setOnClickListener { navigate(page) }
            }

            navButtons[page] = b
            nav.addView(
                b,
                LinearLayout.LayoutParams(0, dp(72), 1f)
            )
        }

        root.addView(
            nav,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(78)
            )
        )

        setContentView(root)
    }

    private fun navigate(page: String) {
        currentPage = page
        when (page) {
            "Accueil" -> showHome()
            "Trade" -> showTradeForm()
            "Journal" -> showJournal()
            "Calendrier" -> showCalendar()
            "Menu" -> showMenu()
        }
    }

    private fun refresh(title: String) {
        currentPage = title
        navButtons.forEach { (page, b) -> b.setTextColor(if (page == title) cyan else white) }
        content.removeAllViews()
        header(title)
    }

    private fun header(title: String) {
        addText("LEONIDAS SPARTAN GOLD", 21f, cyan, true)
        addText("NEXUS // TRADING TERMINAL", 10f, gold, true)
        addSpace(5)
        addText(title.uppercase(Locale.getDefault()), 14f, white, true)
        addSpace(12)
    }

    private fun addText(
        value: String,
        size: Float = 14f,
        color: Int = white,
        bold: Boolean = false
    ): TextView {
        val t = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
            setPadding(dp(2), dp(4), dp(2), dp(4))
        }
        content.addView(t)
        return t
    }

    private fun addSpace(height: Int) {
        content.addView(
            View(this),
            LinearLayout.LayoutParams(1, dp(height))
        )
    }

    private fun card(): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(panel)
                cornerRadius = dp(15).toFloat()
                setStroke(dp(1), border)
            }
        }

        val p = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        p.bottomMargin = dp(12)
        content.addView(c, p)
        return c
    }

    private fun cardTitle(parent: LinearLayout, value: String, size: Float) {
        cardText(parent, value, size, cyan, true)
    }

    private fun cardText(
        parent: LinearLayout,
        value: String,
        size: Float = 12f,
        color: Int = muted,
        bold: Boolean = false
    ): TextView {
        val t = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(3), 0, dp(6))
        }
        parent.addView(t)
        return t
    }

    private fun line(
        parent: LinearLayout,
        label: String,
        value: String,
        valueColor: Int = white
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(5), 0, dp(5))
        }

        val left = TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(muted)
        }

        val right = TextView(this).apply {
            text = value
            textSize = 13f
            setTextColor(valueColor)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.END
        }

        row.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(right)
        parent.addView(row)
    }

    private fun makeButton(
        parent: LinearLayout,
        label: String,
        color: Int = gold,
        action: () -> Unit
    ) {
        val b = Button(this).apply {
            text = label
            textSize = 13f
            isAllCaps = false
            setTextColor(if (color == gold && !lightTheme) onAccent else Color.WHITE)
            setBackgroundColor(color)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { action() }
        }

        val p = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(50)
        )
        p.bottomMargin = dp(8)
        parent.addView(b, p)
    }

    private fun input(
        parent: LinearLayout,
        label: String,
        value: String = "",
        numeric: Boolean = false
    ): EditText {
        val title = TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(cyan)
            setPadding(0, dp(5), 0, dp(3))
        }
        parent.addView(title)

        val edit = EditText(this).apply {
            setText(value)
            textSize = 15f
            setTextColor(white)
            setHintTextColor(muted)
            hint = "Entrer une valeur"
            setSingleLine(true)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            setBackgroundColor(panelLight)

            if (numeric) {
                inputType = InputType.TYPE_CLASS_NUMBER or
                    InputType.TYPE_NUMBER_FLAG_DECIMAL or
                    InputType.TYPE_NUMBER_FLAG_SIGNED
            }
        }

        val p = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(48)
        )
        p.bottomMargin = dp(7)
        parent.addView(edit, p)
        return edit
    }

    private fun totalPnl(): Double {
        var total = 0.0
        for (i in 0 until trades.length()) {
            total += trades.optJSONObject(i)?.optDouble("pnl", 0.0) ?: 0.0
        }
        return total
    }

    private fun currentBalance(): Double = capital() + totalPnl()

    // Dépôts et retraits : ils changent le solde, jamais le P&L.
    private fun movements(): JSONArray = try {
        JSONArray(prefs.getString("movements", "[]") ?: "[]")
    } catch (_: Exception) {
        JSONArray()
    }

    private fun netDeposits(): Double {
        val list = movements()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            .sumOf { it.optDouble("amount", 0.0) }
    }

    /** Argent mis sur le compte : capital initial + dépôts - retraits. */
    private fun capital(): Double = initialCapital + netDeposits()

    private fun showDeposits() {
        refresh("Dépôts et retraits")

        val summary = card()
        cardTitle(summary, "SOLDE", 15f)
        line(summary, "Capital initial", money(initialCapital))
        line(summary, "Dépôts et retraits", signed(netDeposits()), tone(netDeposits()))
        line(summary, "P&L des trades", signed(totalPnl()), tone(totalPnl()))
        line(summary, "Solde actuel", money(currentBalance()), gold)

        val c = card()
        cardTitle(c, "NOUVELLE OPÉRATION", 14f)
        val type = Spinner(this)
        type.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, listOf("DÉPÔT", "RETRAIT")
        )
        c.addView(type)
        val date = input(c, "DATE (AAAA-MM-JJ)", today())
        val amount = input(c, "MONTANT", "", true)
        makeButton(c, "ENREGISTRER L'OPÉRATION") {
            val value = amount.text.toString().replace(',', '.').toDoubleOrNull()
            val dateText = date.text.toString().trim()
            val withdrawal = type.selectedItem.toString() == "RETRAIT"
            if (value == null || value <= 0 || Nobody.localMillis(dateText, "00:00") == null) {
                message("Opération refusée", "Saisis un montant positif et une date valide.")
            } else if (withdrawal && value > currentBalance()) {
                message("Opération refusée", "Le retrait dépasse le solde actuel.")
            } else {
                val list = movements().put(
                    JSONObject()
                        .put("id", System.currentTimeMillis())
                        .put("date", dateText)
                        .put("amount", if (withdrawal) -value else value)
                )
                prefs.edit().putString("movements", list.toString()).apply()
                showDeposits()
            }
        }

        val list = movements()
        for (i in list.length() - 1 downTo 0) {
            val movement = list.optJSONObject(i) ?: continue
            val value = movement.optDouble("amount", 0.0)
            val item = card()
            cardTitle(item, if (value < 0) "RETRAIT" else "DÉPÔT", 13f)
            line(item, movement.optString("date"), signed(value), tone(value))
            makeButton(item, "SUPPRIMER", red) {
                AlertDialog.Builder(this)
                    .setMessage("Supprimer cette opération ?")
                    .setNegativeButton("ANNULER", null)
                    .setPositiveButton("SUPPRIMER") { _, _ ->
                        list.remove(i)
                        prefs.edit().putString("movements", list.toString()).apply()
                        showDeposits()
                    }
                    .show()
            }
        }
    }

    private fun orderedTrades(): List<JSONObject> =
        (0 until trades.length()).mapNotNull { trades.optJSONObject(it) }
            .sortedWith(compareBy<JSONObject> { it.optString("date") }
                .thenBy { it.optString("time") }
                .thenBy { it.optLong("created") })

    private fun factorText(list: List<JSONObject>): String {
        val pnls = list.map { it.optDouble("pnl", 0.0) }
        val loss = -pnls.filter { it < 0 }.sum()
        return if (loss > 0) String.format(Locale.US, "%.2f", pnls.filter { it > 0 }.sum() / loss) else "—"
    }

    private fun rText(list: List<JSONObject>): String {
        val r = list.filter { it.optDouble("riskMoney", 0.0) > 0 }
            .map { it.optDouble("pnl", 0.0) / it.optDouble("riskMoney", 0.0) }
        return if (r.isEmpty()) "—" else String.format(Locale.US, "%+.2f R (%d)", r.average(), r.size)
    }

    private fun dailyLossLimit(date: String): Double {
        val startBalance = capital() +
            orderedTrades().filter { it.optString("date") < date }.sumOf { it.optDouble("pnl", 0.0) }
        return max(0.0, startBalance * dailyRiskLimit / 100.0)
    }

    private fun dailyLossReached(date: String): Boolean {
        val limit = dailyLossLimit(date)
        return limit > 0 && -dailyPnlOnDate(date) >= limit
    }

    private fun tradesOnDate(date: String): List<JSONObject> {
        val result = mutableListOf<JSONObject>()
        for (i in 0 until trades.length()) {
            val obj = trades.optJSONObject(i) ?: continue
            if (obj.optString("date") == date) result.add(obj)
        }
        return result
    }

    private fun dailyPnlOnDate(date: String): Double =
        tradesOnDate(date).sumOf { it.optDouble("pnl", 0.0) }

    private fun averageField(field: String): Double {
        if (trades.length() == 0) return 0.0
        var total = 0.0
        for (i in 0 until trades.length()) {
            total += trades.optJSONObject(i)?.optDouble(field, 0.0) ?: 0.0
        }
        return total / trades.length()
    }

    private fun winCount(): Int {
        var count = 0
        for (i in 0 until trades.length()) {
            if ((trades.optJSONObject(i)?.optDouble("pnl", 0.0) ?: 0.0) > 0) {
                count++
            }
        }
        return count
    }

    private fun lossCount(): Int {
        var count = 0
        for (i in 0 until trades.length()) {
            if ((trades.optJSONObject(i)?.optDouble("pnl", 0.0) ?: 0.0) < 0) {
                count++
            }
        }
        return count
    }

    private fun winRate(): Double =
        if (trades.length() > 0) winCount() * 100.0 / trades.length() else 0.0

    private fun grossProfit(): Double {
        var total = 0.0
        for (i in 0 until trades.length()) {
            val pnl = trades.optJSONObject(i)?.optDouble("pnl", 0.0) ?: 0.0
            if (pnl > 0) total += pnl
        }
        return total
    }

    private fun grossLoss(): Double {
        var total = 0.0
        for (i in 0 until trades.length()) {
            val pnl = trades.optJSONObject(i)?.optDouble("pnl", 0.0) ?: 0.0
            if (pnl < 0) total += abs(pnl)
        }
        return total
    }

    private fun profitFactor(): Double {
        val loss = grossLoss()
        return if (loss > 0) grossProfit() / loss else 0.0
    }

    private fun maxDrawdown(): Double {
        var balance = capital()
        var peak = capital()
        var worst = 0.0

        for (trade in orderedTrades()) {
            balance += trade.optDouble("pnl", 0.0)
            peak = max(peak, balance)

            if (peak > 0) {
                val dd = (peak - balance) / peak * 100.0
                worst = max(worst, dd)
            }
        }
        return worst
    }

    private fun averageWin(): Double {
        var total = 0.0
        var count = 0
        for (i in 0 until trades.length()) {
            val pnl = trades.optJSONObject(i)?.optDouble("pnl", 0.0) ?: 0.0
            if (pnl > 0) {
                total += pnl
                count++
            }
        }
        return if (count > 0) total / count else 0.0
    }

    private fun averageLoss(): Double {
        var total = 0.0
        var count = 0
        for (i in 0 until trades.length()) {
            val pnl = trades.optJSONObject(i)?.optDouble("pnl", 0.0) ?: 0.0
            if (pnl < 0) {
                total += abs(pnl)
                count++
            }
        }
        return if (count > 0) total / count else 0.0
    }

    private fun showHome() {
        refresh("Accueil")

        addText("BIENVENUE, $firstName", 17f, gold, true)
        addText("Votre discipline construit votre capital.", 12f, muted)
        addText(madagascarDate(), 10f, cyan)
        addText("HEURE LOCALE : ${clockTime("Indian/Antananarivo")}", 12f, gold, true)
        addSpace(8)

        val todayCard = card()
        cardTitle(todayCard, "AUJOURD'HUI", 14f)
        line(todayCard, "Trades restants",
            "${max(0, maxTradesPerDay - tradesOnDate(today()).size)} / $maxTradesPerDay", gold)
        val limit = dailyLossLimit(today())
        if (limit > 0) {
            line(todayCard, "Perte journalière restante",
                money(max(0.0, limit + minOf(0.0, dailyPnlOnDate(today())))),
                if (dailyLossReached(today())) orange else white)
        }
        val now = System.currentTimeMillis()
        val assets = (0 until analyses.length())
            .mapNotNull { analyses.optJSONObject(it) }
            .map { Nobody.symbol(it.optString("actif")) }
            .distinct()
        val valid = assets.mapNotNull { Nobody.find(analyses, it, now) }
        if (valid.isEmpty()) cardText(todayCard, "Aucune analyse NOBODY valide.")
        valid.forEach {
            line(todayCard, "NOBODY ${it.optString("actif")}",
                "${it.optString("biais")} ${Nobody.stars(it)}", biasColor(it.optString("biais")))
        }

        showDashboard()

        val sessions = card()
        cardTitle(sessions, "HORLOGE DES SESSIONS FOREX", 14f)
        line(sessions, "Madagascar", clockTime("Indian/Antananarivo"))
        line(sessions, "Sydney", clockTime("Australia/Sydney"))
        line(sessions, "Tokyo", clockTime("Asia/Tokyo"))
        line(sessions, "Londres", clockTime("Europe/London"))
        line(sessions, "New York", clockTime("America/New_York"))

        addText(
            "Les horaires des sessions changent selon l'heure d'été des différents pays.",
            11f,
            muted
        )

        val quick = card()
        cardTitle(quick, "ACCÈS RAPIDE", 14f)
        makeButton(quick, "NOUVEAU TRADE") { showTradeForm() }
        makeButton(quick, "OUVRIR LE CALENDRIER") { showCalendar() }
        makeButton(quick, "MES STATISTIQUES") { showStats() }
    }

    private var period = "TOUT"
    private var source = ""

    private fun coachJournal(): String {
        val p = perf("")
        val text = StringBuilder()
        text.append("Devise : $currency. Aujourd'hui : ${today()}.\n")
        text.append("Capital déposé : ${capital()}. Solde : ${currentBalance()}. Objectif : $targetAmount.\n")
        text.append("Règles : $maxTradesPerDay trades par jour au plus, perte journalière max $dailyRiskLimit %.\n")
        text.append("Trades : ${p.count}. P&L net : ${p.net}. Win rate : ${number(p.winRate)}. ")
        text.append("Profit factor : ${number(p.profitFactor)}. RR réalisé : ${number(p.realisedRr)}. ")
        text.append("RR prévu : ${number(p.plannedRr)}. R moyen : ${number(p.averageR)}. ")
        text.append("Drawdown max : ${p.maxDrawdown}. Série de pertes max : ${p.bestLossStreak}.\n")
        Assistant.report(orderedTrades(), dailyRiskLimit).forEach { (title, lines) ->
            text.append("$title : ${lines.take(5).joinToString(" | ")}\n")
        }
        val moves = movements()
        for (i in 0 until moves.length()) {
            val move = moves.optJSONObject(i) ?: continue
            text.append("Dépôt ou retrait ${move.optString("date")} : ${move.optDouble("amount")}\n")
        }
        val fields = listOf("date", "time", "asset", "direction", "entry", "stop", "target", "exit", "lot",
            "risk", "riskMoney", "pnl", "mae", "mfe", "duration", "strategy", "session", "emotion",
            "emotionAfter", "plan", "error", "notes", "alignment")
        combinedReport().forEach { (title, lines) ->
            text.append("Réel + backtest (simulé), $title : ${lines.joinToString(" | ")}\n")
        }
        // Limite de taille du partage Android : les 200 trades les plus récents.
        text.append("Trades (200 plus récents au plus) :\n")
        orderedTrades().takeLast(200).forEach { t ->
            text.append(fields.filter { t.optString(it).isNotBlank() }
                .joinToString("; ") { "$it=${t.optString(it).take(200)}" })
            text.append("\n")
        }
        return text.toString()
    }

    private fun showCoach(topic: String = "") {
        refresh("Coach IA")

        val c = card()
        cardTitle(c, "TON COACH DE TRADING", 16f)
        cardText(c, "Intégré, sans clé ni Internet. Il applique des règles à ton journal ; " +
            "il ne donne aucun signal et ne garantit aucun gain.")
        listOf("LIRE TOUT MON JOURNAL", "CORRIGE MON DERNIER TRADE", "MONEY MANAGEMENT", "PSYCHOLOGIE", "MON OBJECTIF")
            .forEach { name -> makeButton(c, name) { showCoach(name) } }

        val p = perf("")
        val list = orderedTrades()
        val advice = when (topic) {
            "LIRE TOUT MON JOURNAL" ->
                listOf("J'ai lu ${list.size} trade(s) et ${movements().length()} dépôt(s) ou retrait(s).",
                    "— MONEY MANAGEMENT —") +
                    Coach.moneyManagement(list, p, currentBalance(), dailyRiskLimit, maxTradesPerDay) +
                    "— PSYCHOLOGIE —" + Coach.psychology(list) +
                    "— OBJECTIF —" + Coach.objective(p, currentBalance(), targetAmount) +
                    Assistant.report(list, dailyRiskLimit).flatMap { (title, lines) ->
                        listOf("— ${title.uppercase(Locale.FRENCH)} —") + lines
                    } +
                    combinedReport().flatMap { (title, lines) ->
                        listOf("— RÉEL + BACKTEST : ${title.uppercase(Locale.FRENCH)} —") + lines
                    } +
                    "— CHAQUE TRADE —" +
                    list.asReversed().take(100).map { Coach.review(it).joinToString("\n") }
            "CORRIGE MON DERNIER TRADE" -> Coach.lastTrade(list)
            "MONEY MANAGEMENT" -> Coach.moneyManagement(list, p, currentBalance(), dailyRiskLimit, maxTradesPerDay)
            "PSYCHOLOGIE" -> Coach.psychology(list)
            "MON OBJECTIF" -> Coach.objective(p, currentBalance(), targetAmount)
            else -> emptyList()
        }
        if (advice.isNotEmpty()) {
            val answer = card()
            cardTitle(answer, topic, 14f)
            advice.forEach { cardText(answer, it, 14f, white) }
        }

        val more = card()
        cardTitle(more, "POSER UNE QUESTION LIBRE", 13f)
        cardText(more, "Envoie ton bilan à une application d'IA installée sur ton téléphone. " +
            "Ton capital, tes chiffres, tes trades (200 au plus), tes dépôts et tes notes lui seront transmis : " +
            "relis avant d'envoyer.")
        val question = input(more, "TA QUESTION", "")
        makeButton(more, "ENVOYER À UNE IA") {
            val asked = question.text.toString().trim().ifBlank {
                "Analyse mes trades, corrige-moi et donne-moi un plan pour mon objectif."
            }
            val text = "Tu es un coach de trading rigoureux. Réponds en français simple : money management, " +
                "psychologie, discipline, objectif réaliste. Corrige-moi franchement, sans signal d'achat " +
                "ou de vente et sans promettre de gain.\n\nMa question : $asked\n\nMON JOURNAL :\n${coachJournal()}"
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            startActivity(Intent.createChooser(send, "Choisir une application"))
        }
    }
    private var resultFilter = "TOUS"
    private var assetFilter = ""
    private val createCsv = 4
    private val pickPhoto = 5
    private var pendingPhoto = ""
    private var photoButton: Button? = null
    private var photoTarget = -1L

    private fun photoFile(name: String) = File(File(filesDir, "photos"), name)

    /** Copie réduite de l'image choisie dans l'application ; renvoie son nom. */
    private fun savePhoto(uri: Uri): String {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: throw IOException()
        val name = "photo-${System.currentTimeMillis()}.jpg"
        photoFile(name).parentFile?.mkdirs()
        photoFile(name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        return name
    }

    private fun choosePhoto(tradeId: Long) {
        photoTarget = tradeId
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("image/*")
        awaitingResult = true
        startActivityForResult(intent, pickPhoto)
    }

    private fun showPhoto(parent: LinearLayout, name: String) {
        val file = photoFile(name)
        if (name.isBlank() || !file.exists()) return
        val options = BitmapFactory.Options().apply { inSampleSize = 2 }
        val bitmap = BitmapFactory.decodeFile(file.path, options) ?: return
        val view = ImageView(this).apply {
            setImageBitmap(bitmap)
            adjustViewBounds = true
            contentDescription = "Photo du trade"
            setOnClickListener {
                val full = ImageView(this@MainActivity).apply {
                    setImageBitmap(BitmapFactory.decodeFile(file.path))
                    adjustViewBounds = true
                }
                AlertDialog.Builder(this@MainActivity).setView(full).setPositiveButton("FERMER", null).show()
            }
        }
        parent.addView(view, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }

    private fun findTrade(id: Long): JSONObject? =
        (0 until trades.length()).mapNotNull { trades.optJSONObject(it) }
            .firstOrNull { it.optLong("id") == id }

    private fun signedResult(choice: String, amount: Double): Double = when (choice) {
        "PERTE" -> -abs(amount)
        "NEUTRE" -> 0.0
        else -> abs(amount)
    }

    private fun resultSpinner(parent: LinearLayout): Spinner {
        cardText(parent, "RÉSULTAT DU TRADE", 12f, cyan)
        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            listOf("CHOISIR…", "GAIN", "PERTE", "NEUTRE")
        )
        parent.addView(spinner)
        return spinner
    }

    private fun editResult(trade: JSONObject) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(panel)
            setPadding(dp(18), dp(10), dp(18), dp(10))
        }
        val choice = resultSpinner(box)
        val amount = input(box, "MONTANT (sans signe)", abs(trade.optDouble("pnl", 0.0)).toString(), true)
        AlertDialog.Builder(this)
            .setTitle("Corriger le résultat")
            .setView(box)
            .setNegativeButton("ANNULER", null)
            .setPositiveButton("ENREGISTRER") { _, _ ->
                val value = amount.text.toString().replace(',', '.').toDoubleOrNull()
                val selected = choice.selectedItem.toString()
                if (value == null || selected == "CHOISIR…") {
                    message("Non modifié", "Choisis Gain, Perte ou Neutre et saisis le montant.")
                } else {
                    trade.put("pnl", signedResult(selected, value))
                    saveTrades()
                    showJournal()
                }
            }
            .show()
    }

    private fun showGlossary() {
        refresh("Lexique")
        listOf(
            "BUY / SELL" to "BUY : tu achètes, tu gagnes si le prix monte. SELL : tu vends, tu gagnes si le prix baisse.",
            "Lot" to "Taille de la position. Plus le lot est grand, plus chaque mouvement du prix fait gagner ou perdre.",
            "Stop Loss (SL)" to "Prix de sortie prévu pour limiter la perte.",
            "Take Profit (TP)" to "Prix de sortie prévu pour encaisser le gain.",
            "P&L" to "Profit and Loss : le gain ou la perte. Le P&L net est la somme de tous les résultats.",
            "Win rate" to "Part des trades gagnants. 6 gagnants sur 10 = 60 %. Un win rate élevé ne suffit pas si les pertes sont grosses.",
            "RR (Risk/Reward)" to "Gain visé comparé au risque. Risquer 10 pour viser 20 = RR 1 : 2. RR prévu : d'après SL et TP. RR réalisé : gain moyen divisé par perte moyenne.",
            "R et multiple R" to "R est le montant risqué. Risque 10 et gain 25 = +2,5 R. Une perte entière au stop = -1 R.",
            "Profit factor" to "Total des gains divisé par total des pertes. Au-dessus de 1, le compte gagne ; en dessous, il perd.",
            "Drawdown" to "Recul depuis le plus haut solde. Passer de 1000 à 900 = drawdown de 10 %.",
            "Équité (solde)" to "Ici : capital initial plus les résultats des trades enregistrés. Les positions encore ouvertes ne sont pas comptées.",
            "Expectancy (P&L moyen / trade)" to "Ce que rapporte ou coûte un trade en moyenne.",
            "MAE" to "Maximum Adverse Excursion : le pire recul contre toi pendant le trade.",
            "MFE" to "Maximum Favorable Excursion : le meilleur gain atteint pendant le trade.",
            "Session" to "Période de marché : Sydney, Tokyo, Londres, New York.",
            "Biais (NOBODY)" to "Direction favorisée par l'analyse : BUY, SELL ou WAIT (attendre). Ce n'est pas une garantie."
        ).forEach { (term, meaning) ->
            val c = card()
            cardTitle(c, term, 14f)
            cardText(c, meaning, 13f, white)
        }
    }

    private fun percentOfCapital(value: Double): String =
        if (capital() > 0) String.format(Locale.US, "%+.2f %%", value / capital() * 100) else "—"

    private fun resultOf(t: JSONObject): String {
        val value = t.optDouble("pnl", 0.0)
        return if (value > 0) "GAINS" else if (value < 0) "PERTES" else "NEUTRES"
    }

    private fun periodStart(): String {
        val cal = newMadagascarCalendar()
        when (period) {
            "7 J" -> cal.add(Calendar.DAY_OF_MONTH, -6)
            "30 J" -> cal.add(Calendar.DAY_OF_MONTH, -29)
            "MOIS" -> cal.set(Calendar.DAY_OF_MONTH, 1)
            else -> return ""
        }
        return formatDate(cal)
    }

    private fun perf(from: String = periodStart()) = Perf(orderedTrades(), capital(), from)

    private fun number(value: Double?, pattern: String = "%.2f"): String =
        if (value == null) "—" else String.format(Locale.US, pattern, value)

    private fun signed(value: Double?): String =
        if (value == null) "—" else (if (value > 0) "+" else "") + money(value)

    private fun tone(value: Double?): Int =
        if (value == null || value == 0.0) white else if (value > 0) green else red

    private fun kpiRow(vararg items: Triple<String, String, Int>) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        items.forEachIndexed { index, item ->
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    setColor(panel)
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), border)
                }
            }
            cardText(box, item.first, 11f)
            cardText(box, item.second, 17f, item.third, true)
            row.addView(box, LinearLayout.LayoutParams(0, -1, 1f).apply {
                if (index > 0) leftMargin = dp(8)
            })
        }
        content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }

    private fun chartCard(title: String, chart: View, height: Int = 180) {
        val box = card()
        cardTitle(box, title, 13f)
        box.addView(chart, LinearLayout.LayoutParams(-1, dp(height)))
    }

    private fun day(date: String) = if (date.length == 10) "${date.substring(8)}/${date.substring(5, 7)}" else ""

    private fun showDashboard() {
        makeButton(content, "🤖 COACH IA") { showCoach() }
        makeButton(content, "DÉPÔT / RETRAIT") { showDeposits() }
        makeButton(content, "COMPRENDRE LES TERMES") { showGlossary() }
        val stored = backtests()
        val received = (0 until stored.length()).mapNotNull { stored.optJSONObject(it) }
        val closedTests = received.filter { Backtest.closed(it) }
        // Sans trade réel, on montre directement le backtest.
        if (source.isEmpty()) source = if (orderedTrades().isEmpty() && closedTests.isNotEmpty()) "BACKTEST" else "RÉEL"

        val origin = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("RÉEL", "BACKTEST", "ENSEMBLE").forEach { name ->
            val b = Button(this).apply {
                text = name
                textSize = 12f
                setTextColor(if (name == source) Color.WHITE else white)
                setBackgroundColor(if (name == source) gold else panelLight)
                setOnClickListener {
                    source = name
                    showHome()
                }
            }
            origin.addView(b, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        content.addView(origin, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val selector = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("7 J", "30 J", "MOIS", "TOUT").forEach { name ->
            val b = Button(this).apply {
                text = name
                textSize = 12f
                setTextColor(if (name == period) Color.WHITE else white)
                setBackgroundColor(if (name == period) gold else panelLight)
                setOnClickListener {
                    period = name
                    showHome()
                }
            }
            selector.addView(b, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        // Les dates d'un backtest sont anciennes : le filtre de période ne vaut que pour le réel.
        if (source == "RÉEL") {
            content.addView(selector, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }

        val tests = closedTests.filter { !Backtest.isCross(it) }.map { Backtest.toJournal(it) }
        val testCapital = closedTests.maxByOrNull { it.optLong("opened") }?.optDouble("capital", 0.0) ?: 0.0
        val list = when (source) {
            "BACKTEST" -> tests
            "ENSEMBLE" -> orderedTrades() + tests
            else -> orderedTrades()
        }.sortedWith(compareBy<JSONObject> { it.optString("date") }
            .thenBy { it.optString("time") }
            .thenBy { it.optLong("created") })
        val startCapital = if (source == "BACKTEST") testCapital else capital()
        val p = Perf(list, startCapital, if (source == "RÉEL") periodStart() else "")

        if (source != "RÉEL") {
            cardText(card(), "Backtest reçus : ${received.size}, dont ${closedTests.size} fermé(s). " +
                "Seuls les trades fermés sont comptés. " +
                (if (closedTests.isEmpty()) "Dans Backtest FX : ferme la position, touche « Journal », puis « AJOUTER » ici. " else "") +
                (if (closedTests.size > tests.size) "${closedTests.size - tests.size} trade(s) sur paires sans USD non comptés dans les montants. " else "") +
                (if (source == "ENSEMBLE") "Attention : les montants mélangent réel et simulé." else "Montants simulés."), 12f, cyan)
        }
        if (source == "RÉEL" && closedTests.isNotEmpty() && p.count == 0) {
            addText("Aucun trade réel ici. Tes backtests sont sous le bouton BACKTEST.", 12f, orange)
        }
        if (source == "RÉEL" && capital() <= 0) {
            addText("Saisis ton capital initial (Menu, Paramètres) pour le drawdown en %.", 12f, orange)
        }
        if (p.count in 1..29) addText("Échantillon insuffisant : ${p.count} trade(s) sur 30.", 11f, orange)

        kpiRow(Triple("P&L NET", "${signed(p.net)}\n${percentOfCapital(p.net)}", tone(p.net)),
            Triple("TRADES", p.count.toString(), white))
        kpiRow(Triple("GAIN MOYEN", signed(p.averageWin), green),
            Triple("PERTE MOYENNE", signed(p.averageLoss), red))
        kpiRow(Triple("PROFIT FACTOR", number(p.profitFactor), purple),
            Triple("P&L MOYEN / TRADE", signed(p.average), tone(p.average)))
        kpiRow(Triple("RR RÉALISÉ", number(p.realisedRr, "1 : %.2f"), cyan),
            Triple("RR PRÉVU", number(p.plannedRr, "1 : %.2f"), cyan))
        kpiRow(Triple("R MOYEN", number(p.averageR, "%+.2f R"), tone(p.averageR)),
            Triple(if (source == "RÉEL") "SOLDE" else "SOLDE SIMULÉ",
                if (source == "BACKTEST" && testCapital <= 0) "—" else money(p.equity.last()), gold))
        kpiRow(Triple("DRAWDOWN MAX", "${money(p.maxDrawdown)}\n${number(p.maxDrawdownPercent, "%.2f %%")}", red),
            Triple("DRAWDOWN ACTUEL", money(p.currentDrawdown), if (p.currentDrawdown > 0) orange else white))

        val ring = card()
        cardTitle(ring, "WIN RATE", 13f)
        ring.addView(DonutView(this, p.winCount, p.lossCount, p.evenCount, white),
            LinearLayout.LayoutParams(-1, dp(160)))
        cardText(ring, "${p.winCount} gagnant(s) • ${p.lossCount} perdant(s) • ${p.evenCount} neutre(s)", 12f)

        val first = day(p.days.firstOrNull()?.first ?: "")
        val last = day(p.days.lastOrNull()?.first ?: "")
        chartCard("P&L CUMULÉ PAR JOUR",
            LineChartView(this, p.days.runningFold(0.0) { sum, d -> sum + d.second }, cyan, first, last))
        chartCard("COURBE D'ÉQUITÉ", LineChartView(this, p.equity, gold, first, last))
        chartCard("DRAWDOWN", LineChartView(this, p.drawdown, red, first, last), 150)
        chartCard("PROFITS / PERTES PAR MOIS",
            BarChartView(this, p.months.takeLast(6).map { "${it.first.substring(5)}/${it.first.substring(2, 4)}" to it.second }))

        val more = card()
        cardTitle(more, "RÉGULARITÉ", 13f)
        val best = p.days.maxByOrNull { it.second }
        val worst = p.days.minByOrNull { it.second }
        line(more, "Meilleur jour", if (best == null) "—" else "${day(best.first)}  ${signed(best.second)}", tone(best?.second))
        line(more, "Pire jour", if (worst == null) "—" else "${day(worst.first)}  ${signed(worst.second)}", tone(worst?.second))
        line(more, "Série de gains la plus longue", p.bestWinStreak.toString(), green)
        line(more, "Série de pertes la plus longue", p.bestLossStreak.toString(), red)
        val progress = if (targetAmount > 0) (totalPnl() / targetAmount * 100).coerceIn(0.0, 100.0) else 0.0
        if (source == "RÉEL") line(more, "Objectif ${money(targetAmount)}", "%.4f %%".format(progress), gold)
    }

    private fun clockTime(zone: String): String {
        return try {
            SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                .apply {
                    timeZone = TimeZone.getTimeZone(zone)
                }
                .format(Date())
        } catch (_: Exception) {
            "--:--"
        }
    }

    // ---------------------------------------------------------
    // CALENDRIER MENSUEL
    // ---------------------------------------------------------

    private fun showCalendar(
        selectedMonth: Calendar = newMadagascarCalendar(),
        selectedDate: String = today()
    ) {
        val month = selectedMonth.clone() as Calendar
        month.timeZone = madagascarTimeZone
        month.set(Calendar.DAY_OF_MONTH, 1)

        refresh("Calendrier")

        val monthName = SimpleDateFormat(
            "MMMM yyyy",
            Locale.FRENCH
        ).apply {
            timeZone = madagascarTimeZone
        }.format(month.time).uppercase(Locale.FRENCH)

        val topCard = card()
        cardTitle(topCard, "CALENDRIER DE TRADING", 15f)

        val monthRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val previous = Button(this).apply {
            text = "‹"
            textSize = 22f
            setTextColor(gold)
            setBackgroundColor(panelLight)
            setOnClickListener {
                val next = month.clone() as Calendar
                next.add(Calendar.MONTH, -1)
                showCalendar(next, selectedDate)
            }
        }

        val monthTitle = TextView(this).apply {
            text = monthName
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(white)
            setTypeface(null, Typeface.BOLD)
        }

        val next = Button(this).apply {
            text = "›"
            textSize = 22f
            setTextColor(gold)
            setBackgroundColor(panelLight)
            setOnClickListener {
                val nextMonth = month.clone() as Calendar
                nextMonth.add(Calendar.MONTH, 1)
                showCalendar(nextMonth, selectedDate)
            }
        }

        monthRow.addView(previous, LinearLayout.LayoutParams(dp(52), dp(48)))
        monthRow.addView(monthTitle, LinearLayout.LayoutParams(0, dp(48), 1f))
        monthRow.addView(next, LinearLayout.LayoutParams(dp(52), dp(48)))
        topCard.addView(monthRow)

        val monthTrades = mutableListOf<JSONObject>()
        for (i in 0 until trades.length()) {
            val trade = trades.optJSONObject(i) ?: continue
            val tradeDate = trade.optString("date")
            if (tradeDate.startsWith(
                    SimpleDateFormat("yyyy-MM", Locale.US)
                        .apply { timeZone = madagascarTimeZone }
                        .format(month.time)
                )
            ) {
                monthTrades.add(trade)
            }
        }

        val monthPnl = monthTrades.sumOf { it.optDouble("pnl", 0.0) }
        line(topCard, "Trades du mois", monthTrades.size.toString())
        line(
            topCard,
            "P&L du mois",
            money(monthPnl),
            if (monthPnl > 0) green else if (monthPnl < 0) red else muted
        )

        val monthStats = Perf(monthTrades.sortedBy { it.optString("date") }, 0.0, "")
        line(topCard, "Win rate du mois", number(monthStats.winRate, "%.1f %%"), cyan)
        val bestDay = monthStats.days.maxByOrNull { it.second }
        val worstDay = monthStats.days.minByOrNull { it.second }
        line(topCard, "Meilleur jour", signed(bestDay?.second), tone(bestDay?.second))
        line(topCard, "Pire jour", signed(worstDay?.second), tone(worstDay?.second))

        val weeksCard = card()
        cardTitle(weeksCard, "RÉSUMÉ HEBDOMADAIRE", 14f)
        monthTrades.groupBy { parseDate(it.optString("date")).get(Calendar.WEEK_OF_YEAR) }
            .entries.sortedBy { e -> e.value.minOf { it.optString("date") } }
            .forEach { (week, list) ->
                val total = list.sumOf { it.optDouble("pnl", 0.0) }
                line(weeksCard, "Semaine $week • ${list.size} trade(s)", signed(total), tone(total))
            }
        if (monthTrades.isEmpty()) cardText(weeksCard, "Aucun trade ce mois.")

        val calendarCard = card()
        cardTitle(calendarCard, "RÉSULTATS PAR JOUR", 14f)

        val grid = GridLayout(this).apply {
            columnCount = 8
            rowCount = 7
            useDefaultMargins = false
        }

        val headers = listOf("SEM", "LUN", "MAR", "MER", "JEU", "VEN", "SAM", "DIM")

        headers.forEachIndexed { index, label ->
            val tv = TextView(this).apply {
                text = label
                textSize = 9f
                gravity = Gravity.CENTER
                setTextColor(if (index == 0) gold else cyan)
                setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(5), 0, dp(5))
            }
            val params = GridLayout.LayoutParams(
                GridLayout.spec(0),
                GridLayout.spec(index, 1f)
            ).apply {
                width = 0
                height = dp(32)
                setMargins(dp(1), dp(1), dp(1), dp(1))
            }
            grid.addView(tv, params)
        }

        val firstDay = month.clone() as Calendar
        val dayOfWeek = firstDay.get(Calendar.DAY_OF_WEEK)
        val offset = (dayOfWeek + 5) % 7
        firstDay.add(Calendar.DAY_OF_MONTH, -offset)

        val monthKey = SimpleDateFormat("yyyy-MM", Locale.US)
            .apply { timeZone = madagascarTimeZone }
            .format(month.time)

        for (week in 0 until 6) {
            val weekStart = firstDay.clone() as Calendar
            weekStart.add(Calendar.DAY_OF_MONTH, week * 7)

            val weekEnd = weekStart.clone() as Calendar
            weekEnd.add(Calendar.DAY_OF_MONTH, 6)

            val weekPnl = tradesInRange(
                formatDate(weekStart),
                formatDate(weekEnd)
            ).sumOf { it.optDouble("pnl", 0.0) }

            val weekCount = tradesInRange(
                formatDate(weekStart),
                formatDate(weekEnd)
            ).size

            val weekLabel = TextView(this).apply {
                text = "S${weekStart.get(Calendar.WEEK_OF_YEAR)}"
                textSize = 9f
                gravity = Gravity.CENTER
                setTextColor(gold)
                setTypeface(null, Typeface.BOLD)
            }

            val weekParams = GridLayout.LayoutParams(
                GridLayout.spec(week + 1),
                GridLayout.spec(0, 1f)
            ).apply {
                width = 0
                height = dp(66)
                setMargins(dp(1), dp(1), dp(1), dp(1))
            }
            grid.addView(weekLabel, weekParams)

            for (dayIndex in 0 until 7) {
                val dayCal = weekStart.clone() as Calendar
                dayCal.add(Calendar.DAY_OF_MONTH, dayIndex)

                val dateText = formatDate(dayCal)
                val dayNumber = dayCal.get(Calendar.DAY_OF_MONTH)
                val sameMonth = dateText.startsWith(monthKey)
                val dayPnl = dailyPnlOnDate(dateText)
                val dayCount = tradesOnDate(dateText).size
                val isToday = dateText == today()
                val isSelected = dateText == selectedDate

                val dayButton = TextView(this).apply {
                    text = buildString {
                        append(dayNumber)
                        if (dayCount > 0) {
                            append("\n")
                            append(if (dayPnl > 0) "+" else "")
                            append(String.format(Locale.US, "%.0f", dayPnl))
                            append("\n")
                            append(dayCount)
                            append(" T")
                        }
                    }
                    textSize = if (dayCount > 0) 9f else 12f
                    gravity = Gravity.CENTER
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(
                        when {
                            !sameMonth -> if (lightTheme) Color.rgb(160, 170, 185) else Color.rgb(85, 96, 112)
                            dayPnl > 0 -> green
                            dayPnl < 0 -> red
                            else -> white
                        }
                    )

                    background = GradientDrawable().apply {
                        setColor(
                            when {
                                dayPnl > 0 -> if (lightTheme) Color.rgb(218, 244, 232) else Color.rgb(13, 48, 43)
                                dayPnl < 0 -> if (lightTheme) Color.rgb(252, 225, 229) else Color.rgb(55, 25, 37)
                                else -> panelLight
                            }
                        )
                        cornerRadius = dp(7).toFloat()
                        setStroke(
                            dp(if (isToday || isSelected) 2 else 1),
                            when {
                                isSelected -> cyan
                                isToday -> gold
                                else -> border
                            }
                        )
                    }

                    setOnClickListener {
                        showDayDetails(dateText)
                    }
                }

                val dayParams = GridLayout.LayoutParams(
                    GridLayout.spec(week + 1),
                    GridLayout.spec(dayIndex + 1, 1f)
                ).apply {
                    width = 0
                    height = dp(66)
                    setMargins(dp(1), dp(1), dp(1), dp(1))
                }

                grid.addView(dayButton, dayParams)
            }
        }

        calendarCard.addView(
            grid,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val legend = card()
        cardTitle(legend, "LÉGENDE", 13f)
        line(legend, "Journée gagnante", "VERT", green)
        line(legend, "Journée perdante", "ROUGE", red)
        line(legend, "Aujourd'hui", "CONTOUR OR", gold)
        line(legend, "Jour sélectionné", "CONTOUR BLEU", cyan)
        line(legend, "T = nombre de trades", "P&L = résultat", white)

        val actions = card()
        cardTitle(actions, "ACTIONS RAPIDES", 14f)
        makeButton(actions, "AJOUTER UN TRADE AUJOURD'HUI") {
            showTradeForm(today(), true)
        }
        makeButton(actions, "RETOUR À L'ACCUEIL") {
            showHome()
        }
    }

    private fun tradesInRange(
        startDate: String,
        endDate: String
    ): List<JSONObject> {
        val result = mutableListOf<JSONObject>()
        for (i in 0 until trades.length()) {
            val trade = trades.optJSONObject(i) ?: continue
            val date = trade.optString("date")
            if (date >= startDate && date <= endDate) {
                result.add(trade)
            }
        }
        return result
    }

    // ---------------------------------------------------------
    // FORMULAIRE DE TRADE
    // ---------------------------------------------------------

    private fun showTradeForm(
        dateValue: String = today(),
        returnToCalendar: Boolean = false
    ) {
        refresh("Trade")
        selectedTradeDate = dateValue

        if (tradesOnDate(dateValue).size >= maxTradesPerDay) {
            val locked = card()
            cardTitle(locked, "SAISIE VERROUILLÉE", 15f)
            cardText(locked, "Limite de $maxTradesPerDay trades atteinte le $dateValue. " +
                "Aucun nouveau trade pour ce jour.", 13f, orange)
            makeButton(locked, "VOIR LA JOURNÉE") { showDayDetails(dateValue) }
            return
        }

        val c = card()
        cardTitle(c, "ENREGISTRER UN TRADE", 15f)
        if (dailyLossReached(dateValue)) {
            cardText(c, "⚠ Limite de perte journalière atteinte : arrête de trader.", 13f, orange, true)
        }

        cardText(c, "PAIRE (devises majeures et or)", 12f, cyan)
        val pairs = listOf("XAUUSD", "EURUSD", "GBPUSD", "USDJPY", "USDCHF", "AUDUSD", "USDCAD", "NZDUSD")
        val pairSpinner = Spinner(this)
        pairSpinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, pairs + "AUTRE…"
        )
        c.addView(pairSpinner)
        val asset = input(c, "AUTRE ACTIF", pairs[0])
        val assetLabel = c.getChildAt(c.indexOfChild(asset) - 1)
        assetLabel.visibility = View.GONE
        asset.visibility = View.GONE
        pairSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val other = position == pairs.size
                assetLabel.visibility = if (other) View.VISIBLE else View.GONE
                asset.visibility = if (other) View.VISIBLE else View.GONE
                if (!other) asset.setText(pairs[position])
                else if (asset.text.toString() in pairs) asset.setText("")
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val direction = Spinner(this)
        direction.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("BUY", "SELL")
        )
        c.addView(direction)

        val date = input(c, "DATE (AAAA-MM-JJ)", selectedTradeDate)
        val time = input(c, "HEURE D'ENTRÉE (HH:MM, Madagascar)", clockTime("Indian/Antananarivo").take(5))
        val nobodyInfo = cardText(c, "", 13f, muted, true)
        val preview = {
            val at = Nobody.localMillis(date.text.toString().trim(), time.text.toString().trim())
            showPreview(nobodyInfo, asset.text.toString(), direction.selectedItem?.toString() ?: "BUY", at)
        }
        listOf(asset, date, time).forEach { field ->
            field.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) { preview() }
            })
        }
        direction.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) { preview() }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        preview()
        val entry = input(c, "PRIX D'ENTRÉE", "", true)
        val stop = input(c, "STOP LOSS", "", true)
        val target = input(c, "TAKE PROFIT", "", true)
        val rrInfo = cardText(c, "RR prévu : —", 14f, cyan, true)
        listOf(entry, stop, target).forEach { field ->
            field.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val e = entry.text.toString().toDoubleOrNull()
                    val sl = stop.text.toString().toDoubleOrNull()
                    val tp = target.text.toString().toDoubleOrNull()
                    rrInfo.text = if (e == null || sl == null || tp == null || e == sl) "RR prévu : —"
                        else "RR prévu : 1 : %.2f".format(abs(tp - e) / abs(e - sl))
                }
            })
        }
        val lot = input(c, "TAILLE DU LOT", "", true)
        val risk = input(c, "RISQUE EN %", "1", true)
        val exit = input(c, "PRIX DE SORTIE (facultatif)", "", true)
        val outcome = resultSpinner(c)
        val pnl = input(c, "MONTANT DU GAIN OU DE LA PERTE (sans signe)", "", true)
        val mae = input(c, "MAE", "0", true)
        val mfe = input(c, "MFE", "0", true)
        val strategy = input(c, "STRATÉGIE", "")
        val session = input(c, "SESSION", "Londres")
        val emotion = input(c, "ÉMOTION", "Calme")
        val plan = input(c, "PLAN RESPECTÉ ?", "Oui")
        val error = input(c, "ERREUR ÉVENTUELLE", "")
        val notes = input(c, "NOTES", "")

        pendingPhoto = ""
        photoButton = null
        val photo = Button(this).apply {
            text = "AJOUTER UNE PHOTO"
            setTextColor(white)
            setBackgroundColor(panelLight)
            setOnClickListener { choosePhoto(-1L) }
        }
        photoButton = photo
        c.addView(photo, LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) })

        makeButton(c, "ENREGISTRER LE TRADE") {
            val choice = outcome.selectedItem.toString()
            if (choice == "CHOISIR…") {
                message("Résultat manquant", "Choisis Gain, Perte ou Neutre.")
                return@makeButton
            }
            val typed = if (choice == "NEUTRE") 0.0
                else pnl.text.toString().replace(',', '.').toDoubleOrNull()
            val pnlValue = typed?.let { signedResult(choice, it) }
            val entryValue = entry.text.toString().toDoubleOrNull()
            val stopValue = stop.text.toString().toDoubleOrNull()
            val targetValue = target.text.toString().toDoubleOrNull()
            val dateText = date.text.toString().trim()

            val validDate = try {
                val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                    isLenient = false
                    timeZone = madagascarTimeZone
                }
                format.parse(dateText) != null
            } catch (_: Exception) {
                false
            }

            if (asset.text.isBlank() || pnlValue == null ||
                entryValue == null || stopValue == null ||
                targetValue == null || !validDate
            ) {
                message(
                    "Informations incorrectes",
                    "Vérifie l'actif, la date, l'entrée, le stop, l'objectif et le P&L."
                )
                return@makeButton
            }

            val timeText = time.text.toString().trim()
            val at = Nobody.localMillis(dateText, timeText)
            if (at == null) {
                message("Heure incorrecte", "Utilise le format HH:MM, par exemple 09:30.")
                return@makeButton
            }
            if (tradesOnDate(dateText).size >= maxTradesPerDay) {
                message("Saisie verrouillée", "Limite de $maxTradesPerDay trades atteinte le $dateText.")
                return@makeButton
            }
            val analysis = Nobody.find(analyses, asset.text.toString(), at)
            val riskPercent = risk.text.toString().toDoubleOrNull() ?: 0.0

            val obj = JSONObject().apply {
                put("time", timeText)
                put("riskMoney", max(0.0, currentBalance() * riskPercent / 100.0))
                put("alignment", Nobody.alignment(direction.selectedItem.toString(), analysis))
                if (analysis != null) put("nobody", JSONObject(analysis.toString()))
                put("id", System.currentTimeMillis())
                put("asset", asset.text.toString().uppercase(Locale.US))
                put("direction", direction.selectedItem.toString())
                put("date", dateText)
                put("entry", entryValue)
                put("stop", stopValue)
                put("target", targetValue)
                put("lot", lot.text.toString().toDoubleOrNull() ?: 0.0)
                put("risk", risk.text.toString().toDoubleOrNull() ?: 0.0)
                put("exit", exit.text.toString().toDoubleOrNull() ?: 0.0)
                put("pnl", pnlValue)
                put("rMultiple", 0.0)
                put("mae", mae.text.toString().toDoubleOrNull() ?: 0.0)
                put("mfe", mfe.text.toString().toDoubleOrNull() ?: 0.0)
                put("strategy", strategy.text.toString())
                put("session", session.text.toString())
                put("emotion", emotion.text.toString())
                put("plan", plan.text.toString())
                put("error", error.text.toString())
                put("notes", notes.text.toString())
                put("photo", pendingPhoto)
                put("created", System.currentTimeMillis())
            }

            trades.put(obj)
            saveTrades()

            message("Coach : trade enregistré", Coach.review(obj).joinToString("\n\n"))

            if (returnToCalendar) {
                showDayDetails(dateText)
            } else {
                showJournal()
            }
        }
    }

    // ---------------------------------------------------------
    // JOURNAL
    // ---------------------------------------------------------

    private fun showJournal() {
        refresh("Journal")

        val c = card()
        cardTitle(c, "HISTORIQUE DES TRADES", 15f)
        line(c, "Trades enregistrés", trades.length().toString())
        line(
            c,
            "P&L total",
            money(totalPnl()),
            if (totalPnl() >= 0) green else red
        )

        if (trades.length() == 0) {
            addText("Aucun trade enregistré pour le moment.", 13f, muted)
            makeButton(c, "AJOUTER UN TRADE") { showTradeForm() }
            return
        }

        val filters = card()
        cardTitle(filters, "FILTRES", 13f)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("TOUS", "GAINS", "PERTES", "NEUTRES").forEach { name ->
            val b = Button(this).apply {
                text = name
                textSize = 10f
                setTextColor(if (name == resultFilter) Color.WHITE else white)
                setBackgroundColor(if (name == resultFilter) gold else panelLight)
                setOnClickListener {
                    resultFilter = name
                    showJournal()
                }
            }
            row.addView(b, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        filters.addView(row)
        val search = input(filters, "ACTIF (vide = tous)", assetFilter)
        makeButton(filters, "FILTRER PAR ACTIF") {
            assetFilter = search.text.toString().trim()
            showJournal()
        }
        makeButton(filters, "EXPORTER EN CSV (tous les trades)") {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/csv")
                .putExtra(Intent.EXTRA_TITLE, "leonidas-${today()}.csv")
            awaitingResult = true
            startActivityForResult(intent, createCsv)
        }

        for (i in trades.length() - 1 downTo 0) {
            val obj = trades.optJSONObject(i) ?: continue
            if (resultFilter != "TOUS" && resultOf(obj) != resultFilter) continue
            if (!obj.optString("asset").contains(assetFilter, ignoreCase = true)) continue
            val tradeCard = card()
            val pnl = obj.optDouble("pnl", 0.0)

            cardTitle(tradeCard, "${obj.optString("asset")} — ${obj.optString("direction")}", 15f)

            line(tradeCard, "Date", obj.optString("date"))
            line(tradeCard, "P&L", money(pnl), if (pnl >= 0) green else red)
            line(tradeCard, "P&L en % du capital", percentOfCapital(pnl), tone(pnl))
            line(tradeCard, "Session", obj.optString("session"))
            line(tradeCard, "Prix d'entrée", obj.optDouble("entry", 0.0).toString())
            line(tradeCard, "Stop Loss", obj.optDouble("stop", 0.0).toString())
            line(tradeCard, "Take Profit", obj.optDouble("target", 0.0).toString())
            line(tradeCard, "Lot", obj.optDouble("lot", 0.0).toString())
            line(tradeCard, "Risque", "${obj.optDouble("risk", 0.0)} %")
            line(tradeCard, "MAE", obj.optDouble("mae", 0.0).toString())
            line(tradeCard, "MFE", obj.optDouble("mfe", 0.0).toString())
            line(tradeCard, "Émotion", obj.optString("emotion"))
            line(tradeCard, "Plan respecté", obj.optString("plan"))
            if (obj.optDouble("exit", 0.0) != 0.0) {
                line(tradeCard, "Prix de sortie", obj.optDouble("exit").toString())
            }
            line(tradeCard, "Multiple R", rText(listOf(obj)).substringBefore(" ("))
            line(tradeCard, "NOBODY", obj.optString("alignment", "SANS ANALYSE"))
            obj.optJSONObject("nobody")?.let {
                cardText(tradeCard, "${it.optString("biais")} ${Nobody.stars(it)} ${it.optString("resume")}")
            }

            val notes = obj.optString("notes")
            if (notes.isNotBlank()) {
                cardText(tradeCard, "Notes : $notes")
            }

            makeButton(tradeCard, "SUPPRIMER CE TRADE", red) {
                AlertDialog.Builder(this)
                    .setTitle("Supprimer le trade ?")
                    .setMessage("Cette action est définitive.")
                    .setNegativeButton("ANNULER", null)
                    .setPositiveButton("SUPPRIMER") { _, _ ->
                        val newArray = JSONArray()
                        for (j in 0 until trades.length()) {
                            if (j != i) {
                                newArray.put(trades.getJSONObject(j))
                            }
                        }
                        trades = newArray
                        saveTrades()
                        showJournal()
                    }
                    .show()
            }

            showPhoto(tradeCard, obj.optString("photo"))
            makeButton(tradeCard, "AJOUTER / CHANGER LA PHOTO") { choosePhoto(obj.optLong("id")) }
            makeButton(tradeCard, "CORRIGER LE RÉSULTAT") { editResult(obj) }

            makeButton(tradeCard, "VOIR DANS LE CALENDRIER") {
                showDayDetails(obj.optString("date"))
            }
        }
    }

    // ---------------------------------------------------------
    // DÉTAIL D'UNE JOURNÉE
    // ---------------------------------------------------------

    private fun showDayDetails(date: String) {
        refresh("Détail du jour")

        val dayTrades = tradesOnDate(date)
        val dailyPnl = dailyPnlOnDate(date)

        val summary = card()
        cardTitle(summary, "RÉSULTATS DE LA JOURNÉE", 15f)

        line(summary, "Date", date)
        line(summary, "Nombre de trades", dayTrades.size.toString())
        line(
            summary,
            "P&L net",
            money(dailyPnl),
            if (dailyPnl > 0) green else if (dailyPnl < 0) red else muted
        )

        if (dayTrades.isEmpty()) {
            addText("Aucun trade enregistré pour cette journée.", 13f, muted)
        }

        dayTrades.forEach { trade ->
            val tradeCard = card()
            val pnl = trade.optDouble("pnl", 0.0)

            val status = when {
                pnl > 0 -> "TP"
                pnl < 0 -> "SL"
                else -> "BE"
            }

            val statusColor = when {
                pnl > 0 -> green
                pnl < 0 -> red
                else -> muted
            }

            cardTitle(tradeCard, "${trade.optString("asset")} — ${trade.optString("direction")}", 15f)

            line(tradeCard, "Résultat indicatif", status, statusColor)
            line(tradeCard, "P&L", money(pnl), statusColor)
            line(tradeCard, "Prix d'entrée", trade.optDouble("entry", 0.0).toString())
            line(tradeCard, "Stop Loss", trade.optDouble("stop", 0.0).toString())
            line(tradeCard, "Take Profit", trade.optDouble("target", 0.0).toString())
            line(tradeCard, "Lot", trade.optDouble("lot", 0.0).toString())
            line(tradeCard, "Session", trade.optString("session"))

            makeButton(tradeCard, "SUPPRIMER CE TRADE", red) {
                AlertDialog.Builder(this)
                    .setTitle("Supprimer ce trade ?")
                    .setMessage("Cette action est définitive.")
                    .setNegativeButton("ANNULER", null)
                    .setPositiveButton("SUPPRIMER") { _, _ ->
                        val newArray = JSONArray()

                        for (i in 0 until trades.length()) {
                            val item = trades.optJSONObject(i) ?: continue
                            if (item.optLong("id") != trade.optLong("id")) {
                                newArray.put(item)
                            }
                        }

                        trades = newArray
                        saveTrades()
                        showDayDetails(date)
                    }
                    .show()
            }
        }

        makeButton(summary, "+ AJOUTER UN TRADE À CETTE DATE") {
            showTradeForm(date, true)
        }

        makeButton(summary, "RETOUR AU CALENDRIER") {
            showCalendar(parseDate(date), date)
        }
    }

    // ---------------------------------------------------------
    // STATISTIQUES
    // ---------------------------------------------------------

    private fun showStats() {
        refresh("Statistiques")

        val c = card()
        cardTitle(c, "PERFORMANCE GLOBALE", 15f)

        line(c, "Total trades", trades.length().toString())
        line(c, "Trades gagnants", winCount().toString(), green)
        line(c, "Trades perdants", lossCount().toString(), red)
        line(c, "Taux de réussite", "%.2f %%".format(winRate()))
        line(c, "Profit brut", money(grossProfit()), green)
        line(c, "Perte brute", money(grossLoss()), red)
        line(
            c,
            "P&L net",
            money(totalPnl()),
            if (totalPnl() >= 0) green else red
        )
        line(c, "Profit factor", factorText(orderedTrades()), purple)
        line(c, "Gain moyen", money(averageWin()), green)
        line(c, "Perte moyenne", money(averageLoss()), red)
        line(
            c,
            "P&L moyen / trade",
            money(if (trades.length() > 0) totalPnl() / trades.length() else 0.0)
        )
        line(c, "Drawdown maximum", "%.2f %%".format(maxDrawdown()), red)
        line(c, "MAE moyen", money(averageField("mae")))
        line(c, "MFE moyen", money(averageField("mfe")))

        showCombined()

        val nobody = card()
        cardTitle(nobody, "IMPACT DES ANALYSES NOBODY", 15f)
        listOf("ALIGNÉ", "CONTRAIRE", "WAIT", "SANS ANALYSE").forEach { group ->
            val list = orderedTrades().filter { it.optString("alignment", "SANS ANALYSE") == group }
            cardText(nobody, "$group — ${list.size} trade(s)", 13f, gold, true)
            if (list.isNotEmpty()) {
                val net = list.sumOf { it.optDouble("pnl", 0.0) }
                line(nobody, "Réussite",
                    "%.1f %%".format(list.count { it.optDouble("pnl", 0.0) > 0 } * 100.0 / list.size))
                line(nobody, "P&L net", money(net), if (net >= 0) green else red)
                line(nobody, "Profit factor", factorText(list))
                line(nobody, "R moyen (trades)", rText(list))
                if (list.size < 30) cardText(nobody, "Échantillon insuffisant (moins de 30 trades).", 11f, orange)
            }
        }

        val advice = card()
        cardTitle(advice, "CONSEIL DE DISCIPLINE", 15f)

        addText(
            when {
                trades.length() == 0 ->
                    "Commence par enregistrer tes trades. La discipline commence par le suivi."
                winRate() >= 60 ->
                    "Bon taux de réussite. Vérifie aussi ton ratio gain/perte et la stabilité de tes résultats."
                winRate() >= 45 ->
                    "Analyse les trades perdants et identifie les erreurs répétées."
                else ->
                    "Réduis le risque, respecte ton plan et évite les trades impulsifs."
            },
            13f,
            white
        )
    }

    // ---------------------------------------------------------
    // MENU
    // ---------------------------------------------------------

    private fun showMenu() {
        refresh("Menu")

        val c = card()
        cardTitle(c, "ESPACE DE TRAVAIL", 15f)

        makeButton(c, "CALCULATEUR DE RISQUE") { showRiskCalculator() }
        makeButton(c, "CALCULATEUR DE LOTS") { showLotCalculator() }
        makeButton(c, "BACKTEST (TRADES REÇUS)") { showBacktest() }
        makeButton(c, "ANALYSES NOBODY") { showNobody() }
        makeButton(c, "ASSISTANT DE TRADING") { showAssistant() }
        makeButton(c, "COACH IA") { showCoach() }
        makeButton(c, "DÉPÔTS ET RETRAITS") { showDeposits() }
        makeButton(c, "LEXIQUE DES TERMES") { showGlossary() }
        makeButton(c, if (lightTheme) "PASSER AU THÈME SOMBRE" else "PASSER AU THÈME CLAIR") {
            prefs.edit().putString("theme", if (lightTheme) "dark" else "light").commit()
            recreate()
        }
        makeButton(c, "CODE PIN") { showPinSettings() }
        makeButton(c, "SAUVEGARDE ET RESTAURATION") { showBackup() }
        makeButton(c, "STATISTIQUES") { showStats() }
        makeButton(c, "OBJECTIFS FINANCIERS") { showObjectives() }
        makeButton(c, "PARAMÈTRES") { showSettings() }
        makeButton(c, "ACCUEIL") { showHome() }

        val info = card()
        cardTitle(info, "NEXUS TERMINAL", 15f)
        addText("LEONIDAS SPARTAN GOLD", 13f, gold, true)
        addText("Trading journal professionnel", 12f, muted)
        addText("Mode de stockage : local hors ligne", 12f, muted)
        addText("Fuseau horaire : Madagascar UTC+3", 12f, muted)
    }

    // ---------------------------------------------------------
    // CALCULATEUR DE RISQUE
    // ---------------------------------------------------------

    private fun showRiskCalculator() {
        refresh("Calculateur de risque")

        val c = card()
        cardTitle(c, "CALCUL DU RISQUE", 15f)

        val capital = input(
            c,
            "CAPITAL DISPONIBLE",
            currentBalance().toString(),
            true
        )
        val risk = input(c, "RISQUE EN %", "1", true)
        val entry = input(c, "PRIX D'ENTRÉE", "", true)
        val stop = input(c, "STOP LOSS", "", true)

        val result = addText("Résultat : en attente", 14f, gold, true)

        makeButton(c, "CALCULER") {
            val cap = capital.text.toString().toDoubleOrNull()
            val r = risk.text.toString().toDoubleOrNull()
            val e = entry.text.toString().toDoubleOrNull()
            val s = stop.text.toString().toDoubleOrNull()

            if (cap == null || r == null || e == null || s == null ||
                cap <= 0 || r <= 0 || abs(e - s) <= 0
            ) {
                message("Erreur", "Vérifie les valeurs saisies.")
                return@makeButton
            }

            val riskAmount = cap * r / 100.0

            result.text =
                "Montant risqué : ${money(riskAmount)}\n" +
                "Distance du stop : ${abs(e - s)}\n" +
                "Risque : $r %\n\n" +
                "Attention : ce calcul ne détermine pas la taille exacte du lot."
        }
    }

    // ---------------------------------------------------------
    // CALCULATEUR DE LOTS
    // ---------------------------------------------------------

    private fun showLotCalculator() {
        refresh("Calculateur de lots")

        val c = card()
        cardTitle(c, "CALCULATEUR DE LOTS", 15f)
        cardText(c, "ESTIMATION — VÉRIFIE LA VALEUR DU POINT", 11f)

        val capital = input(
            c,
            "CAPITAL DISPONIBLE",
            currentBalance().toString(),
            true
        )
        val risk = input(c, "RISQUE EN %", "1", true)
        val stop = input(c, "DISTANCE DU STOP EN POINTS", "", true)
        val pointValue = input(
            c,
            "VALEUR D'UN POINT POUR 1 LOT",
            "1",
            true
        )

        val result = addText("Résultat : en attente", 14f, gold, true)

        makeButton(c, "CALCULER LE LOT") {
            val cap = capital.text.toString().toDoubleOrNull()
            val r = risk.text.toString().toDoubleOrNull()
            val distance = stop.text.toString().toDoubleOrNull()
            val value = pointValue.text.toString().toDoubleOrNull()

            if (cap == null || r == null || distance == null ||
                value == null || cap <= 0 || r <= 0 ||
                distance <= 0 || value <= 0
            ) {
                message("Erreur", "Vérifie les valeurs.")
                return@makeButton
            }

            val riskAmount = cap * r / 100.0
            val lots = riskAmount / (distance * value)

            result.text =
                "Capital : ${money(cap)}\n" +
                "Risque : ${money(riskAmount)}\n" +
                "Distance stop : $distance points\n" +
                "Lot estimé : %.4f".format(lots) +
                "\n\nVérifie la valeur du point et les spécifications du contrat auprès de ton broker."
        }
    }

    // ---------------------------------------------------------
    // OBJECTIFS FINANCIERS
    // ---------------------------------------------------------

    private fun showObjectives() {
        refresh("Objectifs")

        val c = card()
        cardTitle(c, "OBJECTIF FINANCIER", 15f)

        line(c, "Objectif", money(targetAmount))
        line(c, "Capital initial", money(initialCapital))
        line(c, "Solde actuel", money(currentBalance()))
        line(c, "P&L accumulé", money(totalPnl()))

        val remaining = targetAmount - totalPnl()

        line(
            c,
            "Montant restant",
            money(remaining),
            if (remaining > 0) gold else green
        )

        val progress = if (targetAmount > 0) {
            (totalPnl() / targetAmount * 100).coerceIn(0.0, 100.0)
        } else 0.0

        line(c, "Progression", "%.4f %%".format(progress))

        addText(
            "Objectif de référence : 1 000 000 USD. Les résultats affichés dépendent des trades que tu enregistres.",
            12f,
            muted
        )
    }

    // ---------------------------------------------------------
    // PARAMÈTRES ET CAPITAL INITIAL
    // ---------------------------------------------------------

    private fun showSettings() {
        refresh("Paramètres")

        val c = card()
        cardTitle(c, "CONFIGURATION DU COMPTE", 15f)

        val name = input(c, "NOM DU TRADER", firstName)
        val capital = input(
            c,
            "CAPITAL INITIAL",
            initialCapital.toString(),
            true
        )
        val target = input(
            c,
            "OBJECTIF FINANCIER",
            targetAmount.toString(),
            true
        )
        val dailyRisk = input(
            c,
            "LIMITE DE RISQUE JOURNALIÈRE (%)",
            dailyRiskLimit.toString(),
            true
        )
        val maxTrades = input(
            c,
            "NOMBRE MAXIMUM DE TRADES / JOUR (4 AU PLUS)",
            maxTradesPerDay.toString(),
            true
        )

        val window = input(c, "ALERTE ANNONCE (MINUTES AVANT/APRÈS)", newsWindow.toString(), true)

        val currencySpinner = Spinner(this)
        currencySpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("USD", "EUR", "MGA")
        )

        currencySpinner.setSelection(
            listOf("USD", "EUR", "MGA").indexOf(currency).coerceAtLeast(0)
        )

        c.addView(currencySpinner)

        makeButton(c, "SAUVEGARDER LES PARAMÈTRES") {
            val cap = capital.text.toString().toDoubleOrNull()
            val obj = target.text.toString().toDoubleOrNull()
            val risk = dailyRisk.text.toString().toDoubleOrNull()
            val maxTradesValue = maxTrades.text.toString().toIntOrNull()

            if (cap == null || obj == null || risk == null ||
                maxTradesValue == null || cap < 0 || obj <= 0 ||
                risk <= 0 || maxTradesValue <= 0
            ) {
                message(
                    "Valeurs incorrectes",
                    "Vérifie les paramètres saisis."
                )
                return@makeButton
            }

            firstName = name.text.toString().ifBlank { "TRADER" }
            initialCapital = cap
            targetAmount = obj
            dailyRiskLimit = risk
            maxTradesPerDay = maxTradesValue.coerceAtMost(4)
            currency = currencySpinner.selectedItem.toString()

            saveSettings()
            newsWindow = window.text.toString().toIntOrNull()?.coerceIn(0, 240) ?: newsWindow
            prefs.edit().putInt("news_window", newsWindow).apply()

            message(
                "Paramètres sauvegardés",
                "Ton capital initial et tes paramètres ont été enregistrés."
            )

            showHome()
        }

        val info = card()
        cardTitle(info, "INFORMATIONS", 15f)
        addText("LEONIDAS SPARTAN GOLD", 14f, white, true)
        addText("NEXUS Trading Journal", 12f, muted)
        addText("Les données sont sauvegardées sur cet appareil.", 12f, muted)
        addText("Fuseau horaire : Madagascar UTC+3.", 12f, muted)
        addText("Objectif de référence : 1 000 000 USD.", 12f, gold)
        addText(
            "Attention : changer la devise modifie l'affichage, mais ne convertit pas automatiquement les montants.",
            11f,
            muted
        )
    }

    // ---------------------------------------------------------
    // ANALYSES NOBODY
    // ---------------------------------------------------------

    private fun loadAnalyses() {
        analyses = try {
            JSONArray(prefs.getString("nobody_analyses", "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
    }

    private fun saveAnalyses() {
        prefs.edit().putString("nobody_analyses", analyses.toString()).apply()
    }

    private fun biasColor(bias: String): Int = when (bias) {
        "BUY" -> green
        "SELL" -> red
        else -> orange
    }

    private fun showPreview(view: TextView, asset: String, direction: String, at: Long?) {
        val news = if (at == null) emptyList() else Nobody.newsNear(analyses, asset, at, newsWindow)
        val warning = if (news.isEmpty()) "" else
            "⚠ ANNONCE FORTE À MOINS DE $newsWindow MIN\n" + news.joinToString("\n") + "\n\n"
        val a = if (at == null) null else Nobody.find(analyses, asset, at)
        if (a != null) {
            val alignment = Nobody.alignment(direction, a)
            val events = a.optJSONArray("annonces")
            view.text = buildString {
                append(warning)
                append("NOBODY : ${a.optString("biais")} ${Nobody.stars(a)} — $alignment")
                append("\n${a.optString("resume")}")
                if (events != null) {
                    for (i in 0 until events.length()) {
                        val e = events.optJSONObject(i) ?: continue
                        append("\n• ${e.optString("heure")} ${e.optString("devise")} ${e.optString("titre")}")
                    }
                }
            }
            view.setTextColor(if (alignment == "ALIGNÉ" && news.isEmpty()) green else orange)
            return
        }
        val legs = if (at == null) emptyList() else Nobody.legs(analyses, asset, at)
        view.text = warning + if (legs.isEmpty()) {
            "NOBODY : aucune analyse valide à cette heure."
        } else {
            legs.joinToString("\n") {
                "NOBODY ${it.optString("actif")} : ${it.optString("biais")} ${Nobody.stars(it)}"
            }
        }
        view.setTextColor(if (news.isEmpty()) muted else orange)
    }

    private fun showNobody() {
        refresh("Analyses NOBODY")

        val c = card()
        cardTitle(c, "IMPORTER", 15f)
        cardText(c, "Colle le texte JSON de NOBODY, ou choisis un fichier.")
        val paste = EditText(this).apply {
            setTextColor(white)
            setHintTextColor(muted)
            hint = "{ \"format\": \"nobody-leonidas\", ... }"
            minLines = 4
            maxLines = 8
            gravity = Gravity.TOP
            setBackgroundColor(panelLight)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        c.addView(paste)
        makeButton(c, "VÉRIFIER LE TEXTE") { reviewImport(paste.text.toString()) }
        makeButton(c, "CHOISIR UN FICHIER") { pickFile(pickAnalyses) }

        val list = (0 until analyses.length()).mapNotNull { analyses.optJSONObject(it) }
            .sortedByDescending { Nobody.millis(it.optString("date")) ?: 0L }
        if (list.isEmpty()) addText("Aucune analyse importée.", 13f, muted)
        list.take(50).forEach { a ->
            val item = card()
            cardTitle(item, "${a.optString("actif")} — ${a.optString("horizon")}", 14f)
            cardText(item, "${a.optString("biais")} ${Nobody.stars(a)}", 14f,
                biasColor(a.optString("biais")), true)
            line(item, "Publiée", a.optString("date").take(16).replace("T", " "))
            line(item, "Valide jusqu'au", a.optString("valide_jusqu_a").take(16).replace("T", " "))
            listOf("resume", "fondamental", "macro", "cot", "banques_centrales").forEach { key ->
                val value = a.optString(key)
                if (value.isNotBlank()) {
                    cardText(item, "${key.replace('_', ' ').uppercase(Locale.FRENCH)}\n$value")
                }
            }
        }
    }

    private fun reviewImport(text: String) {
        val incoming = try {
            Nobody.parse(text)
        } catch (e: IllegalArgumentException) {
            message("Import refusé", e.message ?: "Fichier invalide.")
            return
        }
        val preview = incoming.take(8).joinToString("\n") {
            "${it.optString("actif")} : ${it.optString("biais")} ${Nobody.stars(it)}"
        }
        AlertDialog.Builder(this)
            .setTitle("${incoming.size} analyse(s) trouvée(s)")
            .setMessage(preview)
            .setNegativeButton("ANNULER", null)
            .setPositiveButton("ENREGISTRER") { _, _ ->
                val added = Nobody.merge(analyses, incoming)
                saveAnalyses()
                showNobody()
                message("Import terminé",
                    "$added ajoutée(s), ${incoming.size - added} doublon(s) ignoré(s).")
            }
            .show()
    }

    // ---------------------------------------------------------
    // SAUVEGARDE ET RESTAURATION
    // ---------------------------------------------------------

    private fun showBackup() {
        refresh("Sauvegarde")
        val c = card()
        cardTitle(c, "SAUVEGARDE ET RESTAURATION", 15f)
        cardText(c, "La restauration ajoute les éléments manquants sans rien effacer.")
        makeButton(c, "EXPORTER UNE SAUVEGARDE") {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "leonidas-${today()}.json")
            awaitingResult = true
            startActivityForResult(intent, createBackup)
        }
        makeButton(c, "RESTAURER UNE SAUVEGARDE") { pickFile(openBackup) }
    }

    private fun pickFile(request: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        awaitingResult = true
        startActivityForResult(intent, request)
    }

    @Deprecated("API Activity classique")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        awaitingResult = false
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        try {
            if (requestCode == pickPhoto) {
                val name = savePhoto(uri)
                if (photoTarget < 0) {
                    pendingPhoto = name
                    photoButton?.text = "PHOTO AJOUTÉE ✓ (changer)"
                } else {
                    findTrade(photoTarget)?.put("photo", name)
                    saveTrades()
                    showJournal()
                }
                return
            }
            if (requestCode == createCsv) {
                val columns = listOf("date", "time", "asset", "direction", "entry", "stop", "target",
                    "exit", "lot", "risk", "pnl", "strategy", "session", "emotion", "plan", "error",
                    "notes", "alignment")
                // Guillemets doublés ; un texte commençant comme une formule est neutralisé.
                fun cell(value: String): String {
                    val formula = value.isNotEmpty() && value[0] in "=+-@" && value.toDoubleOrNull() == null
                    val safe = if (formula) "'$value" else value
                    return "\"" + safe.replace("\"", "\"\"") + "\""
                }
                val csv = buildString {
                    append(columns.joinToString(",")).append("\n")
                    orderedTrades().forEach { t ->
                        append(columns.joinToString(",") { cell(t.optString(it)) }).append("\n")
                    }
                }
                val output = contentResolver.openOutputStream(uri) ?: throw IOException()
                output.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
                message("Export CSV", "Fichier enregistré.")
                return
            }
            if (requestCode == createBackup) {
                val backup = JSONObject()
                    .put("app", "leonidas")
                    .put("trades", trades)
                    .put("analyses", analyses)
                    .put("backtests", backtests())
                    .put("movements", movements())
                    .put("settings", JSONObject()
                        .put("first_name", firstName)
                        .put("currency", currency)
                        .put("initial_capital", initialCapital)
                        .put("target_amount", targetAmount)
                        .put("daily_risk_limit", dailyRiskLimit))
                val photos = JSONObject()
                for (i in 0 until trades.length()) {
                    val name = trades.optJSONObject(i)?.optString("photo") ?: continue
                    if (name.isNotBlank() && photoFile(name).exists()) {
                        photos.put(name, Base64.encodeToString(photoFile(name).readBytes(), Base64.NO_WRAP))
                    }
                }
                backup.put("photos", photos)
                val output = contentResolver.openOutputStream(uri) ?: throw IOException()
                output.use { it.write(backup.toString().toByteArray(Charsets.UTF_8)) }
                message("Sauvegarde", "Fichier enregistré.")
                return
            }
            val input = contentResolver.openInputStream(uri) ?: throw IOException()
            val text = input.use { it.readBytes().toString(Charsets.UTF_8) }
            if (requestCode == pickAnalyses) reviewImport(text)
            if (requestCode == openBackup) restore(text)
        } catch (_: Exception) {
            message("Erreur", "Impossible de lire ou d'écrire ce fichier.")
        }
    }

    private fun restore(text: String) {
        val backup = JSONObject(text)
        val savedTrades = backup.optJSONArray("trades")
        if (backup.optString("app") != "leonidas" || savedTrades == null) {
            message("Restauration refusée", "Ce n'est pas une sauvegarde LEONIDAS.")
            return
        }
        val ids = (0 until trades.length())
            .mapNotNull { trades.optJSONObject(it)?.optLong("id") }.toMutableSet()
        var added = 0
        for (i in 0 until savedTrades.length()) {
            val t = savedTrades.optJSONObject(i) ?: continue
            if (ids.add(t.optLong("id"))) {
                trades.put(t)
                added++
            }
        }
        val photos = backup.optJSONObject("photos")
        photos?.keys()?.forEach { name ->
            // Seuls les noms créés par l'application sont acceptés.
            if (Regex("photo-\\d+\\.jpg").matches(name) && !photoFile(name).exists()) {
                photoFile(name).parentFile?.mkdirs()
                photoFile(name).writeBytes(Base64.decode(photos.optString(name), Base64.NO_WRAP))
            }
        }
        val saved = backup.optJSONArray("analyses") ?: JSONArray()
        Nobody.merge(analyses, (0 until saved.length()).mapNotNull { saved.optJSONObject(it) })
        val settings = backup.optJSONObject("settings")
        if (initialCapital == 0.0 && settings != null) {
            firstName = settings.optString("first_name", firstName)
            currency = settings.optString("currency", currency)
            initialCapital = settings.optDouble("initial_capital", 0.0)
            targetAmount = settings.optDouble("target_amount", targetAmount)
            dailyRiskLimit = settings.optDouble("daily_risk_limit", dailyRiskLimit)
            saveSettings()
        }
        val current = movements()
        val movementIds = (0 until current.length())
            .mapNotNull { current.optJSONObject(it)?.optLong("id") }.toMutableSet()
        val savedMovements = backup.optJSONArray("movements") ?: JSONArray()
        for (i in 0 until savedMovements.length()) {
            val movement = savedMovements.optJSONObject(i) ?: continue
            if (movementIds.add(movement.optLong("id"))) current.put(movement)
        }
        prefs.edit().putString("movements", current.toString()).apply()
        val tests = backup.optJSONArray("backtests") ?: JSONArray()
        val merged = backtests()
        Backtest.merge(merged, (0 until tests.length()).mapNotNull { tests.optJSONObject(it) })
        saveBacktests(merged)
        saveTrades()
        saveAnalyses()
        showHome()
        message("Restauration terminée", "$added trade(s) ajouté(s).")
    }

    // ---------------------------------------------------------
    // MESSAGE
    // ---------------------------------------------------------

    private fun message(title: String, text: String) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(text)
            .setPositiveButton("OK", null)
            .show()
    }
}
