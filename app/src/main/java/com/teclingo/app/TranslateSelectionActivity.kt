package com.teclingo.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle

/** Opción «Teclingo» del menú al seleccionar texto en otras apps: muestra la traducción. */
class TranslateSelectionActivity : Activity() {

    private val engine: TranslatorEngine = MlKitTranslatorEngine()
    private var dialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim().orEmpty()
        if (text.isEmpty()) {
            finish()
            return
        }

        // El texto recibido viene en el idioma de destino: se traduce hacia el propio.
        val from = Prefs.target(this)
        val to = Prefs.source(this)

        val view = AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("${from.uppercase()} → ${to.uppercase()}")
            .setMessage("Traduciendo…")
            .setPositiveButton("Cerrar", null)
            .setOnDismissListener { finish() }
            .show()
        dialog = view

        engine.translate(
            text = text.take(MAX_CHARS),
            source = from,
            target = to,
            onModelDownloading = {},
            onResult = { result ->
                if (!isDestroyed) {
                    view.setMessage(result.getOrDefault("No se pudo traducir. Descarga los idiomas desde la app."))
                }
            },
        )
    }

    override fun onDestroy() {
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        engine.close()
        super.onDestroy()
    }

    private companion object {
        const val MAX_CHARS = 2000
    }
}
