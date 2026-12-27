package com.hypermusic.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.data.repository.StorageMaintenanceRepository
import com.hypermusic.core.utils.Logger
import com.hypermusic.feature.shared.state.GlobalToastViewModel
import com.hypermusic.feature.shared.state.ToastType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

data class StorageState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val otherStorageRaw: Long = 0L,
    val cacheSizeRaw: Long = 0L,
    val downloadsSizeRaw: Long = 0L,
    val databaseSizeRaw: Long = 0L,
    val freeDeviceStorageRaw: Long = 0L,
    val otherStorage: String = "Calculating...",
    val cacheSize: String = "Calculating...",
    val downloadsSize: String = "Calculating...",
    val databaseSize: String = "Calculating...",
    val freeDeviceStorage: String = "Calculating..."
)

class StorageManagementViewModel(
    private val storageMaintenanceRepository: StorageMaintenanceRepository,
    private val toastViewModel: GlobalToastViewModel
) : ViewModel() {

    private val _uiState = MutableStateFlow(StorageState())
    val uiState: StateFlow<StorageState> = _uiState.asStateFlow()
    private var hasRequestedLoad = false

    fun loadStorageIfNeeded() {
        if (hasRequestedLoad) return
        hasRequestedLoad = true
        recalculateStorage()
    }

    fun recalculateStorage() {
        hasRequestedLoad = true
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
            try {
                val sizes = storageMaintenanceRepository.getStorageSizes()
                val appTotal = sizes.cacheSize + sizes.downloadsSize + sizes.databaseSize
                val otherStorageBytes = (sizes.totalDeviceStorage - sizes.freeDeviceStorage - appTotal)
                    .coerceAtLeast(0L)

                _uiState.value = StorageState(
                    isLoading = false,
                    errorMessage = null,
                    otherStorageRaw = otherStorageBytes,
                    cacheSizeRaw = sizes.cacheSize,
                    downloadsSizeRaw = sizes.downloadsSize,
                    databaseSizeRaw = sizes.databaseSize,
                    freeDeviceStorageRaw = sizes.freeDeviceStorage,
                    otherStorage = formatSize(otherStorageBytes),
                    cacheSize = formatSize(sizes.cacheSize),
                    downloadsSize = formatSize(sizes.downloadsSize),
                    databaseSize = formatSize(sizes.databaseSize),
                    freeDeviceStorage = formatSize(sizes.freeDeviceStorage)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e("StorageManagementVM", "Failed to calculate storage usage", e)
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    errorMessage = "Unable to calculate storage usage"
                )
            }
        }
    }

    private fun formatSize(size: Long): String {
        if (size <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (log10(size.toDouble()) / log10(1024.0))
            .toInt()
            .coerceIn(0, units.lastIndex)
        return String.format(Locale.ROOT, "%.1f %s", size / 1024.0.pow(digitGroups.toDouble()), units[digitGroups])
    }

    fun clearCache() {
        viewModelScope.launch {
            withContext(NonCancellable) {
                try {
                    storageMaintenanceRepository.clearCache()
                    toastViewModel.showToast("Cache cleared successfully", ToastType.SUCCESS)
                } catch (e: Exception) {
                    Logger.e("StorageManagementVM", "Failed to clear cache", e)
                    toastViewModel.showToast("Failed to clear cache", ToastType.ERROR)
                }
            }
            recalculateStorage()
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            withContext(NonCancellable) {
                try {
                    storageMaintenanceRepository.clearHistory()
                    toastViewModel.showToast("Playback history cleared", ToastType.SUCCESS)
                } catch (e: Exception) {
                    Logger.e("StorageManagementVM", "Failed to clear history", e)
                    toastViewModel.showToast("Failed to clear history", ToastType.ERROR)
                }
            }
            if (hasRequestedLoad) recalculateStorage()
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            withContext(NonCancellable) {
                try {
                    storageMaintenanceRepository.clearSearchHistory()
                    toastViewModel.showToast("Search history cleared", ToastType.SUCCESS)
                } catch (e: Exception) {
                    Logger.e("StorageManagementVM", "Failed to clear search history", e)
                    toastViewModel.showToast("Failed to clear search history", ToastType.ERROR)
                }
            }
            if (hasRequestedLoad) recalculateStorage()
        }
    }

    fun clearDownloads() {
        viewModelScope.launch {
            withContext(NonCancellable) {
                try {
                    storageMaintenanceRepository.clearDownloads()
                    toastViewModel.showToast("All downloads removed", ToastType.SUCCESS)
                } catch (e: Exception) {
                    Logger.e("StorageManagementVM", "Failed to remove downloads", e)
                    toastViewModel.showToast("Failed to remove downloads", ToastType.ERROR)
                }
            }
            recalculateStorage()
        }
    }
}
