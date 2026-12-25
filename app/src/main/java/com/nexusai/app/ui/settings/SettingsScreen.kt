package com.nexusai.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexusai.app.BuildConfig
import com.nexusai.app.data.settings.AppSettings
import com.nexusai.app.data.settings.ProviderType
import com.nexusai.app.domain.formatTemperature
import com.nexusai.app.ui.components.ErrorNote
import com.nexusai.app.ui.components.FieldLabel
import com.nexusai.app.ui.components.Hairline
import com.nexusai.app.ui.components.MonoLabel
import com.nexusai.app.ui.components.NexusIcons
import com.nexusai.app.ui.components.NexusSlider
import com.nexusai.app.ui.components.NexusTextField
import com.nexusai.app.ui.components.PrimaryButton
import com.nexusai.app.ui.components.QuietButton
import com.nexusai.app.ui.components.SecondaryButton
import com.nexusai.app.ui.components.TopBar
import com.nexusai.app.ui.components.Wordmark
import com.nexusai.app.ui.theme.nexusColors
import com.nexusai.app.ui.theme.MonoCodeStyle
import kotlin.math.roundToInt

const val GITHUB_URL = "https://github.com/mokshdudeja/NexusAi"

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenModels: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val c = nexusColors
    val context = LocalContext.current
    var showProviders by remember { mutableStateOf(false) }
    val form = state.form

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding(),
    ) {
        TopBar(title = "Settings", chip = "v${BuildConfig.VERSION_NAME}")

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 40.dp),
        ) {
            item(key = "provider-label") { SectionLabel("PROVIDER") }
            item(key = "provider") {
                SelectRow(label = "Provider", value = form.provider.label, onClick = { showProviders = true })
                Spacer(Modifier.height(16.dp))
            }

            if (form.provider.isLocal) {
                item(key = "local") {
                    SelectRow(label = "Active model", value = state.activeModelName, onClick = onOpenModels)
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "On-device chat uses no API key. The model runs on this phone and works without internet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.muted,
                    )
                    Spacer(Modifier.height(22.dp))
                    Hairline()
                }
            } else {
                item(key = "api-key") {
                    FieldLabel("API KEY")
                    Spacer(Modifier.height(8.dp))
                    NexusTextField(
                        value = form.apiKey,
                        onValueChange = viewModel::setApiKey,
                        placeholder = "Paste your ${form.provider.shortLabel} key",
                        isPassword = true,
                        mono = true,
                    )
                    Spacer(Modifier.height(8.dp))
                    MonoLabel("SAVED AS ${state.apiKeyPreview}")
                    Spacer(Modifier.height(20.dp))
                }
                item(key = "model") {
                    FieldLabel("MODEL NAME")
                    Spacer(Modifier.height(8.dp))
                    NexusTextField(
                        value = form.model,
                        onValueChange = viewModel::setModel,
                        placeholder = form.provider.defaultModel,
                        mono = true,
                    )
                    Spacer(Modifier.height(8.dp))
                    MonoLabel("LEAVE EMPTY FOR ${form.provider.defaultModel.uppercase()}")
                    Spacer(Modifier.height(20.dp))
                }
                item(key = "base-url") {
                    FieldLabel(if (form.provider == ProviderType.CUSTOM) "BASE URL" else "BASE URL · OPTIONAL")
                    Spacer(Modifier.height(8.dp))
                    NexusTextField(
                        value = form.baseUrl,
                        onValueChange = viewModel::setBaseUrl,
                        placeholder = form.provider.defaultBaseUrl.ifBlank { "https://your-server/v1" },
                        mono = true,
                    )
                    Spacer(Modifier.height(8.dp))
                    MonoLabel(
                        if (form.provider == ProviderType.CUSTOM) {
                            "OPENAI-COMPATIBLE ENDPOINT, FOR EXAMPLE HTTPS://HOST/V1"
                        } else {
                            "LEAVE EMPTY TO USE ${form.provider.defaultBaseUrl.uppercase()}"
                        }
                    )
                    Spacer(Modifier.height(22.dp))
                    Hairline()
                }
            }

            item(key = "behavior-label") { SectionLabel("BEHAVIOR") }
            item(key = "system-prompt") {
                FieldLabel("SYSTEM PROMPT")
                Spacer(Modifier.height(8.dp))
                NexusTextField(
                    value = form.systemPrompt,
                    onValueChange = viewModel::setSystemPrompt,
                    placeholder = "Tell the model how to answer",
                    singleLine = false,
                    minLines = 3,
                    maxLines = 5,
                )
                Spacer(Modifier.height(22.dp))
            }
            item(key = "temperature") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FieldLabel("TEMPERATURE", Modifier.weight(1f))
                    MonoLabel(formatTemperature(form.temperature), color = c.ink, style = MonoCodeStyle)
                }
                Spacer(Modifier.height(2.dp))
                NexusSlider(
                    value = form.temperature,
                    onValueChange = viewModel::setTemperature,
                    valueRange = 0f..AppSettings.MAX_TEMPERATURE,
                    steps = 19,
                )
                Row(Modifier.fillMaxWidth()) {
                    MonoLabel("PRECISE", Modifier.weight(1f))
                    MonoLabel("CREATIVE")
                }
                Spacer(Modifier.height(22.dp))
            }
            item(key = "context") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FieldLabel("CONTEXT LENGTH", Modifier.weight(1f))
                    MonoLabel("LAST ${form.contextLength} MESSAGES", color = c.ink, style = MonoCodeStyle)
                }
                Spacer(Modifier.height(2.dp))
                NexusSlider(
                    value = form.contextLength.toFloat(),
                    onValueChange = { viewModel.setContextLength(it.roundToInt()) },
                    valueRange = AppSettings.MIN_CONTEXT_LENGTH.toFloat()..AppSettings.MAX_CONTEXT_LENGTH.toFloat(),
                    steps = (AppSettings.MAX_CONTEXT_LENGTH - AppSettings.MIN_CONTEXT_LENGTH) / 2 - 1,
                )
                Text(
                    "Each request sends the last ${form.contextLength} messages as history.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                )
                Spacer(Modifier.height(22.dp))
                Hairline()
            }
            item(key = "save") {
                Spacer(Modifier.height(20.dp))
                state.error?.let { error ->
                    ErrorNote(error, Modifier.padding(bottom = 12.dp), onDismiss = viewModel::reset)
                }
                PrimaryButton(
                    text = if (state.savedOnce && !state.hasChanges) "Saved" else "Save changes",
                    onClick = viewModel::save,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = state.hasChanges || state.error != null,
                )
                if (state.hasChanges) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Spacer(Modifier.height(6.dp))
                        QuietButton("Reset changes", viewModel::reset, color = c.muted)
                    }
                }
            }
            item(key = "about") {
                Spacer(Modifier.height(26.dp))
                Hairline()
                Spacer(Modifier.height(20.dp))
                Wordmark(fontSize = 24.sp)
                Spacer(Modifier.height(10.dp))
                Text("Nexus AI · v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium, color = c.ink)
                Spacer(Modifier.height(4.dp))
                Text(
                    "A small AI chat app for Android. Local models run with llama.cpp. Cloud chat uses your own API key.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.muted,
                )
                Spacer(Modifier.height(16.dp))
                SecondaryButton(
                    text = "View source on GitHub",
                    onClick = { openUrl(context, GITHUB_URL) },
                    modifier = Modifier.fillMaxWidth(),
                    icon = NexusIcons.External,
                )
            }
        }
    }

    if (showProviders) {
        ProviderPickerDialog(
            current = form.provider,
            onSelect = {
                viewModel.setProvider(it)
                showProviders = false
            },
            onDismiss = { showProviders = false },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    FieldLabel(text, Modifier.padding(top = 18.dp, bottom = 10.dp))
}

@Composable
private fun SelectRow(label: String, value: String, onClick: () -> Unit) {
    val c = nexusColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(c.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        MonoLabel(label.uppercase())
        Spacer(Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.bodyLarge, color = c.ink)
    }
}

@Composable
private fun ProviderPickerDialog(
    current: ProviderType,
    onSelect: (ProviderType) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = nexusColors
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = c.background,
            border = BorderStroke(1.dp, c.outline),
        ) {
            Column(Modifier.fillMaxWidth().padding(24.dp)) {
                Text("Provider", style = MaterialTheme.typography.headlineSmall, color = c.ink)
                Spacer(Modifier.height(4.dp))
                Text("Where replies come from.", style = MaterialTheme.typography.bodyMedium, color = c.muted)
                Spacer(Modifier.height(14.dp))
                ProviderType.entries.forEach { type ->
                    val selected = type == current
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) c.surface else Color.Transparent)
                            .clickable { onSelect(type) }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioDot(selected = selected)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(type.label, style = MaterialTheme.typography.titleMedium, color = c.ink)
                            Text(providerHint(type), style = MaterialTheme.typography.bodySmall, color = c.muted)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    QuietButton("Close", onDismiss, color = c.muted)
                }
            }
        }
    }
}

@Composable
private fun RadioDot(selected: Boolean) {
    val c = nexusColors
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(CircleShape)
            .border(1.5.dp, if (selected) c.ink else c.muted, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(c.ink))
        }
    }
}

private fun providerHint(type: ProviderType): String = when (type) {
    ProviderType.OPENAI -> "GPT models with your OpenAI key."
    ProviderType.GEMINI -> "Google Gemini models with your AI Studio key."
    ProviderType.ANTHROPIC -> "Claude models with your Anthropic key."
    ProviderType.GROQ -> "Fast open models with your Groq key."
    ProviderType.CUSTOM -> "Any server with an OpenAI-compatible API."
    ProviderType.ON_DEVICE -> "Private and offline, using a downloaded GGUF model."
}

private fun openUrl(context: android.content.Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
