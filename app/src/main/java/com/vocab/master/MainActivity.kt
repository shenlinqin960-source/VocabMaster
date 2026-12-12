@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.vocab.master

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.BufferedReader
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.max
import kotlin.math.roundToInt

data class WordItem(
    val id: String = UUID.randomUUID().toString(),
    val word: String,
    val phonetic: String = "",
    val meaning: String,
    val example: String = "",
    val tip: String = "",
    val repetitions: Int = 0,
    val intervalDays: Float = 0f,
    val easeFactor: Float = 2.5f,
    val nextReviewTime: Long = 0L,
    val wrongCount: Int = 0,
    val isStarred: Boolean = false
)

enum class StudyMode(val label: String) {
    FLASHCARD("闪卡记忆"),
    SPELLING("拼写默写"),
    QUIZ("四选一快测")
}

enum class QueueFilter(val label: String) {
    DAILY("今日计划"),
    STARRED("生词本专项"),
    MISTAKES("错题强化")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            VocabMasterApp()
        }
    }
}

@Composable
fun VocabMasterApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("vocab_master_prefs", Context.MODE_PRIVATE) }
    val gson = remember { Gson() }

    // 设置状态
    var dailyGoal by remember { mutableIntStateOf(prefs.getInt("daily_goal", 20)) }
    var autoSpeak by remember { mutableStateOf(prefs.getBoolean("auto_speak", true)) }
    var useUkAccent by remember { mutableStateOf(prefs.getBoolean("uk_accent", false)) }
    var speechRate by remember { mutableFloatStateOf(prefs.getFloat("speech_rate", 1.0f)) }
    var darkThemeMode by remember { mutableIntStateOf(prefs.getInt("dark_theme", 0)) } // 0:浅色 1:深色

    // 每日打卡与统计
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date()) }
    var todayStudiedCount by remember { mutableIntStateOf(prefs.getInt("studied_$todayKey", 0)) }
    var historyMap by remember {
        mutableStateOf(
            try {
                val json = prefs.getString("study_history", "{}") ?: "{}"
                gson.fromJson>(json, object : TypeToken>() {}.type) ?: emptyMap()
            } catch (e: Exception) {
                emptyMap()
            }
        )
    }

    // 词库数据
    var wordList by remember {
        mutableStateOf(
            try {
                val savedJson = prefs.getString("word_list_v1", null)
                if (savedJson != null) {
                    gson.fromJson<List<WordItem>>(savedJson, object : TypeToken<List<WordItem>>() {}.type)
                        ?: getDefaultWords()
                } else {
                    getDefaultWords()
                }
            } catch (e: Exception) {
                getDefaultWords()
            }
        )
    }

    fun saveWords(newList: List<WordItem>) {
        wordList = newList
        prefs.edit().putString("word_list_v1", gson.toJson(newList)).apply()
    }

    fun recordStudyProgress() {
        todayStudiedCount += 1
        val updatedHistory = historyMap.toMutableMap()
        updatedHistory[todayKey] = todayStudiedCount
        historyMap = updatedHistory
        prefs.edit()
            .putInt("studied_$todayKey", todayStudiedCount)
            .putString("study_history", gson.toJson(updatedHistory))
            .apply()
    }

    // TTS 离线语音引擎
    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember {
        var instance: TextToSpeech? = null
        instance = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
            }
        }
        instance
    }

    DisposableEffect(Unit) {
        onDispose {
            tts?.stop()
            tts?.shutdown()
        }
    }

    fun speakWord(text: String) {
        if (!ttsReady || text.isBlank()) return
        tts?.language = if (useUkAccent) Locale.UK else Locale.US
        tts?.setSpeechRate(speechRate)
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
    }

    // 导航状态
    var selectedTab by remember { mutableIntStateOf(0) }
    var activeQueueFilter by remember { mutableStateOf(QueueFilter.DAILY) }

    val colorScheme = if (darkThemeMode == 1) {
        darkColorScheme(
            primary = Color(0xFF7CB9FF),
            secondary = Color(0xFF81C784),
            tertiary = Color(0xFFFFB74D)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF1565C0),
            secondary = Color(0xFF2E7D32),
            tertiary = Color(0xFFEF6C00)
        )
    }

    MaterialTheme(colorScheme = colorScheme) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.Default.School, contentDescription = "背单词") },
                        label = { Text("学习") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Icon(Icons.Default.Book, contentDescription = "词库") },
                        label = { Text("词库") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Default.BarChart, contentDescription = "统计") },
                        label = { Text("统计") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 3,
                        onClick = { selectedTab = 3 },
                        icon = { Icon(Icons.Default.Settings, contentDescription = "设置") },
                        label = { Text("设置") }
                    )
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (selectedTab) {
                    0 -> StudyScreen(
                        wordList = wordList,
                        dailyGoal = dailyGoal,
                        todayStudiedCount = todayStudiedCount,
                        autoSpeak = autoSpeak,
                        queueFilter = activeQueueFilter,
                        onQueueFilterChange = { activeQueueFilter = it },
                        onSpeak = { speakWord(it) },
                        onReviewResult = { updatedWord, countProgress ->
                            val newList = wordList.map { if (it.id == updatedWord.id) updatedWord else it }
                            saveWords(newList)
                            if (countProgress) recordStudyProgress()
                        },
                        onToggleStar = { wordId ->
                            val newList = wordList.map {
                                if (it.id == wordId) it.copy(isStarred = !it.isStarred) else it
                            }
                            saveWords(newList)
                        }
                    )
                    1 -> DictionaryScreen(
                        wordList = wordList,
                        onSpeak = { speakWord(it) },
                        onToggleStar = { wordId ->
                            val newList = wordList.map {
                                if (it.id == wordId) it.copy(isStarred = !it.isStarred) else it
                            }
                            saveWords(newList)
                        },
                        onAddWord = { newWord ->
                            saveWords(listOf(newWord) + wordList)
                        },
                        onImportWords = { imported ->
                            val existingWords = wordList.map { it.word.lowercase() }.toSet()
                            val uniqueNew = imported.filter { it.word.lowercase() !in existingWords }
                            saveWords(uniqueNew + wordList)
                            Toast.makeText(context, "成功导入 ${uniqueNew.size} 个新词", Toast.LENGTH_SHORT).show()
                        },
                        onDeleteWord = { wordId ->
                            saveWords(wordList.filterNot { it.id == wordId })
                        },
                        onStartTargetedReview = { filter ->
                            activeQueueFilter = filter
                            selectedTab = 0
                        }
                    )
                    2 -> StatsScreen(
                        wordList = wordList,
                        dailyGoal = dailyGoal,
                        todayStudiedCount = todayStudiedCount,
                        historyMap = historyMap
                    )
                    3 -> SettingsScreen(
                        dailyGoal = dailyGoal,
                        onDailyGoalChange = {
                            dailyGoal = it
                            prefs.edit().putInt("daily_goal", it).apply()
                        },
                        autoSpeak = autoSpeak,
                        onAutoSpeakChange = {
                            autoSpeak = it
                            prefs.edit().putBoolean("auto_speak", it).apply()
                        },
                        useUkAccent = useUkAccent,
                        onAccentChange = {
                            useUkAccent = it
                            prefs.edit().putBoolean("uk_accent", it).apply()
                        },
                        speechRate = speechRate,
                        onSpeechRateChange = {
                            speechRate = it
                            prefs.edit().putFloat("speech_rate", it).apply()
                        },
                        darkThemeMode = darkThemeMode,
                        onDarkThemeChange = {
                            darkThemeMode = it
                            prefs.edit().putInt("dark_theme", it).apply()
                        },
                        onResetAll = {
                            saveWords(getDefaultWords())
                            todayStudiedCount = 0
                            historyMap = emptyMap()
                            prefs.edit().clear().apply()
                            Toast.makeText(context, "已恢复初始词库与默认设置", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }
        }
    }
}

