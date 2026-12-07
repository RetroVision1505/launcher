package com.example.ps1launcher.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.ps1launcher.model.Ps1Game
import java.nio.charset.StandardCharsets

object Ps1DiscParser {
    private val SUPPORTED_EXTENSIONS = setOf("chd", "iso", "cue", "bin", "pbp")
    private val SERIAL_REGEX = Regex("(SLUS|SCUS|SLES|SCES|SLPS|SCPS|SLPM|SLED|SCED)[_-]?(\d{3})\.?(\d{2})")

    fun scanFolder(context: Context, treeUri: Uri): List<Ps1Game> {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList()
        val files = root.listFiles()
        val cueBases = files
            .filter { it.name?.lowercase()?.endsWith(".cue") == true }
            .mapNotNull { it.name?.substringBeforeLast('.')?.lowercase() }
            .toSet()

        return files.mapNotNull { doc ->
            val name = doc.name ?: return@mapNotNull null
            if (!doc.isFile) return@mapNotNull null
            val ext = name.substringAfterLast('.', "").lowercase()
            if (ext !in SUPPORTED_EXTENSIONS) return@mapNotNull null

            // Hide .bin files when a matching .cue file exists in the same folder
            val baseName = name.substringBeforeLast('.')
            if (ext == "bin" && baseName.lowercase() in cueBases) {
                return@mapNotNull null
            }

            val serialId = if (ext == "iso" || ext == "bin") {
                extractSerialFromHeader(context, doc.uri)
            } else {
                extractSerialFromText(name)
            }

            Ps1Game(
                title = cleanTitle(baseName),
                fileName = name,
                extension = ext.uppercase(),
                serialId = serialId,
                uri = doc.uri,
                sizeBytes = doc.length()
            )
        }.sortedBy { it.title.lowercase() }
    }

    private fun extractSerialFromHeader(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                // Read first 256 KB where ISO9660 directory & SYSTEM.CNF typically appear
                val buffer = ByteArray(262_144)
                val read = input.read(buffer)
                if (read <= 0) return null
                val text = String(buffer, 0, read, StandardCharsets.ISO_8859_1)
                extractSerialFromText(text)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractSerialFromText(text: String): String? {
        val match = SERIAL_REGEX.find(text.uppercase()) ?: return null
        val prefix = match.groupValues[1]
        val part1 = match.groupValues[2]
        val part2 = match.groupValues[3]
        return "$prefix-$part1$part2"
    }

    private fun cleanTitle(rawName: String): String {
        return rawName
            .replace(Regex("\s*\([^)]*\)"), "")
            .replace(Regex("\s*\[[^\]]*\]"), "")
            .replace('_', ' ')
            .trim()
            .ifEmpty { rawName }
    }
}
