package com.example.data.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns

/**
 * Shared helpers for querying standard [OpenableColumns] metadata from `content://` URIs.
 * Pure Android storage utility with zero UI/Compose dependencies.
 */
object ContentUriUtils {

    fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else {
                null
            }
        }
    }.getOrNull()

    fun queryFileSize(context: Context, uri: Uri): Long = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0) cursor.getLong(idx) else 0L
            } else {
                0L
            }
        } ?: 0L
    }.getOrDefault(0L)
}