// SM-2 记忆调度核心算法 (quality: 1=重来, 2=困难, 3=良好, 4=简单)
fun calculateSm2(word: WordItem, quality: Int): WordItem {
    val now = System.currentTimeMillis()
    val dayMillis = 24L * 60 * 60 * 1000
    var reps = word.repetitions
    var interval = word.intervalDays
    var ef = word.easeFactor
    var wrong = word.wrongCount

    if (quality == 1) {
        reps = 0
        interval = 0f
        wrong += 1
        ef = max(1.3f, ef - 0.2f)
        return word.copy(
            repetitions = reps,
            intervalDays = interval,
            easeFactor = ef,
            nextReviewTime = now + 60_000L, // 1分钟后重现
            wrongCount = wrong
        )
    }

    when (reps) {
        0 -> interval = if (quality == 2) 0.5f else if (quality == 3) 1f else 3f
        1 -> interval = if (quality == 2) 2f else if (quality == 3) 4f else 7f
        else -> {
            val multiplier = when (quality) {
                2 -> 1.2f
                3 -> ef
                else -> ef * 1.3f
            }
            interval = max(1f, (interval * multiplier).roundToInt().toFloat())
        }
    }

    reps += 1
    ef = max(1.3f, ef + (0.1f - (4 - quality) * (0.08f + (4 - quality) * 0.02f)))

    return word.copy(
        repetitions = reps,
        intervalDays = interval,
        easeFactor = ef,
        nextReviewTime = now + (interval * dayMillis).toLong(),
        wrongCount = wrong
    )
}

fun formatIntervalLabel(word: WordItem, quality: Int): String {
    val next = calculateSm2(word, quality)
    val days = next.intervalDays
    return when {
        days <= 0f -> "1分钟"
        days < 1f -> "12小时"
        else -> "${days.roundToInt()}天"
    }
}

