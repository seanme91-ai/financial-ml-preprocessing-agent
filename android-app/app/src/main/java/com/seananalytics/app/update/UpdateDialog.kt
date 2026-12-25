package com.seananalytics.app.update

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seananalytics.app.BuildConfig
import com.seananalytics.app.ui.theme.CoralDown
import com.seananalytics.app.ui.theme.ElectricBlue
import com.seananalytics.app.ui.theme.EmeraldUp
import com.seananalytics.app.ui.theme.NavySurface
import com.seananalytics.app.ui.theme.NavySurfaceHigh
import com.seananalytics.app.ui.theme.TextPrimary
import com.seananalytics.app.ui.theme.TextSecondary

@Composable
fun AppUpdateIconButton(
    updateAvailable: Boolean,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick) {
        Box {
            Icon(
                imageVector = Icons.Rounded.SystemUpdate,
                contentDescription = "Check for app update",
                tint = if (updateAvailable) EmeraldUp else ElectricBlue
            )
            if (updateAvailable) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 2.dp, y = (-2).dp)
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(EmeraldUp)
                )
            }
        }
    }
}

@Composable
fun AppUpdateDialog(
    state: UpdateUiState,
    onDismiss: () -> Unit,
    onCheckAgain: () -> Unit,
    onDownloadAndInstall: () -> Unit,
    onRetryInstall: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenInBrowser: () -> Unit
) {
    if (!state.dialogVisible) return

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NavySurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = if (state.updateAvailable) EmeraldUp else ElectricBlue
                )
                Text(
                    text = "App Update",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Version summary box
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(NavySurfaceHigh)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Installed: v${BuildConfig.VERSION_NAME} (build #${BuildConfig.VERSION_CODE} • ${BuildConfig.GIT_COMMIT})",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    state.latestRelease?.let { rel ->
                        Text(
                            text = "Latest on GitHub: v${rel.versionName} (build #${rel.versionCode} • ${rel.commit})",
                            color = if (state.updateAvailable) EmeraldUp else TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (rel.notes.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = rel.notes,
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                if (state.isChecking) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = ElectricBlue
                        )
                        Text(
                            text = "Checking latest GitHub release...",
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                if (state.isDownloading) {
                    val progress = if (state.totalBytes > 0) {
                        (state.downloadedBytes.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else {
                        null
                    }
                    val dlMb = state.downloadedBytes / (1024.0 * 1024.0)
                    val totMb = if (state.totalBytes > 0) state.totalBytes / (1024.0 * 1024.0) else null
                    Text(
                        text = if (totMb != null && progress != null) {
                            String.format(java.util.Locale.US, "Downloading: %.1f / %.1f MB (%d%%)", dlMb, totMb, (progress * 100).toInt())
                        } else {
                            String.format(java.util.Locale.US, "Downloading: %.1f MB...", dlMb)
                        },
                        color = ElectricBlue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                            color = ElectricBlue,
                            trackColor = NavySurfaceHigh
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = ElectricBlue,
                            trackColor = NavySurfaceHigh
                        )
                    }
                }

                if (state.isInstalling) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = EmeraldUp
                        )
                        Text(
                            text = state.statusMessage ?: "Staging update via Android PackageInstaller...",
                            color = EmeraldUp,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                state.statusMessage?.let { msg ->
                    if (!state.isChecking && !state.isDownloading && !state.isInstalling) {
                        Text(
                            text = msg,
                            color = if (state.updateAvailable) EmeraldUp else TextPrimary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                state.errorMessage?.let { err ->
                    Text(
                        text = err,
                        color = CoralDown,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            when {
                state.isDownloading || state.isChecking || state.isInstalling -> Unit
                state.needsInstallPermission && state.downloadedApk != null -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onOpenSettings) {
                            Text("Settings", color = ElectricBlue)
                        }
                        Button(
                            onClick = onRetryInstall,
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldUp)
                        ) {
                            Text("Install Now", color = NavySurface, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                else -> {
                    Button(
                        onClick = onDownloadAndInstall,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.updateAvailable) EmeraldUp else ElectricBlue
                        )
                    ) {
                        Text(
                            text = if (state.updateAvailable) "Download & Update" else "Re-download Latest",
                            color = NavySurface,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        },
        dismissButton = {
            if (!state.isDownloading && !state.isInstalling) {
                Row {
                    TextButton(onClick = onOpenInBrowser) {
                        Text("Browser", color = ElectricBlue)
                    }
                    TextButton(onClick = onCheckAgain) {
                        Text("Check", color = ElectricBlue)
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Close", color = TextSecondary)
                    }
                }
            }
        }
    )
}
