package com.teclingo.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions

class MainActivity : Activity() {

    private companion object {
        val ACCENT = Color.parseColor("#FF6B1A")
        val ACCENT_SOFT = Color.parseColor("#FFF0E6")
        val INK = Color.parseColor("#1C1B22")
        val MUTED = Color.parseColor("#6E6C7A")
        val CARD = Color.WHITE
        val FIELD = Color.parseColor("#F7F6FA")
        val LINE = Color.parseColor("#E4E2EA")
        val SUCCESS = Color.parseColor("#1E8E5A")
    }

    private lateinit var status: TextView
    private lateinit var sourceSpinner: Spinner
    private lateinit var targetSpinner: Spinner
    private lateinit var enabledBadge: TextView
    private lateinit var selectedBadge: TextView

    // Mantiene los selectores al día si los idiomas se invierten desde el teclado.
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        sourceSpinner.setSelection(indexOfLanguage(Prefs.source(this)))
        targetSpinner.setSelection(indexOfLanguage(Prefs.target(this)))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val content = column().apply { setPadding(dp(16), dp(16), dp(16), dp(24)) }
        content.addView(header())

        content.addView(card().apply {
            enabledBadge = badge("1")
            addView(stepTitle(enabledBadge, "Activa el teclado"))
            addView(body("Permite Teclingo en los ajustes de Android."))
            addView(button("Abrir ajustes de teclados", primary = true) {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }, spaced(top = 14))
        })

        content.addView(card().apply {
            selectedBadge = badge("2")
            addView(stepTitle(selectedBadge, "Selecciónalo"))
            addView(body("Elígelo como tu teclado actual."))
            addView(button("Elegir Teclingo", primary = false) {
                inputMethodManager().showInputMethodPicker()
            }, spaced(top = 14))
        })

        content.addView(card().apply {
            addView(stepTitle(badge("3"), "Idiomas"))
            addView(label("Escribo en"))
            sourceSpinner = languageSpinner(Prefs.source(this@MainActivity)) { Prefs.setSource(context, it) }
            addView(sourceSpinner, fieldParams())
            addView(label("Traducir a"))
            targetSpinner = languageSpinner(Prefs.target(this@MainActivity)) { Prefs.setTarget(context, it) }
            addView(targetSpinner, fieldParams())
            addView(button("Descargar para usar sin internet", primary = false) { downloadModels() }, spaced(top = 14))
            status = body("").apply { visibility = View.GONE }
            addView(status, spaced(top = 10))
        })
        Prefs.observe(this, prefsListener)

