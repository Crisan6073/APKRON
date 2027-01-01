package com.crisan6073.apkron

import android.content.pm.PackageInstaller
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Installs APK files and XAPK bundles through Android's official PackageInstaller.
 * Android always retains the final user-confirmation step.
 */
internal object ApkronInstaller {
    private const val ACTION_INSTALL_STATUS = "com.crisan6073.apkron.INSTALL_STATUS"
    private const val MAX_APK_FILES = 32
    private const val MAX_TOTAL_BYTES = 1024L * 1024L * 1024L

    fun install(context: Context, source: Uri) {
        val displayName = queryDisplayName(context, source)
        val apkFiles = if (displayName.endsWith(".xapk", ignoreCase = true)) {
            extractApks(context, source)
        } else if (displayName.endsWith(".apk", ignoreCase = true)) {
            listOf(copySingleApk(context, source))
        } else {
            throw IllegalArgumentException("Choose a file ending in .apk or .xapk.")
        }

        if (apkFiles.isEmpty()) throw IllegalArgumentException("No APK packages were found in this file.")
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setSize(apkFiles.sumOf { it.length() })
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                apkFiles.forEachIndexed { index, file ->
                    session.openWrite("package_$index.apk", 0, file.length()).use { output ->
                        file.inputStream().use { input -> input.copyTo(output) }
                        session.fsync(output)
                    }
                }
                val callback = Intent(context, InstallStatusReceiver::class.java).apply {
                    action = ACTION_INSTALL_STATUS
                }
                val pending = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    callback,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                session.commit(pending.intentSender)
            }
        } catch (error: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            throw error
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) return cursor.getString(index).orEmpty()
                }
            }
        return uri.lastPathSegment.orEmpty()
    }

    private fun copySingleApk(context: Context, uri: Uri): File {
        val target = File(context.cacheDir, "apkron_selected.apk")
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: throw IllegalArgumentException("Android could not read the selected APK.")
        if (target.length() == 0L) throw IllegalArgumentException("The selected APK is empty.")
        return target
    }

    private fun extractApks(context: Context, uri: Uri): List<File> {
        val directory = File(context.cacheDir, "xapk_install").apply {
            deleteRecursively()
            mkdirs()
        }
        val found = mutableListOf<Pair<String, File>>()
        var totalBytes = 0L
        var containsObb = false
        context.contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(raw).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.endsWith(".obb", ignoreCase = true)) {
                        containsObb = true
                    }
                    if (!entry.isDirectory && entry.name.endsWith(".apk", ignoreCase = true)) {
                        if (found.size >= MAX_APK_FILES) throw IllegalArgumentException("This XAPK contains too many APK splits.")
                        val file = File(directory, "part_${found.size}.apk")
                        var copied = 0L
                        file.outputStream().use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val count = zip.read(buffer)
                                if (count < 0) break
                                copied += count
                                totalBytes += count
                                if (totalBytes > MAX_TOTAL_BYTES) throw IllegalArgumentException("The XAPK exceeds the 1 GB extraction limit.")
                                output.write(buffer, 0, count)
                            }
                        }
                        if (copied > 0L) found += entry.name to file
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } ?: throw IllegalArgumentException("Android could not read the selected XAPK.")

        if (containsObb) {
            directory.deleteRecursively()
            throw IllegalArgumentException("This XAPK contains OBB data. APKRON can install APK and split packages, but this bundle also needs additional game data that is not supported yet.")
        }

        // Base APK must be installed before configuration splits.
        return found.sortedWith(
            compareBy<Pair<String, File>> { if (it.first.substringAfterLast('/').equals("base.apk", true)) 0 else 1 }
                .thenBy { it.first }
        ).map { it.second }
    }
}

class InstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> "Android requires confirmation to finish installing."
            PackageInstaller.STATUS_SUCCESS -> "App installed successfully."
            else -> intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                ?.takeIf { it.isNotBlank() }
                ?: "Installation failed (code $status)."
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirmation = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            confirmation?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (confirmation != null) context.startActivity(confirmation)
        }
    }
}
