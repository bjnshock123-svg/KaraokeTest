package com.example.karaokemusic_tuan

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.karaokemusic_tuan.ui.theme.KaraokeMusic_tuanTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.net.URL

// --- DATA MODELS ---
data class KaraokeWord(val text: String, val startTime: Long)
data class KaraokeLine(val words: List<KaraokeWord>) {
    val startTime: Long get() = words.firstOrNull()?.startTime ?: 0L
}

// --- VIEWMODEL ---
class PlayerViewModel(context: android.content.Context) : ViewModel() {
    private val exoPlayer = ExoPlayer.Builder(context).build()

    var lyrics by mutableStateOf<List<KaraokeLine>>(emptyList())
    var currentPosition by mutableLongStateOf(0L)
    var totalDuration by mutableLongStateOf(0L)
    var isPlaying by mutableStateOf(false)

    // Calculate active line index based on current playback position
    val activeLineIndex by derivedStateOf {
        val index = lyrics.indexOfLast { it.startTime <= currentPosition }
        if (index == -1) 0 else index
    }

    init {
        setupPlayer()
        loadLyrics()
    }

    private fun setupPlayer() {
        val beatUrl = "https://storage.googleapis.com/ikara-storage/tmp/beat.mp3"
        val mediaItem = MediaItem.fromUri(beatUrl)
        exoPlayer.setMediaItem(mediaItem)
        exoPlayer.prepare()

        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    totalDuration = exoPlayer.duration
                }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                Log.e("KARAOKE", "ExoPlayer Error: ${error.message}")
            }
        })

        viewModelScope.launch {
            while (true) {
                currentPosition = exoPlayer.currentPosition
                delay(50)
            }
        }
    }

    private fun loadLyrics() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val url = URL("https://storage.googleapis.com/ikara-storage/ikara/lyrics.xml")
                val connection = url.openConnection() as java.net.HttpURLConnection
                connection.setRequestProperty("User-Agent", "Mozilla/5.0")

                val factory = XmlPullParserFactory.newInstance()
                val parser = factory.newPullParser()
                parser.setInput(connection.inputStream, "UTF-8")

                val lines = mutableListOf<KaraokeLine>()
                var currentWords = mutableListOf<KaraokeWord>()
                var eventType = parser.eventType

                while (eventType != XmlPullParser.END_DOCUMENT) {
                    val tagName = parser.name
                    when (eventType) {
                        XmlPullParser.START_TAG -> {
                            if (tagName == "i") {
                                val seconds = parser.getAttributeValue(null, "va")?.toDouble() ?: 0.0
                                val startTimeMs = (seconds * 1000).toLong()
                                parser.next()
                                if (parser.eventType == XmlPullParser.TEXT) {
                                    currentWords.add(KaraokeWord(parser.text ?: "", startTimeMs))
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            if (tagName == "param" && currentWords.isNotEmpty()) {
                                lines.add(KaraokeLine(currentWords.toList()))
                                currentWords.clear()
                            }
                        }
                    }
                    eventType = parser.next()
                }

                withContext(Dispatchers.Main) {
                    lyrics = lines
                }
            } catch (e: Exception) {
                Log.e("KARAOKE", "Parsing Error: ${e.localizedMessage}")
            }
        }
    }

    fun togglePlayback() { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() }
    fun seekTo(pos: Long) { exoPlayer.seekTo(pos) }

    override fun onCleared() {
        super.onCleared()
        exoPlayer.release()
    }

    class Factory(private val context: android.content.Context) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T = PlayerViewModel(context) as T
    }
}

