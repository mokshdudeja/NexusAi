package com.nexusai.app.data.models

import com.nexusai.app.domain.formatBytes

/** One downloadable GGUF model. Sizes are the exact byte counts on Hugging Face. */
data class LocalModel(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val params: String,
    val quant: String,
    val description: String,
    val url: String,
    val fileName: String,
    val recommended: Boolean = false,
    val ramNote: String = "",
) {
    val sizeLabel: String get() = formatBytes(sizeBytes)
    val metaLabel: String get() = "$params · $quant · $sizeLabel"
}

object ModelCatalog {
    val models: List<LocalModel> = listOf(
        LocalModel(
            id = "qwen2.5-0.5b-instruct",
            name = "Qwen2.5 0.5B Instruct",
            sizeBytes = 491_400_032L,
            params = "0.5B",
            quant = "Q4_K_M",
            description = "Fastest and smallest. A good first model for most phones.",
            url = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
            fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            recommended = true,
            ramNote = "Needs about 0.8 GB of free RAM.",
        ),
        LocalModel(
            id = "smollm2-360m-instruct",
            name = "SmolLM2 360M Instruct",
            sizeBytes = 270_590_880L,
            params = "360M",
            quant = "Q4_K_M",
            description = "Tiny model for phones with little memory. Keeps answers short.",
            url = "https://huggingface.co/bartowski/SmolLM2-360M-Instruct-GGUF/resolve/main/SmolLM2-360M-Instruct-Q4_K_M.gguf",
            fileName = "SmolLM2-360M-Instruct-Q4_K_M.gguf",
            ramNote = "Needs about 0.5 GB of free RAM.",
        ),
        LocalModel(
            id = "llama-3.2-1b-instruct",
            name = "Llama 3.2 1B Instruct",
            sizeBytes = 807_694_464L,
            params = "1B",
            quant = "Q4_K_M",
            description = "Strong small model from Meta. Good balance of speed and quality.",
            url = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            fileName = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            ramNote = "Needs about 1.2 GB of free RAM.",
        ),
        LocalModel(
            id = "qwen2.5-1.5b-instruct",
            name = "Qwen2.5 1.5B Instruct",
            sizeBytes = 1_117_320_736L,
            params = "1.5B",
            quant = "Q4_K_M",
            description = "Best answer quality in this list. Needs a newer phone with more memory.",
            url = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
            fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
            ramNote = "Needs about 2 GB of free RAM.",
        ),
    )

    fun byId(id: String?): LocalModel? = models.firstOrNull { it.id == id }
}
