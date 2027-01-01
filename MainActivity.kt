
package com.crisan6073.apkron

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Background = Color(0xFF090D12)
private val SurfaceDark = Color(0xFF111923)
private val Cyan = Color(0xFF54DDF5)
private val Muted = Color(0xFF8495A5)

data class AppItem(
    val name: String,
    val category: String,
    val description: String,
    val version: String,
    val size: String
)

private val demoApps = listOf(
    AppItem(
        "APK Tool",
        "Utilities",
        "A collection of useful Android utilities.",
        "1.0.0",
        "12 MB"
    ),
    AppItem(
        "File Manager",
        "Productivity",
        "Manage files and folders on your device.",
        "2.1.0",
        "18 MB"
    ),
    AppItem(
        "System Monitor",
        "Utilities",
        "View device information and system activity.",
        "1.4.0",
        "9 MB"
    ),
    AppItem(
        "Gaming Hub",
        "Gaming",
        "A collection of gaming-related tools.",
        "1.2.0",
        "24 MB"
    )
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            APKRONApp()
        }
    }
}

@Composable
fun APKRONApp() {
    var activated by remember { mutableStateOf(false) }
    var license by remember { mutableStateOf("") }
    var selectedApp by remember { mutableStateOf<AppItem?>(null) }
    var search by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("All") }

    MaterialTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Background
        ) {
            when {
                !activated -> {
                    ActivationScreen(
                        license = license,
                        onLicenseChange = { license = it },
                        onActivate = {
                            // DEMO ONLY: temporary local access.
                            if (license.isNotBlank()) {
                                activated = true
                            }
                        }
                    )
                }

                selectedApp != null -> {
                    AppDetailsScreen(
                        app = selectedApp!!,
                        onBack = { selectedApp = null }
                    )
                }

                else -> {
                    CatalogScreen(
                        search = search,
                        onSearchChange = { search = it },
                        category = category,
                        onCategoryChange = { category = it },
                        onAppClick = { selectedApp = it }
                    )
                }
            }
        }
    }
}

@Composable
fun ActivationScreen(
    license: String,
    onLicenseChange: (String) -> Unit,
    onActivate: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("A", color = Cyan, fontSize = 58.sp, fontWeight = FontWeight.Black)
        Text(
            "APKRON",
            color = Color.White,
            fontSize = 34.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 5.sp
        )
        Text(
            "ONE LICENSE. EVERY APP.",
            color = Cyan,
            fontSize = 11.sp,
            letterSpacing = 2.sp
        )

        Spacer(Modifier.height(45.dp))

        Text(
            "Welcome to APKRON",
            color = Color.White,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(10.dp))

        Text(
            "Enter your license to unlock the application library.",
            color = Muted,
            fontSize = 14.sp
        )

        Spacer(Modifier.height(25.dp))

        OutlinedTextField(
            value = license,
            onValueChange = {
                onLicenseChange(it.uppercase())
            },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("AKR-XXXX-XXXX-XXXX") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                keyboardType = KeyboardType.Ascii
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Cyan,
                unfocusedBorderColor = Color(0xFF344451),
                cursorColor = Cyan
            )
        )

        Spacer(Modifier.height(18.dp))

        Button(
            onClick = onActivate,
            enabled = license.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Cyan,
                contentColor = Background
            )
        ) {
            Text("ACTIVATE LICENSE", fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(25.dp))

        Text(
            "DEMO MODE · LICENSE SERVER NOT CONNECTED",
            color = Muted,
            fontSize = 9.sp
        )
    }
}

@Composable
fun CatalogScreen(
    search: String,
    onSearchChange: (String) -> Unit,
    category: String,
    onCategoryChange: (String) -> Unit,
    onAppClick: (AppItem) -> Unit
) {
    val categories = listOf("All", "Utilities", "Gaming", "Productivity")

    val filteredApps = demoApps.filter {
        (category == "All" || it.category == category) &&
                (it.name.contains(search, ignoreCase = true) ||
                        it.description.contains(search, ignoreCase = true))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(32.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    "APKRON",
                    color = Color.White,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 3.sp
                )
                Text("APPLICATION LIBRARY", color = Cyan, fontSize = 9.sp)
            }

            Text("PREMIUM", color = Cyan, fontSize = 11.sp)
        }

        Spacer(Modifier.height(28.dp))

        Text(
            "Discover apps.",
            color = Color.White,
            fontSize = 27.sp,
            fontWeight = FontWeight.Bold
        )

        Text(
            "Your applications, all in one place.",
            color = Muted,
            fontSize = 13.sp
        )

        Spacer(Modifier.height(20.dp))

        OutlinedTextField(
            value = search,
            onValueChange = onSearchChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search applications...") },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Cyan,
                unfocusedBorderColor = Color(0xFF344451),
                cursorColor = Cyan
            )
        )

        Spacer(Modifier.height(16.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            categories.forEach { item ->
                FilterChip(
                    selected = category == item,
                    onClick = { onCategoryChange(item) },
                    label = { Text(item) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Cyan,
                        selectedLabelColor = Background,
                        labelColor = Muted
                    )
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        Text(
            "${filteredApps.size} APPLICATIONS",
            color = Cyan,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(10.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 25.dp)
        ) {
            items(filteredApps) { app ->
                AppCard(app = app, onClick = { onAppClick(app) })
            }
        }
    }
}

@Composable
fun AppCard(
    app: AppItem,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        shape = RoundedCornerShape(17.dp),
        colors = CardDefaults.cardColors(
            containerColor = SurfaceDark
        )
    ) {
        Row(
            modifier = Modifier.padding(17.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(55.dp)
                    .background(Color(0xFF1D3441), RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    app.name.take(1),
                    color = Cyan,
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.width(15.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    app.name,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(app.category, color = Cyan, fontSize = 11.sp)
                Spacer(Modifier.height(5.dp))
                Text(
                    app.description,
                    color = Muted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
            }

            Text("›", color = Cyan, fontSize = 27.sp)
        }
    }
}

@Composable
fun AppDetailsScreen(
    app: AppItem,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
    ) {
        Text(
            "‹  BACK",
            color = Cyan,
            fontSize = 14.sp,
            modifier = Modifier.clickable { onBack() }
        )

        Spacer(Modifier.height(45.dp))

        Box(
            modifier = Modifier
                .size(90.dp)
                .background(Color(0xFF1D3441), RoundedCornerShape(22.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                app.name.take(1),
                color = Cyan,
                fontSize = 42.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(Modifier.height(25.dp))

        Text(
            app.name,
            color = Color.White,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold
        )

        Text(app.category, color = Cyan, fontSize = 13.sp)

        Spacer(Modifier.height(25.dp))

        Text(
            app.description,
            color = Muted,
            fontSize = 15.sp,
            lineHeight = 23.sp
        )

        Spacer(Modifier.height(30.dp))

        DetailRow("VERSION", app.version)
        DetailRow("FILE SIZE", app.size)
        DetailRow("PLATFORM", "Android")

        Spacer(Modifier.height(30.dp))

        Text(
            "DOWNLOADS WILL BE AVAILABLE AFTER SERVER INTEGRATION.",
            color = Muted,
            fontSize = 10.sp,
            lineHeight = 16.sp
        )
    }
}

@Composable
fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = Muted, fontSize = 12.sp)
        Text(value, color = Color.White, fontSize = 13.sp)
    }
    HorizontalDivider(color = Color(0xFF263440))
}
