package com.hypermusic.navigation

import android.annotation.SuppressLint
import android.net.Uri
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import com.hypermusic.core.data.mapper.encodeArtistsJson
import com.hypermusic.core.model.RecapEventSpec
import com.hypermusic.core.model.StatsPeriod
import com.hypermusic.core.model.StatsSectionType
import com.hypermusic.core.model.StatsTimeframe
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.isDeviceOrigin

private val BottomTabRoutes = setOf("home", "explore", "search", "library")

internal fun findActiveTabRoute(backStack: List<NavBackStackEntry>): String =
    backStack.mapNotNull { it.destination.route }
        .lastOrNull { it in BottomTabRoutes }
        ?: "home"

private fun NavController.isReadyToNavigate(): Boolean {
    val entry = currentBackStackEntry ?: return true
    return entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
}

fun NavController.popBackStackSafely(): Boolean {
    val entry = currentBackStackEntry ?: return false
    if (!entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
        return false
    }
    return popBackStack()
}

fun NavController.navigateSingleTop(route: String): Boolean {
    if (!isReadyToNavigate()) return false
    if (currentBackStackEntry?.destination?.route == route) return false
    navigate(route) {
        launchSingleTop = true
    }
    return true
}

@SuppressLint("RestrictedApi")
fun NavController.navigateToBottomTab(
    tabRoute: String,
    resetToRoot: Boolean = false,
    requireResumed: Boolean = true
): Boolean {
    if (requireResumed && !isReadyToNavigate()) return false

    val currentRoute = currentBackStackEntry?.destination?.route
    val activeTab = findActiveTabRoute(currentBackStack.value)
    val isAtTabRoot = currentRoute == tabRoute || currentRoute?.startsWith("$tabRoute?") == true

    if (activeTab == tabRoute) {
        if (!isAtTabRoot || resetToRoot) {
            popBackStack(tabRoute, inclusive = false)
        }
        return true
    }

    navigate(tabRoute) {
        popUpTo(graph.findStartDestination().id) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = !resetToRoot
    }
    return true
}

