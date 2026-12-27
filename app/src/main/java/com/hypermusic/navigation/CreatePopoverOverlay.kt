package com.hypermusic.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.ListMusic
import com.hypermusic.core.designsystem.icon.Radio
import com.hypermusic.core.designsystem.theme.ShapeMd
import com.hypermusic.feature.shared.components.CreatePlaylistDialog

@Composable
fun CreatePopoverOverlay(
    visible: Boolean,
    bottomBarHeightPx: Int,
    onDismiss: () -> Unit,
    onCreatePlaylist: (name: String) -> Unit,
    onOpenMixCreator: () -> Unit
) {
    val density = LocalDensity.current
    val bottomBarHeightDp = with(density) { bottomBarHeightPx.toDp() }
    val isWideScreen = LocalConfiguration.current.screenWidthDp >= 600
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = visible) {
        onDismiss()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = tween(durationMillis = 180)),
            exit = fadeOut(animationSpec = tween(durationMillis = 140)),
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = bottomBarHeightDp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(
                animationSpec = spring(
                    dampingRatio = 0.78f,
                    stiffness = Spring.StiffnessMedium
                ),
                initialOffsetY = { it / 3 }
            ) + fadeIn(animationSpec = tween(durationMillis = 160)) + scaleIn(
                initialScale = 0.86f,
                transformOrigin = TransformOrigin(0.88f, 1f),
                animationSpec = spring(
                    dampingRatio = 0.72f,
                    stiffness = Spring.StiffnessMedium
                )
            ),
            exit = slideOutVertically(
                animationSpec = tween(durationMillis = 140),
                targetOffsetY = { it / 4 }
            ) + fadeOut(animationSpec = tween(durationMillis = 120)) + scaleOut(
                targetScale = 0.9f,
                transformOrigin = TransformOrigin(0.88f, 1f),
                animationSpec = tween(durationMillis = 140)
            ),
            modifier = Modifier
                .align(if (isWideScreen) Alignment.BottomEnd else Alignment.BottomCenter)
                .padding(start = 16.dp, end = 16.dp, bottom = bottomBarHeightDp + 12.dp)
        ) {
            Surface(
                shape = ShapeMd,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
                shadowElevation = 12.dp,
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                ) {
                    Text(
                        text = "New",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(
                            start = 20.dp,
                            end = 20.dp,
                            top = 4.dp,
                            bottom = 8.dp
                        )
                    )

                    CreatePopoverRow(
                        icon = AppIcons.ListMusic,
                        title = "Playlist",
                        subtitle = "Curate songs, videos and podcasts",
                        onClick = {
                            onDismiss()
                            showCreatePlaylistDialog = true
                        }
                    )

                    CreatePopoverRow(
                        icon = AppIcons.Radio,
                        title = "Mix",
                        subtitle = "Pick artists or songs — we'll create a Mix",
                        onClick = {
                            onDismiss()
                            onOpenMixCreator()
                        }
                    )
                }
            }
        }
    }

    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onDismiss = { showCreatePlaylistDialog = false },
            onCreate = { name ->
                showCreatePlaylistDialog = false
                onCreatePlaylist(name)
            }
        )
    }
}

@Composable
private fun CreatePopoverRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(22.dp)
            )
        }

        Spacer(modifier = Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
