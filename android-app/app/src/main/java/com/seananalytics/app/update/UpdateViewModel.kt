package com.seananalytics.app.update

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class UpdateUiState(
    val dialogVisible: Boolean = false,
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val latestRelease: ReleaseInfo? = null,
    val updateAvailable: Boolean = false,
    val needsInstallPermission: Boolean = false,
    val downloadedApk: File? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class UpdateViewModel(application: Application) : AndroidViewModel(application) {

    private val updater = AppUpdater(application.applicationContext)
    private val _uiState = MutableStateFlow(UpdateUiState())
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    init {
        checkForUpdates(openDialog = false)
    }

    fun openDialog() {
        _uiState.update { it.copy(dialogVisible = true, errorMessage = null) }
        if (!_uiState.value.isChecking && !_uiState.value.isDownloading) {
            checkForUpdates(openDialog = true)
        }
    }

    fun dismissDialog() {
        if (!_uiState.value.isDownloading) {
            _uiState.update { it.copy(dialogVisible = false) }
        }
    }

    fun checkForUpdates(openDialog: Boolean = false) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    dialogVisible = if (openDialog) true else it.dialogVisible,
                    isChecking = true,
                    errorMessage = null,
                    statusMessage = "Checking GitHub Releases..."
                )
            }
            updater.fetchLatestRelease()
                .onSuccess { release ->
                    val hasUpdate = release.isNewerThanInstalled()
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            latestRelease = release,
                            updateAvailable = hasUpdate,
                            statusMessage = if (hasUpdate) {
                                "New update ready: v${release.versionName} (build #${release.versionCode})"
                            } else {
                                "You are on the latest version!"
                            }
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            errorMessage = err.message ?: "Failed to check for updates.",
                            statusMessage = null
                        )
                    }
                }
        }
    }

    fun downloadAndInstall() {
        val url = _uiState.value.latestRelease?.apkUrl ?: AppUpdater.DEFAULT_APK_URL
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDownloading = true,
                    downloadedBytes = 0L,
                    totalBytes = -1L,
                    errorMessage = null,
                    needsInstallPermission = false,
                    statusMessage = "Downloading SeanAnalytics.apk..."
                )
            }
            updater.downloadApk(url) { downloaded, total ->
                _uiState.update {
                    it.copy(downloadedBytes = downloaded, totalBytes = total)
                }
            }.onSuccess { apkFile ->
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        downloadedApk = apkFile,
                        statusMessage = "Download complete!"
                    )
                }
                triggerInstall(apkFile)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        errorMessage = err.message ?: "Download failed.",
                        statusMessage = null
                    )
                }
            }
        }
    }

    fun retryInstallDownloadedApk() {
        val apk = _uiState.value.downloadedApk ?: return
        if (apk.exists()) {
            triggerInstall(apk)
        } else {
            downloadAndInstall()
        }
    }

    fun openInstallPermissionSettings() {
        updater.openUnknownSourcesSettings()
    }

    private fun triggerInstall(apkFile: File) {
        if (!updater.canInstallPackages()) {
            _uiState.update {
                it.copy(
                    needsInstallPermission = true,
                    statusMessage = "Allow SeanAnalytics to install updates once in Android Settings, then tap 'Install Now'."
                )
            }
            updater.openUnknownSourcesSettings()
        } else {
            _uiState.update {
                it.copy(
                    needsInstallPermission = false,
                    statusMessage = "Opening Android installer..."
                )
            }
            updater.launchApkInstaller(apkFile)
        }
    }
}
