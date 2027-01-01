package com.crisan6073.apkron

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.os.Bundle
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private val Background = Color(0xFF090D12)
private val SurfaceDark = Color(0xFF111923)
private val Cyan = Color(0xFF54DDF5)
private val Muted = Color(0xFF8495A5)
private const val PREFS = "apkron_session"
private const val LICENSE_PREF = "license_key"

data class AppItem(
    val slug: String,
    val name: String,
    val category: String,
    val description: String,
    val version: String,
    val sizeBytes: Long,
    val fileName: String,
    val iconUrl: String?
) {
    val sizeLabel: String
        get() = when {
            sizeBytes <= 0 -> "Size unavailable"
            sizeBytes >= 1024L * 1024L -> String.format("%.1f MB", sizeBytes / (1024.0 * 1024.0))
            else -> "${sizeBytes / 1024} KB"
        }
}

private object ApkronApi {
    // Replace this URL with the deployed Cloudflare Worker URL before publishing the APK.
    private const val BASE_URL = BuildConfig.API_BASE_URL

    suspend fun activate(license: String): JSONObject = request(
        path = "/api/activate",
        method = "POST",
        body = JSONObject().put("license", license)
    )

    suspend fun getApps(license: String): List<AppItem> {
        val result = request("/api/apps", "GET", licenseKey = license)
        val array = result.optJSONArray("apps") ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                add(
                    AppItem(
                        slug = item.optString("slug"),
                        name = item.optString("name"),
                        category = item.optString("category", "Other"),
                        description = item.optString("description"),
                        version = item.optString("version", "1.0.0"),
                        sizeBytes = item.optLong("size_bytes", 0L),
                        fileName = item.optString("file_name", "").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
                        iconUrl = item.optString("icon_url").takeIf { it.isNotBlank() && it != "null" }
                    )
                )
            }
        }
    }

    fun download(context: Context, app: AppItem, license: String) {
        val url = BASE_URL.trimEnd('/') + "/api/apps/${Uri.encode(app.slug)}/download"
        // Give DownloadManager an explicit public Downloads destination.
        // Without it, some emulator images accept the request but do not expose
        // the resulting file in the user's Downloads collection.
        // Use the custom app name entered in the admin panel, while taking
        // the real extension from the selected GitHub release asset.
        val originalExtension = app.fileName.substringAfterLast('.', "").lowercase()
            .takeIf { it == "apk" || it == "xapk" } ?: "apk"
        val customBaseName = app.name.trim()
            .removeSuffix(".apk").removeSuffix(".APK")
            .removeSuffix(".xapk").removeSuffix(".XAPK")
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .ifBlank { app.slug }
        val safeFileName = "$customBaseName.$originalExtension"
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(app.name)
            .setDescription("Downloading from APKRON")
            .setMimeType(if (safeFileName.endsWith(".xapk", ignoreCase = true)) "application/octet-stream" else "application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, safeFileName)
            .addRequestHeader("X-License-Key", license)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val downloadId = manager.enqueue(request)
        if (downloadId <= 0L) throw IllegalStateException("Android no pudo iniciar la descarga.")
    }

    private suspend fun request(
        path: String,
        method: String,
        body: JSONObject? = null,
        licenseKey: String? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        require(!BASE_URL.contains("YOUR-SUBDOMAIN")) {
            "El servidor todavía no está configurado. Falta desplegar la API de APKRON."
        }
        val connection = (URL(BASE_URL.trimEnd('/') + path).openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15000
            connection.readTimeout = 20000
            connection.setRequestProperty("Accept", "application/json")
            licenseKey?.let { connection.setRequestProperty("X-License-Key", it) }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = if (responseText.isBlank()) JSONObject() else JSONObject(responseText)
            if (status !in 200..299) {
                throw IllegalStateException(json.optString("error").ifBlank { "Server error ($status)" })
            }
            json
        } finally {
            connection.disconnect()
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferences = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        setContent { APKRONApp(preferences) }
    }
}

@Composable
private fun APKRONApp(preferences: android.content.SharedPreferences) {
    var license by remember { mutableStateOf(preferences.getString(LICENSE_PREF, "").orEmpty()) }
    var activated by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var busyAction by remember { mutableStateOf<String?>(null) }
    var apps by remember { mutableStateOf<List<AppItem>>(emptyList()) }
    var selectedApp by remember { mutableStateOf<AppItem?>(null) }
    var search by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("All") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    fun loadCatalog(key: String) {
        scope.launch {
            isLoading = true
            error = null
            try {
                apps = ApkronApi.getApps(key)
                activated = true
            } catch (exception: Exception) {
                error = exception.message ?: "Unable to load application library."
                activated = false
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        if (license.isNotBlank()) loadCatalog(license)
    }

    MaterialTheme {
        Surface(Modifier.fillMaxSize(), color = Background) {
            when {
                !activated -> ActivationScreen(
                    license = license,
                    onLicenseChange = { license = it },
                    isLoading = isLoading,
                    error = error,
                    onActivate = {
                        scope.launch {
                            isLoading = true
                            error = null
                            notice = null
                            try {
                                ApkronApi.activate(license.trim())
                                preferences.edit().putString(LICENSE_PREF, license.trim()).apply()
                                loadCatalog(license.trim())
                            } catch (exception: Exception) {
                                error = exception.message ?: "Activation failed."
                            } finally {
                                isLoading = false
                            }
                        }
                    }
                )
                selectedApp != null -> AppDetailsScreen(
                    app = selectedApp!!,
                    onBack = { selectedApp = null },
                    isBusy = busyAction != null,
                    onInstall = {
                        if (busyAction == null) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                                !context.packageManager.canRequestPackageInstalls()
                            ) {
                                context.startActivity(
                                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                                )
                                notice = "Allow APKRON to install apps, then tap INSTALL again."
                            } else {
                                busyAction = "install"
                                scope.launch {
                                    notice = "Searching Downloads for the exact app file..."
                                    try {
                                        val target = selectedApp!!
                                        val uri = withContext(Dispatchers.IO) { ApkronDownloads.findLatest(context, target) }
                                        if (uri == null) {
                                            notice = "No exact matching download was found. Download this app first."
                                        } else {
                                            withContext(Dispatchers.IO) { ApkronInstaller.install(context, uri) }
                                            notice = "Installer prepared. Android will ask you to confirm."
                                        }
                                    } catch (exception: Exception) {
                                        notice = exception.message ?: "Could not start the installer."
                                    } finally {
                                        busyAction = null
                                    }
                                }
                            }
                        }
                    },
                    onDownload = {
                        if (busyAction == null) {
                            busyAction = "download"
                            scope.launch {
                                try {
                                    val target = selectedApp!!
                                    val result = withContext(Dispatchers.IO) {
                                        ApkronDownloads.enqueue(context, target, license)
                                    }
                                    notice = if (result.alreadyHandled) {
                                        "This version is already downloading or is available: ${result.fileName}"
                                    } else {
                                        "Download started: ${result.fileName}"
                                    }
                                } catch (exception: Exception) {
                                    notice = exception.message ?: "Could not start download."
                                } finally {
                                    busyAction = null
                                }
                            }
                        }
                    },
                    notice = notice
                )
                else -> CatalogScreen(
                    apps = apps,
                    search = search,
                    onSearchChange = { search = it },
                    category = category,
                    onCategoryChange = { category = it },
                    onAppClick = { selectedApp = it },
                    isLoading = isLoading,
                    error = error,
                    onRefresh = { loadCatalog(license) },
                    onLock = {
                        preferences.edit().remove(LICENSE_PREF).apply()
                        license = ""
                        activated = false
                        selectedApp = null
                        apps = emptyList()
                        notice = null
                    }
                )
            }
        }
    }
}

@Composable
private fun ActivationScreen(
    license: String,
    onLicenseChange: (String) -> Unit,
    isLoading: Boolean,
    error: String?,
    onActivate: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("A", color = Cyan, fontSize = 58.sp, fontWeight = FontWeight.Black)
        Text("APKRON", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 5.sp)
        Text("ONE LICENSE. EVERY APP.", color = Cyan, fontSize = 11.sp, letterSpacing = 2.sp)
        Spacer(Modifier.height(45.dp))
        Text("Welcome to APKRON", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text("Enter your license to unlock the application library.", color = Muted, fontSize = 14.sp)
        Spacer(Modifier.height(25.dp))
        OutlinedTextField(
            value = license,
            onValueChange = { onLicenseChange(it.uppercase()) },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("AKR-XXXX-XXXX-XXXX") },
            singleLine = true,
            enabled = !isLoading,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                focusedBorderColor = Cyan, unfocusedBorderColor = Color(0xFF344451), cursorColor = Cyan
            )
        )
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = onActivate,
            enabled = license.isNotBlank() && !isLoading,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Background)
        ) {
            if (isLoading) CircularProgressIndicator(Modifier.size(20.dp), color = Background, strokeWidth = 2.dp)
            else Text("ACTIVATE LICENSE", fontWeight = FontWeight.Bold)
        }
        if (error != null) {
            Spacer(Modifier.height(16.dp))
            Text(error, color = Color(0xFFFF8A8A), fontSize = 12.sp)
        }
        Spacer(Modifier.height(25.dp))
        Text("SECURE LICENSE VALIDATION", color = Muted, fontSize = 9.sp)
    }
}

