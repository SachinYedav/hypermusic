package com.hypermusic.feature.search.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.ArrowUpLeft
import com.hypermusic.core.designsystem.icon.Search

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SuggestionRow(
    suggestion: String,
    currentQuery: String,
    onClick: () -> Unit,
    leadingIcon: ImageVector = AppIcons.Search,
    horizontalPadding: Dp = 16.dp,
    onLongClick: (() -> Unit)? = null,
    onInsertClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(
                start = horizontalPadding,
                end = if (onInsertClick != null) (horizontalPadding - 10.dp).coerceAtLeast(0.dp) else horizontalPadding,
                top = if (onInsertClick != null) 4.dp else 12.dp,
                bottom = if (onInsertClick != null) 4.dp else 12.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = leadingIcon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(end = 16.dp)
                .size(20.dp)
        )

        Text(
            text = buildAnnotatedString {
                val queryLower = currentQuery.trim().lowercase()
                val suggestionLower = suggestion.lowercase()

                if (queryLower.isNotEmpty() && suggestionLower.startsWith(queryLower)) {
                    append(
                        AnnotatedString(
                            text = suggestion.substring(0, queryLower.length),
                            spanStyle = SpanStyle(fontWeight = FontWeight.SemiBold)
                        )
                    )
                    append(suggestion.substring(queryLower.length))
                } else {
                    append(suggestion)
                }
            },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (onInsertClick != null) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(bounded = false, radius = 20.dp),
                        onClick = onInsertClick
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.ArrowUpLeft,
                    contentDescription = "Insert into search box",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
