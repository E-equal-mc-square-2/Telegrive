package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.AmbientIndigoGlow
import com.example.ui.theme.AmbientVioletGlow
import com.example.ui.theme.StatusCoral

val LocalPerformanceMode = androidx.compose.runtime.compositionLocalOf { false }
val LocalAppThemeStyle = androidx.compose.runtime.compositionLocalOf { "CLEAN_ORIGINAL" }

@Composable
fun isFlatCleanMode(): Boolean = LocalPerformanceMode.current || LocalAppThemeStyle.current != "VIOLET_LIQUID_GLASS"

@Composable
fun isDarkGlassTheme(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

/**
 * Ambient deep-obsidian backdrop with restrained violet and indigo radial illumination pools.
 * In Performance Mode, swaps multi-layer radial shader draws for a lightweight flat violet-tinted surface.
 */
@Composable
fun LiquidGlassBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val dark = isDarkGlassTheme()
    val performanceMode = isFlatCleanMode()
    val bgColor = MaterialTheme.colorScheme.background
    val primary = MaterialTheme.colorScheme.primary

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .let { base ->
                if (performanceMode) {
                    base
                } else {
                    base.drawBehind {
                        if (dark) {
                            drawRect(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        AmbientVioletGlow.copy(alpha = 0.42f),
                                        Color.Transparent
                                    ),
                                    center = Offset(size.width * 0.86f, size.height * 0.08f),
                                    radius = size.maxDimension * 0.62f
                                )
                            )
                            drawRect(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        AmbientIndigoGlow.copy(alpha = 0.36f),
                                        Color.Transparent
                                    ),
                                    center = Offset(size.width * 0.12f, size.height * 0.78f),
                                    radius = size.maxDimension * 0.58f
                                )
                            )
                            drawRect(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        primary.copy(alpha = 0.12f),
                                        Color.Transparent
                                    ),
                                    center = Offset(size.width * 0.52f, size.height * 0.44f),
                                    radius = size.maxDimension * 0.48f
                                )
                            )
                        } else {
                            drawRect(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        primary.copy(alpha = 0.09f),
                                        Color.Transparent
                                    ),
                                    center = Offset(size.width * 0.85f, size.height * 0.1f),
                                    radius = size.maxDimension * 0.6f
                                )
                            )
                        }
                    }
                }
            }
    ) {
        content()
    }
}

/**
 * Core translucent Liquid Glass container with specular rim highlight and subtle press-scale spring.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    highlighted: Boolean = false,
    shape: Shape = MaterialTheme.shapes.medium,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val dark = isDarkGlassTheme()
    val performanceMode = isFlatCleanMode()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale = if (performanceMode || onClick == null) {
        1f
    } else {
        animateFloatAsState(
            targetValue = if (pressed) 0.985f else 1f,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "glass_card_scale"
        ).value
    }

    val solidFill = if (dark) {
        val base = if (highlighted) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        }
        base.copy(alpha = if (highlighted) 0.86f else 0.74f)
    } else {
        Color.White.copy(alpha = if (highlighted) 0.97f else 0.9f)
    }

    val solidRim = if (highlighted) {
        MaterialTheme.colorScheme.primary.copy(alpha = if (dark) 0.46f else 0.36f)
    } else {
        if (dark) Color.White.copy(alpha = 0.12f) else MaterialTheme.colorScheme.outlineVariant
    }

    val baseModifier = modifier
        .let { m ->
            if (!performanceMode && scale != 1f) {
                m.graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
            } else {
                m
            }
        }
        .let { m ->
            if (performanceMode) {
                m
            } else {
                m.shadow(
                    elevation = if (dark) 10.dp else 4.dp,
                    shape = shape,
                    ambientColor = if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.3f),
                    spotColor = Color.Black.copy(alpha = 0.35f)
                )
            }
        }
        .clip(shape)

    val styledModifier = if (performanceMode) {
        baseModifier
            .background(solidFill, shape)
            .border(0.8.dp, solidRim, shape)
    } else {
        val fillBrush = if (dark) {
            val base = if (highlighted) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
            Brush.verticalGradient(
                colors = listOf(
                    base.copy(alpha = if (highlighted) 0.82f else 0.66f),
                    MaterialTheme.colorScheme.surface.copy(alpha = if (highlighted) 0.74f else 0.58f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (highlighted) 0.96f else 0.86f),
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (highlighted) 0.45f else 0.28f)
                )
            )
        }

        val rimBrush = if (dark) {
            Brush.verticalGradient(
                colors = if (highlighted) {
                    listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                        Color.White.copy(alpha = 0.08f)
                    )
                } else {
                    listOf(
                        Color.White.copy(alpha = 0.16f),
                        Color.White.copy(alpha = 0.04f)
                    )
                }
            )
        } else {
            Brush.verticalGradient(
                colors = if (highlighted) {
                    listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.42f),
                        MaterialTheme.colorScheme.outline
                    )
                } else {
                    listOf(
                        Color.White.copy(alpha = 0.95f),
                        MaterialTheme.colorScheme.outlineVariant
                    )
                }
            )
        }
        baseModifier
            .background(fillBrush, shape)
            .border(0.8.dp, rimBrush, shape)
    }

    Column(
        modifier = styledModifier
            .let { base ->
                if (onClick != null) {
                    base.clickable(
                        interactionSource = interactionSource,
                        indication = androidx.compose.material3.ripple(),
                        onClick = onClick
                    )
                } else {
                    base
                }
            }
            .padding(contentPadding),
        content = content
    )
}

/**
 * Grouped Liquid Glass container for clean lists and settings sections without per-item card borders.
 */
@Composable
fun LiquidSectionContainer(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        highlighted = highlighted,
        contentPadding = PaddingValues(0.dp),
        content = content
    )
}

