package ru.romanai.app

/**
 * Тонкий JNI-мост к llama.cpp. Все тяжёлые вызовы выполняются из Dispatchers.IO.
 * Генерация выдаёт по одному фрагменту, поэтому интерфейс показывает текст сразу.
 */
class NativeLlama {
    external fun nativeLoad(modelPath: String, contextSize: Int, threads: Int): Int
    external fun nativeBegin(prompt: String): Int
    external fun nativeNext(): String?
    external fun nativeEnd()
    external fun nativeUnload()

    companion object {
        init {
            System.loadLibrary("romanai")
        }
    }
}
