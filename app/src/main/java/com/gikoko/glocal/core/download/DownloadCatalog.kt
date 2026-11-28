package com.gikoko.glocal.core.download

data class CatalogModel(
    val name: String,
    val category: String,
    val quantization: String,
    val estimatedSize: String,
    val compatibility: String,
    val url: String
)

/** Curated direct GGUF links. Sizes are labelled estimates because hosts may replace files. */
object DownloadCatalog {
    val recommendations = listOf(
        CatalogModel(
            name = "Qwen2.5 0.5B Instruct",
            category = "0.5B",
            quantization = "Q4_K_M",
            estimatedSize = "~400 MB",
            compatibility = "Recommended for Redmi 9A",
            url = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf?download=true"
        ),
        CatalogModel(
            name = "Llama 3.2 1B Instruct",
            category = "1B",
            quantization = "Q4_K_M",
            estimatedSize = "~800 MB",
            compatibility = "Use ECO or BALANCED mode",
            url = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf?download=true"
        ),
        CatalogModel(
            name = "Qwen2.5 1.5B Instruct",
            category = "1.5B",
            quantization = "Q4_K_M",
            estimatedSize = "~1.0 GB",
            compatibility = "ECO mode; close other apps",
            url = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf?download=true"
        )
    )
}