        content.addView(card().apply {
            addView(stepTitle(badge("4"), "Pruébalo"))
            addView(input("Escribe una frase…").apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                    InputType.TYPE_TEXT_FLAG_MULTI_LINE
                minLines = 3
                gravity = Gravity.TOP
            }, spaced(top = 12))
            addView(input("Contraseña (no se traduce)").apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }, spaced(top = 10))
        })

        content.addView(card().apply {
            addView(title("Tu privacidad"))
            addView(body(
                "La traducción se hace en tu teléfono: Teclingo no envía ni guarda lo que escribes, " +
                    "y no lee las contraseñas. El componente de traducción de Google (ML Kit) envía " +
                    "a Google datos técnicos de diagnóstico, como el modelo del teléfono y los idiomas elegidos.",
            ), spaced(top = 6))
        })

        val scroll = ScrollView(this).apply { addView(content) }
        // En Android 15+ la app ocupa toda la pantalla: evitamos las barras del sistema y el teclado.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            scroll.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                // Al abrirse el teclado, desplazamos para que el campo enfocado siga visible.
                v.post {
                    v.findFocus()?.let { it.requestRectangleOnScreen(Rect(0, 0, it.width, it.height)) }
                }
                insets
            }
        }
        setContentView(scroll)
    }

    // El selector de teclado es un diálogo: al cerrarse solo cambia el foco de la ventana.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) refreshSteps()
    }

    /** Marca con ✓ los pasos ya completados. */
    private fun refreshSteps() {
        val enabled = inputMethodManager().enabledInputMethodList.any { it.packageName == packageName }
        val selected = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.startsWith("$packageName/") == true
        markBadge(enabledBadge, "1", enabled)
        markBadge(selectedBadge, "2", selected)
    }

    private fun downloadModels() {
        val source = Prefs.source(this)
        val target = Prefs.target(this)
        if (source == target) {
            showStatus("Elige dos idiomas distintos.", MUTED)
            return
        }
        showStatus("Descargando…", MUTED)
        val translator = Translation.getClient(
            TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build()
        )
        translator.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener {
                showStatus("✓ Listo: ${source.uppercase()} → ${target.uppercase()} funciona sin internet.", SUCCESS)
                translator.close()
            }
            .addOnFailureListener {
                showStatus("No se pudo descargar. Revisa tu conexión.", ACCENT)
                translator.close()
            }
    }

    private fun showStatus(message: String, color: Int) {
        status.text = message
        status.setTextColor(color)
        status.visibility = View.VISIBLE
    }

    // ───────────────────────── Componentes ─────────────────────────

    private fun header() = column().apply {
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR, intArrayOf(INK, Color.parseColor("#3A2A3A")),
        ).apply { cornerRadius = dp(24).toFloat() }
        setPadding(dp(22), dp(24), dp(22), dp(24))
        addView(text("Teclingo", 32f, Color.WHITE, medium = true))
        addView(text("Escribe en tu idioma, responde en cualquiera.", 15f, Color.parseColor("#D9D6E3")))
        addView(text("Traducción en tu teléfono", 12f, ACCENT, medium = true).apply {
            background = rounded(Color.parseColor("#26FF6B1A"), 20)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(14) })
    }

    private fun card() = column().apply {
        background = rounded(CARD, 20)
        elevation = dp(1).toFloat()
        setPadding(dp(18), dp(18), dp(18), dp(18))
        layoutParams = spaced(top = 12)
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun stepTitle(badge: TextView, value: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(badge, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(12) })
        addView(title(value))
    }

    private fun badge(number: String) = text(number, 14f, ACCENT, medium = true).apply {
        gravity = Gravity.CENTER
        background = rounded(ACCENT_SOFT, 15)
    }

    private fun markBadge(badge: TextView, number: String, done: Boolean) {
        badge.text = if (done) "✓" else number
        badge.setTextColor(if (done) Color.WHITE else ACCENT)
        badge.background = rounded(if (done) SUCCESS else ACCENT_SOFT, 15)
    }

    private fun title(value: String) = text(value, 18f, INK, medium = true)

    private fun body(value: String) = text(value, 14f, MUTED).apply {
        setLineSpacing(0f, 1.15f)
        setPadding(0, dp(6), 0, 0)
    }

    private fun label(value: String) = text(value, 12f, MUTED, medium = true).apply {
        setPadding(dp(2), dp(14), 0, dp(6))
    }

    private fun text(value: String, size: Float, color: Int, medium: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

    private fun button(label: String, primary: Boolean, onClick: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(if (primary) Color.WHITE else INK)
            val face = rounded(if (primary) ACCENT else CARD, 14).apply {
                if (!primary) setStroke(dp(1), LINE)
            }
            background = ripple(face, if (primary) Color.WHITE else ACCENT)
            stateListAnimator = null
            minHeight = dp(50)
            setOnClickListener { onClick() }
        }

    private fun input(hintText: String) = EditText(this).apply {
        hint = hintText
        textSize = 16f
        setTextColor(INK)
        setHintTextColor(MUTED)
        background = fieldBackground()
        setPadding(dp(14), dp(14), dp(14), dp(14))
    }

    private fun languageSpinner(selected: String, onSelect: (String) -> Unit): Spinner =
        Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity, android.R.layout.simple_spinner_dropdown_item, LANGUAGES.map { it.second })
            setSelection(indexOfLanguage(selected))
            background = fieldBackground()
            setPadding(dp(6), 0, dp(6), 0)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    onSelect(LANGUAGES[pos].first)
                }
                override fun onNothingSelected(p: AdapterView<*>?) = Unit
            }
        }

    // ───────────────────────── Utilidades ─────────────────────────

    private fun fieldBackground() = rounded(FIELD, 14).apply { setStroke(dp(1), LINE) }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun ripple(face: Drawable, color: Int) =
        RippleDrawable(ColorStateList.valueOf((color and 0x00FFFFFF) or 0x33000000), face, null)

    private fun spaced(top: Int) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = dp(top) }

    private fun fieldParams() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52))

    private fun indexOfLanguage(code: String) = LANGUAGES.indexOfFirst { it.first == code }.coerceAtLeast(0)

    private fun inputMethodManager() =
        getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
