package com.gikoko.glocal.core.model

import java.io.File
import java.io.RandomAccessFile

/** Small, allocation-capped GGUF metadata reader. It never loads tensors or the full file. */
data class GgufInfo(
    val valid: Boolean,
    val version: Int,
    val tensorCount: Long,
    val metadataCount: Long,
    val architecture: String = "unknown",
    val modelName: String? = null,
    val quantization: String = "unknown",
    val contextLength: Long = 0,
    val warning: String? = null
)

object GgufInspector {
    private const val MAX_STRING = 16L * 1024 * 1024
    private const val MAX_METADATA = 1_000_000L

    fun inspect(file: File): GgufInfo = runCatching {
        RandomAccessFile(file, "r").use { input ->
            if (input.length() < 24) return GgufInfo(false, 0, 0, 0, warning = "File is too small")
            if (String(ByteArray(4).also(input::readFully), Charsets.US_ASCII) != "GGUF") {
                return GgufInfo(false, 0, 0, 0, warning = "Missing GGUF header")
            }
            val version = input.readU32().toInt()
            val tensors = input.readU64()
            val metadataCount = input.readU64()
            require(metadataCount in 0..MAX_METADATA) { "Unsafe GGUF metadata count" }
            val selected = mutableMapOf<String, Any?>()
            repeat(metadataCount.toInt()) {
                val key = input.readGgufString()
                val type = input.readU32().toInt()
                val keep = key == "general.architecture" || key == "general.name" || key.endsWith(".context_length")
                val value = input.readValue(type, keep)
                if (keep) selected[key] = value
            }
            val architecture = selected["general.architecture"] as? String ?: "unknown"
            val context = (selected["$architecture.context_length"] as? Number)?.toLong()
                ?: selected.entries.firstOrNull { it.key.endsWith(".context_length") }?.value.let { it as? Number }?.toLong()
                ?: 0L
            GgufInfo(
                valid = true,
                version = version,
                tensorCount = tensors,
                metadataCount = metadataCount,
                architecture = architecture,
                modelName = selected["general.name"] as? String,
                quantization = quantizationFromName(file.name),
                contextLength = context,
                warning = if (version !in 2..3) "Uncommon GGUF version $version" else null
            )
        }
    }.getOrElse { GgufInfo(false, 0, 0, 0, warning = it.message ?: "Read failed") }

    private fun quantizationFromName(name: String): String =
        Regex("(?i)(?:^|[-_.])((?:IQ|Q)\\d(?:_[A-Z0-9]+)+)(?:[-_.]|$)")
            .find(name)?.groupValues?.get(1)?.uppercase() ?: "unknown"

    private fun RandomAccessFile.readU32(): Long = Integer.toUnsignedLong(Integer.reverseBytes(readInt()))
    private fun RandomAccessFile.readU64(): Long = java.lang.Long.reverseBytes(readLong()).also { require(it >= 0) { "GGUF value is too large" } }
    private fun RandomAccessFile.readI16(): Short = java.lang.Short.reverseBytes(readShort())
    private fun RandomAccessFile.readI32(): Int = Integer.reverseBytes(readInt())
    private fun RandomAccessFile.readI64(): Long = java.lang.Long.reverseBytes(readLong())
    private fun RandomAccessFile.readF32(): Float = Float.fromBits(readI32())
    private fun RandomAccessFile.readF64(): Double = Double.fromBits(readI64())

    private fun RandomAccessFile.readGgufString(): String {
        val length = readU64()
        require(length <= MAX_STRING && filePointer + length <= this.length()) { "Invalid GGUF string length" }
        return String(ByteArray(length.toInt()).also(::readFully), Charsets.UTF_8)
    }

    private fun RandomAccessFile.readValue(type: Int, keep: Boolean): Any? = when (type) {
        0 -> readUnsignedByte()
        1 -> readByte()
        2 -> readI16().toInt() and 0xffff
        3 -> readI16()
        4 -> readU32()
        5 -> readI32()
        6 -> readF32()
        7 -> readUnsignedByte() != 0
        8 -> readGgufString().let { if (keep) it else null }
        9 -> {
            val elementType = readU32().toInt()
            val count = readU64()
            require(count <= 100_000_000L) { "Unsafe GGUF array length" }
            repeat(count.toInt()) { readValue(elementType, false) }
            null
        }
        10 -> readU64()
        11 -> readI64()
        12 -> readF64()
        else -> error("Unsupported GGUF metadata type $type")
    }
}
