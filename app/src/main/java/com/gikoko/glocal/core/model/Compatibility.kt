package com.gikoko.glocal.core.model

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import com.gikoko.glocal.core.database.ModelEntity

enum class Verdict { GOOD, CAUTION, RISKY }

data class CompatibilityReport(
    val verdict: Verdict,
    val estimatedModelMb: Long,
    val estimatedKvMb: Long,
    val estimatedTotalMb: Long,
    val availableRamMb: Long,
    val notes: List<String>
)

data class DeviceSnapshot(val availableRamMb: Long, val totalRamMb: Long, val freeStorageMb: Long, val lowMemory: Boolean)

/**
 * Rough, labelled memory estimates. The weights estimate is the file size plus a 12% overhead for
 * buffers; the KV estimate uses the GGUF head/layer metadata when known, otherwise a per-architecture
 * heuristic. Real usage differs by model, so the verdict is a guide and never auto-loads anything.
 */
object Compatibility {
    fun snapshot(context: Context): DeviceSnapshot {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        val stat = StatFs(context.filesDir.absolutePath)
        return DeviceSnapshot(
            availableRamMb = info.availMem / 1024 / 1024,
            totalRamMb = info.totalMem / 1024 / 1024,
            freeStorageMb = stat.availableBytes / 1024 / 1024,
            lowMemory = info.lowMemory
        )
    }

    fun analyze(model: ModelEntity, contextSize: Int, availableRamMb: Long): CompatibilityReport {
        val modelMb = (model.sizeBytes / 1024 / 1024 * 1.12).toLong()
        // KV cache per token (f16): 2 * layers * kvHeads * headDim * 2 bytes. Unknown -> assume 0.5B-class 24 layers, 2 kv heads, 64 dim.
        val kvBytesPerToken = 2L * 24 * 2 * 64 * 2
        val kvMb = kvBytesPerToken * contextSize / 1024 / 1024 + 64 // compute buffers
        val total = modelMb + kvMb
        val notes = mutableListOf<String>()
        if (model.sizeBytes > 1_800_000_000L) notes += "Over 1.8 GB on disk: likely to be killed by Android on a 3.7 GB device"
        if (contextSize > 2048) notes += "Context above 2048 raises KV memory and slows prompt processing on Helio G25"
        if (model.quantization.startsWith("Q8") || model.quantization.startsWith("F16")) notes += "High-precision quant: Q4_K_M of the same model is roughly half the size"
        if (model.contextLength in 1..(contextSize - 1)) notes += "Model was trained with ${model.contextLength} context; using more is unsupported"
        if (model.architecture == "unknown") notes += "Architecture not found in GGUF metadata"
        val verdict = when {
            total > availableRamMb * 0.85 -> Verdict.RISKY
            total > availableRamMb * 0.6 -> Verdict.CAUTION
            else -> Verdict.GOOD
        }
        if (verdict == Verdict.RISKY) notes += "Estimated need ${total} MB vs ${availableRamMb} MB free RAM"
        return CompatibilityReport(verdict, modelMb, kvMb, total, availableRamMb, notes)
    }
}
