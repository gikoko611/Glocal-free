package com.gikoko.glocal.core.model

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class GgufInfo(val valid: Boolean, val version: Int, val tensorCount: Long, val metadataCount: Long, val warning: String?)

object GgufInspector {
    fun inspect(file: File): GgufInfo = runCatching {
        RandomAccessFile(file, "r").use { input ->
            if (input.length() < 24) return GgufInfo(false, 0, 0, 0, "File is too small")
            val bytes = ByteArray(24)
            input.readFully(bytes)
            if (String(bytes, 0, 4, Charsets.US_ASCII) != "GGUF") return GgufInfo(false, 0, 0, 0, "Missing GGUF header")
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            buffer.position(4)
            val version = buffer.int
            val tensors = buffer.long
            val metadata = buffer.long
            GgufInfo(true, version, tensors, metadata, if (version !in 2..3) "Uncommon GGUF version $version" else null)
        }
    }.getOrElse { GgufInfo(false, 0, 0, 0, it.message ?: "Read failed") }
}
