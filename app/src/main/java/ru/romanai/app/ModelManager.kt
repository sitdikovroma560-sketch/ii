package ru.romanai.app

import android.content.Context
import java.io.File

object ModelManager {
    // Имя встроенного файла совпадает с именем, которое скачивает GitHub Actions.
    const val MODEL_NAME = "qwen2.5-0.5b-instruct-q4_k_m.gguf"
    private const val MIN_MODEL_SIZE = 300_000_000L

    fun modelFile(context: Context): File {
        val folder = File(context.filesDir, "models")
        if (!folder.exists()) folder.mkdirs()
        return File(folder, MODEL_NAME)
    }

    fun ensureModel(context: Context): File {
        val target = modelFile(context)
        if (target.exists() && target.length() > MIN_MODEL_SIZE) return target

        val temp = File(target.parentFile, "$MODEL_NAME.part")
        if (temp.exists()) temp.delete()

        context.assets.open(MODEL_NAME).use { input ->
            temp.outputStream().buffered(1024 * 1024).use { output ->
                input.copyTo(output, 1024 * 1024)
            }
        }

        if (temp.length() < MIN_MODEL_SIZE) {
            temp.delete()
            throw IllegalStateException("Встроенная модель Qwen2.5 неполная или повреждена.")
        }

        if (target.exists()) target.delete()
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        return target
    }

    fun hasModel(context: Context): Boolean {
        val file = modelFile(context)
        return file.exists() && file.length() > MIN_MODEL_SIZE
    }
}
