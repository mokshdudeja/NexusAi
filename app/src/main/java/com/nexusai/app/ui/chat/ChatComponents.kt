package com.nexusai.app.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.nexusai.app.domain.MarkdownParser
import com.nexusai.app.domain.MdBlock
import com.nexusai.app.domain.MdInline
import com.nexusai.app.ui.components.IconBtn
import com.nexusai.app.ui.components.NexusIcons
import com.nexusai.app.ui.theme.nexusColors
import com.nexusai.app.ui.theme.MonoCodeStyle
import com.nexusai.app.ui.theme.MonoLabelStyle
import com.nexusai.app.ui.theme.MonoSmallStyle
import com.nexusai.app.ui.theme.MonoFamily
import kotlinx.coroutines.delay

/** Mint block with ink text for user messages. */
@Composable
fun UserBubble(text: String, modifier: Modifier = Modifier) {
    val c = nexusColors
    Row(modifier.fillMaxWidth()) {
        Spacer(Modifier.weight(0.12f))
        Surface(
            modifier = Modifier.weight(0.88f, fill = false),
            color = c.accent,
            contentColor = c.onAccent,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 6.dp, bottomStart = 20.dp),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

/** Soft mint block that blinks while a reply streams in. */
@Composable
fun BlinkingCursor(modifier: Modifier = Modifier) {
    val c = nexusColors
    val transition = rememberInfiniteTransition(label = "cursor")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 520, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "cursorAlpha",
    )
    Box(
        modifier
            .padding(start = 3.dp)
            .width(9.dp)
            .height(18.dp)
            .graphicsLayer { this.alpha = alpha }
            .clip(RoundedCornerShape(2.dp))
            .background(c.accent),
    )
}

/** Copy button for replies and code blocks; shows COPIED for a moment. */
@Composable
fun CopyAction(text: String, modifier: Modifier = Modifier, label: String = "COPY") {
    val c = nexusColors
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = text.isNotBlank()) {
                copyToClipboard(context, text)
                copied = true
            }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (copied) NexusIcons.Check else NexusIcons.Copy,
            contentDescription = if (copied) "Copied" else "Copy text",
            tint = if (copied) c.ink else c.muted,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(if (copied) "COPIED" else label, style = MonoSmallStyle, color = if (copied) c.ink else c.muted)
    }
}

@Composable
private fun rememberInline(text: String, fontSize: TextUnit, inlineCodeBackground: Color): AnnotatedString {
    return remember(text, fontSize, inlineCodeBackground) {
        buildAnnotatedString {
            MarkdownParser.parseInline(text).forEach { part ->
                when (part) {
                    is MdInline.Text -> append(part.text)
                    is MdInline.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(part.text) }
                    is MdInline.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(part.text) }
                    is MdInline.Code -> withStyle(
                        SpanStyle(
                            fontFamily = MonoFamily,
                            fontSize = if (fontSize.isSpecified) fontSize * 0.88f else fontSize,
                            background = inlineCodeBackground,
                        )
                    ) { append(part.text) }
                }
            }
        }
    }
}

/** Renders assistant markdown: paragraphs, headings, lists, inline styles and fenced code panels. */
@Composable
fun MarkdownContent(markdown: String, streaming: Boolean, modifier: Modifier = Modifier) {
    val c = nexusColors
    val blocks = remember(markdown) { MarkdownParser.parse(markdown) }
    val body = MaterialTheme.typography.bodyLarge
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (blocks.isEmpty()) {
            if (streaming) BlinkingCursor()
            return@Column
        }
        blocks.forEachIndexed { index, block ->
            val isLast = index == blocks.lastIndex
            when (block) {
                is MdBlock.Paragraph -> {
                    val annotated = rememberInline(block.text, body.fontSize, c.surface)
                    if (isLast && streaming) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(annotated, modifier = Modifier.weight(1f, fill = false), color = c.ink, style = body)
                            BlinkingCursor()
                        }
                    } else {
                        Text(annotated, color = c.ink, style = body)
                    }
                }

                is MdBlock.Heading -> {
                    val style = if (block.level <= 2) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge
                    Text(rememberInline(block.text, style.fontSize, c.surface), color = c.ink, style = style)
                }

                is MdBlock.ListItem -> {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            text = block.marker,
                            style = MonoCodeStyle.copy(fontSize = 14.sp),
                            color = c.muted,
                            modifier = Modifier.width(24.dp),
                        )
                        Text(
                            text = rememberInline(block.text, body.fontSize, c.surface),
                            color = c.ink,
                            style = body,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                is MdBlock.Code -> CodeBlock(block.language, block.code, showCursor = isLast && streaming)
            }
        }
    }
}

/** Code in a mono panel with a header row and a copy button. */
@Composable
fun CodeBlock(language: String, code: String, modifier: Modifier = Modifier, showCursor: Boolean = false) {
    val c = nexusColors
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.codeBackground)
            .border(1.dp, c.outline, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = language.ifBlank { "code" }.lowercase(),
                style = MonoSmallStyle,
                color = c.muted,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!showCursor) CopyAction(code)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 14.dp),
        ) {
            Text(text = code.ifEmpty { " " }, style = MonoCodeStyle, color = c.ink, softWrap = false)
            if (showCursor) BlinkingCursor()
        }
    }
}

/** Assistant reply: no bubble, a mono label row, copy action and the rendered markdown. */
@Composable
fun AssistantMessage(content: String, streaming: Boolean, modifier: Modifier = Modifier) {
    val c = nexusColors
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("NEXUS", style = MonoLabelStyle, color = c.muted, modifier = Modifier.weight(1f))
            if (!streaming && content.isNotBlank()) CopyAction(content)
        }
        Spacer(Modifier.height(4.dp))
        MarkdownContent(content, streaming)
    }
}

/** Message composer with send and stop. Sits above the keyboard. */
@Composable
fun Composer(
    value: String,
    onValueChange: (String) -> Unit,
    isStreaming: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = nexusColors
    val canSend = value.isNotBlank() && !isStreaming
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = c.surface,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, c.outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 12.dp),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.ink),
                cursorBrush = SolidColor(c.ink),
                maxLines = 5,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Default,
                ),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text("Message Nexus", style = MaterialTheme.typography.bodyLarge, color = c.muted)
                        }
                        innerTextField()
                    }
                },
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            isStreaming -> c.ink
                            canSend -> c.action
                            else -> c.background
                        }
                    )
                    .clickable(enabled = isStreaming || canSend) {
                        if (isStreaming) onStop() else onSend()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isStreaming) NexusIcons.Stop else NexusIcons.Send,
                    contentDescription = if (isStreaming) "Stop generating" else "Send message",
                    tint = when {
                        isStreaming -> c.background
                        canSend -> c.onAction
                        else -> c.muted
                    },
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}

/** Sample prompt chips for the empty chat. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SamplePromptChips(prompts: List<String>, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = nexusColors
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        prompts.forEach { prompt ->
            Surface(
                onClick = { onPick(prompt) },
                shape = RoundedCornerShape(14.dp),
                color = c.surface,
            ) {
                Text(
                    text = prompt,
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.ink,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                )
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    manager?.setPrimaryClip(ClipData.newPlainText("Nexus AI", text))
}
