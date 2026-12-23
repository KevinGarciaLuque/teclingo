package com.teclingo.app

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView

class TeclingoIME : InputMethodService() {

    private companion object {
        const val CONTEXT_CHARS = 500
        const val DEBOUNCE_MS = 350L
        const val MIN_CHARS = 2

        val BG = Color.parseColor("#1E1E22")
        val KEY = Color.parseColor("#3A3A42")
        val KEY_SPECIAL = Color.parseColor("#2A2A30")
        val ACCENT = Color.parseColor("#FF6B1A")
        val TEXT = Color.WHITE
        val HINT = Color.parseColor("#9A9AA5")

        val LETTER_ROWS = listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm")
        val SYMBOL_ROWS = listOf("1234567890", "-/:;()$&@\"", ".,?!'¿¡")

        /** Caracteres que se escriben al mantener pulsada una tecla. */
        val ACCENTS = mapOf('a' to 'á', 'e' to 'é', 'i' to 'í', 'o' to 'ó', 'u' to 'ú')
    }

    private val handler = Handler(Looper.getMainLooper())
    private val engine: TranslatorEngine = MlKitTranslatorEngine()

    private lateinit var suggestion: TextView
    private lateinit var replaceButton: TextView
    private lateinit var keysContainer: LinearLayout

    private var shift = false
    private var symbols = false

    private var requestId = 0
    private var pendingSource: String? = null
    private var pendingTranslation: String? = null
    private var lastReplaced: String? = null

    private val translateRunnable = Runnable { translateNow() }

    // ───────────────────────── Ciclo de vida ─────────────────────────

