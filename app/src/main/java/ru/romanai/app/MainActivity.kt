package ru.romanai.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RomanAiApp() }
    }
}

private data class ChatMessage(val user: Boolean, val text: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RomanAiApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val native = remember { NativeLlama() }
    val messages = remember { mutableStateListOf<ChatMessage>() }
    var input by remember { mutableStateOf("") }
    var modelReady by remember { mutableStateOf(false) }
    var modelLoading by remember { mutableStateOf(false) }
    var generating by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var status by remember { mutableStateOf("Модель ещё не загружена") }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (ModelManager.hasModel(context)) {
            modelLoading = true
            status = "Загружаю локальную модель…"
            try {
                val result = withContext(Dispatchers.IO) {
                    native.nativeLoad(ModelManager.modelFile(context).absolutePath, 1536, 4)
                }
                modelReady = result == 0
                status = if (modelReady) "Готова · офлайн" else "Не удалось загрузить модель (код $result)"
            } catch (e: Exception) {
                error = e.message ?: "Неизвестная ошибка"
                status = "Ошибка загрузки модели"
            } finally {
                modelLoading = false
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Roman AI", style = MaterialTheme.typography.titleLarge)
                            Text(
                                if (modelReady) "Локальная модель · офлайн" else "Помощник по математике и русскому",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                )
            },
            bottomBar = {
                Surface(shadowElevation = 8.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Напиши сообщение…") },
                            shape = RoundedCornerShape(22.dp),
                            maxLines = 4,
                            enabled = modelReady && !generating
                        )
                        IconButton(
                            enabled = generating || (modelReady && input.isNotBlank()),
                            onClick = {
                                if (generating) {
                                    generating = false
                                } else {
                                    val question = input.trim()
                                    if (question.isNotEmpty()) {
                                        input = ""
                                        messages.add(ChatMessage(true, question))
                                        messages.add(ChatMessage(false, ""))
                                        generating = true
                                        scope.launch {
                                            try {
                                                val prompt = buildPrompt(messages.dropLast(2).takeLast(8), question)
                                                val started = withContext(Dispatchers.IO) {
                                                    native.nativeBegin(prompt)
                                                }
                                                if (started != 0) {
                                                    messages[messages.lastIndex] = ChatMessage(false, "Не удалось начать генерацию (код $started).")
                                                } else {
                                                    var answer = ""
                                                    var count = 0
                                                    while (generating && count < 420) {
                                                        val token = withContext(Dispatchers.IO) { native.nativeNext() } ?: break
                                                        answer += token
                                                        count++
                                                        messages[messages.lastIndex] = ChatMessage(false, answer)
                                                    }
                                                    if (answer.isBlank()) {
                                                        messages[messages.lastIndex] = ChatMessage(false, "Модель не выдала ответ. Попробуй ещё раз.")
                                                    }
                                                }
                                            } catch (e: Exception) {
                                                messages[messages.lastIndex] = ChatMessage(false, "Ошибка: ${e.message ?: "неизвестная"}")
                                            } finally {
                                                withContext(Dispatchers.IO) { native.nativeEnd() }
                                                generating = false
                                            }
                                        }
                                    }
                                }
                            }
                        ) {
                            Icon(
                                if (generating) Icons.Default.Stop else Icons.Default.Send,
                                contentDescription = if (generating) "Остановить" else "Отправить"
                            )
                        }
                    }
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (!modelReady) {
                    Card(Modifier.fillMaxWidth().padding(12.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Локальная модель Qwen3 · 0.6B", style = MaterialTheme.typography.titleMedium)
                            Text("Файл около 484 МБ. После загрузки ответы будут генерироваться прямо на телефоне, без интернета.")
                            if (modelLoading) {
                                LinearProgressIndicator(
                                    progress = { if (downloadProgress > 0f) downloadProgress else 0.15f },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(status)
                            } else {
                                Button(
                                    onClick = {
                                        modelLoading = true
                                        error = null
                                        status = "Загружаю модель…"
                                        scope.launch {
                                            try {
                                                val file = withContext(Dispatchers.IO) {
                                                    ModelManager.download(context) { done, total ->
                                                        if (total > 0) {
                                                            downloadProgress = done.toFloat() / total.toFloat()
                                                        }
                                                    }
                                                }
                                                status = "Подготавливаю модель…"
                                                val result = withContext(Dispatchers.IO) {
                                                    native.nativeLoad(file.absolutePath, 1536, 4)
                                                }
                                                modelReady = result == 0
                                                status = if (modelReady) "Готова · офлайн" else "Ошибка загрузки модели (код $result)"
                                            } catch (e: Exception) {
                                                error = e.message ?: "Неизвестная ошибка"
                                                status = "Не удалось загрузить модель"
                                            } finally {
                                                modelLoading = false
                                            }
                                        }
                                    },
                                    enabled = !modelLoading
                                ) { Text("Скачать модель") }
                            }
                            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
                if (messages.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Привет! Я Roman AI", style = MaterialTheme.typography.headlineSmall)
                            Spacer(Modifier.height(8.dp))
                            Text("Помогу с математикой и русским языком.")
                            Text(status, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(messages) { _, item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (item.user) Arrangement.End else Arrangement.Start
                            ) {
                                Surface(
                                    color = if (item.user) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.fillMaxWidth(0.9f)
                                ) {
                                    Text(
                                        item.text.ifBlank { if (generating) "Печатает…" else "" },
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun buildPrompt(history: List<ChatMessage>, question: String): String {
    val lower = question.lowercase(Locale.ROOT)
    val mathWords = listOf("реши", "вычисли", "дроб", "уравнен", "процент", "пример", "умнож", "делен", "слож", "вычти", "математ")
    val isMath = mathWords.any { lower.contains(it) } ||
        (question.count { it.isDigit() } >= 2 && question.any { it in "+−*/=:÷×" })

    val system = if (isMath) {
        """Ты Roman AI — школьный помощник по математике. Отвечай на русском.
Решай задачу последовательно и проверяй арифметику перед ответом.
Для дробей показывай сокращение и общий знаменатель, где это нужно.
Оформляй решение коротко, так, чтобы его можно было переписать в школьную тетрадь.
Не выдумывай условие. Если данных не хватает — уточни. Не показывай внутренние рассуждения, сразу выводи понятное решение и ответ."""
    } else {
        """Ты Roman AI — школьный помощник по русскому языку. Отвечай на русском.
Помогай с орфографией, пунктуацией, грамматикой, разбором предложений и частей речи.
Если просят выполнить упражнение, давай аккуратный ответ в школьном формате и короткое объяснение правила.
Не выдумывай текст задания. Не показывай внутренние рассуждения, сразу пиши готовый ответ."""
    }

    val transcript = history.joinToString("\n") { message ->
        if (message.user) "Пользователь: ${message.text}" else "Roman AI: ${message.text}"
    }
    val conversation = if (transcript.isBlank()) "" else "\nПредыдущая переписка:\n$transcript"
    return "<|im_start|>system\n$system /no_think<|im_end|>\n" +
        conversation + "\n<|im_start|>user\n$question<|im_end|>\n" +
        "<|im_start|>assistant\n/no_think\n"
}