@SuppressLint("RestrictedApi")
fun NavController.navigateSafely(
    target: String,
    requireResumed: Boolean = true,
    resetTabToRoot: Boolean = false
): Boolean {
    if (requireResumed && !isReadyToNavigate()) return false

    val currentRoute = currentBackStackEntry?.destination?.route
    if (currentRoute == target && !resetTabToRoot) {
        return false
    }

    if (target in BottomTabRoutes) {
        return navigateToBottomTab(
            tabRoute = target,
            resetToRoot = resetTabToRoot,
            requireResumed = false
        )
    }

    val parentTab = getParentTabForRoute(target)
    if (parentTab != null) {
        val activeTab = findActiveTabRoute(currentBackStack.value)
        val currentParentTab = currentRoute?.let(::getParentTabForRoute) ?: activeTab
        if (currentParentTab != parentTab) {
            navigateToBottomTab(
                tabRoute = parentTab,
                requireResumed = false
            )
        }
        if (currentBackStackEntry?.destination?.route != target) {
            navigate(target) {
                launchSingleTop = true
            }
        }
        return true
    }

    if (isSettingsRoute(target)) {
        navigate(target) {
            launchSingleTop = true
        }
        return true
    }

    navigate(target) {
        popUpTo(graph.findStartDestination().id) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
    return true
}

internal fun isSettingsRoute(route: String?): Boolean =
    route == "settings" ||
        route?.startsWith("settings/") == true ||
        route == "about" ||
        route == "app_updates" ||
        route == "widgets_preview" ||
        route == "equalizer" ||
        route == "legal" ||
        route == "open_source_licenses"

internal fun getParentTabForRoute(route: String): String? {
    return when {
        route.startsWith("recap") || route.startsWith("auto_mix") -> "home"
        route == "downloads" || route == "history" || route == "liked_songs" || route == "saved_episodes" ||
            route == "create_mix" || route.startsWith("custom_mix/") ||
            route == "statistics" || route.startsWith("statistics/") -> "library"
        route == "explore" || route.startsWith("explore/") -> "explore"
        route == "sound_search_history" -> "search"
        else -> null
    }
}

fun NavController.navigateToRingtoneEditor(track: Track): Boolean {
    if (!isReadyToNavigate()) return false
    if (currentBackStackEntry?.destination?.route?.startsWith("ringtone_editor/") == true) {
        return false
    }
    val params = mutableListOf(
        "title=${Uri.encode(track.title)}",
        "artist=${Uri.encode(track.artist)}",
        "trackType=${Uri.encode(track.trackType ?: "song")}",
        "isDeviceLocal=${track.isDeviceOrigin()}"
    )
    navigate("ringtone_editor/${Uri.encode(track.id)}?${params.joinToString("&")}") {
        launchSingleTop = true
    }
    return true
}

fun NavController.navigateToSongCredits(track: Track): Boolean {
    if (track.id.isBlank() || track.isDeviceOrigin() || !isReadyToNavigate()) return false
    val currentEntry = currentBackStackEntry
    val currentRoute = currentEntry?.destination?.route
    val currentTrackId = currentEntry?.arguments?.getString("trackId")
    if (currentRoute?.startsWith("song_credits/") == true && currentTrackId == track.id) {
        return false
    }
    navigate(buildSongCreditsRoute(track)) {
        launchSingleTop = true
    }
    return true
}

private fun buildSongCreditsRoute(track: Track): String {
    val params = mutableListOf<String>()
    if (track.title.isNotBlank()) params.add("title=${Uri.encode(track.title)}")
    track.artist.takeIf { it.isNotBlank() }?.let { params.add("artist=${Uri.encode(it)}") }
    track.album?.takeIf { it.isNotBlank() }?.let { params.add("album=${Uri.encode(it)}") }
    track.artwork?.takeIf { it.isNotBlank() }?.let { params.add("artworkUrl=${Uri.encode(it)}") }
    params.add("trackType=${Uri.encode(track.trackType ?: "song")}")
    encodeArtistsJson(track.artists)?.let { params.add("artistsJson=${Uri.encode(it)}") }
    val base = "song_credits/${Uri.encode(track.id)}"
    return if (params.isEmpty()) base else "$base?${params.joinToString("&")}"
}

private fun NavController.navigateToProfileRoute(
    routePrefix: String,
    routePattern: String,
    id: String
): Boolean {
    val cleanId = id.trim()
    if (cleanId.isBlank() || !isReadyToNavigate()) return false

    val currentEntry = currentBackStackEntry
    val currentRoute = currentEntry?.destination?.route
    val currentId = currentEntry?.arguments?.getString("id")
    if (currentRoute == routePattern && currentId == cleanId) {
        return false
    }

    navigate("$routePrefix/${Uri.encode(cleanId)}")
    return true
}

fun NavController.navigateToArtist(artistId: String): Boolean =
    navigateToProfileRoute("artist", "artist/{id}", artistId)

fun NavController.navigateToUserProfile(profileId: String): Boolean =
    navigateToProfileRoute("user_profile", "user_profile/{id}", profileId)

internal fun artistRouteType(isUserProfile: Boolean): String =
    if (isUserProfile) "user_profile" else "artist"

internal fun NavController.navigateToArtistCredit(id: String, isUserProfile: Boolean): Boolean =
    if (isUserProfile) navigateToUserProfile(id) else navigateToArtist(id)

fun NavController.navigateToCollection(
    type: String,
    id: String,
    title: String? = null,
    subtitle: String? = null,
    artworkUrl: String? = null
): Boolean {
    if (type == "artist") return navigateToArtist(id)
    if (type == "user_profile") return navigateToUserProfile(id)
    if (!isReadyToNavigate()) return false

    val currentEntry = currentBackStackEntry
    val currentRoute = currentEntry?.destination?.route
    val currentType = currentEntry?.arguments?.getString("type")
    val currentId = currentEntry?.arguments?.getString("id")
    if (currentRoute?.startsWith("collection/") == true && currentType == type && currentId == id) {
        return false
    }

    navigate(buildCollectionRoute(type, id, title, subtitle, artworkUrl))
    return true
}

fun NavController.navigateToCategory(categoryId: String, title: String): Boolean {
    if (!isReadyToNavigate()) return false

    val encodedId = Uri.encode(categoryId)
    val encodedTitle = Uri.encode(title)
    val currentEntry = currentBackStackEntry
    val currentRoute = currentEntry?.destination?.route
    val currentCategoryId = currentEntry?.arguments?.getString("categoryId")
    if (currentRoute == "explore/{categoryId}/{title}" && (currentCategoryId == categoryId || currentCategoryId == encodedId)) {
        return false
    }

    navigate("explore/$encodedId/$encodedTitle")
    return true
}

fun NavController.navigateToCatalog(
    endpoint: String,
    title: String? = null,
    subtitle: String? = null
): Boolean {
    if (!isReadyToNavigate()) return false

    val currentEntry = currentBackStackEntry
    val currentRoute = currentEntry?.destination?.route
    val currentEndpoint = currentEntry?.arguments?.getString("endpoint")
    if (currentRoute?.startsWith("catalog/") == true && currentEndpoint == endpoint) {
        return false
    }

    navigate(buildCatalogRoute(endpoint, title, subtitle))
    return true
}

fun NavController.navigateToStatsLeaderboard(
    sectionType: StatsSectionType,
    period: StatsPeriod,
    title: String = sectionType.defaultTitle
): Boolean {
    if (!isReadyToNavigate()) return false

    val currentEntry = currentBackStackEntry
    val currentRoute = currentEntry?.destination?.route
    val currentSection = currentEntry?.arguments?.getString("section")
    if (currentRoute?.startsWith("statistics/") == true && currentSection == sectionType.routeId) {
        return false
    }

    navigate(buildStatsLeaderboardRoute(sectionType, period, title))
    return true
}

fun NavController.navigateToSoundSearchHistory(): Boolean {
    if (!isReadyToNavigate()) return false
    if (currentBackStackEntry?.destination?.route == "sound_search_history") {
        return false
    }

    navigate("sound_search_history") {
        launchSingleTop = true
    }
    return true
}

fun NavController.navigateToRecap(event: RecapEventSpec): Boolean {
    if (!isReadyToNavigate()) return false

    val currentEntry = currentBackStackEntry
    val currentRoute = currentEntry?.destination?.route
    val currentKey = currentEntry?.arguments?.getString("key")
    if (currentRoute?.startsWith("recap") == true && currentKey == event.key) {
        return false
    }

    navigate("recap?year=${event.year}&key=${Uri.encode(event.key)}") {
        launchSingleTop = true
    }
    return true
}

private fun buildCatalogRoute(
    endpoint: String,
    title: String?,
    subtitle: String?
): String {
    var route = "catalog/${Uri.encode(endpoint)}"
    val params = mutableListOf<String>()
    if (title != null) params.add("title=${Uri.encode(title)}")
    if (subtitle != null) params.add("subtitle=${Uri.encode(subtitle)}")
    if (params.isNotEmpty()) {
        route += "?" + params.joinToString("&")
    }
    return route
}

private fun buildStatsLeaderboardRoute(
    sectionType: StatsSectionType,
    period: StatsPeriod,
    title: String?
): String {
    val params = mutableListOf<String>()
    when (period) {
        is StatsPeriod.Preset -> params.add("timeframe=${Uri.encode(period.timeframe.name)}")
        is StatsPeriod.Year -> params.add("year=${period.year}")
        is StatsPeriod.Month -> {
            params.add("year=${period.year}")
            params.add("month=${period.month}")
        }
        is StatsPeriod.CustomRange -> {
            params.add("startDay=${period.startDate.toEpochDay()}")
            params.add("endDay=${period.endDate.toEpochDay()}")
        }
    }
    if (!title.isNullOrBlank()) {
        params.add("title=${Uri.encode(title)}")
    }
    return "statistics/${Uri.encode(sectionType.routeId)}?${params.joinToString("&")}"
}

private fun buildCollectionRoute(
    type: String,
    id: String,
    title: String?,
    subtitle: String?,
    artworkUrl: String?
): String {
    var route = "collection/$type/${Uri.encode(id)}"
    val params = mutableListOf<String>()
    if (title != null) params.add("title=${Uri.encode(title)}")
    if (subtitle != null) params.add("subtitle=${Uri.encode(subtitle)}")
    if (artworkUrl != null) params.add("artworkUrl=${Uri.encode(artworkUrl)}")
    if (params.isNotEmpty()) {
        route += "?" + params.joinToString("&")
    }
    return route
}
