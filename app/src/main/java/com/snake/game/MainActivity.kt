package com.snake.game

import android.content.Context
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.random.Random

// Ukuran papan: 20 x 20 kotak
const val GRID = 20

data class Cell(val x: Int, val y: Int)

enum class Dir(val dx: Int, val dy: Int) {
    UP(0, -1), DOWN(0, 1), LEFT(-1, 0), RIGHT(1, 0)
}

enum class GameState { READY, PLAYING, PAUSED, OVER }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SnakeGame() }
    }
}

// Taruh makanan di kotak kosong secara acak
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
    val prefs = remember { context.getSharedPreferences("snake", Context.MODE_PRIVATE) }

    var highScore by remember { mutableIntStateOf(prefs.getInt("high", 0)) }
    var snake by remember { mutableStateOf(startSnake) }
    var dir by remember { mutableStateOf(Dir.RIGHT) }
    var nextDir by remember { mutableStateOf(Dir.RIGHT) }
    var food by remember { mutableStateOf(Cell(15, 10)) }
    var score by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf(GameState.READY) }

    // Ganti arah, tapi nggak boleh langsung balik badan
    fun changeDir(d: Dir) {
        val opposite = d.dx + dir.dx == 0 && d.dy + dir.dy == 0
        if (!opposite) nextDir = d
    }

    fun newGame() {
        snake = startSnake
        dir = Dir.RIGHT
        nextDir = Dir.RIGHT
        score = 0
        food = randomFood(startSnake)
        state = GameState.PLAYING
    }

    // Game loop: ular jalan satu kotak tiap beberapa milidetik
    LaunchedEffect(state) {
        while (state == GameState.PLAYING) {
            // Makin tinggi skor, makin cepat
            delay(maxOf(70L, 180L - score * 4L))
            dir = nextDir
            val head = snake.first()
            val newHead = Cell(head.x + dir.dx, head.y + dir.dy)
            val ate = newHead == food
            val body = if (ate) snake else snake.dropLast(1)

            val hitWall = newHead.x !in 0 until GRID || newHead.y !in 0 until GRID
            if (hitWall || newHead in body) {
                state = GameState.OVER
                if (score > highScore) {
                    highScore = score
                    prefs.edit().putInt("high", score).apply()
                }
            } else {
                snake = listOf(newHead) + body
                if (ate) {
                    score++
                    food = randomFood(snake)
                }
            }
        }
    }

    val bg = Color(0xFF0F1512)
    val green = Color(0xFF3DDC57)

    Surface(modifier = Modifier.fillMaxSize(), color = bg) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("SNAKE", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = green)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Skor: $score", color = Color.White, fontSize = 18.sp)
                Text("Rekor: $highScore", color = Color(0xFFFFD54F), fontSize = 18.sp)
            }
            Spacer(Modifier.height(12.dp))

            // Papan game (bisa di-swipe)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(Color(0xFF1A2620), RoundedCornerShape(12.dp))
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
                    // Makanan
                    drawCircle(
                        color = Color(0xFFFF5252),
                        radius = cell * 0.4f,
                        center = Offset(food.x * cell + cell / 2, food.y * cell + cell / 2)
                    )
                    // Ular
                    snake.forEachIndexed { i, c ->
                        drawRoundRect(
                            color = if (i == 0) Color(0xFF9BFFA8) else green,
                            topLeft = Offset(c.x * cell + 1f, c.y * cell + 1f),
                            size = Size(cell - 2f, cell - 2f),
                            cornerRadius = CornerRadius(cell * 0.3f)
                        )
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
                        else -> { newGame(); GameState.PLAYING }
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