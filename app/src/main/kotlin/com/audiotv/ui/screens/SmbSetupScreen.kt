package com.audiotv.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.OutlinedButtonDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import com.audiotv.indexing.SyncState
import com.audiotv.smb.DiscoveredSmbServer
import com.audiotv.smb.SmbShareConfig
import com.audiotv.smb.SmbShareInfo
import com.audiotv.ui.components.TvTextField
import com.audiotv.ui.theme.AudioTvColors
import java.text.DateFormat
import java.util.Date

@Composable
fun SmbSetupScreen(
    savedConfig: SmbShareConfig,
    discoveredServers: List<DiscoveredSmbServer>,
    isScanningNetwork: Boolean,
    availableShares: List<SmbShareInfo>,
    isLoadingShares: Boolean,
    sharesError: String?,
    syncState: SyncState,
    trackCount: Int,
    lastSyncTimeMs: Long,
    keepScreenOn: Boolean,
    isTestingConnection: Boolean,
    connectionTestMessage: Pair<Boolean, String>?,
    onScanNetwork: () -> Unit,
    onBrowseShares: (SmbShareConfig) -> Unit,
    onTestConnection: (SmbShareConfig) -> Unit,
    onSaveAndSync: (SmbShareConfig) -> Unit,
    onSyncNow: () -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onClearLibrary: () -> Unit,
) {
    var host by remember { mutableStateOf(savedConfig.host) }
    var portText by remember { mutableStateOf(savedConfig.port.toString()) }
    var shareName by remember { mutableStateOf(savedConfig.shareName) }
    var basePath by remember { mutableStateOf(savedConfig.basePath) }
    var domain by remember { mutableStateOf(savedConfig.domain) }
    var isGuest by remember { mutableStateOf(savedConfig.isGuest) }
    var username by remember { mutableStateOf(savedConfig.username) }
    var password by remember { mutableStateOf(savedConfig.password) }
    var saveCredentials by remember { mutableStateOf(savedConfig.saveCredentials) }

    // Automatically scan the LAN when opening SMB Settings
    LaunchedEffect(Unit) {
        onScanNetwork()
    }

    LaunchedEffect(savedConfig) {
        if (host.isBlank() && savedConfig.host.isNotBlank()) host = savedConfig.host
        if (shareName.isBlank() && savedConfig.shareName.isNotBlank()) shareName = savedConfig.shareName
        if (basePath.isBlank() && savedConfig.basePath.isNotBlank()) basePath = savedConfig.basePath
        if (username.isBlank() && savedConfig.username.isNotBlank()) username = savedConfig.username
        if (password.isBlank() && savedConfig.password.isNotBlank()) password = savedConfig.password
        if (domain.isBlank() && savedConfig.domain.isNotBlank()) domain = savedConfig.domain
        isGuest = savedConfig.isGuest
        saveCredentials = savedConfig.saveCredentials
    }

    fun buildConfig(): SmbShareConfig = SmbShareConfig(
        host = host.trim(),
        port = portText.trim().toIntOrNull() ?: 445,
        shareName = shareName.trim(),
        basePath = basePath.trim(),
        username = username.trim(),
        password = password,
        domain = domain.trim(),
        isGuest = isGuest,
        saveCredentials = saveCredentials,
    )

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = AudioTvColors.TextPrimary,
        unfocusedTextColor = AudioTvColors.TextPrimary,
        cursorColor = AudioTvColors.Primary,
        focusedBorderColor = AudioTvColors.FocusBorder,
        unfocusedBorderColor = AudioTvColors.GlassBorder,
        focusedContainerColor = AudioTvColors.SurfaceElevated,
        unfocusedContainerColor = AudioTvColors.InputContainer,
        focusedLabelColor = AudioTvColors.Primary,
        unfocusedLabelColor = AudioTvColors.TextSecondary,
        focusedPlaceholderColor = AudioTvColors.TextMuted,
        unfocusedPlaceholderColor = AudioTvColors.TextMuted,
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 36.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(key = "header") {
            SectionHeader(
                title = "SMB Server & Library Settings",
                subtitle = "Connect via SMBv2/v3. Credentials can be securely encrypted in Android Keystore for repeat use."
            )
        }

        item(key = "discovered") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RectangleShape)
                    .background(AudioTvColors.Surface.copy(alpha = 0.85f))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("Network SMB Servers", style = MaterialTheme.typography.titleLarge, color = AudioTvColors.TextPrimary)
                        Text(
                            text = when {
                                isScanningNetwork -> "Scanning local network (mDNS + LAN port 445)..."
                                discoveredServers.isEmpty() -> "No servers found yet. Click Scan Network or enter your server IP below."
                                else -> "Select a server to auto-fill host & browse its shared folders."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = AudioTvColors.TextSecondary,
                        )
                    }
                    OutlinedButton(
                        onClick = onScanNetwork,
                        enabled = !isScanningNetwork,
                    ) {
                        Icon(Icons.Rounded.Radar, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isScanningNetwork) "Scanning..." else "Scan Network")
                    }
                }

                if (discoveredServers.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        items(discoveredServers, key = { "${it.host}:${it.port}" }) { server ->
                            val isSelectedHost = host.equals(server.host, ignoreCase = true)
                            Surface(
                                onClick = {
                                    host = server.host
                                    portText = server.port.toString()
                                    onBrowseShares(
                                        buildConfig().copy(host = server.host, port = server.port)
                                    )
                                },
                                shape = ClickableSurfaceDefaults.shape(RectangleShape),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = if (isSelectedHost) AudioTvColors.SurfaceElevated else AudioTvColors.InputContainer,
                                    contentColor = AudioTvColors.TextPrimary,
                                    focusedContainerColor = AudioTvColors.TextPrimary,
                                    focusedContentColor = AudioTvColors.Background,
                                ),
                                border = ClickableSurfaceDefaults.border(
                                    border = Border(
                                        BorderStroke(1.dp, if (isSelectedHost) AudioTvColors.Primary else AudioTvColors.GlassBorder),
                                        shape = RectangleShape
                                    ),
                                    focusedBorder = Border(BorderStroke(2.dp, AudioTvColors.FocusBorder), shape = RectangleShape),
                                ),
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(Icons.Rounded.Dns, contentDescription = null)
                                    Column {
                                        Text(server.name, style = MaterialTheme.typography.titleMedium)
                                        Text("${server.host}:${server.port} • ${server.source}", style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "connection_form") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RectangleShape)
                    .background(AudioTvColors.Surface.copy(alpha = 0.85f))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
                    TvTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = "Server Host / IP (e.g. 192.168.1.50)",
                        modifier = Modifier.weight(0.75f),
                    )
                    TvTextField(
                        value = portText,
                        onValueChange = { portText = it.filter(Char::isDigit) },
                        label = "Port",
                        modifier = Modifier.weight(0.25f),
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TvTextField(
                        value = shareName,
                        onValueChange = { shareName = it },
                        label = "Share Name (e.g. Music)",
                        modifier = Modifier.weight(0.42f),
                    )
                    OutlinedButton(
                        onClick = { onBrowseShares(buildConfig()) },
                        enabled = !isLoadingShares && host.isNotBlank(),
                    ) {
                        Icon(Icons.Rounded.FolderShared, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isLoadingShares) "Loading..." else "Browse Shares")
                    }
                    TvTextField(
                        value = basePath,
                        onValueChange = { basePath = it },
                        label = "Subfolder Path (Optional)",
                        modifier = Modifier.weight(0.38f),
                    )
                }

                if (availableShares.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Available Shares on $host (click to select)",
                            style = MaterialTheme.typography.labelLarge,
                            color = AudioTvColors.Primary,
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(vertical = 4.dp),
                        ) {
                            items(availableShares, key = { it.name }) { share ->
                                val selected = shareName.equals(share.name, ignoreCase = true)
                                Surface(
                                    onClick = { shareName = share.name },
                                    shape = ClickableSurfaceDefaults.shape(RectangleShape),
                                    colors = ClickableSurfaceDefaults.colors(
                                        containerColor = if (selected) AudioTvColors.Primary else AudioTvColors.InputContainer,
                                        contentColor = if (selected) AudioTvColors.OnPrimary else AudioTvColors.TextPrimary,
                                        focusedContainerColor = AudioTvColors.TextPrimary,
                                        focusedContentColor = AudioTvColors.Background,
                                    ),
                                    border = ClickableSurfaceDefaults.border(
                                        border = Border(BorderStroke(1.dp, AudioTvColors.GlassBorder), shape = RectangleShape),
                                        focusedBorder = Border(BorderStroke(2.dp, AudioTvColors.FocusBorder), shape = RectangleShape),
                                    ),
                                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(Icons.Rounded.FolderShared, contentDescription = null)
                                        Column {
                                            Text(share.name, style = MaterialTheme.typography.titleMedium)
                                            if (share.remark.isNotBlank()) {
                                                Text(share.remark, style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (!sharesError.isNullOrBlank()) {
                    Text(
                        text = sharesError,
                        style = MaterialTheme.typography.bodyMedium,
                        color = AudioTvColors.TextSecondary,
                    )
                }

                // Guest toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text("Guest / Anonymous Access", style = MaterialTheme.typography.titleMedium, color = AudioTvColors.TextPrimary)
                        Text("Enable if your SMB share does not require a username and password.", style = MaterialTheme.typography.bodyMedium, color = AudioTvColors.TextSecondary)
                    }
                    Switch(checked = isGuest, onCheckedChange = { isGuest = it })
                }

                if (!isGuest) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
                        TvTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = "Username",
                            modifier = Modifier.weight(0.38f),
                        )
                        TvTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = "Password",
                            isPassword = true,
                            modifier = Modifier.weight(0.38f),
                        )
                        TvTextField(
                            value = domain,
                            onValueChange = { domain = it },
                            label = "Domain",
                            modifier = Modifier.weight(0.24f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = AudioTvColors.Primary)
                            Column {
                                Text("Save Credentials on This TV", style = MaterialTheme.typography.titleMedium, color = AudioTvColors.TextPrimary)
                                Text(
                                    "Encrypted with Android Keystore AES-256-GCM. Turn off to keep credentials in memory for this session only.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AudioTvColors.TextSecondary,
                                )
                            }
                        }
                        Switch(checked = saveCredentials, onCheckedChange = { saveCredentials = it })
                    }
                }

                connectionTestMessage?.let { (success, message) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background((if (success) AudioTvColors.Success else AudioTvColors.Error).copy(alpha = 0.16f))
                            .padding(12.dp),
                    ) {
                        Icon(
                            imageVector = if (success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = if (success) AudioTvColors.Success else AudioTvColors.Error,
                        )
                        Text(message, style = MaterialTheme.typography.bodyMedium, color = AudioTvColors.TextPrimary)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    OutlinedButton(
                        onClick = { onTestConnection(buildConfig()) },
                        enabled = !isTestingConnection && host.isNotBlank() && shareName.isNotBlank(),
                        colors = OutlinedButtonDefaults.colors(
                            contentColor = AudioTvColors.TextPrimary,
                            focusedContainerColor = AudioTvColors.TextPrimary,
                            focusedContentColor = AudioTvColors.Background,
                            disabledContentColor = AudioTvColors.DisabledContent,
                        ),
                        border = OutlinedButtonDefaults.border(
                            border = Border(BorderStroke(1.5.dp, AudioTvColors.GlassBorder)),
                            focusedBorder = Border(BorderStroke(2.dp, AudioTvColors.FocusBorder)),
                            disabledBorder = Border(BorderStroke(1.dp, AudioTvColors.GlassBorder.copy(alpha = 0.6f))),
                        ),
                    ) {
                        Text(if (isTestingConnection) "Testing..." else "Test Connection")
                    }
                    Button(
                        onClick = { onSaveAndSync(buildConfig()) },
                        enabled = host.isNotBlank() && shareName.isNotBlank(),
                        colors = ButtonDefaults.colors(
                            containerColor = AudioTvColors.Primary,
                            contentColor = AudioTvColors.OnPrimary,
                            focusedContainerColor = AudioTvColors.TextPrimary,
                            focusedContentColor = AudioTvColors.Background,
                            disabledContainerColor = AudioTvColors.DisabledContainer,
                            disabledContentColor = AudioTvColors.DisabledContent,
                        ),
                    ) {
                        Icon(Icons.Rounded.CloudSync, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Save & Sync Library")
                    }
                }
            }
        }

        // Library & Display preferences card
        item(key = "library_status") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RectangleShape)
                    .background(AudioTvColors.Surface.copy(alpha = 0.85f))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("Local Database & Display", style = MaterialTheme.typography.titleLarge, color = AudioTvColors.TextPrimary)
                val lastSyncStr = if (lastSyncTimeMs > 0L) {
                    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(lastSyncTimeMs))
                } else "Never"

                Text(
                    text = "Indexed Tracks: $trackCount  •  Last Sync: $lastSyncStr",
                    style = MaterialTheme.typography.bodyLarge,
                    color = AudioTvColors.TextSecondary,
                )

                if (syncState.isSyncing) {
                    SyncStatusBanner(syncState = syncState)
                } else if (syncState.errorMessage != null) {
                    Text("Last sync error: ${syncState.errorMessage}", style = MaterialTheme.typography.bodyMedium, color = AudioTvColors.Error)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text("Keep Screen On While Playing", style = MaterialTheme.typography.titleMedium, color = AudioTvColors.TextPrimary)
                        Text("Keeps the TV awake while audio is playing; allows normal TV sleep when paused or stopped.", style = MaterialTheme.typography.bodyMedium, color = AudioTvColors.TextSecondary)
                    }
                    Switch(checked = keepScreenOn, onCheckedChange = onKeepScreenOnChange)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Button(onClick = onSyncNow, enabled = savedConfig.isConfigured && !syncState.isSyncing) {
                        Icon(Icons.Rounded.CloudSync, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (syncState.isSyncing) "Syncing..." else "Sync Library Now")
                    }
                    OutlinedButton(onClick = onClearLibrary) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Clear Local Cache")
                    }
                }
            }
        }
    }
}