@Composable
fun StudyScreen(
    wordList: List<WordItem>,
    dailyGoal: Int,
    todayStudiedCount: Int,
    autoSpeak: Boolean,
    queueFilter: QueueFilter,
    onQueueFilterChange: (QueueFilter) -> Unit,
    onSpeak: (String) -> Unit,
    onReviewResult: (WordItem, Boolean) -> Unit,
    onToggleStar: (String) -> Unit
) {
    var studyMode by remember { mutableStateOf(StudyMode.FLASHCARD) }
    var isCardFlipped by remember { mutableStateOf(false) }
    var spellingInput by remember { mutableStateOf("") }
    var spellingChecked by remember { mutableStateOf(false) }
    var selectedQuizOption by remember { mutableStateOf<String?>(null) }

    val now = System.currentTimeMillis()
    val studyQueue = remember(wordList, queueFilter) {
        when (queueFilter) {
            QueueFilter.STARRED -> wordList.filter { it.isStarred }
            QueueFilter.MISTAKES -> wordList.filter { it.wrongCount > 0 }.sortedByDescending { it.wrongCount }
            QueueFilter.DAILY -> {
                val dueWords = wordList.filter { it.repetitions > 0 && it.nextReviewTime <= now }
                    .sortedBy { it.nextReviewTime }
                val newWords = wordList.filter { it.repetitions == 0 }
                (dueWords + newWords).take(max(5, dailyGoal))
            }
        }
    }

    val currentWord = studyQueue.firstOrNull()

    // 切换新词时重置交互状态并自动发音
    LaunchedEffect(currentWord?.id, studyMode) {
        isCardFlipped = false
        spellingInput = ""
        spellingChecked = false
        selectedQuizOption = null
        if (currentWord != null && autoSpeak) {
            onSpeak(currentWord.word)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        // 顶部进度与队列筛选
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "今日进度 $todayStudiedCount / $dailyGoal",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "队列剩余 ${studyQueue.size} 词",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { (todayStudiedCount.toFloat() / max(1, dailyGoal)).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
        )

        Spacer(modifier = Modifier.height(10.dp))

        // 队列切换与学习模式切换
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            QueueFilter.entries.forEach { filter ->
                FilterChip(
                    selected = queueFilter == filter,
                    onClick = { onQueueFilterChange(filter) },
                    label = { Text(filter.label, fontSize = 12.sp) }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StudyMode.entries.forEach { mode ->
                val selected = studyMode == mode
                OutlinedButton(
                    onClick = { studyMode = mode },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    colors = if (selected) ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ) else ButtonDefaults.outlinedButtonColors()
                ) {
                    Text(mode.label, fontSize = 12.sp, maxLines = 1)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (currentWord == null) {
            // 队列完成视图
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "当前队列已全部完成！",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "你可以切换「生词本/错题强化」，或在词库中添加更多新词。",
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            // 主学习卡片区域
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clickable(enabled = studyMode == StudyMode.FLASHCARD) {
                        isCardFlipped = !isCardFlipped
                    },
                shape = RoundedCornerShape(20.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 顶部工具栏：标签 + 发音 + 星标
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(
                                    if (currentWord.repetitions == 0) "新词"
                                    else "已复习 ${currentWord.repetitions} 次"
                                )
                            }
                        )
                        Row {
                            IconButton(onClick = { onSpeak(currentWord.word) }) {
                                Icon(Icons.Default.VolumeUp, contentDescription = "发音")
                            }
                            IconButton(onClick = { onToggleStar(currentWord.id) }) {
                                Icon(
                                    imageVector = if (currentWord.isStarred) Icons.Default.Star else Icons.Default.StarBorder,
                                    contentDescription = "收藏",
                                    tint = if (currentWord.isStarred) Color(0xFFFFB300) else LocalContentColor.current
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    when (studyMode) {
                        StudyMode.FLASHCARD -> {
                            Text(
                                text = currentWord.word,
                                fontSize = 34.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            if (currentWord.phonetic.isNotBlank()) {
                                Text(
                                    text = currentWord.phonetic,
                                    fontSize = 16.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Spacer(modifier = Modifier.height(24.dp))

                            if (!isCardFlipped) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(160.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("点击卡片查看释义与例句", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            } else {
                                WordDetailSection(currentWord)
                            }
                        }

                        StudyMode.SPELLING -> {
                            Text(
                                text = currentWord.meaning,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            if (currentWord.phonetic.isNotBlank()) {
                                Text(
                                    text = "${currentWord.phonetic}  (${currentWord.word.length}个字母)",
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Spacer(modifier = Modifier.height(20.dp))

                            OutlinedTextField(
                                value = spellingInput,
                                onValueChange = { if (!spellingChecked) spellingInput = it },
                                label = { Text("输入完整英文单词") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            if (!spellingChecked) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedButton(onClick = {
                                        val prefix = currentWord.word.take(
                                            (spellingInput.length + 1).coerceAtMost(currentWord.word.length)
                                        )
                                        spellingInput = prefix
                                    }) {
                                        Text("提示一字母")
                                    }
                                    Button(onClick = {
                                        spellingChecked = true
                                        isCardFlipped = true
                                        onSpeak(currentWord.word)
                                    }) {
                                        Text("核对拼写")
                                    }
                                }
                            } else {
                                val isCorrect = spellingInput.trim().equals(currentWord.word.trim(), ignoreCase = true)
                                Text(
                                    text = if (isCorrect) "拼写完全正确！${currentWord.word}"
                                    else "拼写有误，正确单词：${currentWord.word}",
                                    color = if (isCorrect) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                WordDetailSection(currentWord)
                            }
                        }

                        StudyMode.QUIZ -> {
                            Text(
                                text = currentWord.word,
                                fontSize = 32.sp,
                                fontWeight = FontWeight.Bold
                            )
                            if (currentWord.phonetic.isNotBlank()) {
                                Text(
                                    text = currentWord.phonetic,
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            val options = remember(currentWord.id) {
                                val distractors = wordList
                                    .filter { it.id != currentWord.id }
                                    .shuffled()
                                    .take(3)
                                    .map { it.meaning }
                                (distractors + currentWord.meaning).shuffled()
                            }

                            options.forEach { option ->
                                val isSelected = selectedQuizOption == option
                                val isAnswer = option == currentWord.meaning
                                val containerColor = when {
                                    selectedQuizOption == null -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                    isAnswer -> Color(0xFF2E7D32).copy(alpha = 0.2f)
                                    isSelected -> MaterialTheme.colorScheme.error.copy(alpha = 0.2f)
                                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f)
                                }

                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = selectedQuizOption == null) {
                                            selectedQuizOption = option
                                            isCardFlipped = true
                                        },
                                    color = containerColor,
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(
                                        text = option,
                                        modifier = Modifier.padding(14.dp),
                                        fontSize = 15.sp
                                    )
                                }
                            }

                            if (selectedQuizOption != null) {
                                Spacer(modifier = Modifier.height(12.dp))
                                WordDetailSection(currentWord)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 底部 SM-2 四级反馈按钮
            val showRatingButtons = isCardFlipped || studyMode != StudyMode.FLASHCARD
            if (!showRatingButtons) {
                Button(
                    onClick = { isCardFlipped = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("显示答案", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                val ratings = listOf(
                    Triple(1, "重来", Color(0xFFD32F2F)),
                    Triple(2, "困难", Color(0xFFEF6C00)),
                    Triple(3, "良好", Color(0xFF1565C0)),
                    Triple(4, "简单", Color(0xFF2E7D32))
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ratings.forEach { (quality, label, color) ->
                        Button(
                            onClick = {
                                val updated = calculateSm2(currentWord, quality)
                                onReviewResult(updated, quality > 1)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(56.dp),
                            contentPadding = PaddingValues(2.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = color)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(label, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(
                                    text = formatIntervalLabel(currentWord, quality),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WordDetailSection(word: WordItem) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HorizontalDivider()
        Text(
            text = word.meaning,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (word.example.isNotBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("双语例句", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(word.example, fontSize = 14.sp)
                }
            }
        }
        if (word.tip.isNotBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Lightbulb,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(word.tip, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
fun DictionaryScreen(
    wordList: List<WordItem>,
    onSpeak: (String) -> Unit,
    onToggleStar: (String) -> Unit,
    onAddWord: (WordItem) -> Unit,
    onImportWords: (List<WordItem>) -> Unit,
    onDeleteWord: (String) -> Unit,
    onStartTargetedReview: (QueueFilter) -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableIntStateOf(0) } // 0:全部 1:生词本 2:错题本 3:已掌握
    var showAddDialog by remember { mutableStateOf(false) }

    // CSV 文件导入
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val inputStream = context.contentResolver.openInputStream(uri)
                val reader = BufferedReader(InputStreamReader(inputStream))
                val parsed = mutableListOf<WordItem>()
                reader.forEachLine { line ->
                    val parts = line.split(",").map { it.trim() }
                    if (parts.size >= 2 && parts[0].isNotBlank() && !parts[0].equals("word", ignoreCase = true)) {
                        parsed.add(
                            WordItem(
                                word = parts[0],
                                phonetic = parts.getOrElse(1) { "" },
                                meaning = parts.getOrElse(2) { parts[1] },
                                example = parts.getOrElse(3) { "" },
                                tip = parts.getOrElse(4) { "" }
                            )
                        )
                    }
                }
                reader.close()
                onImportWords(parsed)
            } catch (e: Exception) {
                Toast.makeText(context, "导入失败：请确认是 UTF-8 编码的 CSV 文件", Toast.LENGTH_LONG).show()
            }
        }
    }

    // CSV 文件导出
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    val header = "word,phonetic,meaning,example,tip\n"
                    out.write(header.toByteArray())
                    wordList.forEach { w ->
                        val row = "${w.word.replace(",", " ")},${w.phonetic.replace(",", " ")},${w.meaning.replace(",", "；")},${w.example.replace(",", " ")},${w.tip.replace(",", " ")}\n"
                        out.write(row.toByteArray())
                    }
                }
                Toast.makeText(context, "词库已成功导出为 CSV", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "导出失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val filteredWords = remember(wordList, searchQuery, selectedCategory) {
        wordList.filter { item ->
            val matchCat = when (selectedCategory) {
                1 -> item.isStarred
                2 -> item.wrongCount > 0
                3 -> item.repetitions >= 2
                else -> true
            }
            val matchSearch = searchQuery.isBlank() ||
                item.word.contains(searchQuery, ignoreCase = true) ||
                item.meaning.contains(searchQuery, ignoreCase = true)
            matchCat && matchSearch
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        // 顶部操作栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("词库管理 (${wordList.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Row {
                IconButton(onClick = { importLauncher.launch(arrayOf("text/*", "text/csv", "application/csv")) }) {
                    Icon(Icons.Default.UploadFile, contentDescription = "导入CSV")
                }
                IconButton(onClick = { exportLauncher.launch("VocabMaster_Export.csv") }) {
                    Icon(Icons.Default.Download, contentDescription = "导出CSV")
                }
                IconButton(onClick = { showAddDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = "添加单词")
                }
            }
        }

        // 搜索框
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("搜索英文单词或中文释义...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(8.dp))

        // 分类标签
        val tabs = listOf("全部", "生词本", "错题本", "已掌握")
        TabRow(selectedTabIndex = selectedCategory) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedCategory == index,
                    onClick = { selectedCategory = index },
                    text = { Text(title, fontSize = 13.sp) }
                )
            }
        }

        // 快捷专项复习按钮
        if (selectedCategory == 1 || selectedCategory == 2) {
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = {
                    onStartTargetedReview(
                        if (selectedCategory == 1) QueueFilter.STARRED else QueueFilter.MISTAKES
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (selectedCategory == 1) "立即专项复习生词本" else "立即专项攻克错题本")
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filteredWords, key = { it.id }) { item ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(item.word, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                if (item.phonetic.isNotBlank()) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(item.phonetic, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                                }
                                if (item.wrongCount > 0) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        "错${item.wrongCount}次",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = item.meaning,
                                fontSize = 14.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onSpeak(item.word) }) {
                            Icon(Icons.Default.VolumeUp, contentDescription = "发音")
                        }
                        IconButton(onClick = { onToggleStar(item.id) }) {
                            Icon(
                                imageVector = if (item.isStarred) Icons.Default.Star else Icons.Default.StarBorder,
                                contentDescription = "星标",
                                tint = if (item.isStarred) Color(0xFFFFB300) else LocalContentColor.current
                            )
                        }
                        IconButton(onClick = { onDeleteWord(item.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var newWord by remember { mutableStateOf("") }
        var newPhonetic by remember { mutableStateOf("") }
        var newMeaning by remember { mutableStateOf("") }
        var newExample by remember { mutableStateOf("") }
        var newTip by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("添加自定义单词") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = newWord, onValueChange = { newWord = it }, label = { Text("英文单词 *") })
                    OutlinedTextField(value = newPhonetic, onValueChange = { newPhonetic = it }, label = { Text("音标 (可选)") })
                    OutlinedTextField(value = newMeaning, onValueChange = { newMeaning = it }, label = { Text("中文释义 *") })
                    OutlinedTextField(value = newExample, onValueChange = { newExample = it }, label = { Text("双语例句 (可选)") })
                    OutlinedTextField(value = newTip, onValueChange = { newTip = it }, label = { Text("记忆助记 (可选)") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (newWord.isNotBlank() && newMeaning.isNotBlank()) {
                        onAddWord(
                            WordItem(
                                word = newWord.trim(),
                                phonetic = newPhonetic.trim(),
                                meaning = newMeaning.trim(),
                                example = newExample.trim(),
                                tip = newTip.trim()
                            )
                        )
                        showAddDialog = false
                    }
                }) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
fun StatsScreen(
    wordList: List<WordItem>,
    dailyGoal: Int,
    todayStudiedCount: Int,
    historyMap: Map<String, Int>
) {
    val totalCount = wordList.size
    val masteredCount = wordList.count { it.repetitions >= 2 }
    val learningCount = wordList.count { it.repetitions == 1 }
    val newCount = wordList.count { it.repetitions == 0 }

    // 计算连续打卡天数
    val streakDays = remember(historyMap, todayStudiedCount) {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val cal = Calendar.getInstance()
        var streak = 0
        for (i in 0..365) {
            val key = sdf.format(cal.time)
            val count = historyMap[key] ?: 0
            if (count > 0) {
                streak++
            } else if (i > 0) {
                break
            }
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        streak
    }

    // 生成过去 28 天热力图数据
    val last28Days = remember(historyMap) {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val labelFmt = SimpleDateFormat("MM/dd", Locale.getDefault())
        (27 downTo 0).map { offset ->
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, -offset)
            val key = sdf.format(cal.time)
            Triple(labelFmt.format(cal.time), historyMap[key] ?: 0, key)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("学习数据看板", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

        // 核心指标卡片组
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StatCard(
                title = "连续打卡",
                value = "$streakDays 天",
                accent = Color(0xFFEF6C00),
                modifier = Modifier.weight(1f)
            )
            StatCard(
                title = "累计掌握",
                value = "$masteredCount 词",
                accent = Color(0xFF2E7D32),
                modifier = Modifier.weight(1f)
            )
            StatCard(
                title = "今日完成",
                value = "$todayStudiedCount/$dailyGoal",
                accent = Color(0xFF1565C0),
                modifier = Modifier.weight(1f)
            )
        }

        // 词汇掌握分布
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("词库掌握分布 (总计 $totalCount 词)", fontWeight = FontWeight.Bold)
                Text("已掌握：$masteredCount  |  学习中：$learningCount  |  未学习：$newCount", fontSize = 13.sp)
                val safeTotal = max(1, totalCount).toFloat()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(CircleShape)
                ) {
                    if (masteredCount > 0) {
                        Box(
                            modifier = Modifier
                                .weight(masteredCount / safeTotal)
                                .fillMaxHeight()
                                .background(Color(0xFF2E7D32))
                        )
                    }
                    if (learningCount > 0) {
                        Box(
                            modifier = Modifier
                                .weight(learningCount / safeTotal)
                                .fillMaxHeight()
                                .background(Color(0xFF1565C0))
                        )
                    }
                    if (newCount > 0) {
                        Box(
                            modifier = Modifier
                                .weight(newCount / safeTotal)
                                .fillMaxHeight()
                                .background(Color.LightGray)
                        )
                    }
                }
            }
        }

        // 28天学习热力图
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("近 28 天记忆热力图", fontWeight = FontWeight.Bold)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    last28Days.chunked(7).forEach { week ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            week.forEach { (dateLabel, count, _) ->
                                val cellColor = when {
                                    count == 0 -> MaterialTheme.colorScheme.surfaceVariant
                                    count < 10 -> Color(0xFFA5D6A7)
                                    count < dailyGoal -> Color(0xFF66BB6A)
                                    else -> Color(0xFF2E7D32)
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(cellColor),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (count > 0) "$count" else dateLabel.takeLast(2),
                                        fontSize = 10.sp,
                                        color = if (count >= 10) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                Text(
                    text = "注：方块内数字为当日复习词数，颜色越深代表记忆强度越高。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun StatCard(title: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Card(modifier = modifier, shape = RoundedCornerShape(14.dp)) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(6.dp))
            Text(value, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = accent)
        }
    }
}

@Composable
fun SettingsScreen(
    dailyGoal: Int,
    onDailyGoalChange: (Int) -> Unit,
    autoSpeak: Boolean,
    onAutoSpeakChange: (Boolean) -> Unit,
    useUkAccent: Boolean,
    onAccentChange: (Boolean) -> Unit,
    speechRate: Float,
    onSpeechRateChange: (Float) -> Unit,
    darkThemeMode: Int,
    onDarkThemeChange: (Int) -> Unit,
    onResetAll: () -> Unit
) {
    var showResetConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("偏好与系统设置", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("每日学习目标：$dailyGoal 词", fontWeight = FontWeight.Bold)
                Slider(
                    value = dailyGoal.toFloat(),
                    onValueChange = { onDailyGoalChange(it.roundToInt()) },
                    valueRange = 5f..100f,
                    steps = 18
                )

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("切词自动朗读发音")
                    Switch(checked = autoSpeak, onCheckedChange = onAutoSpeakChange)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("默认发音口音")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !useUkAccent,
                            onClick = { onAccentChange(false) },
                            label = { Text("美式 US") }
                        )
                        FilterChip(
                            selected = useUkAccent,
                            onClick = { onAccentChange(true) },
                            label = { Text("英式 UK") }
                        )
                    }
                }

                Text("语音朗读语速：${String.format(Locale.US, "%.2f", speechRate)}x")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.75f to "慢速 0.75x", 1.0f to "标准 1.0x", 1.25f to "快速 1.25x").forEach { (rate, label) ->
                        FilterChip(
                            selected = speechRate == rate,
                            onClick = { onSpeechRateChange(rate) },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("界面主题模式")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = darkThemeMode == 0,
                            onClick = { onDarkThemeChange(0) },
                            label = { Text("日间模式") }
                        )
                        FilterChip(
                            selected = darkThemeMode == 1,
                            onClick = { onDarkThemeChange(1) },
                            label = { Text("深色护眼") }
                        )
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("CSV 词库导入格式说明", fontWeight = FontWeight.Bold)
                Text(
                    text = "支持 UTF-8 编码的 .csv 文件，每行格式：\n单词,音标,中文释义,双语例句,记忆助记\n（仅需前两项“单词,释义”亦可直接导入）",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        OutlinedButton(
            onClick = { showResetConfirm = true },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
        ) {
            Text("重置所有学习记录与词库")
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("确认重置？") },
            text = { Text("此操作将清空你的记忆进度、打卡热力图和自定义导入词汇，恢复为初始默认词库。") },
            confirmButton = {
                Button(
                    onClick = {
                        onResetAll()
                        showResetConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("确认重置")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }
}

fun getDefaultWords(): List<WordItem> = listOf(
    WordItem(word = "abandon", phonetic = "/əˈbændən/", meaning = "v. 放弃，遗弃；n. 放任", example = "Never abandon hope even in the darkest hour.\n即使在最黑暗的时刻也不要放弃希望。", tip = "a(不) + bandon(控制) -> 不受控制地放任/放弃"),
    WordItem(word = "abstract", phonetic = "/ˈæbstrækt/", meaning = "adj. 抽象的；n. 摘要；v. 提取", example = "Beauty is an abstract concept.\n美是一个抽象的概念。", tip = "abs(离开) + tract(拉) -> 抽离出来的 -> 抽象的"),
    WordItem(word = "accumulate", phonetic = "/əˈkjuːmjəleɪt/", meaning = "v. 积累，积聚", example = "Dust quickly accumulates if we don't sweep the floor.\n如果不扫地，灰尘很快就会积聚。", tip = "ac(加强) + cumul(堆积) + ate -> 不断堆积起来"),
    WordItem(word = "accurate", phonetic = "/ˈækjərət/", meaning = "adj. 精确的，准确的", example = "The model provides accurate weather forecasts.\n该模型提供准确的天气预报。", tip = "ac(一再) + cur(关心) + ate -> 一再留心核对的 -> 精确的"),
    WordItem(word = "acknowledge", phonetic = "/əkˈnɒlɪdʒ/", meaning = "v. 承认；致谢；告知收到", example = "She refused to acknowledge defeat.\n她拒绝承认失败。", tip = "ac + knowledge(知道) -> 让别人知道你认可 -> 承认"),
    WordItem(word = "adapt", phonetic = "/əˈdæpt/", meaning = "v. 适应；改编", example = "Species must adapt to changing environments.\n物种必须适应不断变化的环境。", tip = "ad(去) + apt(适合) -> 使适合 -> 适应"),
    WordItem(word = "adequate", phonetic = "/ˈædɪkwət/", meaning = "adj. 充足的，适当的", example = "Make sure you get adequate sleep before the exam.\n确保考前有充足的睡眠。", tip = "ad + equ(相等) + ate -> 数量与需求相等 -> 充足的"),
    WordItem(word = "advocate", phonetic = "/ˈædvəkeɪt/", meaning = "v. 提倡，拥护；n. 提倡者", example = "Many experts advocate a balanced diet.\n许多专家提倡均衡饮食。", tip = "ad(向) + voc(喊/声音) + ate -> 大声疾呼支持 -> 提倡"),
    WordItem(word = "aesthetic", phonetic = "/iːsˈθetɪk/", meaning = "adj. 美学的，审美的", example = "The building has high aesthetic value.\n这座建筑具有很高的审美价值。", tip = "aesthet(感觉) + ic -> 对美的感觉 -> 审美的"),
    WordItem(word = "ambiguous", phonetic = "/æmˈbɪɡjuəs/", meaning = "adj. 模棱两可的，含糊不清的", example = "His reply to the question was intentionally ambiguous.\n他对这个问题的回答故意含糊其辞。", tip = "ambi(两边) + ag(走) + ous -> 两边都走得通 -> 模棱两可的"),
    WordItem(word = "amplify", phonetic = "/ˈæmplɪfaɪ/", meaning = "v. 放大，增强；详述", example = "The microphone amplifies the speaker's voice.\n麦克风放大了演讲者的声音。", tip = "ampl(大) + ify(使) -> 使变大 -> 放大"),
    WordItem(word = "anticipate", phonetic = "/ænˈtɪsɪpeɪt/", meaning = "v. 预期，预料；期望", example = "We anticipate a sharp rise in demand next month.\n我们预计下个月需求将急剧上升。", tip = "anti(先/前) + cip(拿) + ate -> 提前拿到心里 -> 预料"),
    WordItem(word = "apparent", phonetic = "/əˈpærənt/", meaning = "adj. 显而易见的；表面上的", example = "It soon became apparent that they were lost.\n很快就可以明显看出他们迷路了。", tip = "ap(加强) + par(出现) + ent -> 清晰呈现出来的 -> 显而易见的"),
    WordItem(word = "arbitrary", phonetic = "/ˈɑːbɪtrəri/", meaning = "adj. 任意的，武断的", example = "The choice of date was completely arbitrary.\n日期的选择完全是随意的。", tip = "arbitr(判断) + ary -> 凭个人主观判断的 -> 武断的"),
    WordItem(word = "authentic", phonetic = "/ɔːˈθentɪk/", meaning = "adj. 真正的，可信的，正宗的", example = "This restaurant serves authentic Sichuan cuisine.\n这家餐厅供应正宗的川菜。", tip = "auto(自己) + hent(做) + ic -> 亲手做的真品 -> 真正的"),
    WordItem(word = "beneficial", phonetic = "/ˌbenɪˈfɪʃl/", meaning = "adj. 有益的，有利的", example = "Regular exercise is beneficial to mental health.\n规律运动对心理健康有益。", tip = "bene(好) + fic(做) + ial -> 做好事的 -> 有益的"),
    WordItem(word = "catalyst", phonetic = "/ˈkætəlɪst/", meaning = "n. 催化剂；促使事情发展的因素", example = "The new policy acted as a catalyst for economic growth.\n新政策起到了推动经济增长的催化剂作用。", tip = "cata(向下) + lys(解开) + t -> 加速分解反应的物质 -> 催化剂"),
    WordItem(word = "coherent", phonetic = "/kəʊˈhɪərənt/", meaning = "adj. 连贯的，条理清晰的", example = "She presented a coherent argument in her essay.\n她在文章中提出了条理清晰的论点。", tip = "co(共同) + her(粘附) + ent -> 紧粘在一起的 -> 连贯的"),
    WordItem(word = "collaborate", phonetic = "/kəˈlæbəreɪt/", meaning = "v. 合作，协作", example = "Researchers from two universities collaborated on the project.\n两所大学的研究人员在该项目上进行了合作。", tip = "col(共同) + labor(劳动) + ate -> 共同劳动 -> 合作"),
    WordItem(word = "compensate", phonetic = "/ˈkɒmpenseɪt/", meaning = "v. 补偿，弥补", example = "Nothing can compensate for the loss of time.\n没有什么能弥补时间的损失。", tip = "com(共同) + pens(花费/称重) + ate -> 称重使两边平衡 -> 补偿"),
    WordItem(word = "comprehensive", phonetic = "/ˌkɒmprɪˈhensɪv/", meaning = "adj. 全面的，综合的", example = "The book offers a comprehensive guide to machine learning.\n这本书提供了机器学习的全面指南。", tip = "com(全部) + prehens(抓住) + ive -> 全部抓住的 -> 全面的"),
    WordItem(word = "concise", phonetic = "/kənˈsaɪs/", meaning = "adj. 简明的，简洁的", example = "Keep your summary clear and concise.\n保持你的总结清晰简明。", tip = "con(全部) + cise(切) -> 切掉多余部分 -> 简明的"),
    WordItem(word = "consensus", phonetic = "/kənˈsensəs/", meaning = "n. 共识，一致意见", example = "The committee finally reached a consensus.\n委员会最终达成了共识。", tip = "con(共同) + sens(感觉) + us -> 大家感觉一致 -> 共识"),
    WordItem(word = "contemplate", phonetic = "/ˈkɒntəmpleɪt/", meaning = "v. 深思，沉思；打算", example = "He stood by the window contemplating his future.\n他站在窗边沉思着自己的未来。", tip = "con + templ(神庙/观察) + ate -> 在神庙中静思 -> 沉思"),
    WordItem(word = "contradict", phonetic = "/ˌkɒntrəˈdɪkt/", meaning = "v. 反驳；与……矛盾", example = "The witness's statement contradicted the evidence.\n证人的陈述与证据相矛盾。", tip = "contra(相反) + dict(说) -> 反着说 -> 反驳/矛盾"),
    WordItem(word = "criteria", phonetic = "/kraɪˈtɪəriə/", meaning = "n. 标准，准则（criterion的复数）", example = "What criteria are used to evaluate applicants?\n评估申请人的标准是什么？", tip = "crit(判断) + eria -> 用来做判断的依据 -> 标准"),
    WordItem(word = "crucial", phonetic = "/ˈkruːʃl/", meaning = "adj. 至关重要的，决定性的", example = "Early detection is crucial for successful treatment.\n早期发现对成功治疗至关重要。", tip = "cruc(十字路口) + ial -> 在十字路口做选择 -> 至关重要的"),
    WordItem(word = "deliberate", phonetic = "/dɪˈlɪbərət/", meaning = "adj. 故意的；深思熟虑的；v. 仔细考虑", example = "That was a deliberate attempt to mislead the public.\n那是一次蓄意误导公众的企图。", tip = "de(加强) + liber(天平/权衡) + ate -> 反复权衡 -> 深思熟虑的"),
    WordItem(word = "deteriorate", phonetic = "/dɪˈtɪəriəreɪt/", meaning = "v. 恶化，变坏", example = "Air quality in the city continued to deteriorate.\n该市的空气质量持续恶化。", tip = "deterior(更坏) + ate -> 变得更坏 -> 恶化"),
    WordItem(word = "diminish", phonetic = "/dɪˈmɪnɪʃ/", meaning = "v. 减少，削弱，降低", example = "The pain will gradually diminish over time.\n随着时间的推移，疼痛会逐渐减轻。", tip = "di(分开) + min(小) + ish -> 变小 -> 减少"),
    WordItem(word = "eloquent", phonetic = "/ˈeləkwənt/", meaning = "adj. 雄辩的，有说服力的", example = "She gave an eloquent speech on climate change.\n她就气候变化发表了极具说服力的演讲。", tip = "e(出) + loqu(说) + ent -> 滔滔不绝说出来的 -> 雄辩的"),
    WordItem(word = "empathy", phonetic = "/ˈempəθi/", meaning = "n. 共情，同理心", example = "Good leaders listen with genuine empathy.\n优秀的领导者会带着真诚的同理心倾听。", tip = "em(进入) + pathy(感情) -> 进入他人感情 -> 共情"),
    WordItem(word = "enhance", phonetic = "/ɪnˈhɑːns/", meaning = "v. 提高，增强，提升", example = "Good lighting will enhance the atmosphere of the room.\n良好的照明会提升房间的氛围。", tip = "en(使) + hance(高) -> 使变高 -> 提升"),
    WordItem(word = "fluctuate", phonetic = "/ˈflʌktʃueɪt/", meaning = "v. 波动，起伏不定", example = "Vegetable prices fluctuate according to the season.\n蔬菜价格随季节波动。", tip = "fluctu(波浪) + ate -> 像波浪一样起伏 -> 波动"),
    WordItem(word = "formidable", phonetic = "/ˈfɔːmɪdəbl/", meaning = "adj. 令人敬畏的；强大的，难对付的", example = "They face a formidable opponent in the final.\n他们在决赛中面临一个强大的对手。", tip = "formid(恐惧) + able -> 令人生畏的 -> 强大的"),
    WordItem(word = "hierarchy", phonetic = "/ˈhaɪərɑːki/", meaning = "n. 等级制度；层级体系", example = "There is a strict hierarchy within the organization.\n该组织内部有严格的等级制度。", tip = "hier(神圣) + archy(统治) -> 教阶等级 -> 等级制度"),
    WordItem(word = "hypothesis", phonetic = "/haɪˈpɒθəsɪs/", meaning = "n. 假设，假说", example = "The experiment was designed to test this hypothesis.\n该实验旨在检验这一假设。", tip = "hypo(在下面) + thesis(放置/论点) -> 放在下面的前提 -> 假设"),
    WordItem(word = "inevitable", phonetic = "/ɪnˈevɪtəbl/", meaning = "adj. 不可避免的，必然发生的", example = "Change is an inevitable part of life.\n变化是生活中不可避免的一部分。", tip = "in(不) + evit(躲避) + able -> 躲避不开的 -> 不可避免的"),
    WordItem(word = "intricate", phonetic = "/ˈɪntrɪkət/", meaning = "adj. 错综复杂的，精细的", example = "The watch mechanism is extremely intricate.\n这块手表的机械结构极其精密复杂。", tip = "in(进入) + tric(琐碎/纠缠) + ate -> 纠缠在一起的 -> 错综复杂的"),
    WordItem(word = "resilient", phonetic = "/rɪˈzɪliənt/", meaning = "adj. 有弹性的；有韧性的，能迅速恢复的", example = "Children are often remarkably resilient.\n孩子们往往具有惊人的心理韧性。", tip = "re(回) + sili(跳) + ent -> 压下去还能弹回来的 -> 有韧性的")
)
