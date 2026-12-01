package com.audiotv.smb

import android.net.Uri
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class SmbShareConfig(
    val host: String = "",
    val port: Int = 445,
    val shareName: String = "",
    val basePath: String = "",
    val username: String = "",
    val password: String = "",
    val domain: String = "",
    val isGuest: Boolean = false,
    val saveCredentials: Boolean = true,
) {
    val isConfigured: Boolean
        get() = host.isNotBlank() && shareName.isNotBlank()

    val displayAddress: String
        get() {
            val normalizedBase = basePath.trim('/', '\\')
            return if (normalizedBase.isEmpty()) {
                "smb://$host/$shareName"
            } else {
                "smb://$host/$shareName/$normalizedBase"
            }
        }

    companion object {
        const val INTERNAL_SCHEME = "audiotv-smb"

        fun toMediaUri(relativePath: String): Uri {
            val encoded = URLEncoder.encode(relativePath, StandardCharsets.UTF_8.name())
            return Uri.parse("$INTERNAL_SCHEME://track?path=$encoded")
        }

        fun relativePathFromUri(uri: Uri): String {
            val raw = uri.getQueryParameter("path")
                ?: uri.path?.removePrefix("/")
                ?: ""
            return URLDecoder.decode(raw, StandardCharsets.UTF_8.name())
        }
    }
}

data class SmbRemoteFile(
    val relativePath: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
)