@Composable
private fun CatalogScreen(
    apps: List<AppItem>,
    search: String,
    onSearchChange: (String) -> Unit,
    category: String,
    onCategoryChange: (String) -> Unit,
    onAppClick: (AppItem) -> Unit,
    isLoading: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onLock: () -> Unit
) {
    val categories = listOf("All") + apps.map { it.category }.distinct().sorted()
    val filtered = apps.filter {
        (category == "All" || it.category == category) &&
            (it.name.contains(search, true) || it.description.contains(search, true))
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(32.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("APKRON", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 3.sp)
                Text("APPLICATION LIBRARY", color = Cyan, fontSize = 9.sp)
            }
            Text("LOCK", color = Muted, fontSize = 11.sp, modifier = Modifier.clickable { onLock() }.padding(8.dp))
        }
        Spacer(Modifier.height(28.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("Discover apps.", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                Text("Your applications, all in one place.", color = Muted, fontSize = 13.sp)
            }
            TextButton(onClick = onRefresh, enabled = !isLoading) { Text("REFRESH", color = Cyan) }
        }
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(
            value = search, onValueChange = onSearchChange, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search applications...") }, singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                focusedBorderColor = Cyan, unfocusedBorderColor = Color(0xFF344451), cursorColor = Cyan
            )
        )
        Spacer(Modifier.height(12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            categories.forEach { item ->
                FilterChip(
                    selected = category == item, onClick = { onCategoryChange(item) }, label = { Text(item) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Cyan, selectedLabelColor = Background, labelColor = Muted)
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("${filtered.size} APPLICATIONS", color = Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(error, color = Color(0xFFFF8A8A), fontSize = 12.sp)
        }
        if (isLoading) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Cyan)
            }
        } else if (filtered.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(if (apps.isEmpty()) "No apps published yet." else "No matching applications.", color = Muted)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(top = 10.dp, bottom = 25.dp)) {
                items(filtered, key = { it.slug }) { app -> AppCard(app) { onAppClick(app) } }
            }
        }
    }
}

