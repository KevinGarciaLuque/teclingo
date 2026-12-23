package com.teclingo.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.text.InputType
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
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

    private lateinit var status: TextView
    private lateinit var sourceSpinner: Spinner
    private lateinit var targetSpinner: Spinner

    // Mantiene los selectores al día si los idiomas se invierten desde el teclado.
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        sourceSpinner.setSelection(LANGUAGES.indexOfFirst { it.first == Prefs.source(this) }.coerceAtLeast(0))
        targetSpinner.setSelection(LANGUAGES.indexOfFirst { it.first == Prefs.target(this) }.coerceAtLeast(0))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }

        content.addView(text("Teclingo", 30f, bold = true, color = Color.parseColor("#FF6B1A")))
        content.addView(text("Escribe en tu idioma y mira la traducción sobre el teclado.", 15f, bottom = 20))

        content.addView(text("1. Activa el teclado", 17f, bold = true))
        content.addView(button("Abrir ajustes de teclados") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })

        content.addView(text("2. Selecciónalo como teclado actual", 17f, bold = true, top = 16))
        content.addView(button("Elegir Teclingo") {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        })

        content.addView(text("3. Idiomas", 17f, bold = true, top = 16))
        content.addView(text("Escribo en:", 14f))
        sourceSpinner = languageSpinner(Prefs.source(this)) { Prefs.setSource(this, it) }
        content.addView(sourceSpinner)
        content.addView(text("Traducir a:", 14f, top = 8))
        targetSpinner = languageSpinner(Prefs.target(this)) { Prefs.setTarget(this, it) }
        content.addView(targetSpinner)
        Prefs.observe(this, prefsListener)

        content.addView(button("Descargar idiomas (para usar sin internet)") { downloadModels() })
        status = text("", 14f, top = 8)
        content.addView(status)

        content.addView(text("4. Pruébalo aquí", 17f, bold = true, top = 16))
        content.addView(EditText(this).apply {
            hint = "Escribe una frase…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
            gravity = android.view.Gravity.TOP
        })
        content.addView(EditText(this).apply {
            hint = "Campo de contraseña (no se traduce)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        })

        content.addView(text("Privacidad", 17f, bold = true, top = 16))
        content.addView(text(
            "La traducción se hace en tu teléfono: Teclingo no envía ni guarda lo que escribes, " +
                "y no lee las contraseñas. El componente de traducción de Google (ML Kit) envía " +
                "a Google datos técnicos de diagnóstico, como el modelo del teléfono y los idiomas elegidos.",
            14f,
        ))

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

        // Iconos oscuros en las barras del sistema, porque el fondo es claro.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(light, light)
        }
    }

    private fun downloadModels() {
        val source = Prefs.source(this)
        val target = Prefs.target(this)
        if (source == target) {
            status.text = "Elige dos idiomas distintos."
            return
        }
        status.text = "Descargando…"
        val translator = Translation.getClient(
            TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build()
        )
        translator.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener {
                status.text = "Listo: $source → $target funciona sin internet."
                translator.close()
            }
            .addOnFailureListener {
                status.text = "No se pudo descargar. Revisa tu conexión."
                translator.close()
            }
    }

    // ───────────────────────── Helpers de UI ─────────────────────────

    private fun languageSpinner(selected: String, onSelect: (String) -> Unit): Spinner =
        Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity, android.R.layout.simple_spinner_dropdown_item, LANGUAGES.map { it.second })
            setSelection(LANGUAGES.indexOfFirst { it.first == selected }.coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    onSelect(LANGUAGES[pos].first)
                }
                override fun onNothingSelected(p: AdapterView<*>?) = Unit
            }
        }

    private fun text(
        value: String, size: Float, bold: Boolean = false,
        color: Int = Color.parseColor("#222222"), top: Int = 0, bottom: Int = 4,
    ) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(top), 0, dp(bottom))
    }

    private fun button(label: String, onClick: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { onClick() }
        }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