// --- UI COMPONENTS ---
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            KaraokeMusic_tuanTheme {
                val viewModel: PlayerViewModel = viewModel(factory = PlayerViewModel.Factory(applicationContext))
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    PlayerScreen(viewModel, Modifier.padding(innerPadding))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(viewModel: PlayerViewModel, modifier: Modifier) {
    val currentMs = viewModel.currentPosition
    val firstWordStart = viewModel.lyrics.firstOrNull()?.words?.firstOrNull()?.startTime ?: 0L
    val secondsUntilStart = ((firstWordStart - currentMs) / 1000).toInt()

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            CenterAlignedTopAppBar(
                title = { Text("KARAOKE PRO", color = Color.White) },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Color.Black)
            )

            // Lyric Display Area
            Box(modifier = Modifier.weight(1f)) {
                LyricList(viewModel)

                // 3, 2, 1 Countdown
                if (viewModel.isPlaying && secondsUntilStart in 1..3) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = secondsUntilStart.toString(),
                            color = Color.Yellow,
                            fontSize = 150.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            // COMING UP Text (Removed redundant preview, since list shows it now)
            val nextLineIndex = viewModel.activeLineIndex + 1
            val nextLine = viewModel.lyrics.getOrNull(nextLineIndex)
            if (nextLine != null) {
                Text(
                    text = "COMING UP: ${nextLine.words.joinToString("") { it.text }}",
                    color = Color.Gray,
                    fontSize = 14.sp,
                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                    modifier = Modifier.padding(bottom = 8.dp).fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
            }

            // Timers
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(currentMs), color = Color.White)
                Text("-" + formatTime((viewModel.totalDuration - currentMs).coerceAtLeast(0L)), color = Color.Yellow)
            }

            Slider(
                value = currentMs.toFloat(),
                onValueChange = { viewModel.seekTo(it.toLong()) },
                valueRange = 0f..viewModel.totalDuration.coerceAtLeast(1L).toFloat(),
                colors = SliderDefaults.colors(thumbColor = Color.Yellow, activeTrackColor = Color.Yellow)
            )

            Button(
                onClick = { viewModel.togglePlayback() },
                modifier = Modifier.fillMaxWidth().height(60.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.Yellow, contentColor = Color.Black)
            ) {
                Text(if (viewModel.isPlaying) "PAUSE" else "START SONG", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun LyricList(viewModel: PlayerViewModel) {
    val listState = rememberLazyListState()
    val lines = viewModel.lyrics
    val activeIndex = viewModel.activeLineIndex
    val currentPos = viewModel.currentPosition

    // Predictive Scroll: Start moving 1.5 seconds before next line
    val nextLineStart = lines.getOrNull(activeIndex + 1)?.startTime ?: Long.MAX_VALUE
    val isNearNextLine = (nextLineStart - currentPos) < 1500

    LaunchedEffect(activeIndex, isNearNextLine) {
        if (lines.isNotEmpty()) {
            // FIX 1: Use scrollToItem (snap) instead of animateScrollToItem (float)
            // to keep the active line immediately at the very top.
            val target = if (isNearNextLine && activeIndex + 1 < lines.size) activeIndex + 1 else activeIndex
            listState.scrollToItem(target)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        // FIX 2: Reduced vertical padding. The active line is now at the top.
        contentPadding = PaddingValues(top = 20.dp, bottom = 100.dp)
    ) {
        itemsIndexed(lines) { index, line ->
            val isLineActive = index == activeIndex
            val isPassed = index < activeIndex

            // FIX 3: Unify font size and weight.
            // All lines are now the same size (32.sp) and Bold.
            val fontSize = 32.sp
            val fontWeight = FontWeight.Bold

            // Differentiate lines using only color and opacity
            val baseColor = if (isLineActive) Color.White else Color.Gray
            val opacity = when {
                isLineActive -> 1f
                isPassed -> 0.1f // Very dim, about to vanish
                else -> 0.7f    // Future line (lighter than active)
            }

            val annotatedString = buildAnnotatedString {
                line.words.forEach { word ->
                    val isWordSung = currentPos >= word.startTime
                    withStyle(style = SpanStyle(
                        // Word coloring logic
                        color = if (isLineActive && isWordSung) Color.Yellow
                        else baseColor.copy(alpha = opacity),
                        fontSize = fontSize,
                        fontWeight = fontWeight
                    )) {
                        append(word.text)
                    }
                }
            }

            Text(
                text = annotatedString,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                lineHeight = 42.sp // Ensure spaces between lines remain consistent
            )
        }
    }
}

fun formatTime(ms: Long): String {
    val totalSec = ms / 1000
    return "%01d:%02d".format(totalSec / 60, totalSec % 60)
}