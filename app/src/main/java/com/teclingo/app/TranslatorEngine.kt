package com.teclingo.app

import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions

/**
 * Motor de traducción. Hoy usa ML Kit (en el dispositivo).
 * Más adelante se puede cambiar por una implementación que llame a un backend con un LLM,
 * manteniendo esta misma interfaz.
 */
interface TranslatorEngine {
    fun translate(
        text: String,
        source: String,
        target: String,
        onModelDownloading: () -> Unit,
        onResult: (Result<String>) -> Unit,
    )

    fun close()
}

class MlKitTranslatorEngine : TranslatorEngine {

    private val clients = HashMap<String, Translator>()

    private fun client(source: String, target: String): Translator =
        clients.getOrPut("$source>$target") {
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(source)
                    .setTargetLanguage(target)
                    .build()
            )
        }

    override fun translate(
        text: String,
        source: String,
        target: String,
        onModelDownloading: () -> Unit,
        onResult: (Result<String>) -> Unit,
    ) {
        val translator = client(source, target)
        // Si el modelo ya está descargado, esto termina casi al instante.
        onModelDownloading()
        translator.downloadModelIfNeeded()
            .addOnSuccessListener {
                translator.translate(text)
                    .addOnSuccessListener { onResult(Result.success(it)) }
                    .addOnFailureListener { onResult(Result.failure(it)) }
            }
            .addOnFailureListener { onResult(Result.failure(it)) }
    }

    override fun close() {
        clients.values.forEach { it.close() }
        clients.clear()
    }
}
