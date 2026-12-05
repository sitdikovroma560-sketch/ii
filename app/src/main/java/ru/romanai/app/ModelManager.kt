package ru.romanai.app

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object ModelManager {
    const val MODEL_NAME = "Qwen3-0.6B-Q4_K_M.gguf"
    private const val MODEL_URL =
        "https://huggingface.co/tensorblock/Qwen_Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q4_K_M.gguf?download=true"

    fun modelFile(context: Context): File {
        val folder = File(context.filesDir, "models")
        if (!folder.exists()) folder.mkdirs()
        return File(folder, MODEL_NAME)
    }

    fun hasModel(context: Context): Boolean {
        val file = modelFile(context)
        return file.exists() && file.length() > 100_000_000L
    }

    fun download(context: Context, onProgress: (Long, Long) -> Unit): File {
        val target = modelFile(context)
        val temp = File(target.parentFile, "$MODEL_NAME.part")
        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            requestMethod = "GET"
        }
        try {
            connection.connect()
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("Сервер модели ответил: HTTP ${connection.responseCode}")
            }
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                temp.outputStream().buffered(1024 * 1024).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    var done = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        done += count
                        onProgress(done, total)
                    }
                }
            }
            if (temp.length() < 100_000_000L) {
                throw IllegalStateException("Файл модели получился слишком маленьким. Проверь интернет и повтори загрузку.")
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            return target
        } catch (error: Exception) {
            temp.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }
}
