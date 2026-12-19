package com.hypermusic.core.data.repository

import com.hypermusic.core.data.local.dao.HistoryDao
import com.hypermusic.core.data.local.dao.PlaybackEventDao
import com.hypermusic.core.datastore.PreferencesManager
import com.hypermusic.core.model.HomeRecapBanner
import com.hypermusic.core.model.ListeningStatsSummary
import com.hypermusic.core.model.RecapEventSpec
import com.hypermusic.core.model.RecapStoryInsights
import com.hypermusic.core.model.StatsPeriod
import com.hypermusic.core.model.StatsTimeframe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import java.time.ZoneId

class StatsRepository(
    private val playbackEventDao: PlaybackEventDao,
    private val historyDao: HistoryDao,
    private val preferencesManager: PreferencesManager,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val zoneProvider: () -> ZoneId = { ZoneId.systemDefault() }
) {
    private val allowExplicitFlow: Flow<Boolean> = preferencesManager.userSettingsFlow
        .map { it.allowExplicitContent }
        .distinctUntilChanged()

    private val homeBannerRefresh = MutableStateFlow(0L)

    fun refreshHomeRecapBanner() {
        homeBannerRefresh.value = homeBannerRefresh.value + 1L
    }

    fun observePeriodStats(
        period: StatsPeriod,
        topLimit: Int = 20
    ): Flow<ListeningStatsSummary> {
        val nowMs = clockMs()
        val zoneId = zoneProvider()
        val includeLegacy = period == StatsPeriod.Preset(StatsTimeframe.ALL_TIME)
        val eventsFlow = if (includeLegacy) {
            playbackEventDao.observeAllEvents()
        } else {
            val (fromMs, boundToMs) = ListeningStatsCalculator.periodBounds(
                period = period,
                nowMs = nowMs,
                zoneId = zoneId
            )
            // Keep ongoing windows open-ended in SQL so live playback events stream immediately.
            val sqlToMs = if (boundToMs >= nowMs) Long.MAX_VALUE else boundToMs
            playbackEventDao.observeEventsInRange(fromMs, sqlToMs)
        }
        val legacyFlow = if (includeLegacy) {
            historyDao.observeAllTrackSignals().distinctUntilChanged()
        } else {
            flowOf(emptyList())
        }
        return combine(
            eventsFlow.distinctUntilChanged(),
            legacyFlow,
            allowExplicitFlow
        ) { events, legacySignals, allowExplicit ->
            ListeningStatsCalculator.computePeriodSummary(
                events = events,
                period = period,
                nowMs = clockMs(),
                zoneId = zoneProvider(),
                allowExplicit = allowExplicit,
                legacyTrackSignals = legacySignals,
                topLimit = topLimit
            )
        }.flowOn(Dispatchers.Default)
    }

    fun observeRecapInsights(
        event: RecapEventSpec,
        topLimit: Int = 10
    ): Flow<RecapStoryInsights> {
        val zoneId = zoneProvider()
        val (fromMs, toMs) = ListeningStatsCalculator.periodBounds(
            period = StatsPeriod.CustomRange(event.startDate, event.endDate),
            nowMs = clockMs(),
            zoneId = zoneId
        )
        return combine(
            playbackEventDao.observeEventsInRange(fromMs, toMs).distinctUntilChanged(),
            allowExplicitFlow
        ) { events, allowExplicit ->
            ListeningStatsCalculator.computeRecapInsights(
                events = events,
                event = event,
                nowMs = clockMs(),
                zoneId = zoneId,
                allowExplicit = allowExplicit,
                topLimit = topLimit
            )
        }.flowOn(Dispatchers.Default)
    }

    fun observeStatsMetadata(): Flow<StatsRecapMetadata> {
        val zoneId = zoneProvider()
        return combine(
            playbackEventDao.observeRecapRows().distinctUntilChanged(),
            allowExplicitFlow,
            preferencesManager.completedRecapKeysFlow.distinctUntilChanged()
        ) { rows, allowExplicit, completedKeys ->
            RecapEventPlanner.computeRecapMetadataFromRows(
                rows = rows,
                nowMs = clockMs(),
                zoneId = zoneId,
                allowExplicit = allowExplicit,
                completedKeys = completedKeys
            )
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeActiveHomeRecapBanner(): Flow<HomeRecapBanner?> {
        val zoneId = zoneProvider()
        return combine(
            allowExplicitFlow,
            preferencesManager.completedRecapKeysFlow.distinctUntilChanged(),
            homeBannerRefresh
        ) { allowExplicit, completedKeys, _ ->
            allowExplicit to completedKeys
        }.mapLatest { (allowExplicit, completedKeys) ->
            selectQualifyingShortcut(
                nowMs = clockMs(),
                zoneId = zoneId,
                allowExplicit = allowExplicit,
                completedKeys = completedKeys
            )
        }.distinctUntilChanged().flowOn(Dispatchers.IO)
    }

    private suspend fun selectQualifyingShortcut(
        nowMs: Long,
        zoneId: ZoneId,
        allowExplicit: Boolean,
        completedKeys: Set<String>
    ): HomeRecapBanner? {
        val candidate = RecapEventPlanner.activeYearBannerEvent(nowMs, zoneId)
            ?.takeIf { it.key !in completedKeys }
            ?: return null
        return RecapEventPlanner.selectQualifyingYearEvent(
            event = candidate,
            zoneId = zoneId,
            windowTotals = { fromMs, toMs ->
                playbackEventDao.getRecapWindowTotals(
                    fromMs = fromMs,
                    toMs = toMs,
                    allowExplicit = allowExplicit
                )
            },
            topArtworks = { fromMs, toMs ->
                playbackEventDao.getRecapTopArtworkUrls(
                    fromMs = fromMs,
                    toMs = toMs,
                    allowExplicit = allowExplicit
                )
            }
        )
    }

    suspend fun markRecapCompleted(eventKey: String) {
        preferencesManager.markRecapCompleted(eventKey)
    }
}
