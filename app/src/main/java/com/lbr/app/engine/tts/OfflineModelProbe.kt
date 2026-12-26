package com.lbr.app.engine.tts

import android.content.Context
import java.io.File
import java.security.MessageDigest

data class OfflineModelStatus(
    val modelDirExists: Boolean,
    val fileCount: Int,
    val totalSizeMb: Double,
    val label: String
)

/**
 * M0 offline voice readiness probe & SHA-256 helper preparing the M4 Sherpa-ONNX
 * Supertonic 3 INT8 adapter boundary without bloating the base M0 APK.
 */
object OfflineModelProbe {

    private const val SUPERTONIC_DIR = "models/supertonic3"

    fun inspectSupertonic3(context: Context): OfflineModelStatus {
        val dir = File(context.filesDir, SUPERTONIC_DIR)
        if (!dir.exists() || !dir.isDirectory) {
            return OfflineModelStatus(
                modelDirExists = false,
                fileCount = 0,
                totalSizeMb = 0.0,
                label = "System TTS ready · Supertonic 3 not downloaded yet (M4)"
            )
        }
        val files = dir.listFiles().orEmpty().filter { it.isFile }
        val totalBytes = files.sumOf { it.length() }
        val mb = totalBytes / (1024.0 * 1024.0)
        return OfflineModelStatus(
            modelDirExists = files.isNotEmpty(),
            fileCount = files.size,
            totalSizeMb = mb,
            label = if (files.isNotEmpty()) {
                "Supertonic 3 present (${"%.1f".format(mb)} MB, ${files.size} files)"
            } else {
                "Model dir empty · System TTS active"
            }
        )
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
