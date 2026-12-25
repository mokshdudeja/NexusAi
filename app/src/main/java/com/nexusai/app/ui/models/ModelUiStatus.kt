package com.nexusai.app.ui.models

import com.nexusai.app.data.models.DownloadProgress
import com.nexusai.app.data.models.LocalModel
import com.nexusai.app.domain.formatPercent

/** What the Models screen shows for one model. */
sealed interface ModelUiStatus {
    data object NotDownloaded : ModelUiStatus

    data class Downloading(val downloaded: Long, val total: Long) : ModelUiStatus {
        val progress: DownloadProgress get() = DownloadProgress(downloaded, total)
        val fraction: Float get() = progress.fraction
        val percentLabel: String get() = formatPercent(fraction)
    }

    data class Paused(val downloaded: Long, val total: Long) : ModelUiStatus {
        val fraction: Float get() = DownloadProgress(downloaded, total).fraction
        val percentLabel: String get() = formatPercent(fraction)
    }

    data object Verifying : ModelUiStatus

    data class Installed(val bytes: Long, val active: Boolean) : ModelUiStatus

    data class Failed(val message: String) : ModelUiStatus
}

data class ModelItemUi(val model: LocalModel, val status: ModelUiStatus)
