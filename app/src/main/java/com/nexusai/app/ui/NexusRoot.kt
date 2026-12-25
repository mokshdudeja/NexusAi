package com.nexusai.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.nexusai.app.di.AppContainer
import com.nexusai.app.ui.chat.ChatScreen
import com.nexusai.app.ui.chat.ChatViewModel
import com.nexusai.app.ui.components.Hairline
import com.nexusai.app.ui.components.MonoLabel
import com.nexusai.app.ui.components.NexusIcons
import com.nexusai.app.ui.components.Wordmark
import com.nexusai.app.ui.theme.nexusColors
import com.nexusai.app.ui.history.HistoryScreen
import com.nexusai.app.ui.history.HistoryViewModel
import com.nexusai.app.ui.models.ModelsScreen
import com.nexusai.app.ui.models.ModelsViewModel
import com.nexusai.app.ui.onboarding.OnboardingRoute
import com.nexusai.app.ui.settings.SettingsScreen
import com.nexusai.app.ui.settings.SettingsViewModel
import com.nexusai.app.ui.theme.MonoSmallStyle
import kotlinx.coroutines.delay

private const val CHAT_ROUTE = "chat?chatId={chatId}"
private const val CHAT_PATTERN = "chat?chatId={chatId}"

/** Top-level switch: wordmark splash, first-run onboarding, then the main tabs. */
@Composable
fun NexusRoot(container: AppContainer) {
    val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(initialValue = null)
    var splashDone by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(700)
        splashDone = true
    }
    val current = settings
    when {
        current == null || !splashDone -> SplashScreen()
        !current.onboarded -> OnboardingRoute(container)
        else -> MainScaffold(container)
    }
}

/** Wordmark splash on the page color. */
@Composable
fun SplashScreen() {
    val c = nexusColors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .systemBarsPaddingCompat(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Wordmark(fontSize = 44.sp)
            Spacer(Modifier.height(16.dp))
            MonoLabel("ON-DEVICE AI CHAT")
        }
    }
}

private fun Modifier.systemBarsPaddingCompat(): Modifier = this.statusBarsPadding().navigationBarsPadding()

@Composable
private fun MainScaffold(container: AppContainer) {
    val c = nexusColors
    val nav = rememberNavController()
    val backStackEntry by nav.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: "chat"
    val density = LocalDensity.current
    val keyboardOpen = WindowInsets.ime.getBottom(density) > 0

    val openChat: (Long?) -> Unit = { chatId ->
        val route = if (chatId == null) "chat" else "chat?chatId=$chatId"
        nav.navigate(route) {
            popUpTo(CHAT_PATTERN) { inclusive = true }
            launchSingleTop = true
        }
    }
    val openTab: (String) -> Unit = { route ->
        nav.navigate(route) {
            popUpTo(CHAT_PATTERN) { inclusive = true }
            launchSingleTop = true
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = c.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (!keyboardOpen) {
                NexusBottomBar(
                    currentRoute = currentRoute,
                    onSelect = { route ->
                        if (route == "chat") openChat(null) else openTab(route)
                    },
                )
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = CHAT_ROUTE,
            modifier = Modifier
                .padding(padding)
                .imePadding(),
        ) {
            composable(
                route = CHAT_ROUTE,
                arguments = listOf(navArgument("chatId") { type = NavType.LongType; defaultValue = -1L }),
            ) { entry ->
                val chatId = entry.arguments?.getLong("chatId")?.takeIf { it > 0L }
                val factory = viewModelFactory {
                    initializer {
                        ChatViewModel(
                            chatRepository = container.chatRepository,
                            settingsRepository = container.settingsRepository,
                            providerResolver = container.providerResolver,
                            localEngine = container.localEngine,
                            modelStore = container.modelStore,
                            initialChatId = chatId,
                        )
                    }
                }
                val vm: ChatViewModel = viewModel(key = "chat-${chatId ?: "new"}", factory = factory)
                ChatScreen(
                    viewModel = vm,
                    onOpenModels = { openTab("models") },
                    onNewChat = { openChat(null) },
                )
            }

            composable("history") {
                val factory = viewModelFactory {
                    initializer { HistoryViewModel(container.chatRepository) }
                }
                val vm: HistoryViewModel = viewModel(factory = factory)
                HistoryScreen(
                    viewModel = vm,
                    onOpenChat = { id -> openChat(id) },
                    onStartChat = { openChat(null) },
                )
            }

            composable("models") {
                val factory = viewModelFactory {
                    initializer {
                        ModelsViewModel(
                            downloadManager = container.downloadManager,
                            modelStore = container.modelStore,
                            settingsRepository = container.settingsRepository,
                        )
                    }
                }
                val vm: ModelsViewModel = viewModel(factory = factory)
                ModelsScreen(viewModel = vm)
            }

            composable("settings") {
                val factory = viewModelFactory {
                    initializer { SettingsViewModel(container.settingsRepository) }
                }
                val vm: SettingsViewModel = viewModel(factory = factory)
                SettingsScreen(viewModel = vm, onOpenModels = { openTab("models") })
            }
        }
    }
}

private data class BottomItem(val route: String, val label: String, val icon: ImageVector)

private val BOTTOM_ITEMS = listOf(
    BottomItem("chat", "CHAT", NexusIcons.Chat),
    BottomItem("history", "HISTORY", NexusIcons.History),
    BottomItem("models", "MODELS", NexusIcons.Models),
    BottomItem("settings", "SETTINGS", NexusIcons.Settings),
)

/** Flat bottom navigation with a mint pill behind the active icon. */
@Composable
private fun NexusBottomBar(currentRoute: String, onSelect: (String) -> Unit) {
    val c = nexusColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.background)
            .navigationBarsPadding(),
    ) {
        Hairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BOTTOM_ITEMS.forEach { item ->
                val selected = currentRoute.startsWith(item.route)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onSelect(item.route) }
                        .padding(top = 9.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .width(48.dp)
                            .height(28.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) c.accent else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = if (selected) c.onAccent else c.muted,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(item.label, style = MonoSmallStyle, color = if (selected) c.ink else c.muted)
                }
            }
        }
    }
}
