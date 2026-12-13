package com.hypermusic.core.model

data class SearchFilter(
    val title: String,
    val query: String?,
    val params: String?
)

data class SearchResults(
    val tracks: List<Track>,
    val filters: List<SearchFilter> = emptyList(),
    val selectedFilter: SearchFilter? = null
)
