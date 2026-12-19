package com.hypermusic.feature.shared.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.ChevronDown
import com.hypermusic.core.designsystem.theme.DarkBlue
import com.hypermusic.core.designsystem.theme.LightBlue
import com.hypermusic.core.designsystem.theme.ShapeFull
import com.hypermusic.core.designsystem.theme.ShapeMd
import com.hypermusic.core.model.TextRun
import kotlin.math.roundToInt

private const val BIO_COLLAPSED_MAX_LINES = 4
private const val BIO_ANIM_DURATION_MS = 300

@Composable
fun ArtistBioSection(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    runs: List<TextRun>? = null
) {
    var isExpanded by remember(title, description, runs) { mutableStateOf(false) }
    var hasOverflow by remember(title, description, runs) { mutableStateOf(false) }
    var collapsedHeightPx by remember(title, description, runs) { mutableFloatStateOf(0f) }
    val canExpand = hasOverflow || isExpanded
    val expandSpec = remember { tween<Float>(durationMillis = BIO_ANIM_DURATION_MS, easing = FastOutSlowInEasing) }
    val expandProgress by animateFloatAsState(
        targetValue = if (isExpanded) 1f else 0f,
        animationSpec = expandSpec,
        label = "BioExpandProgress"
    )
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = expandSpec,
        label = "BioChevronRotation"
    )
    val showFullText = isExpanded || expandProgress > 0f
    val isDarkSurface = MaterialTheme.colorScheme.onSurface.luminance() > 0.5f
    val linkColor = if (isDarkSurface) LightBlue else DarkBlue
    val annotatedText = remember(description, runs, linkColor) {
        buildStructuredBioText(description, runs, linkColor)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(ShapeMd)
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        Text(
            text = title,
            fontSize = 18.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clipToBounds()
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val targetHeight = if (
                        showFullText &&
                        collapsedHeightPx > 0f &&
                        placeable.height > collapsedHeightPx &&
                        expandProgress < 1f
                    ) {
                        lerp(collapsedHeightPx, placeable.height.toFloat(), expandProgress).roundToInt()
                    } else {
                        placeable.height
                    }
                    layout(placeable.width, targetHeight) {
                        placeable.placeRelative(0, 0)
                    }
                }
        ) {
            Text(
                text = annotatedText,
                fontSize = 14.sp,
                lineHeight = 22.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (showFullText) Int.MAX_VALUE else BIO_COLLAPSED_MAX_LINES,
                overflow = if (showFullText) TextOverflow.Clip else TextOverflow.Ellipsis,
                onTextLayout = { result ->
                    if (showFullText) {
                        if (result.lineCount > BIO_COLLAPSED_MAX_LINES) {
                            hasOverflow = true
                            collapsedHeightPx = result.getLineBottom(BIO_COLLAPSED_MAX_LINES - 1)
                        }
                    } else {
                        hasOverflow = result.hasVisualOverflow
                        collapsedHeightPx = result.size.height.toFloat()
                    }
                }
            )
        }
        if (canExpand) {
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .clip(ShapeFull)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = if (isExpanded) "Collapse $title" else "Expand $title",
                        onClick = { isExpanded = !isExpanded }
                    )
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.ChevronDown,
                    contentDescription = if (isExpanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .size(24.dp)
                        .graphicsLayer { rotationZ = chevronRotation }
                )
            }
        }
    }
}

private fun buildStructuredBioText(
    fallbackDescription: String?,
    runs: List<TextRun>?,
    linkColor: Color
): AnnotatedString {
    return buildAnnotatedString {
        if (!runs.isNullOrEmpty()) {
            for (run in runs) {
                val url = run.url
                if (!url.isNullOrEmpty()) {
                    val targetUrl = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
                    withLink(
                        LinkAnnotation.Url(
                            url = targetUrl,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = linkColor,
                                    textDecoration = TextDecoration.Underline
                                )
                            )
                        )
                    ) {
                        append(run.text)
                    }
                } else {
                    append(run.text)
                }
            }
        } else if (!fallbackDescription.isNullOrEmpty()) {
            append(fallbackDescription)
        }
    }
}
