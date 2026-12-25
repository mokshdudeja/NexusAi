package com.nexusai.app.ui.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.nexusai.app.data.models.LocalModel
import com.nexusai.app.data.settings.ProviderType
import com.nexusai.app.di.AppContainer
import com.nexusai.app.domain.formatBytes
import com.nexusai.app.ui.chat.BlinkingCursor
import com.nexusai.app.ui.chat.UserBubble
import com.nexusai.app.ui.components.ErrorNote
import com.nexusai.app.ui.components.FieldLabel
import com.nexusai.app.ui.components.Hairline
import com.nexusai.app.ui.components.MintTag
import com.nexusai.app.ui.components.MonoLabel
import com.nexusai.app.ui.components.NexusIcons
import com.nexusai.app.ui.components.NexusTextField
import com.nexusai.app.ui.components.PrimaryButton
import com.nexusai.app.ui.components.QuietButton
import com.nexusai.app.ui.components.Wordmark
import com.nexusai.app.ui.theme.nexusColors
import com.nexusai.app.ui.models.ModelActionRow
import com.nexusai.app.ui.models.ModelUiStatus
import kotlinx.coroutines.launch

@Composable
fun OnboardingRoute(container: AppContainer) {
    val viewModel: OnboardingViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                OnboardingViewModel(
                    settingsRepository = container.settingsRepository,
                    downloadManager = container.downloadManager,
                    modelStore = container.modelStore,
                )
            }
        },
    )
    OnboardingScreen(viewModel)
}

@Composable
fun OnboardingScreen(viewModel: OnboardingViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val c = nexusColors
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(pageCount = { viewModel.pageCount })

    LaunchedEffect(pager.currentPage) {
        viewModel.onPageChanged(pager.currentPage)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Wordmark(fontSize = 22.sp)
            Spacer(Modifier.weight(1f))
            QuietButton("Skip", viewModel::skip, color = c.muted)
        }

        HorizontalPager(
            state = pager,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { page ->
            when (page) {
                0 -> WelcomePage()
                1 -> ProviderPage(state = state, viewModel = viewModel)
                else -> DownloadPage(state = state, models = viewModel.catalog, viewModel = viewModel)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                repeat(viewModel.pageCount) { index ->
                    val active = index == pager.currentPage
                    Box(
                        Modifier
                            .padding(end = 6.dp)
                            .height(6.dp)
                            .width(if (active) 22.dp else 6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (active) c.ink else c.outline),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            PrimaryButton(
                text = if (pager.currentPage < viewModel.pageCount - 1) "Continue" else "Start chatting",
                onClick = {
                    when (pager.currentPage) {
                        0 -> scope.launch { pager.animateScrollToPage(1) }
                        1 -> if (viewModel.validateProviderStep()) {
                            scope.launch { pager.animateScrollToPage(2) }
                        }
                        else -> viewModel.finish()
                    }
                },
            )
        }
    }
}

@Composable
private fun WelcomePage() {
    val c = nexusColors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text("Your own AI.\nOn your phone.", style = MaterialTheme.typography.displayLarge, color = c.ink)
        Spacer(Modifier.height(14.dp))
        Text(
            "Chat with open models that run on your device, or connect the cloud provider you already use.",
            style = MaterialTheme.typography.bodyLarge,
            color = c.muted,
        )
        Spacer(Modifier.height(26.dp))

        Surface(shape = RoundedCornerShape(28.dp), color = c.surface, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MintTag("ON-DEVICE")
                    Spacer(Modifier.width(10.dp))
                    MonoLabel("QWEN2.5 0.5B")
                }
                Spacer(Modifier.height(16.dp))
                UserBubble("What is a GGUF file?")
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        "It packs a whole language model into one file, sized so a phone can run it offline.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = c.ink,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    BlinkingCursor()
                }
                Spacer(Modifier.height(10.dp))
                MonoLabel("NEXUS · RUNNING ON THIS PHONE")
            }
        }

        Spacer(Modifier.height(26.dp))
        FeatureRow("Private by default", "Local models keep every word on this phone.")
        Hairline()
        FeatureRow("Your own keys", "OpenAI, Gemini, Anthropic, Groq or any compatible URL.")
        Hairline()
        FeatureRow("Small models", "From 270 MB to 1.1 GB, checked byte for byte after download.")
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun FeatureRow(title: String, body: String) {
    val c = nexusColors
    Column(Modifier.fillMaxWidth().padding(vertical = 13.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.ink)
        Spacer(Modifier.height(2.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = c.muted)
    }
}

@Composable
private fun ProviderPage(state: OnboardingUiState, viewModel: OnboardingViewModel) {
    val c = nexusColors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text("Pick a brain.", style = MaterialTheme.typography.displayMedium, color = c.ink)
        Spacer(Modifier.height(8.dp))
        Text(
            "Change this any time in Settings.",
            style = MaterialTheme.typography.bodyLarge,
            color = c.muted,
        )
        Spacer(Modifier.height(20.dp))

        PROVIDER_CHOICES.forEach { choice ->
            ProviderOption(
                title = choice.first.label,
                description = choice.second,
                selected = state.provider == choice.first,
                onClick = { viewModel.selectProvider(choice.first) },
            )
            Spacer(Modifier.height(10.dp))
        }

        if (!state.provider.isLocal) {
            Spacer(Modifier.height(12.dp))
            FieldLabel("API KEY")
            Spacer(Modifier.height(8.dp))
            NexusTextField(
                value = state.apiKey,
                onValueChange = viewModel::setApiKey,
                placeholder = "Paste your ${state.provider.shortLabel} key",
                isPassword = true,
                mono = true,
            )
            Spacer(Modifier.height(8.dp))
            MonoLabel("SAVED AS ${state.apiKeyPreview}")
            Spacer(Modifier.height(18.dp))
            FieldLabel("MODEL NAME")
            Spacer(Modifier.height(8.dp))
            NexusTextField(
                value = state.model,
                onValueChange = viewModel::setModel,
                placeholder = state.provider.defaultModel,
                mono = true,
            )
            Spacer(Modifier.height(18.dp))
            if (state.provider == ProviderType.CUSTOM) {
                FieldLabel("BASE URL")
                Spacer(Modifier.height(8.dp))
                NexusTextField(
                    value = state.baseUrl,
                    onValueChange = viewModel::setBaseUrl,
                    placeholder = "https://your-server/v1",
                    mono = true,
                )
                Spacer(Modifier.height(18.dp))
            }
        } else {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(c.accent))
                Spacer(Modifier.width(8.dp))
                Text(
                    "No account and no key. You will pick a model on the next step.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.muted,
                )
            }
        }

        state.error?.let { error ->
            Spacer(Modifier.height(14.dp))
            ErrorNote(error, onDismiss = viewModel::clearError)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ProviderOption(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = nexusColors
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) c.surface else Color.Transparent)
            .border(1.dp, if (selected) c.ink else c.outline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = c.ink)
            Spacer(Modifier.height(2.dp))
            Text(description, style = MaterialTheme.typography.bodySmall, color = c.muted)
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .border(1.5.dp, if (selected) c.ink else c.muted, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(c.ink))
        }
    }
}

