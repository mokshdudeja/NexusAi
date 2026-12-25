package com.nexusai.app.ui.models

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nexusai.app.data.models.LocalModel
import com.nexusai.app.domain.formatBytes
import com.nexusai.app.ui.components.ErrorNote
import com.nexusai.app.ui.components.IconBtn
import com.nexusai.app.ui.components.MintTag
import com.nexusai.app.ui.components.MonoLabel
import com.nexusai.app.ui.components.NexusIcons
import com.nexusai.app.ui.components.PrimaryButton
import com.nexusai.app.ui.components.ProgressBar
import com.nexusai.app.ui.components.QuietButton
import com.nexusai.app.ui.components.SecondaryButton
import com.nexusai.app.ui.theme.nexusColors

/** One control block per model state. Shared by onboarding and the Models screen. */
@Composable
fun ModelActionRow(
    model: LocalModel,
    status: ModelUiStatus,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSetActive: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val c = nexusColors
    when (status) {
        ModelUiStatus.NotDownloaded -> {
            PrimaryButton(
                text = "Download · ${model.sizeLabel}",
                onClick = onDownload,
                modifier = modifier.fillMaxWidth(),
                icon = NexusIcons.Download,
            )
        }

        is ModelUiStatus.Downloading -> {
            Column(modifier.fillMaxWidth()) {
                ProgressBar(status.fraction)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    MonoLabel(
                        text = "${status.percentLabel} · ${formatBytes(status.downloaded)} / ${formatBytes(status.total)}",
                        modifier = Modifier.weight(1f),
                    )
                    QuietButton("Pause", onPause, color = c.ink)
                }
            }
        }

        is ModelUiStatus.Paused -> {
            Column(modifier.fillMaxWidth()) {
                ProgressBar(status.fraction)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    MonoLabel(
                        text = "PAUSED · ${status.percentLabel} · ${formatBytes(status.downloaded)} / ${formatBytes(status.total)}",
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    PrimaryButton("Resume", onDownload, Modifier.height(44.dp), icon = NexusIcons.Download)
                }
            }
        }

        ModelUiStatus.Verifying -> {
            Column(modifier.fillMaxWidth()) {
                ProgressBar(1f)
                Spacer(Modifier.height(8.dp))
                MonoLabel("CHECKING FILE SIZE…")
            }
        }

        is ModelUiStatus.Installed -> {
            Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                when {
                    status.active -> {
                        MintTag("ACTIVE MODEL")
                        Spacer(Modifier.weight(1f))
                        if (onDelete != null) QuietButton("Delete", onDelete, color = c.muted)
                    }
                    onSetActive != null -> {
                        SecondaryButton("Use this model", onSetActive, Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        if (onDelete != null) {
                            IconBtn(NexusIcons.Trash, "Delete ${model.name}", onDelete, tint = c.muted)
                        }
                    }
                    else -> MintTag("DOWNLOADED")
                }
            }
        }

        is ModelUiStatus.Failed -> {
            Column(modifier.fillMaxWidth()) {
                ErrorNote(status.message)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    MonoLabel("DOWNLOAD FAILED", modifier = Modifier.weight(1f))
                    SecondaryButton("Retry", onDownload, Modifier.height(44.dp), icon = NexusIcons.Refresh)
                }
            }
        }
    }
}
