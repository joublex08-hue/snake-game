package com.snake.game

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

// Ukuran papan: 20 x 20 kotak
const val GRID = 20

data class Cell(val x: Int, val y: Int)

enum class Dir(val dx: Int, val dy: Int) {
    UP(0, -1), DOWN(0, 1), LEFT(-1, 0), RIGHT(1, 0)
}

enum class GameState { READY, PLAYING, PAUSED, OVER }

// true kalau aplikasi lagi dibuka, false kalau ditinggal ke home / app lain
val appInForeground = mutableStateOf(true)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SnakeGame() }
    }

    override fun onResume() {
        super.onResume()
        appInForeground.value = true
    }

    override fun onPause() {
        super.onPause()
        appInForeground.value = false
    }
}

// ================== SUARA & MUSIK (dibikin langsung dari kode) ==================
class SoundEngine {
    private val rate = 22050
    private val music: AudioTrack
    private val eatSfx: AudioTrack
    private val overSfx: AudioTrack

    init {
        music = buildTrack(makeMusic(), loop = true)
        eatSfx = buildTrack(makeEat(), loop = false)
        overSfx = buildTrack(makeGameOver(), loop = false)
    }

    private fun midiFreq(n: Int) = 440.0 * 2.0.pow((n - 69) / 12.0)
    private fun square(p: Double) = if (p % 1.0 < 0.5) 1.0 else -1.0
    private fun triangle(p: Double) = 4.0 * abs(p % 1.0 - 0.5) - 1.0

    private fun addNotes(
        out: DoubleArray, notes: IntArray, stepLen: Int, vol: Double, wave: (Double) -> Double
    ) {
        for (i in notes.indices) {
            val n = notes[i]
            if (n <= 0) continue
            val f = midiFreq(n)
            for (s in 0 until stepLen) {
                val idx = i * stepLen + s
                if (idx >= out.size) break
                val env = min(1.0, s / 150.0) *
                    min(1.0, (stepLen - s) / 300.0) *
                    (1.0 - 0.6 * s / stepLen)
                out[idx] += wave(s * f / rate) * vol * env
            }
        }
    }

    private fun toPcm(d: DoubleArray) =
        ShortArray(d.size) { i -> (d[i].coerceIn(-1.0, 1.0) * 32767).toInt().toShort() }

    // Lagu latar 8-bit (diulang terus)
    private fun makeMusic(): ShortArray {
        val melody = intArrayOf(
            72, 0, 76, 79, 76, 0, 72, 74, 76, 74, 72, 67, 69, 0, 67, 0,
            72, 0, 76, 79, 81, 79, 76, 74, 72, 74, 76, 74, 72, 0, 0, 0
        )
        val bass = intArrayOf(
            48, 0, 55, 0, 48, 0, 55, 0, 45, 0, 52, 0, 43, 0, 50, 0,
            48, 0, 55, 0, 53, 0, 57, 0, 43, 0, 50, 0, 48, 0, 48, 0
        )
        val stepLen = rate * 210 / 1000
        val out = DoubleArray(stepLen * melody.size)
        addNotes(out, melody, stepLen, 0.10, ::square)
        addNotes(out, bass, stepLen, 0.22, ::triangle)
        return toPcm(out)
    }

    // Suara "bling" pas makan apel
    private fun makeEat(): ShortArray {
        val len = rate * 120 / 1000
        val out = DoubleArray(len)
        var phase = 0.0
        for (s in 0 until len) {
            val f = 500.0 + 900.0 * s / len
            phase += f / rate
            out[s] = square(phase) * 0.25 * (1.0 - s.toDouble() / len)
        }
        return toPcm(out)
    }

    // Suara turun pas game over
    private fun makeGameOver(): ShortArray {
        val notes = intArrayOf(67, 64, 60, 55)
        val stepLen = rate * 170 / 1000
        val out = DoubleArray(stepLen * notes.size)
        addNotes(out, notes, stepLen, 0.25, ::square)
        return toPcm(out)
    }

    private fun buildTrack(data: ShortArray, loop: Boolean): AudioTrack {
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(data.size * 2)
            .build()
        track.write(data, 0, data.size)
        if (loop) track.setLoopPoints(0, data.size, -1)
        return track
    }

