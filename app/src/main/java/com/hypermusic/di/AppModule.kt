package com.hypermusic.di

import androidx.room.Room
import com.hypermusic.core.audio.EqualizerManager
import com.hypermusic.core.data.local.AppDatabase
import com.hypermusic.core.data.repository.CustomMixRepository
import com.hypermusic.core.data.repository.DeviceMediaRepository
import com.hypermusic.core.data.repository.DownloadRepository
import com.hypermusic.core.data.repository.LocalMediaRepository
import com.hypermusic.core.data.repository.PlaybackStateStore
import com.hypermusic.core.datastore.EqualizerPreferencesManager
import com.hypermusic.core.datastore.PreferencesManager
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.extractor.HyperMusicExtractorService
import com.hypermusic.core.extractor.engine.YouTubeMusicEngine
import com.hypermusic.core.extractor.network.NetworkClient
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.core.player.SleepTimerManager
import com.hypermusic.core.ringtone.AudioWaveformExtractor
import com.hypermusic.core.ringtone.RingtoneExporter
import com.hypermusic.core.ringtone.RingtoneSourceResolver
import com.hypermusic.core.ringtone.RingtoneTempRegistry
import com.hypermusic.core.ringtone.SystemRingtoneWriter
import com.hypermusic.core.utils.MixArtworkGenerator
import com.hypermusic.feature.widget.manager.WidgetUpdateManager
import com.hypermusic.feature.equalizer.EqualizerViewModel
import com.hypermusic.feature.explore.ExploreHomeViewModel
import com.hypermusic.feature.explore.ExploreViewModel
import com.hypermusic.feature.home.HomeViewModel
import com.hypermusic.feature.library.HistoryViewModel
import com.hypermusic.feature.library.LibraryViewModel
import com.hypermusic.feature.mix.CreateMixViewModel
import com.hypermusic.feature.mix.MixDetailViewModel
import com.hypermusic.feature.player.PlayerViewModel
import com.hypermusic.feature.ringtone.RingtoneEditorViewModel
import com.hypermusic.feature.search.SearchViewModel
import com.hypermusic.feature.settings.SettingsViewModel
import com.hypermusic.feature.settings.StorageManagementViewModel
import com.hypermusic.feature.stats.StatsLeaderboardViewModel
import com.hypermusic.feature.stats.StatsViewModel
import com.hypermusic.feature.stats.recap.RecapViewModel
import com.hypermusic.feature.shared.screens.ArtistViewModel
import com.hypermusic.feature.shared.screens.CatalogViewModel
import com.hypermusic.feature.shared.screens.CollectionViewModel
import com.hypermusic.feature.shared.screens.SongCreditsViewModel
import com.hypermusic.feature.shared.state.ActionSheetViewModel
import com.hypermusic.feature.shared.state.GlobalToastViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.dsl.module
import org.koin.dsl.onClose

