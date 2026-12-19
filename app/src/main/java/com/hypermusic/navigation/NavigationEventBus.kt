package com.hypermusic.navigation

import com.hypermusic.core.utils.ShareType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ShareDeepLink(val type: ShareType, val id: String)

class NavigationEventBus {
    private val _navTargetFlow = MutableStateFlow<String?>(null)
    val navTargetFlow: StateFlow<String?> = _navTargetFlow.asStateFlow()

    private val _deepLinkFlow = MutableStateFlow<ShareDeepLink?>(null)
    val deepLinkFlow: StateFlow<ShareDeepLink?> = _deepLinkFlow.asStateFlow()

    private val _autoFocusSearchTrigger = MutableStateFlow(0L)
    val autoFocusSearchTrigger: StateFlow<Long> = _autoFocusSearchTrigger.asStateFlow()

    private val _libraryFilterTrigger = MutableStateFlow<String?>(null)
    val libraryFilterTrigger: StateFlow<String?> = _libraryFilterTrigger.asStateFlow()

    private val _isSongRecognitionOpen = MutableStateFlow(false)
    val isSongRecognitionOpen: StateFlow<Boolean> = _isSongRecognitionOpen.asStateFlow()

    private val _isVoiceSearchOpen = MutableStateFlow(false)
    val isVoiceSearchOpen: StateFlow<Boolean> = _isVoiceSearchOpen.asStateFlow()

    private val _systemVoiceSearchTrigger = MutableStateFlow(0L)
    val systemVoiceSearchTrigger: StateFlow<Long> = _systemVoiceSearchTrigger.asStateFlow()

    private val _recognitionSearchQuery = MutableStateFlow<String?>(null)
    val recognitionSearchQuery: StateFlow<String?> = _recognitionSearchQuery.asStateFlow()

    fun openSongRecognition() {
        _isVoiceSearchOpen.value = false
        _isSongRecognitionOpen.value = true
    }

    fun closeSongRecognition() {
        _isSongRecognitionOpen.value = false
    }

    fun openVoiceSearch() {
        _isSongRecognitionOpen.value = false
        _isVoiceSearchOpen.value = true
    }

    fun closeVoiceSearch() {
        _isVoiceSearchOpen.value = false
    }

    fun triggerSystemVoiceSearch() {
        _systemVoiceSearchTrigger.value = System.currentTimeMillis()
    }

    fun consumeSystemVoiceSearch() {
        _systemVoiceSearchTrigger.value = 0L
    }

    fun submitVoiceSearchQuery(query: String) {
        submitRecognitionSearchQuery(query)
    }

    fun submitRecognitionSearchQuery(query: String) {
        val normalized = query.trim()
        if (normalized.isNotEmpty()) {
            _recognitionSearchQuery.value = normalized
        }
    }

    fun consumeRecognitionSearchQuery() {
        _recognitionSearchQuery.value = null
    }

    fun navigateTo(target: String) {
        _navTargetFlow.value = target
    }

    fun consumeNavTarget() {
        _navTargetFlow.value = null
    }

    fun openDeepLink(link: ShareDeepLink) {
        _deepLinkFlow.value = link
    }

    fun consumeDeepLink(link: ShareDeepLink) {
        _deepLinkFlow.compareAndSet(link, null)
    }

    fun triggerAutoFocusSearch() {
        _autoFocusSearchTrigger.value = System.currentTimeMillis()
    }

    fun consumeAutoFocusSearch() {
        _autoFocusSearchTrigger.value = 0L
    }

    fun setLibraryFilter(filter: String) {
        _libraryFilterTrigger.value = filter
    }

    fun consumeLibraryFilter() {
        _libraryFilterTrigger.value = null
    }
}
