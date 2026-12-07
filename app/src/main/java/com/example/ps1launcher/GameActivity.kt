package com.example.ps1launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ps1launcher.nativebridge.LibretroBridge
import java.io.File
import kotlin.concurrent.thread

class GameActivity : ComponentActivity(), SurfaceHolder.Callback {

    @Volatile
    private var running = false
    private var emuThread: Thread? = null
    private lateinit var surfaceView: SurfaceView
    private var audioTrack: AudioTrack? = null

    private var romLocalPath: String? = null
    private var corePath: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        )

        val romUriStr = intent.getStringExtra("rom_uri")
        val romName = intent.getStringExtra("rom_name") ?: "game.bin"
        corePath = intent.getStringExtra("core_path")

        if (romUriStr == null || corePath == null) {
            finish()
            return
        }

        // Copy SAF URI to app cache so native C++ fopen() can read it directly
        val cacheRom = File(cacheDir, romName)
        if (!cacheRom.exists()) {
            contentResolver.openInputStream(Uri.parse(romUriStr))?.use { input ->
                cacheRom.outputStream().use { output -> input.copyTo(output) }
            }
        }
        romLocalPath = cacheRom.absolutePath

        val root = FrameLayout(this)
        surfaceView = SurfaceView(this).apply {
            holder.addCallback(this@GameActivity)
        }
        val overlay = ComposeView(this).apply {
            setContent { TouchControllerOverlay() }
        }

        root.addView(surfaceView)
        root.addView(overlay)
        setContentView(root)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        val core = corePath ?: return
        val rom = romLocalPath ?: return
        val sysDir = File(filesDir, "system").apply { mkdirs() }.absolutePath
        val saveDir = File(filesDir, "saves").apply { mkdirs() }.absolutePath

        if (!LibretroBridge.nativeInitCore(core, sysDir, saveDir)) {
            Toast.makeText(this, "Gagal memuat core libretro", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        if (!LibretroBridge.nativeLoadGame(rom)) {
            Toast.makeText(this, "Gagal memuat file dump game", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        setupAudio()
        running = true
        emuThread = thread(name = "PS1EmuLoop") {
            runEmulationLoop(holder)
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        stopEmulation()
    }

    private fun setupAudio() {
        val sampleRate = 44100
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .also { it.play() }
    }

    private fun runEmulationLoop(holder: SurfaceHolder) {
        val pixelBuffer = IntArray(1024 * 512)
        val audioBuffer = ShortArray(4096 * 2)
        var bitmap: Bitmap? = null

        while (running) {
            val frameStart = System.nanoTime()
            LibretroBridge.nativeRunFrame()

            val dims = LibretroBridge.nativeCopyVideoFrame(pixelBuffer)
            val w = dims[0]
            val h = dims[1]
            if (w > 0 && h > 0) {
                if (bitmap == null || bitmap.width != w || bitmap.height != h) {
                    bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                }
                bitmap.setPixels(pixelBuffer, 0, w, 0, 0, w, h)
                val canvas: Canvas? = holder.lockCanvas()
                if (canvas != null) {
                    try {
                        canvas.drawColor(android.graphics.Color.BLACK)
                        val dest = Rect(0, 0, canvas.width, canvas.height)
                        canvas.drawBitmap(bitmap, null, dest, null)
                    } finally {
                        holder.unlockCanvasAndPost(canvas)
                    }
                }
            }

            val samples = LibretroBridge.nativePopAudioSamples(audioBuffer)
            if (samples > 0) {
                audioTrack?.write(audioBuffer, 0, samples)
            }

            val elapsedMs = (System.nanoTime() - frameStart) / 1_000_000L
            val sleepMs = 16L - elapsedMs
            if (sleepMs > 1L) {
                Thread.sleep(sleepMs)
            }
        }
    }

    private fun stopEmulation() {
        running = false
        emuThread?.join(1000)
        emuThread = null
        audioTrack?.stop()
        audioTrack?.release()
        audioTrack = null
        LibretroBridge.nativeUnloadGame()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        mapKeyCode(keyCode)?.let { btn ->
            LibretroBridge.nativeSetButton(0, btn, true)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        mapKeyCode(keyCode)?.let { btn ->
            LibretroBridge.nativeSetButton(0, btn, false)
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun mapKeyCode(keyCode: Int): Int? = when (keyCode) {
        KeyEvent.KEYCODE_BUTTON_A -> LibretroBridge.RETRO_DEVICE_ID_JOYPAD_B
        KeyEvent.KEYCODE_BUTTON_B -> LibretroBridge.RETRO_DEVICE_ID_JOYPAD_A
        KeyEvent.KEYCODE_BUTTON_X -> LibretroBridge.RETRO_DEVICE_ID_JOYPAD_Y
        KeyEvent.KEYCODE_BUTTON_Y -> LibretroBridge.RETRO_DEVICE_ID_JOYPAD_X
        KeyEvent.KEYCODE_BUTTON_START -> LibretroBridge.RETRO_DEVICE_ID_JOYPAD_START
        KeyEvent.KEYCODE_BUTTON_SELECT -> LibretroBridge.RETRO_DEVICE_ID_JOYPAD_SELECT
        KeyEvent.KEYCODE_BUTTON_L1 -> LibretroBridge.RETRO_DEVICE_ID_JOYPAD_L
        KeyEvent.KEYCODE_BUTTON_R1 -> LibretroBridge.RETRO_DEVICE_ID_JOYPAD_R
        KeyEvent.KEYCODE_DPAD_UP -> LibretroBridge.RETRO_DEVICE_ID_JOYPAD_UP
        KeyEvent.KEYCODE_DPAD_DOWN -> LibretroBridge.RETRO_DEVICE_ID_JOYPAD_DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> LibretroBridge.RETRO_DEVICE_ID_JOYPAD_LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> LibretroBridge.RETRO_DEVICE_ID_JOYPAD_RIGHT
        else -> null
    }

    @Composable
    private fun TouchControllerOverlay() {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp)
        ) {
            // Left D-Pad
            Column(
                modifier = Modifier.align(Alignment.BottomStart),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PadButton("▲", LibretroBridge.RETRO_DEVICE_ID_JOYPAD_UP)
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    PadButton("◀", LibretroBridge.RETRO_DEVICE_ID_JOYPAD_LEFT)
                    PadButton("▶", LibretroBridge.RETRO_DEVICE_ID_JOYPAD_RIGHT)
                }
                PadButton("▼", LibretroBridge.RETRO_DEVICE_ID_JOYPAD_DOWN)
            }

            // Center Select / Start
            Row(
                modifier = Modifier.align(Alignment.BottomCenter),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                PillButton("SELECT", LibretroBridge.RETRO_DEVICE_ID_JOYPAD_SELECT)
                PillButton("START", LibretroBridge.RETRO_DEVICE_ID_JOYPAD_START)
            }

            // Right Face Buttons
            Column(
                modifier = Modifier.align(Alignment.BottomEnd),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PadButton("△", LibretroBridge.RETRO_DEVICE_ID_JOYPAD_X)
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    PadButton("□", LibretroBridge.RETRO_DEVICE_ID_JOYPAD_Y)
                    PadButton("○", LibretroBridge.RETRO_DEVICE_ID_JOYPAD_A)
                }
                PadButton("✕", LibretroBridge.RETRO_DEVICE_ID_JOYPAD_B)
            }
        }
    }

    @Composable
    private fun PadButton(label: String, buttonId: Int) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.22f))
                .pointerInput(buttonId) {
                    detectTapGestures(
                        onPress = {
                            LibretroBridge.nativeSetButton(0, buttonId, true)
                            tryAwaitRelease()
                            LibretroBridge.nativeSetButton(0, buttonId, false)
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
    }

    @Composable
    private fun PillButton(label: String, buttonId: Int) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.22f))
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .pointerInput(buttonId) {
                    detectTapGestures(
                        onPress = {
                            LibretroBridge.nativeSetButton(0, buttonId, true)
                            tryAwaitRelease()
                            LibretroBridge.nativeSetButton(0, buttonId, false)
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
