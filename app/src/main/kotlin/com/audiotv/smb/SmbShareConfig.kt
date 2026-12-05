package com.audiotv.smb

import android.net.Uri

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
            // Use Uri.Builder.appendQueryParameter so special characters (+, &, %, #, =, spaces)
            // are RFC 3986 percent-encoded once and decoded once by getQueryParameter().
            return Uri.Builder()
                .scheme(INTERNAL_SCHEME)
                .authority("track")
                .appendQueryParameter("path", relativePath)
                .build()
        }

        fun relativePathFromUri(uri: Uri): String {
            return uri.getQueryParameter("path")
                ?: uri.path?.removePrefix("/")
                ?: ""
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