val appModule = module {
    single { PreferencesManager(androidContext()) }
    single { EqualizerPreferencesManager(androidContext()) }

    single { NetworkClient }
    single { YouTubeMusicEngine }
    single { MixArtworkGenerator(androidContext()) }
    single<MusicService> { HyperMusicExtractorService(get()) }

    single {
        Room.databaseBuilder(
            androidContext(),
            AppDatabase::class.java,
            "hypermusic.db"
        )
        .addMigrations(
            AppDatabase.MIGRATION_1_2,
            AppDatabase.MIGRATION_2_3,
            AppDatabase.MIGRATION_3_4,
            AppDatabase.MIGRATION_4_5,
            AppDatabase.MIGRATION_5_6
        )
        .fallbackToDestructiveMigrationOnDowngrade()
        .build()
    }

    single { get<AppDatabase>().trackDao() }
    single { get<AppDatabase>().historyDao() }
    single { get<AppDatabase>().playlistDao() }
    single { get<AppDatabase>().albumDao() }
    single { get<AppDatabase>().artistDao() }
    single { get<AppDatabase>().downloadDao() }
    single { get<AppDatabase>().podcastDao() }
    single { get<AppDatabase>().recentCollectionDao() }
    single { get<AppDatabase>().discoveryCacheDao() }
    single { get<AppDatabase>().episodeProgressDao() }
    single { get<AppDatabase>().speedDialDao() }
    single { get<AppDatabase>().playbackEventDao() }
    single { get<AppDatabase>().searchHistoryDao() }
    single { get<AppDatabase>().recognitionHistoryDao() }
    single { get<AppDatabase>().customMixDao() }
    single { com.hypermusic.core.data.repository.SearchHistoryRepository(get(), get()) }

    single { com.hypermusic.core.data.repository.DownloadAvailability(get(), get()) }
    single { com.hypermusic.core.data.repository.PlaybackHistoryWriter(get()) }
    single { com.hypermusic.core.player.PlaybackRuntimeState() }
    single { com.hypermusic.core.lyrics.LyricsDiskCache(androidContext()) }
    single { com.hypermusic.core.lyrics.LyricsTranslationService() }
    single { LocalMediaRepository(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    single { com.hypermusic.core.data.repository.DiscoveryRepository(get(), get(), get()) }
    single { com.hypermusic.core.data.repository.StatsRepository(get(), get(), get()) }
    single {
        CustomMixRepository(
            customMixDao = get(),
            musicService = get(),
            discoveryRepository = get(),
            trackDao = get(),
            historyDao = get(),
            artistDao = get(),
            recentCollectionDao = get(),
            preferencesManager = get(),
            mixArtworkGenerator = get(),
            speedDialDao = get()
        )
    }
    single { DownloadRepository(androidContext(), get(), get(), get(), get()) }
    single { DeviceMediaRepository(androidContext()) }
    single { com.hypermusic.core.data.repository.AppUpdateRepository(androidContext()) }
    single { RingtoneTempRegistry() }
    single { RingtoneSourceResolver(get(), get()) }
    single { AudioWaveformExtractor(androidContext()) }
    single { RingtoneExporter(androidContext(), get()) }
    single { SystemRingtoneWriter(androidContext()) }
    single { com.hypermusic.core.data.repository.StorageMaintenanceRepository(androidContext() as android.app.Application, get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    single { com.hypermusic.navigation.NavigationEventBus() }
    single { PlaybackStateStore(androidContext()) }

    single { EqualizerManager(androidContext(), get()) }
    single { SleepTimerManager() }
    single { PlayerRepository(androidContext(), get(), get(), get(), get(), get(), get(), get()) }.onClose { it?.close() }
    factory { com.hypermusic.core.player.AudioPreviewPlayer(androidContext(), get(), get(), get(), get()) }

    single { WidgetUpdateManager(androidContext(), get(), get(), get(), get()) }

    viewModel { EqualizerViewModel(get()) }
    viewModel { SettingsViewModel(get(), get(), get(), get()) }
    viewModel { com.hypermusic.feature.settings.AppUpdateViewModel(get()) }
    viewModel { StorageManagementViewModel(get(), get()) }
    single<com.hypermusic.core.recognition.PcmAudioCapture> {
        com.hypermusic.core.recognition.PcmAudioRecorder(androidContext())
    }
    single<com.hypermusic.core.recognition.AcousticSignatureEncoder> {
        com.hypermusic.core.recognition.SongprintSignatureEncoder()
    }
    single { com.hypermusic.core.recognition.ShazamRecognitionClient() }
    single<com.hypermusic.core.recognition.YouTubeTrackMatcher> {
        com.hypermusic.core.recognition.YouTubeTrackMatcher(get<com.hypermusic.core.domain.MusicService>())
    }
    single<com.hypermusic.core.recognition.SongRecognizer> {
        val preferencesManager = get<com.hypermusic.core.datastore.PreferencesManager>()
        val appContext = androidContext()
        com.hypermusic.core.recognition.SongRecognitionRepository(
            audioCapture = get(),
            signatureEncoder = get(),
            recognitionClient = get(),
            trackMatcher = get(),
            isOnline = { com.hypermusic.core.utils.NetworkUtils.isConnected(appContext) },
            localeProvider = { com.hypermusic.core.recognition.resolveRecognitionLocale(preferencesManager) }
        )
    }

    viewModel { HomeViewModel(get(), get(), get(), get(), get(), get(), get()) }
    viewModel { SearchViewModel(get(), get()) }
    viewModel<com.hypermusic.feature.search.recognition.SongRecognitionViewModel> {
        val searchHistoryRepository = get<com.hypermusic.core.data.repository.SearchHistoryRepository>()
        com.hypermusic.feature.search.recognition.SongRecognitionViewModel(
            recognizer = get<com.hypermusic.core.recognition.SongRecognizer>(),
            playerRepository = get<com.hypermusic.core.player.PlayerRepository>(),
            onMatchRecorded = { match -> searchHistoryRepository.recordRecognition(match) }
        )
    }
    factory<com.hypermusic.feature.search.voice.SpeechCaptureClient> {
        com.hypermusic.feature.search.voice.AndroidSpeechCaptureClient(androidContext())
    }
    viewModel {
        com.hypermusic.feature.search.voice.VoiceSearchViewModel(
            speechClient = get(),
            playbackHandler = com.hypermusic.feature.search.recognition.PlayerRepositoryRecognitionHandler(get())
        )
    }
    viewModel {
        com.hypermusic.feature.search.recognition.SoundSearchHistoryViewModel(
            searchHistoryRepository = get(),
            playerRepository = get()
        )
    }
    viewModel { ExploreHomeViewModel(get()) }
    viewModel { ExploreViewModel(get(), get()) }
    viewModel { CollectionViewModel(get(), get(), get()) }
    viewModel { CatalogViewModel(get(), get()) }
    viewModel { ArtistViewModel(get(), get(), get()) }
    viewModel { SongCreditsViewModel(get(), get()) }
    viewModel { LibraryViewModel(get(), get(), get(), customMixRepository = get()) }
    viewModel { CreateMixViewModel(get()) }
    viewModel { MixDetailViewModel(get(), get(), get()) }
    viewModel { HistoryViewModel(get(), get(), get()) }
    viewModel { StatsViewModel(get()) }
    viewModel { StatsLeaderboardViewModel(get(), get()) }
    viewModel { RecapViewModel(get(), get(), get()) }
    viewModel { PlayerViewModel(get(), get(), get(), get(), get()) }
    viewModel { RingtoneEditorViewModel(get(), get(), get(), get(), get(), get(), get()) }

    single { GlobalToastViewModel() }
    single { ActionSheetViewModel(get(), get(), get(), get(), get(), get(), get(), get()) }
}