@Composable
private fun AppCard(app: AppItem, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onClick() },
        shape = RoundedCornerShape(17.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark)
    ) {
        Row(Modifier.padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(55.dp).background(Color(0xFF1D3441), RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                Text(app.name.take(1).uppercase(), color = Cyan, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(15.dp))
            Column(Modifier.weight(1f)) {
                Text(app.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(app.category, color = Cyan, fontSize = 11.sp)
                Spacer(Modifier.height(5.dp))
                Text(app.description, color = Muted, fontSize = 11.sp, lineHeight = 16.sp, maxLines = 2)
            }
            Text("›", color = Cyan, fontSize = 27.sp)
        }
    }
}

@Composable
private fun AppDetailsScreen(app: AppItem, onBack: () -> Unit, isBusy: Boolean, onInstall: () -> Unit, onDownload: () -> Unit, notice: String?) {
    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Text("‹  BACK", color = Cyan, fontSize = 14.sp, modifier = Modifier.clickable { onBack() })
        Spacer(Modifier.height(45.dp))
        Box(Modifier.size(90.dp).background(Color(0xFF1D3441), RoundedCornerShape(22.dp)), contentAlignment = Alignment.Center) {
            Text(app.name.take(1).uppercase(), color = Cyan, fontSize = 42.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(25.dp))
        Text(app.name, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(app.category, color = Cyan, fontSize = 13.sp)
        Spacer(Modifier.height(25.dp))
        Text(app.description, color = Muted, fontSize = 15.sp, lineHeight = 23.sp)
        Spacer(Modifier.height(30.dp))
        DetailRow("VERSION", app.version)
        DetailRow("FILE SIZE", app.sizeLabel)
        DetailRow("PLATFORM", "Android")
        Spacer(Modifier.height(30.dp))
        OutlinedButton(
            onClick = onInstall,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Cyan)
        ) { if (isBusy) CircularProgressIndicator(Modifier.size(18.dp), color = Cyan, strokeWidth = 2.dp) else Text("INSTALL APK / XAPK", fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onDownload,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Background)
        ) { Text(if (isBusy) "PLEASE WAIT..." else "DOWNLOAD FILE", fontWeight = FontWeight.Bold) }
        if (notice != null) {
            Spacer(Modifier.height(12.dp))
            Text(notice, color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Muted, fontSize = 12.sp)
        Text(value, color = Color.White, fontSize = 13.sp)
    }
    HorizontalDivider(color = Color(0xFF263440))
}
