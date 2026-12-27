package com.hypermusic.navigation

import android.annotation.SuppressLint
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.Plus
import com.hypermusic.core.designsystem.icon.TabExploreFilled
import com.hypermusic.core.designsystem.icon.TabExploreOutline
import com.hypermusic.core.designsystem.icon.TabHomeFilled
import com.hypermusic.core.designsystem.icon.TabHomeOutline
import com.hypermusic.core.designsystem.theme.ShapeFull
import com.hypermusic.core.designsystem.icon.TabLibraryFilled
import com.hypermusic.core.designsystem.icon.TabLibraryOutline
import com.hypermusic.core.designsystem.icon.TabSearchFilled
import com.hypermusic.core.designsystem.icon.TabSearchOutline

sealed class BottomNavItem(
    val route: String, 
    val unselectedIcon: ImageVector, 
    val selectedIcon: ImageVector, 
    val label: String
) {
    object Home : BottomNavItem(
        route = "home", 
        unselectedIcon = AppIcons.TabHomeOutline, 
        selectedIcon = AppIcons.TabHomeFilled, 
        label = "Home"
    )
    object Explore : BottomNavItem(
        route = "explore",
        unselectedIcon = AppIcons.TabExploreOutline,
        selectedIcon = AppIcons.TabExploreFilled,
        label = "Explore"
    )
    object Search : BottomNavItem(
        route = "search", 
        unselectedIcon = AppIcons.TabSearchOutline, 
        selectedIcon = AppIcons.TabSearchFilled, 
        label = "Search"
    )
    object Library : BottomNavItem(
        route = "library", 
        unselectedIcon = AppIcons.TabLibraryOutline, 
        selectedIcon = AppIcons.TabLibraryFilled, 
        label = "Library"
    )
}

val BottomNavContentHeight = 56.dp

@SuppressLint("RestrictedApi")
@Composable
fun BottomNavigationBar(
    navController: NavController,
    modifier: Modifier = Modifier,
    isCreateOpen: Boolean = false,
    onCreateClick: () -> Unit = {}
) {
    val items = remember {
        listOf(
            BottomNavItem.Home,
            BottomNavItem.Explore,
            BottomNavItem.Search,
            BottomNavItem.Library
        )
    }
    val backgroundBrush = Brush.verticalGradient(
        0.00f to Color.Transparent,
        0.20f to MaterialTheme.colorScheme.background.copy(alpha = 0.65f),
        0.45f to MaterialTheme.colorScheme.background.copy(alpha = 0.90f),
        0.75f to MaterialTheme.colorScheme.background.copy(alpha = 0.98f),
        1.00f to MaterialTheme.colorScheme.background
    )

    val currentBackStack by navController.currentBackStack.collectAsState()

    val activeTabRoute = remember(currentBackStack) {
        findActiveTabRoute(currentBackStack)
    }

    val createInteractionSource = remember { MutableInteractionSource() }
    val createRotation by animateFloatAsState(
        targetValue = if (isCreateOpen) 45f else 0f,
        animationSpec = spring(
            dampingRatio = 0.65f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "create_icon_rotation"
    )
    val createScale = remember { Animatable(1f) }
    var createInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(isCreateOpen) {
        if (!createInitialized) {
            createInitialized = true
            return@LaunchedEffect
        }
        createScale.animateTo(
            targetValue = 1.1f,
            animationSpec = tween(durationMillis = 90)
        )
        createScale.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = 0.65f,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }
    val createTint by animateColorAsState(
        targetValue = if (isCreateOpen) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 180),
        label = "create_icon_tint"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(brush = backgroundBrush)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .height(BottomNavContentHeight)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .selectableGroup(),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val isCurrentTab = item.route == activeTabRoute
                val interactionSource = remember { MutableInteractionSource() }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null
                        ) {
                            if (isCreateOpen) onCreateClick()
                            navController.navigateToBottomTab(item.route)
                        }
                        .padding(top = 4.dp, bottom = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(56.dp)
                            .height(30.dp)
                            .clip(ShapeFull)
                            .indication(
                                interactionSource = interactionSource,
                                indication = ripple()
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedBottomIcon(
                            isSelected = isCurrentTab,
                            unselectedIcon = item.unselectedIcon,
                            selectedIcon = item.selectedIcon,
                            contentDescription = item.label
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (isCurrentTab) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 11.sp
                        ),
                        color = if (isCurrentTab) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(
                        interactionSource = createInteractionSource,
                        indication = null,
                        onClick = onCreateClick
                    )
                    .padding(top = 4.dp, bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(56.dp)
                        .height(30.dp)
                        .clip(ShapeFull)
                        .indication(
                            interactionSource = createInteractionSource,
                            indication = ripple()
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = AppIcons.Plus,
                        contentDescription = if (isCreateOpen) "Close create menu" else "Create",
                        tint = createTint,
                        modifier = Modifier
                            .size(24.dp)
                            .graphicsLayer {
                                rotationZ = createRotation
                                scaleX = createScale.value
                                scaleY = createScale.value
                            }
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Create",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (isCreateOpen) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 11.sp
                    ),
                    color = createTint
                )
            }
        }
    }
}

@Composable
fun AnimatedBottomIcon(
    isSelected: Boolean,
    unselectedIcon: ImageVector,
    selectedIcon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    Crossfade(
        targetState = isSelected,
        animationSpec = tween(durationMillis = 180),
        label = "icon_crossfade"
    ) { selected ->
        val icon = if (selected) selectedIcon else unselectedIcon
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier.size(24.dp)
        )
    }
}
