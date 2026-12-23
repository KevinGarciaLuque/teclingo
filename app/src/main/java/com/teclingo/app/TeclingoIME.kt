package com.teclingo.app

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView

class TeclingoIME : InputMethodService() {

    private companion object {
        const val CONTEXT_CHARS = 500
        const val DEBOUNCE_MS = 350L
        const val MIN_CHARS = 2
        const val CLIPBOARD_CHARS = 1000

        val BG = Color.parseColor("#17161C")
        val BAR = Color.parseColor("#222129")
        val KEY = Color.parseColor("#3B3945")
        val KEY_SPECIAL = Color.parseColor("#2A2933")
        val KEY_SHADOW = Color.parseColor("#0B0A0E")
        val ACCENT = Color.parseColor("#FF6B1A")
        val TEXT = Color.parseColor("#F6F5FA")
        val HINT = Color.parseColor("#9D9AAB")

        val LETTER_ROWS = listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm")
        val SYMBOL_ROWS = listOf("1234567890", "-/:;()$&@\"", ".,?!'¿¡")
        val MORE_SYMBOL_ROWS = listOf("%+=#_*\\|~^", "<>[]{}€£¥°", "•…«»·—`")

        /** Variantes que se escriben al mantener pulsada una tecla. */
        val ACCENTS = mapOf('a' to "á", 'e' to "é", 'i' to "í", 'o' to "ó", 'u' to "úü")
    }

    /** OFF: minúsculas. ONCE: mayúscula solo en la siguiente letra. LOCKED: bloqueo. */
    private enum class Shift { OFF, ONCE, LOCKED }

    private val handler = Handler(Looper.getMainLooper())
    private val engine: TranslatorEngine = MlKitTranslatorEngine()

    private lateinit var suggestion: TextView
    private lateinit var replaceButton: TextView
    private lateinit var keysContainer: LinearLayout

    private lateinit var swapButton: TextView

    private var shift = Shift.OFF
    private var lastShiftTap = 0L
    private var symbols = false
    private var moreSymbols = false