    fun setMusic(on: Boolean) {
        try {
            if (on) {
                if (music.playState != AudioTrack.PLAYSTATE_PLAYING) music.play()
            } else if (music.playState == AudioTrack.PLAYSTATE_PLAYING) {
                music.pause()
            }
        } catch (e: Exception) {
        }
    }

    private fun playSfx(t: AudioTrack) {
        try {
            t.stop()
            t.reloadStaticData()
            t.play()
        } catch (e: Exception) {
        }
    }

    fun eat() = playSfx(eatSfx)
    fun gameOver() = playSfx(overSfx)

    fun release() {
        music.release()
        eatSfx.release()
        overSfx.release()
    }
}

// ================== LOGIKA GAME ==================

// Taruh apel di kotak kosong secara acak
fun randomFood(snake: List<Cell>): Cell {
    val free = mutableListOf<Cell>()
    for (x in 0 until GRID) for (y in 0 until GRID) {
        val c = Cell(x, y)
        if (c !in snake) free.add(c)
    }
    return if (free.isEmpty()) Cell(0, 0) else free[Random.nextInt(free.size)]
}

val startSnake = listOf(Cell(10, 10), Cell(9, 10), Cell(8, 10))

@Composable
fun SnakeGame() {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val prefs = remember { context.getSharedPreferences("snake", Context.MODE_PRIVATE) }

    val sound = remember {
        try {
            SoundEngine()
        } catch (e: Exception) {
            null
        }
    }
    DisposableEffect(Unit) { onDispose { sound?.release() } }

    var highScore by remember { mutableIntStateOf(prefs.getInt("high", 0)) }
    var muted by remember { mutableStateOf(prefs.getBoolean("muted", false)) }
    var snake by remember { mutableStateOf(startSnake) }
    var prevSnake by remember { mutableStateOf(startSnake) }
    var progress by remember { mutableFloatStateOf(1f) }
    var dir by remember { mutableStateOf(Dir.RIGHT) }
    var nextDir by remember { mutableStateOf(Dir.RIGHT) }
    var food by remember { mutableStateOf(Cell(15, 10)) }
    var score by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf(GameState.READY) }
    val foreground by appInForeground

    // Ganti arah, tapi nggak boleh langsung balik badan
    fun changeDir(d: Dir) {
        val opposite = d.dx + dir.dx == 0 && d.dy + dir.dy == 0
        if (!opposite) nextDir = d
    }

    fun newGame() {
        snake = startSnake
        prevSnake = startSnake
        progress = 1f
        dir = Dir.RIGHT
        nextDir = Dir.RIGHT
        score = 0
        food = randomFood(startSnake)
        state = GameState.PLAYING
    }

    // Otomatis pause kalau aplikasi ditinggal
    LaunchedEffect(foreground) {
        if (!foreground && state == GameState.PLAYING) state = GameState.PAUSED
    }

    // Musik nyala cuma pas lagi main
    LaunchedEffect(state, muted, foreground) {
        sound?.setMusic(state == GameState.PLAYING && !muted && foreground)
    }

    // Game loop: jalan tiap frame biar gerakan ular halus
    LaunchedEffect(state) {
        if (state != GameState.PLAYING) return@LaunchedEffect
        var last = withFrameMillis { it }
        // Lanjut dari posisi terakhir (biar nggak "loncat" abis pause)
        var acc = (progress * maxOf(80L, 190L - score * 4L)).toLong()
        while (state == GameState.PLAYING) {
            val now = withFrameMillis { it }
            acc += now - last
            last = now
            // Makin tinggi skor, makin cepat
            val stepMs = maxOf(80L, 190L - score * 4L)
            if (acc >= stepMs) {
                acc -= stepMs
                if (acc > stepMs) acc = 0L
                dir = nextDir
                val head = snake.first()
                val newHead = Cell(head.x + dir.dx, head.y + dir.dy)
                val ate = newHead == food
                val body = if (ate) snake else snake.dropLast(1)
                val hitWall = newHead.x !in 0 until GRID || newHead.y !in 0 until GRID

                if (hitWall || newHead in body) {
                    progress = 1f
                    state = GameState.OVER
                    if (!muted) sound?.gameOver()
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (score > highScore) {
                        highScore = score
                        prefs.edit().putInt("high", score).apply()
                    }
                    break
                } else {
                    prevSnake = snake
                    snake = listOf(newHead) + body
                    if (ate) {
                        score++
                        food = randomFood(snake)
                        if (!muted) sound?.eat()
                    }
                }
            }
            progress = (acc.toFloat() / stepMs).coerceIn(0f, 1f)
        }
    }

    val bg = Color(0xFF0F1A12)
    val green = Color(0xFF4CAF50)

    Surface(modifier = Modifier.fillMaxSize(), color = bg) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("🐍 SNAKE", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8BC34A))
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Skor: $score", color = Color.White, fontSize = 18.sp)
                TextButton(onClick = {
                    muted = !muted
                    prefs.edit().putBoolean("muted", muted).apply()
                }) {
                    Text(if (muted) "🔇" else "🔊", fontSize = 22.sp)
                }
                Text("Rekor: $highScore", color = Color(0xFFFFD54F), fontSize = 18.sp)
            }
            Spacer(Modifier.height(8.dp))

            // ================== PAPAN GAME (bisa di-swipe) ==================
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .pointerInput(Unit) {
                        var total = Offset.Zero
                        detectDragGestures(
                            onDragStart = { total = Offset.Zero },
                            onDragEnd = {
                                if (abs(total.x) > 30f || abs(total.y) > 30f) {
                                    if (abs(total.x) > abs(total.y)) {
                                        changeDir(if (total.x > 0) Dir.RIGHT else Dir.LEFT)
                                    } else {
                                        changeDir(if (total.y > 0) Dir.DOWN else Dir.UP)
                                    }
                                }
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                total += amount
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cell = size.width / GRID

                    // Rumput kotak-kotak
                    for (x in 0 until GRID) for (y in 0 until GRID) {
                        drawRect(
                            color = if ((x + y) % 2 == 0) Color(0xFF8BC34A) else Color(0xFF7CB342),
                            topLeft = Offset(x * cell, y * cell),
                            size = Size(cell + 0.5f, cell + 0.5f)
                        )
                    }

                    // Apel
                    val fc = Offset(food.x * cell + cell / 2, food.y * cell + cell / 2)
                    drawCircle(Color(0x33000000), radius = cell * 0.42f, center = fc + Offset(cell * 0.06f, cell * 0.08f))
                    drawCircle(Color(0xFFE53935), radius = cell * 0.4f, center = fc)
                    drawCircle(Color(0x88FFFFFF), radius = cell * 0.1f, center = fc + Offset(-cell * 0.14f, -cell * 0.12f))
                    drawLine(
                        Color(0xFF5D4037),
                        start = fc + Offset(0f, -cell * 0.32f),
                        end = fc + Offset(cell * 0.05f, -cell * 0.5f),
                        strokeWidth = cell * 0.08f,
                        cap = StrokeCap.Round
                    )
                    drawOval(
                        Color(0xFF2E7D32),
                        topLeft = fc + Offset(cell * 0.06f, -cell * 0.54f),
                        size = Size(cell * 0.26f, cell * 0.14f)
                    )

                    // Posisi tiap ruas ular (digeser halus antara posisi lama & baru)
                    val n = snake.size
                    val pts = List(n) { i ->
                        val c = snake[i]
                        val p = prevSnake.getOrElse(i) { prevSnake.last() }
                        val x = p.x + (c.x - p.x) * progress
                        val y = p.y + (c.y - p.y) * progress
                        Offset(x * cell + cell / 2, y * cell + cell / 2)
                    }
                    fun widthOf(i: Int) = cell * (0.8f - 0.4f * i / max(1, n - 1))
                    val shadow = Offset(cell * 0.08f, cell * 0.1f)

                    // Bayangan badan
                    for (i in n - 1 downTo 1) {
                        drawLine(
                            Color(0x33000000), pts[i] + shadow, pts[i - 1] + shadow,
                            strokeWidth = widthOf(i), cap = StrokeCap.Round
                        )
                    }
                    // Badan (makin ke ekor makin gelap & kecil)
                    for (i in n - 1 downTo 1) {
                        val col = lerp(Color(0xFF66BB6A), Color(0xFF1B5E20), i.toFloat() / n)
                        drawLine(col, pts[i], pts[i - 1], strokeWidth = widthOf(i), cap = StrokeCap.Round)
                    }
                    // Belang kuning
                    for (i in 2 until n step 2) {
                        drawCircle(Color(0x99FFEB3B), radius = widthOf(i) * 0.22f, center = pts[i])
                    }

                    // Kepala
                    val head = pts[0]
                    val fwd = Offset(dir.dx.toFloat(), dir.dy.toFloat())
                    val side = Offset(-fwd.y, fwd.x)
                    val red = Color(0xFFD32F2F)

                    // Lidah melet-melet
                    if (state == GameState.PLAYING && progress < 0.5f) {
                        val tStart = head + fwd * (cell * 0.4f)
                        val tEnd = head + fwd * (cell * 0.72f)
                        drawLine(red, tStart, tEnd, strokeWidth = cell * 0.07f, cap = StrokeCap.Round)
                        drawLine(red, tEnd, tEnd + fwd * (cell * 0.12f) + side * (cell * 0.1f), strokeWidth = cell * 0.06f, cap = StrokeCap.Round)
                        drawLine(red, tEnd, tEnd + fwd * (cell * 0.12f) - side * (cell * 0.1f), strokeWidth = cell * 0.06f, cap = StrokeCap.Round)
                    }

                    drawCircle(Color(0xFF43A047), radius = cell * 0.5f, center = head)
                    drawCircle(Color(0xFF66BB6A), radius = cell * 0.36f, center = head - fwd * (cell * 0.06f))

                    // Mata
                    for (s in listOf(1f, -1f)) {
                        val e = head + fwd * (cell * 0.14f) + side * (cell * 0.22f * s)
                        drawCircle(Color.White, radius = cell * 0.14f, center = e)
                        if (state == GameState.OVER) {
                            // Mata "X" kalau kalah
                            val k = cell * 0.08f
                            drawLine(Color.Black, e + Offset(-k, -k), e + Offset(k, k), strokeWidth = cell * 0.05f)
                            drawLine(Color.Black, e + Offset(-k, k), e + Offset(k, -k), strokeWidth = cell * 0.05f)
                        } else {
                            drawCircle(Color.Black, radius = cell * 0.07f, center = e + fwd * (cell * 0.04f))
                        }
                    }
                }

                // Tulisan di tengah papan
                val message = when (state) {
                    GameState.READY -> "Swipe atau pakai tombol\nuntuk gerakin ular"
                    GameState.PAUSED -> "PAUSE"
                    GameState.OVER -> "GAME OVER\nSkor: $score"
                    GameState.PLAYING -> null
                }
                if (message != null) {
                    Text(
                        text = message,
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .background(Color(0xAA000000), RoundedCornerShape(12.dp))
                            .padding(16.dp)
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Tombol mulai / pause
            Button(
                onClick = {
                    state = when (state) {
                        GameState.PLAYING -> GameState.PAUSED
                        GameState.PAUSED -> GameState.PLAYING
                        else -> {
                            newGame()
                            GameState.PLAYING
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = green),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = when (state) {
                        GameState.READY -> "MULAI"
                        GameState.PLAYING -> "PAUSE"
                        GameState.PAUSED -> "LANJUT"
                        GameState.OVER -> "MAIN LAGI"
                    },
                    color = Color.Black,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(12.dp))

            // Tombol arah
            val btnColors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2A3A30))
            Button(onClick = { changeDir(Dir.UP) }, colors = btnColors) { Text("▲", fontSize = 20.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                Button(onClick = { changeDir(Dir.LEFT) }, colors = btnColors) { Text("◀", fontSize = 20.sp) }
                Button(onClick = { changeDir(Dir.RIGHT) }, colors = btnColors) { Text("▶", fontSize = 20.sp) }
            }
            Button(onClick = { changeDir(Dir.DOWN) }, colors = btnColors) { Text("▼", fontSize = 20.sp) }
        }
    }
}