    override fun onCreateInputView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            setPadding(dp(4), dp(4), dp(4), dp(8))
        }
        // En Android 15+ el teclado se dibuja bajo la barra de navegación: dejamos espacio.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            root.setOnApplyWindowInsetsListener { v, insets ->
                val bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                v.setPadding(dp(4), dp(4), dp(4), dp(8) + bottom)
                insets
            }
        }

        // Barra de traducción
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(4), dp(6))
        }
        suggestion = TextView(this).apply {
            setTextColor(HINT)
            textSize = 16f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            minHeight = dp(40)
            gravity = Gravity.CENTER_VERTICAL
        }
        replaceButton = TextView(this).apply {
            text = "Reemplazar"
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = rounded(ACCENT)
            visibility = View.GONE
            setOnClickListener { replaceWithTranslation() }
        }
        bar.addView(suggestion, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(replaceButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(bar)

        keysContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(keysContainer)

        buildKeys()
        showHint()
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        shift = false
        symbols = false
        lastReplaced = null
        if (::keysContainer.isInitialized) buildKeys()
        clearSuggestion()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        scheduleTranslate()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        handler.removeCallbacks(translateRunnable)
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        engine.close()
        super.onDestroy()
    }

    // ───────────────────────── Traducción ─────────────────────────

    private fun scheduleTranslate() {
        if (!::suggestion.isInitialized) return
        handler.removeCallbacks(translateRunnable)
        handler.postDelayed(translateRunnable, DEBOUNCE_MS)
    }

    /** Texto pendiente de traducir antes del cursor (sin lo que ya se reemplazó). */
    private fun readText(): String {
        var text = currentInputConnection?.getTextBeforeCursor(CONTEXT_CHARS, 0)?.toString().orEmpty()
        // Si el campo es más largo que el límite, no empezamos a mitad de una palabra.
        if (text.length == CONTEXT_CHARS) {
            text = text.dropWhile { !it.isWhitespace() }
        }
        lastReplaced?.let { text = text.removePrefix(it) }
        return text.trimStart()
    }

    private fun isPasswordField(): Boolean {
        val type = currentInputEditorInfo?.inputType ?: return false
        val variation = type and InputType.TYPE_MASK_VARIATION
        return when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT ->
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    private fun translateNow() {
        // Las contraseñas nunca se leen ni se muestran.
        if (isPasswordField()) {
            clearSuggestion()
            return
        }

        val text = readText()
        if (text.trim().length < MIN_CHARS) {
            clearSuggestion()
            return
        }

        val source = Prefs.source(this)
        val target = Prefs.target(this)
        if (source == target) {
            clearSuggestion()
            return
        }

        val myId = ++requestId
        engine.translate(
            text = text,
            source = source,
            target = target,
            onModelDownloading = {
                if (myId == requestId && pendingTranslation == null) {
                    setStatus("Preparando idioma…")
                }
            },
            onResult = { result ->
                // Si llegó una petición más nueva, ignoramos esta respuesta.
                if (myId == requestId) result.fold(
                    onSuccess = { translated ->
                        pendingSource = text
                        pendingTranslation = translated
                        suggestion.setTextColor(TEXT)
                        suggestion.text = translated
                        replaceButton.visibility = View.VISIBLE
                    },
                    onFailure = {
                        pendingSource = null
                        pendingTranslation = null
                        replaceButton.visibility = View.GONE
                        setStatus("Sin conexión: descarga los idiomas desde la app Teclingo")
                    },
                )
            },
        )
    }

    private fun replaceWithTranslation() {
        val ic = currentInputConnection ?: return
        val source = pendingSource ?: return
        val translation = pendingTranslation ?: return

        // Solo reemplazamos si el texto no cambió desde que se tradujo y no hay nada seleccionado
        // (commitText sobrescribiría la selección).
        if (readText() != source || !ic.getSelectedText(0).isNullOrEmpty()) {
            scheduleTranslate()
            return
        }

        // Conservamos los espacios finales que el traductor descarta.
        val replacement = translation.trimEnd() + source.takeLastWhile { it.isWhitespace() }

        ic.beginBatchEdit()
        ic.deleteSurroundingText(source.length, 0)
        val kept = ic.getTextBeforeCursor(CONTEXT_CHARS, 0)?.toString().orEmpty()
        ic.commitText(replacement, 1)
        ic.endBatchEdit()
        lastReplaced = kept + replacement
        clearSuggestion()
    }

    private fun clearSuggestion() {
        if (!::suggestion.isInitialized) return
        requestId++ // invalida peticiones en curso
        pendingSource = null
        pendingTranslation = null
        replaceButton.visibility = View.GONE
        showHint()
    }

    private fun showHint() {
        suggestion.setTextColor(HINT)
        suggestion.text = if (isPasswordField()) {
            "Traducción desactivada en contraseñas"
        } else {
            "Escribe y verás la traducción aquí  (${Prefs.source(this).uppercase()} → ${Prefs.target(this).uppercase()})"
        }
    }

    private fun setStatus(message: String) {
        suggestion.setTextColor(HINT)
        suggestion.text = message
    }

    // ───────────────────────── Teclado ─────────────────────────

    private fun buildKeys() {
        keysContainer.removeAllViews()
        val rows = if (symbols) SYMBOL_ROWS else LETTER_ROWS

        keysContainer.addView(row(rows[0].map { charKey(it) }))
        keysContainer.addView(row(rows[1].map { charKey(it) }))

        val third = mutableListOf<View>()
        if (!symbols) third += specialKey(if (shift) "⬆" else "⇧", 1.5f) { toggleShift() }
        third += rows[2].map { charKey(it) }
        third += backspaceKey()
        keysContainer.addView(row(third))

        keysContainer.addView(row(listOf(
            specialKey(if (symbols) "ABC" else "?123", 1.5f) { symbols = !symbols; buildKeys() },
            charKey(','),
            specialKey("espacio", 5f) { commit(" ") },
            charKey('.'),
            enterKey(),
        )))
    }

    private fun row(keys: List<View>) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        keys.forEach { addView(it) }
    }

    private fun keyParams(weight: Float) =
        LinearLayout.LayoutParams(0, dp(46), weight).apply { setMargins(dp(2), dp(3), dp(2), dp(3)) }

    private fun baseKey(label: String, weight: Float, color: Int): TextView =
        TextView(this).apply {
            text = label
            setTextColor(TEXT)
            textSize = 20f
            gravity = Gravity.CENTER
            background = rounded(color)
            layoutParams = keyParams(weight)
        }

    private fun charKey(c: Char): View {
        val upper = shift && !symbols
        val shown = if (upper) c.uppercaseChar() else c
        return baseKey(shown.toString(), 1f, KEY).apply {
            setOnClickListener { typeChar(shown) }
            ACCENTS[c]?.let { accented ->
                setOnLongClickListener {
                    typeChar(if (upper) accented.uppercaseChar() else accented)
                    true
                }
            }
        }
    }

    private fun typeChar(c: Char) {
        commit(c.toString())
        if (shift) { shift = false; buildKeys() }
    }

    private fun specialKey(label: String, weight: Float, onClick: () -> Unit): View =
        baseKey(label, weight, KEY_SPECIAL).apply {
            textSize = 15f
            setOnClickListener { onClick() }
        }

    private fun enterKey(): View = baseKey("↵", 1.5f, ACCENT).apply {
        setOnClickListener { handleEnter() }
    }

    /** Borrar: mantener pulsado repite el borrado. */
    private fun backspaceKey(): View = baseKey("⌫", 1.5f, KEY_SPECIAL).apply {
        val repeat = object : Runnable {
            override fun run() {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                handler.postDelayed(this, 50)
            }
        }
        setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                    handler.postDelayed(repeat, 400)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    handler.removeCallbacks(repeat)
                }
            }
            true
        }
    }

    private fun toggleShift() {
        shift = !shift
        buildKeys()
    }

    private fun commit(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    private fun handleEnter() {
        val info = currentInputEditorInfo
        val action = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val noEnterAction = ((info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (info == null || noEnterAction ||
            action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED
        ) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        } else {
            currentInputConnection?.performEditorAction(action)
        }
    }

    // ───────────────────────── Utilidades ─────────────────────────

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(8).toFloat()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