@Composable
fun LiquidSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        trailing?.invoke()
    }
}

@Composable
fun LiquidDivider(
    insetStart: Dp = 16.dp,
    insetEnd: Dp = 16.dp
) {
    HorizontalDivider(
        modifier = Modifier.padding(start = insetStart, end = insetEnd),
        thickness = 0.6.dp,
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

@Composable
fun LiquidPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) 0.975f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "primary_btn_scale"
    )
    val effectiveAlpha = if (enabled && !isLoading) 1f else 0.42f
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = effectiveAlpha
            }
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        containerColor,
                        containerColor.copy(alpha = 0.85f)
                    )
                ),
                shape
            )
            .border(
                width = 0.75.dp,
                color = Color.White.copy(alpha = 0.25f),
                shape = shape
            )
            .clickable(
                enabled = enabled && !isLoading,
                role = androidx.compose.ui.semantics.Role.Button,
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(),
                onClick = onClick
            )
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides contentColor,
            LocalTextStyle provides MaterialTheme.typography.labelLarge
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = contentColor
                    )
                    Spacer(Modifier.width(8.dp))
                }
                content()
            }
        }
    }
}

@Composable
fun LiquidSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    content: @Composable RowScope.() -> Unit
) {
    val dark = isDarkGlassTheme()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) 0.975f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "secondary_btn_scale"
    )
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.4f
            }
            .clip(shape)
            .background(
                color = if (dark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.72f),
                shape = shape
            )
            .border(
                width = 0.8.dp,
                color = if (dark) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.outline,
                shape = shape
            )
            .clickable(
                enabled = enabled,
                role = androidx.compose.ui.semantics.Role.Button,
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(),
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides tint,
            LocalTextStyle provides MaterialTheme.typography.labelLarge
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                content = content
            )
        }
    }
}

@Composable
fun LiquidTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    inputTestTag: String? = null,
    placeholder: String = "",
    label: String? = null,
    leadingIcon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 4,
    isError: Boolean = false,
    errorText: String? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val dark = isDarkGlassTheme()
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val borderColor by animateColorAsState(
        targetValue = when {
            isError -> StatusCoral
            focused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)
            dark -> Color.White.copy(alpha = 0.12f)
            else -> MaterialTheme.colorScheme.outline
        },
        animationSpec = tween(180),
        label = "input_border"
    )
    val fillColor = when {
        focused && dark -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
        dark -> MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
        else -> Color.White.copy(alpha = 0.85f)
    }

    Column(modifier = modifier) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
            )
        }
        val shape = RoundedCornerShape(14.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .clip(shape)
                .background(fillColor, shape)
                .border(if (focused) 1.2.dp else 0.8.dp, borderColor, shape)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.width(10.dp))
            }
            Box(modifier = Modifier.weight(1f)) {
                if (value.isEmpty() && placeholder.isNotEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    interactionSource = interactionSource,
                    singleLine = singleLine,
                    minLines = minLines,
                    maxLines = maxLines,
                    visualTransformation = visualTransformation,
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .let { base ->
                            if (inputTestTag != null) base.testTag(inputTestTag) else base
                        }
                )
            }
            trailing?.invoke()
        }
        if (!errorText.isNullOrBlank()) {
            Text(
                text = errorText,
                style = MaterialTheme.typography.labelSmall,
                color = StatusCoral,
                modifier = Modifier.padding(start = 4.dp, top = 5.dp)
            )
        }
    }
}

@Composable
fun LiquidSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    inputTestTag: String? = null
) {
    LiquidTextField(
        value = query,
        onValueChange = onQueryChange,
        inputTestTag = inputTestTag,
        placeholder = placeholder,
        leadingIcon = Icons.Rounded.Search,
        trailing = if (query.isNotEmpty()) {
            {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        } else {
            null
        },
        singleLine = true,
        modifier = modifier
    )
}

@Composable
fun <T> LiquidSegmentedControl(
    options: List<T>,
    selectedOption: T,
    labelProvider: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val dark = isDarkGlassTheme()
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                if (dark) Color.White.copy(alpha = 0.05f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape
            )
            .border(
                0.75.dp,
                if (dark) Color.White.copy(alpha = 0.1f) else MaterialTheme.colorScheme.outlineVariant,
                shape
            )
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { option ->
            val selected = option == selectedOption
            val pillBg by animateColorAsState(
                targetValue = if (selected) {
                    if (dark) MaterialTheme.colorScheme.primary.copy(alpha = 0.24f) else Color.White
                } else {
                    Color.Transparent
                },
                animationSpec = tween(180),
                label = "seg_bg"
            )
            val textColor by animateColorAsState(
                targetValue = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = tween(180),
                label = "seg_text"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(pillBg)
                    .then(
                        if (selected) {
                            Modifier.border(
                                0.7.dp,
                                if (dark) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline,
                                RoundedCornerShape(12.dp)
                            )
                        } else {
                            Modifier
                        }
                    )
                    .clickable { onSelect(option) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = labelProvider(option),
                    style = MaterialTheme.typography.labelMedium,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun LiquidPillBadge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(0.75.dp, color.copy(alpha = 0.34f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun LiquidGlassDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false),
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    confirmButton: @Composable () -> Unit = {},
    dismissButton: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = properties
    ) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            GlassCard(
                highlighted = true,
                shape = RoundedCornerShape(26.dp),
                contentPadding = PaddingValues(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (icon != null) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        icon()
                    }
                    Spacer(Modifier.height(12.dp))
                }
                if (title != null) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = if (icon != null) Alignment.Center else Alignment.CenterStart
                    ) {
                        title()
                    }
                    Spacer(Modifier.height(12.dp))
                }
                content()
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}