@Composable
private fun DownloadPage(state: OnboardingUiState, models: List<LocalModel>, viewModel: OnboardingViewModel) {
    val c = nexusColors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text("Take a model with you.", style = MaterialTheme.typography.displayMedium, color = c.ink)
        Spacer(Modifier.height(8.dp))
        Text(
            "Download one small instruct model. It stays in app storage and works offline.",
            style = MaterialTheme.typography.bodyLarge,
            color = c.muted,
        )
        Spacer(Modifier.height(20.dp))

        models.forEach { model ->
            val status = state.downloads[model.id] ?: ModelUiStatus.NotDownloaded
            Surface(shape = RoundedCornerShape(20.dp), color = c.surface, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text(model.name, style = MaterialTheme.typography.titleMedium, color = c.ink)
                            Spacer(Modifier.height(4.dp))
                            MonoLabel(model.metaLabel.uppercase())
                        }
                        if (model.recommended) MintTag("BEST START")
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(model.description, style = MaterialTheme.typography.bodySmall, color = c.muted)
                    Spacer(Modifier.height(14.dp))
                    ModelActionRow(
                        model = model,
                        status = status,
                        onDownload = { viewModel.download(model.id) },
                        onPause = { viewModel.pause(model.id) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (state.storageUsedBytes > 0L) {
                MonoLabel("${formatBytes(state.storageUsedBytes).uppercase()} IN APP STORAGE")
                Spacer(Modifier.width(10.dp))
            }
            MonoLabel("MORE MODELS LIVE IN THE MODELS TAB")
        }
        Spacer(Modifier.height(16.dp))
    }
}

private val PROVIDER_CHOICES: List<Pair<ProviderType, String>> = listOf(
    ProviderType.ON_DEVICE to "Private and offline. Runs a GGUF model on this phone.",
    ProviderType.OPENAI to "GPT models with your OpenAI key.",
    ProviderType.GEMINI to "Google Gemini models with your AI Studio key.",
    ProviderType.ANTHROPIC to "Claude models with your Anthropic key.",
    ProviderType.GROQ to "Fast open models with your Groq key.",
    ProviderType.CUSTOM to "Any server with an OpenAI-compatible API.",
)
