/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.packageinstaller.common

import android.content.ContentResolver
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.system.Os
import android.util.Log
import java.io.File

/**
 * Helper to delete the source APK/bundle file after a successful installation.
 */
object ApkDeleteHelper {

    private const val TAG = "ApkDeleteHelper"

    const val EXTRA_SOURCE_APK_URI = "com.android.packageinstaller.extra.SOURCE_APK_URI"
    const val EXTRA_DELETE_APK_AFTER_INSTALL =
        "com.android.packageinstaller.extra.DELETE_APK_AFTER_INSTALL"

    private val FUSE_STORAGE_PREFIX_REGEX =
        Regex(
            "^/(?:data/media|mnt/user/\\d+/emulated|mnt/pass_through/\\d+/emulated" +
                "|mnt/runtime/(?:default|read|write|full)/emulated)/\\d+/(.+)$"
        )

    @JvmStatic
    fun canDeleteUri(uri: Uri?): Boolean {
        if (uri == null) return false
        return ContentResolver.SCHEME_CONTENT == uri.scheme ||
            ContentResolver.SCHEME_FILE == uri.scheme
    }

    @JvmStatic
    fun deleteApkAsync(context: Context, uri: Uri?) {
        if (!canDeleteUri(uri)) return
        val appContext = context.applicationContext
        Thread({ deleteApk(appContext, uri) }, "ApkDeleteHelper").start()
    }

    @JvmStatic
    fun deleteApk(context: Context, uri: Uri?): Boolean {
        if (uri == null || !canDeleteUri(uri)) return false

        // Resolve external storage path before deleting via provider, in case provider
        // deletion fails (e.g. caller only granted FLAG_GRANT_READ_URI_PERMISSION).
        val resolvedFile = resolveSafeExternalFile(context, uri)

        // Strategy 1: DocumentsContract.deleteDocument for document URIs.
        if (ContentResolver.SCHEME_CONTENT == uri.scheme &&
            DocumentsContract.isDocumentUri(context, uri)
        ) {
            try {
                if (DocumentsContract.deleteDocument(context.contentResolver, uri)) {
                    Log.i(TAG, "Deleted source APK via DocumentsContract: $uri")
                    return true
                }
            } catch (e: Exception) {
                Log.d(TAG, "DocumentsContract.deleteDocument failed for $uri: ${e.message}")
            }
        }

        // Strategy 2: ContentResolver.delete for MediaStore / Downloads / FileProvider URIs.
        if (ContentResolver.SCHEME_CONTENT == uri.scheme) {
            try {
                if (context.contentResolver.delete(uri, null, null) > 0) {
                    Log.i(TAG, "Deleted source APK via ContentResolver: $uri")
                    return true
                }
            } catch (e: Exception) {
                Log.d(TAG, "ContentResolver.delete failed for $uri: ${e.message}")
            }
        }

        // Strategy 3: Direct deletion of the resolved external storage file.
        if (resolvedFile != null && resolvedFile.exists() && resolvedFile.isFile) {
            try {
                if (resolvedFile.delete()) {
                    Log.i(TAG, "Deleted source APK directly: ${resolvedFile.absolutePath}")
                    cleanupMediaStoreEntry(context, resolvedFile.absolutePath)
                    return true
                }
            } catch (e: Exception) {
                Log.w(TAG, "Direct delete failed for ${resolvedFile.absolutePath}", e)
            }
        }

        Log.w(TAG, "Could not delete source APK for URI: $uri")
        return false
    }

    private fun resolveSafeExternalFile(context: Context, uri: Uri): File? {
        val rawPath = when (uri.scheme) {
            ContentResolver.SCHEME_FILE -> uri.path
            ContentResolver.SCHEME_CONTENT -> resolvePathFromFd(context, uri)
                ?: resolvePathFromMediaStore(context, uri)
            else -> null
        } ?: return null

        val externalRoot = try {
            Environment.getExternalStorageDirectory().canonicalPath
        } catch (e: Exception) {
            return null
        }
        val normalizedPath = normalizeExternalPath(rawPath, externalRoot) ?: return null
        return try {
            val candidate = File(normalizedPath).canonicalFile
            if (candidate.path.startsWith(externalRoot + File.separator) &&
                candidate.exists() && candidate.isFile
            ) {
                candidate
            } else {
                null
            }
        } catch (e: Exception) {
            Log.d(TAG, "Failed to validate resolved path $normalizedPath: ${e.message}")
            null
        }
    }

    private fun resolvePathFromFd(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                val fdPath = Os.readlink("/proc/self/fd/${pfd.fd}")
                if (fdPath.startsWith("/") && !fdPath.endsWith(" (deleted)")) {
                    fdPath
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Could not readlink fd for $uri: ${e.message}")
            null
        }
    }

    private fun resolvePathFromMediaStore(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DATA),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Could not query DATA column for $uri: ${e.message}")
            null
        }
    }

    private fun normalizeExternalPath(rawPath: String, externalRoot: String): String? {
        if (rawPath.startsWith(externalRoot + File.separator)) {
            return rawPath
        }
        val match = FUSE_STORAGE_PREFIX_REGEX.matchEntire(rawPath) ?: return null
        val relative = match.groupValues[1]
        return "$externalRoot/$relative"
    }

    private fun cleanupMediaStoreEntry(context: Context, absolutePath: String) {
        try {
            context.contentResolver.delete(
                MediaStore.Files.getContentUri("external"),
                "${MediaStore.MediaColumns.DATA}=?",
                arrayOf(absolutePath),
            )
        } catch (e: Exception) {
            Log.d(TAG, "MediaStore cleanup skipped for $absolutePath: ${e.message}")
        }
        try {
            MediaScannerConnection.scanFile(context, arrayOf(absolutePath), null, null)
        } catch (e: Exception) {
            Log.d(TAG, "MediaScannerConnection.scanFile failed for $absolutePath: ${e.message}")
        }
    }
}
