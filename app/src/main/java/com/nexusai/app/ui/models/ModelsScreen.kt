package com.nexusai.app.ui.models

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexusai.app.domain.formatBytes
import com.nexusai.app.ui.components.MintTag
import com.nexusai.app.ui.components.MonoLabel
import com.nexusai.app.ui.components.NoticeTile
import com.nexusai.app.ui.components.QuietButton
import com.nexusai.app.ui.components.TopBar
import com.nexusai.app.ui.theme.nexusColors

@Composable
fun ModelsScreen(
    viewModel: ModelsViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val c = nexusColors

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding(),
    ) {
        TopBar(title = "Models", chip = "${formatBytes(state.storageUsedBytes).uppercase()} USED")

        state.message?.let { message ->
            NoticeTile(
                text = message,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                trailing = { QuietButton("OK", viewModel::clearMessage, color = c.ink) },
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "intro") {
                Text(
                    text = "Small instruct models that run fully on this phone. Downloads resume where they stopped, and each file size is checked before use.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.muted,
                )
                Spacer(Modifier.height(4.dp))
            }
            items(state.items, key = { it.model.id }) { item ->
                ModelCard(item = item, viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun ModelCard(item: ModelItemUi, viewModel: ModelsViewModel) {
    val c = nexusColors
    val model = item.model
    Surface(shape = RoundedCornerShape(20.dp), color = c.surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(model.name, style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = 1)
                    Spacer(Modifier.height(4.dp))
                    MonoLabel(model.metaLabel.uppercase())
                }
                if (model.recommended) {
                    MintTag("BEST START")
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(model.description, style = MaterialTheme.typography.bodyMedium, color = c.muted)
            if (model.ramNote.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                MonoLabel(model.ramNote.uppercase())
            }
            Spacer(Modifier.height(16.dp))
            ModelActionRow(
                model = model,
                status = item.status,
                onDownload = { viewModel.download(model.id) },
                onPause = { viewModel.pause(model.id) },
                onDelete = { viewModel.delete(model.id) },
                onSetActive = { viewModel.setActive(model.id) },
            )
        }
    }
}