    private val letterKeys = mutableListOf<Pair<TextView, Char>>()
    private var shiftKey: TextView? = null
    private var popup: PopupWindow? = null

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
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = rounded(BAR, 14)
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
            background = pressable(rounded(ACCENT, 18))
            visibility = View.GONE
            setOnClickListener { replaceWithTranslation() }
        }
        swapButton = TextView(this).apply {
            setTextColor(TEXT)
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = pressable(rounded(KEY, 18))
            contentDescription = "Invertir idiomas"
            setOnClickListener {
                haptic(it)
                swapLanguages()
            }
        }
        bar.addView(swapButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(8) })
        val pasteButton = TextView(this).apply {
            text = "📋"
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = pressable(rounded(KEY, 18))
            contentDescription = "Traducir el texto copiado"
            setOnClickListener {
                haptic(it)
                translateClipboard()
            }
        }
        bar.addView(pasteButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(8) })
        bar.addView(suggestion, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(replaceButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(bar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(dp(2), dp(2), dp(2), dp(4)) })

        keysContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(keysContainer)

        buildKeys()
        showHint()
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        shift = Shift.OFF
        symbols = false
        moreSymbols = false
        lastReplaced = null
        if (::keysContainer.isInitialized) {
            buildKeys()
            updateAutoShift()
        }
        clearSuggestion()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        updateAutoShift()
        scheduleTranslate()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        handler.removeCallbacks(translateRunnable)
        popup?.dismiss()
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

    /**
     * Traduce un mensaje recibido que el usuario copió, en sentido inverso (p. ej. EN → ES).
     * El portapapeles solo se lee al tocar el botón.
     */
    private fun translateClipboard() {
        handler.removeCallbacks(translateRunnable)
        clearSuggestion()
        if (isPasswordField()) return

        val clip = getSystemService(ClipboardManager::class.java).primaryClip
        // Los gestores de contraseñas marcan lo que copian como sensible: no se muestra.
        val sensitive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            clip?.description?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true
        val text = if (sensitive || clip == null || clip.itemCount == 0) "" else {
            clip.getItemAt(0).text?.toString().orEmpty().trim().take(CLIPBOARD_CHARS)
        }
        if (text.isEmpty()) {
            setStatus("Copia primero un mensaje y vuelve a tocar 📋")
            return
        }

        val myId = ++requestId
        setStatus("Traduciendo…")
        engine.translate(
            text = text,
            source = Prefs.target(this),
            target = Prefs.source(this),
            onModelDownloading = {},
            onResult = { result ->
                if (myId == requestId) result.fold(
                    onSuccess = {
                        suggestion.maxLines = 6
                        suggestion.setTextColor(TEXT)
                        suggestion.text = it
                    },
                    onFailure = { setStatus("No se pudo traducir: descarga los idiomas desde la app") },
                )
            },
        )
    }

    private fun swapLanguages() {
        Prefs.swap(this)
        clearSuggestion()
        scheduleTranslate()
    }

    private fun clearSuggestion() {
        if (!::suggestion.isInitialized) return
        requestId++ // invalida peticiones en curso
        pendingSource = null
        pendingTranslation = null
        replaceButton.visibility = View.GONE
        suggestion.maxLines = 2
        showHint()
    }

    private fun showHint() {
        swapButton.text = "${Prefs.source(this).uppercase()} ⇄ ${Prefs.target(this).uppercase()}"
        suggestion.setTextColor(HINT)
        suggestion.text = if (isPasswordField()) {
            "Traducción desactivada en contraseñas"
        } else {
            "Escribe y verás la traducción aquí"
        }
    }

    private fun setStatus(message: String) {
        suggestion.setTextColor(HINT)
        suggestion.text = message
    }

    // ───────────────────────── Teclado ─────────────────────────

    private fun buildKeys() {
        popup?.dismiss()
        keysContainer.removeAllViews()
        letterKeys.clear()
        shiftKey = null
        val rows = when {
            !symbols -> LETTER_ROWS
            moreSymbols -> MORE_SYMBOL_ROWS
            else -> SYMBOL_ROWS
        }

        keysContainer.addView(row(rows[0].map { charKey(it) }))
        keysContainer.addView(row(rows[1].map { charKey(it) }))

        val third = mutableListOf<View>()
        third += if (symbols) {
            specialKey(if (moreSymbols) "123" else "=\\<", 1.5f) { moreSymbols = !moreSymbols; buildKeys() }
        } else {
            specialKey("⇧", 1.5f) { tapShift() }.also { shiftKey = it }
        }
        third += rows[2].map { charKey(it) }
        third += backspaceKey()
        keysContainer.addView(row(third))

        keysContainer.addView(row(listOf(
            specialKey(if (symbols) "ABC" else "?123", 1.5f) {
                symbols = !symbols
                moreSymbols = false
                buildKeys()
            },
            charKey(','),
            specialKey("espacio", 5f) { commit(" ") }.apply {
                background = keyBackground(KEY)
                setTextColor(HINT)
                textSize = 13f
            },
            charKey('.'),
            enterKey(),
        )))
        refreshShift()
    }

    private fun row(keys: List<View>) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        keys.forEach { addView(it) }
    }

    private fun keyParams(weight: Float) =
        LinearLayout.LayoutParams(0, dp(48), weight).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) }

    private fun baseKey(label: String, weight: Float, color: Int): TextView =
        TextView(this).apply {
            text = label
            setTextColor(TEXT)
            textSize = 21f
            gravity = Gravity.CENTER
            background = keyBackground(color)
            layoutParams = keyParams(weight)
            // Vibra al tocar; devolver false deja que el clic siga su curso.
            setOnTouchListener { v, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) haptic(v)
                false
            }
        }

    /** Respeta el ajuste de vibración del sistema y no necesita permisos. */
    private fun haptic(v: View) {
        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun charKey(c: Char): View =
        baseKey(c.toString(), 1f, KEY).apply {
            if (!symbols && c.isLetter()) letterKeys += this to c
            setOnClickListener { typeChar(cased(c)) }
            ACCENTS[c]?.let { variants ->
                setOnLongClickListener {
                    if (variants.length == 1) typeChar(cased(variants[0])) else showVariants(this, variants)
                    true
                }
            }
        }

    private fun cased(c: Char) = if (!symbols && shift != Shift.OFF) c.uppercaseChar() else c

    private fun typeChar(c: Char) {
        commit(c.toString())
        if (shift == Shift.ONCE) {
            shift = Shift.OFF
            refreshShift()
        }
    }

    /** Muestra sobre la tecla las variantes (p. ej. ú y ü) para elegir una. */
    private fun showVariants(anchor: View, variants: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(BAR, 12)
        }
        val window = PopupWindow(
            box, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        variants.forEach { variant ->
            val key = baseKey(cased(variant).toString(), 1f, ACCENT)
            key.setOnClickListener {
                typeChar(cased(variant))
                window.dismiss()
            }
            box.addView(key, LinearLayout.LayoutParams(dp(44), dp(46)).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        }
        window.isOutsideTouchable = true
        window.isClippingEnabled = false
        window.showAsDropDown(anchor, -dp(25), -anchor.height - dp(56))
        popup = window
    }

    private fun specialKey(label: String, weight: Float, onClick: () -> Unit): TextView =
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
                    haptic(v)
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

    /** Un toque: mayúscula para una letra. Doble toque: bloqueo de mayúsculas. */
    private fun tapShift() {
        val now = SystemClock.uptimeMillis()
        val doubleTap = now - lastShiftTap < ViewConfiguration.getDoubleTapTimeout()
        lastShiftTap = now
        shift = when {
            shift == Shift.LOCKED -> Shift.OFF
            doubleTap -> Shift.LOCKED
            shift == Shift.OFF -> Shift.ONCE
            else -> Shift.OFF
        }
        refreshShift()
    }

    /** Mayúscula al empezar una frase, si el campo de texto la pide. */
    private fun updateAutoShift() {
        if (shift == Shift.LOCKED) return
        val type = currentInputEditorInfo?.inputType ?: return
        val caps = type != InputType.TYPE_NULL &&
            (currentInputConnection?.getCursorCapsMode(type) ?: 0) != 0
        shift = if (caps) Shift.ONCE else Shift.OFF
        refreshShift()
    }

    // Solo cambiamos las etiquetas: reconstruir las teclas cortaría el borrado continuo.
    private fun refreshShift() {
        letterKeys.forEach { (key, c) -> key.text = cased(c).toString() }
        shiftKey?.apply {
            text = if (shift == Shift.LOCKED) "⇪" else "⇧"
            textSize = 20f
            background = keyBackground(if (shift == Shift.OFF) KEY_SPECIAL else ACCENT)
        }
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

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun pressable(face: android.graphics.drawable.Drawable) =
        RippleDrawable(ColorStateList.valueOf(Color.parseColor("#40FFFFFF")), face, null)

    /** Tecla con una sombra fina debajo y respuesta visual al pulsar. */
    private fun keyBackground(color: Int) = pressable(
        LayerDrawable(arrayOf(rounded(KEY_SHADOW, 9), rounded(color, 9))).apply {
            setLayerInset(0, 0, dp(2), 0, 0)
            setLayerInset(1, 0, 0, 0, dp(2))
        }
    )

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
