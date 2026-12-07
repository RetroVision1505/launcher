package com.example.ps1launcher

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ps1launcher.data.Ps1DiscParser
import com.example.ps1launcher.model.Ps1Game
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PS1LauncherTheme {
                LauncherScreen()
            }
        }
    }
}

@Composable
fun PS1LauncherTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Color(0xFF3B82F6),
        secondary = Color(0xFF10B981),
        background = Color(0xFF0B0F19),
        surface = Color(0xFF131B2E),
        onBackground = Color(0xFFF1F5F9),
        onSurface = Color(0xFFE2E8F0)
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LauncherScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ps1_prefs", 0) }

    var games by remember { mutableStateOf<List<Ps1Game>>(emptyList()) }
    var biosReady by remember { mutableStateOf(hasPs1Bios(context.filesDir)) }
    var coreReady by remember { mutableStateOf(findCorePath(context) != null) }

    LaunchedEffect(Unit) {
        prefs.getString("rom_tree_uri", null)?.let { saved ->
            runCatching {
                games = Ps1DiscParser.scanFolder(context, Uri.parse(saved))
            }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            prefs.edit().putString("rom_tree_uri", uri.toString()).apply()
            games = Ps1DiscParser.scanFolder(context, uri)
        }
    }

    val biosPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val sysDir = File(context.filesDir, "system").apply { mkdirs() }
            val dest = File(sysDir, "scph5501.bin")
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
            biosReady = hasPs1Bios(context.filesDir)
            Toast.makeText(context, "BIOS PS1 tersimpan", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.SportsEsports, contentDescription = null, tint = Color(0xFF60A5FA))
                        Spacer(Modifier.width(10.dp))
                        Text("PS1 Native Launcher", fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    IconButton(onClick = { biosPicker.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Default.Memory, contentDescription = "Pilih BIOS")
                    }
                    IconButton(onClick = { folderPicker.launch(null) }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = "Pilih Folder Game")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0F172A))
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
        ) {
            StatusBanner(
                biosReady = biosReady,
                coreReady = coreReady,
                onPickBios = { biosPicker.launch(arrayOf("*/*")) },
                onPickFolder = { folderPicker.launch(null) }
            )

            Spacer(Modifier.height(16.dp))

            if (games.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Belum ada dump game PS1", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Pilih folder berisi file .chd, .iso, .cue/.bin, atau .pbp",
                            color = Color(0xFF94A3B8),
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(onClick = { folderPicker.launch(null) }) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Pilih Folder Dump")
                        }
                    }
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(games, key = { it.uri.toString() }) { game ->
                        GameRow(game = game) {
                            val corePath = findCorePath(context)
                            if (corePath == null) {
                                Toast.makeText(
                                    context,
                                    "Core libpcsx_rearmed_libretro_android.so belum ada di jniLibs",
                                    Toast.LENGTH_LONG
                                ).show()
                                return@GameRow
                            }
                            val intent = Intent(context, GameActivity::class.java).apply {
                                putExtra("rom_uri", game.uri.toString())
                                putExtra("rom_name", game.fileName)
                                putExtra("core_path", corePath)
                            }
                            context.startActivity(intent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBanner(
    biosReady: Boolean,
    coreReady: Boolean,
    onPickBios: () -> Unit,
    onPickFolder: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF131B2E)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = if (coreReady) "Core Libretro: Siap" else "Core Libretro: Belum terpasang",
                        color = if (coreReady) Color(0xFF34D399) else Color(0xFFFBBF24),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (biosReady) "BIOS (scph5501.bin): Siap" else "BIOS: Opsional (pakai HLE) / Pilih Dump",
                        color = if (biosReady) Color(0xFF34D399) else Color(0xFF94A3B8),
                        fontSize = 12.sp
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickBios, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                        Text("BIOS", fontSize = 12.sp)
                    }
                    Button(onClick = onPickFolder, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                        Text("Scan", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun GameRow(game: Ps1Game, onPlay: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF131B2E))
            .clickable(onClick = onPlay)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF1E293B)),
            contentAlignment = Alignment.Center
        ) {
            Text(game.extension, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF60A5FA))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(game.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(
                game.serialId,
                "${game.sizeBytes / (1024 * 1024)} MB"
            ).joinToString(" • ")
            Text(meta, color = Color(0xFF94A3B8), fontSize = 12.sp)
        }
        IconButton(onClick = onPlay) {
            Icon(Icons.Default.PlayArrow, contentDescription = "Mainkan", tint = Color(0xFF34D399))
        }
    }
}

private fun hasPs1Bios(filesDir: File): Boolean {
    val sysDir = File(filesDir, "system")
    return listOf("scph5501.bin", "scph1001.bin", "scph7001.bin", "SCPH1001.BIN")
        .any { File(sysDir, it).exists() }
}

private fun findCorePath(context: android.content.Context): String? {
    val nativeDir = context.applicationInfo.nativeLibraryDir
    val candidates = listOf(
        File(nativeDir, "libpcsx_rearmed_libretro_android.so"),
        File(nativeDir, "libswanstation_libretro_android.so"),
        File(context.filesDir, "cores/libpcsx_rearmed_libretro_android.so")
    )
    return candidates.firstOrNull { it.exists() }?.absolutePath
}
