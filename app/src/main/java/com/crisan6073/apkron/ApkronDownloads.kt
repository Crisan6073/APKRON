package com.crisan6073.apkron

import android.app.DownloadManager
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore

internal object ApkronDownloads {
    data class Result(val fileName: String, val alreadyHandled: Boolean)

    private fun fileName(app: AppItem): String {
        val extension = app.fileName.substringAfterLast('.', "").lowercase()
            .takeIf { it == "apk" || it == "xapk" } ?: "apk"
        val base = app.name.trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .ifBlank { app.slug }
        return "$base.$extension"
    }

    private fun marker(app: AppItem) = "APKRON:" + app.slug + ":" + app.version

    @Synchronized
    fun enqueue(context: Context, app: AppItem, license: String): Result {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val expectedName = fileName(app)
        val expectedMarker = marker(app)
        val oldIds = mutableListOf<Long>()
        manager.query(DownloadManager.Query()).use { cursor ->
            while (cursor.moveToNext()) {
                val description = cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_DESCRIPTION)).orEmpty()
                if (!description.startsWith("APKRON:" + app.slug + ":")) continue
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
                val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val localIndex = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
                val local = if (localIndex >= 0) cursor.getString(localIndex) else null
                val localUri = local?.let(Uri::parse)
                if (description == expectedMarker) {
                    if (status == DownloadManager.STATUS_PENDING ||
                        status == DownloadManager.STATUS_RUNNING ||
                        status == DownloadManager.STATUS_PAUSED
                    ) return Result(expectedName, true)
                    if (status == DownloadManager.STATUS_SUCCESSFUL && localUri != null && uriExists(context, localUri)) {
                        return Result(expectedName, true)
                    }
                } else {
                    oldIds += id
                }
            }
        }
        // Keep only one APKRON-managed file per app in Downloads when its version changes.
        if (oldIds.isNotEmpty()) manager.remove(*oldIds.toLongArray())

        val url = BuildConfig.API_BASE_URL.trimEnd('/') + "/api/apps/" + Uri.encode(app.slug) + "/download"
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(app.name)
            .setDescription(expectedMarker)
            .setMimeType(if (expectedName.endsWith(".xapk", true)) "application/octet-stream" else "application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, expectedName)
            .addRequestHeader("X-License-Key", license)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
        val id = manager.enqueue(request)
        if (id <= 0L) throw IllegalStateException("Android could not start the download.")
        return Result(expectedName, false)
    }

    fun findLatest(context: Context, app: AppItem): Uri? {
        val expectedName = fileName(app)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.MediaColumns.DATE_MODIFIED
            )
            context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                MediaStore.MediaColumns.DISPLAY_NAME + " = ?",
                arrayOf(expectedName),
                MediaStore.MediaColumns.DATE_MODIFIED + " DESC"
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val pathColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
                while (cursor.moveToNext()) {
                    val path = cursor.getString(pathColumn).orEmpty()
                    if (path == Environment.DIRECTORY_DOWNLOADS + "/" || path == Environment.DIRECTORY_DOWNLOADS) {
                        val id = cursor.getLong(idColumn)
                        val uri = Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id.toString())
                        if (uriExists(context, uri)) return uri
                    }
                }
            }
        }

        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        return manager.query(DownloadManager.Query()).use { cursor ->
            var newestUri: Uri? = null
            var newestTime = Long.MIN_VALUE
            while (cursor.moveToNext()) {
                val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                if (status != DownloadManager.STATUS_SUCCESSFUL) continue
                val local = cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI)) ?: continue
                val uri = Uri.parse(local)
                val downloadedName = Uri.decode(uri.lastPathSegment.orEmpty())
                if (downloadedName != expectedName) continue
                val localPath = uri.path.orEmpty()
                if (!localPath.contains("/Download/") && !localPath.contains("/downloads/")) continue
                val modifiedColumn = cursor.getColumnIndex(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)
                val modified = if (modifiedColumn >= 0) cursor.getLong(modifiedColumn) else 0L
                if (modified >= newestTime && uriExists(context, uri)) {
                    newestTime = modified
                    newestUri = uri
                }
            }
            newestUri
        }
    }

    private fun uriExists(context: Context, uri: Uri): Boolean = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
    }.getOrDefault(false)

}
