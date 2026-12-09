package com.seananalytics.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

sealed class InstallEvent {
    data object PendingUserAction : InstallEvent()
    data object Success : InstallEvent()
    data class Failure(val status: Int, val message: String) : InstallEvent()
}

object InstallStatusBus {
    private val _events = MutableSharedFlow<InstallEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<InstallEvent> = _events.asSharedFlow()

    fun emit(event: InstallEvent) {
        _events.tryEmit(event)
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                InstallStatusBus.emit(InstallEvent.PendingUserAction)
                val confirmIntent = IntentCompat.getParcelableExtra(
                    intent,
                    Intent.EXTRA_INTENT,
                    Intent::class.java
                )
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }
                        .onFailure { err ->
                            InstallStatusBus.emit(
                                InstallEvent.Failure(
                                    status,
                                    "Could not open system installer: ${err.message}"
                                )
                            )
                        }
                } else {
                    InstallStatusBus.emit(
                        InstallEvent.Failure(status, "System installer returned an empty confirmation intent.")
                    )
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                InstallStatusBus.emit(InstallEvent.Success)
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                InstallStatusBus.emit(InstallEvent.Failure(status, "Installation cancelled."))
            }

            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                InstallStatusBus.emit(
                    InstallEvent.Failure(
                        status,
                        "Package conflict ($message). Try uninstalling the old version or use 'Open in Browser'."
                    )
                )
            }

            else -> {
                val detail = message.ifBlank { "Installer error code $status" }
                InstallStatusBus.emit(
                    InstallEvent.Failure(
                        status,
                        "Install failed: $detail. You can tap 'Open in Browser' to install via Chrome."
                    )
                )
            }
        }
    }
}
