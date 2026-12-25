package com.nexusai.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.nexusai.app.ui.theme.DisplayFamily
import com.nexusai.app.ui.theme.nexusColors
import com.nexusai.app.ui.theme.MonoCodeStyle
import com.nexusai.app.ui.theme.MonoLabelStyle
import com.nexusai.app.ui.theme.MonoSmallStyle
import com.nexusai.app.ui.theme.nexusColors

/** "Nexus" in Funnel Display plus "AI" set in a mint block with ink text. */
@Composable
fun Wordmark(
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 26.sp,
) {
    val c = nexusColors
    val density = LocalDensity.current
    val gap = with(density) { (fontSize * 0.22f).toDp() }
    val corner = with(density) { (fontSize * 0.26f).toDp() }
    val padH = with(density) { (fontSize * 0.2f).toDp() }
    val padV = with(density) { (fontSize * 0.02f).toDp() }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "Nexus",
            fontFamily = DisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = fontSize,
            lineHeight = fontSize * 1.08f,
            letterSpacing = (-0.03).em,
            color = c.ink,
        )
        Spacer(Modifier.width(gap))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(corner))
                .background(c.accent)
                .padding(horizontal = padH, vertical = padV),
        ) {
            Text(
                text = "AI",
                fontFamily = DisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = fontSize * 0.86f,
                lineHeight = fontSize * 1.02f,
                letterSpacing = (-0.02).em,
                color = c.onAccent,
            )
        }
    }
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(nexusColors.outline))
}

@Composable
fun MonoLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = nexusColors.muted,
    style: androidx.compose.ui.text.TextStyle = MonoLabelStyle,
) {
    Text(text = text, modifier = modifier, color = color, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** Small mint tag with ink text. */
@Composable
fun MintTag(text: String, modifier: Modifier = Modifier) {
    val c = nexusColors
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(c.accent)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(text = text, style = MonoSmallStyle, color = c.onAccent)
    }
}

/** Model indicator in a top bar: N mark + name in mono. */
@Composable
fun ModelChip(text: String, modifier: Modifier = Modifier) {
    val c = nexusColors
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(c.surface)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(NexusIcons.Mark, contentDescription = null, tint = c.ink, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MonoLabelStyle, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun TopBar(
    title: String,
    modifier: Modifier = Modifier,
    chip: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    val c = nexusColors
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(start = if (onBack != null) 8.dp else 20.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconBtn(NexusIcons.Back, "Back", onBack, tint = c.ink)
            }
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = c.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (chip != null) {
                Spacer(Modifier.width(10.dp))
                ModelChip(chip, Modifier.widthIn(max = 170.dp))
            }
            Spacer(Modifier.width(4.dp))
            actions()
        }
        Hairline()
    }
}

@Composable
fun IconBtn(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = nexusColors.ink,
    size: Int = 40,
    iconSize: Int = 20,
) {
    Box(
        modifier = modifier
            .size(size.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(iconSize.dp))
    }
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val c = nexusColors
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(52.dp),
        shape = RoundedCornerShape(14.dp),
        color = if (enabled) c.action else c.surface,
        contentColor = if (enabled) c.onAction else c.muted,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = nexusColors.ink,
    icon: ImageVector? = null,
) {
    val c = nexusColors
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(52.dp),
        shape = RoundedCornerShape(14.dp),
        color = c.raised,
        contentColor = if (enabled) color else c.muted,
        border = BorderStroke(1.dp, c.outline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@Composable
fun QuietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = nexusColors.ink,
    enabled: Boolean = true,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = if (enabled) color else nexusColors.muted,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        maxLines = 1,
    )
}

@Composable
fun FieldLabel(text: String, modifier: Modifier = Modifier) {
    MonoLabel(text, modifier, nexusColors.muted, MonoLabelStyle)
}

@Composable
fun NexusTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    isPassword: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 6,
    mono: Boolean = false,
) {
    val c = nexusColors
    val textStyle = (if (mono) MonoCodeStyle else MaterialTheme.typography.bodyLarge).copy(color = c.ink)
    val shape = RoundedCornerShape(14.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        textStyle = textStyle,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        cursorBrush = SolidColor(c.ink),
        visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = if (isPassword) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(c.surface)
                    .border(1.dp, c.outline, shape)
                    .padding(horizontal = 14.dp, vertical = 13.dp),
            ) {
                if (value.isEmpty()) {
                    Text(placeholder, style = textStyle, color = c.muted, maxLines = maxLines)
                }
                innerTextField()
            }
        },
    )
}

@Composable
fun NexusSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
) {
    val c = nexusColors
    Slider(
        value = value.coerceIn(valueRange.start, valueRange.endInclusive),
        onValueChange = onValueChange,
        valueRange = valueRange,
        steps = steps,
        modifier = modifier.fillMaxWidth(),
        colors = SliderDefaults.colors(
            thumbColor = c.ink,
            activeTrackColor = c.accent,
            inactiveTrackColor = c.surface,
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent,
        ),
    )
}

@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    val c = nexusColors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(50))
            .background(c.ink.copy(alpha = 0.12f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(RoundedCornerShape(50))
                .background(c.accent),
        )
    }
}

/** Inline notice in a flat surface tile. */
@Composable
fun NoticeTile(
    text: String,
    modifier: Modifier = Modifier,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val c = nexusColors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = c.raised,
        border = BorderStroke(1.dp, c.outline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(10.dp))
            }
            Text(text, style = MaterialTheme.typography.bodyMedium, color = c.ink, modifier = Modifier.weight(1f))
            if (trailing != null) {
                Spacer(Modifier.width(6.dp))
                trailing()
            }
        }
    }
}

@Composable
fun ErrorNote(
    message: String,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
) {
    val c = nexusColors
    NoticeTile(
        text = message,
        modifier = modifier,
        leading = {
            Box(Modifier.size(7.dp).clip(CircleShape).background(c.danger))
        },
        trailing = if (onDismiss != null) {
            { IconBtn(NexusIcons.Close, "Dismiss", onDismiss, tint = c.muted, size = 28, iconSize = 15) }
        } else null,
    )
}

@Composable
fun NexusDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmLabel: String,
    onConfirm: () -> Unit,
    dismissLabel: String = "Cancel",
    body: String? = null,
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val c = nexusColors
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = c.background,
            border = BorderStroke(1.dp, c.outline),
        ) {
            Column(Modifier.fillMaxWidth().padding(24.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, color = c.ink)
                if (body != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(body, style = MaterialTheme.typography.bodyMedium, color = c.muted)
                }
                Spacer(Modifier.height(16.dp))
                content()
                Spacer(Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QuietButton(dismissLabel, onDismiss, color = c.muted)
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        onClick = onConfirm,
                        enabled = confirmEnabled,
                        shape = RoundedCornerShape(12.dp),
                        color = when {
                            !confirmEnabled -> c.surface
                            destructive -> c.danger
                            else -> c.action
                        },
                        contentColor = when {
                            !confirmEnabled -> c.muted
                            destructive -> if (c.isDark) Color(0xFF161616) else Color.White
                            else -> c.onAction
                        },
                    ) {
                        Text(
                            text = confirmLabel,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
