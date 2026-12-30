package com.nearmount.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import com.nearmount.ui.LocalizedText as Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nearmount.R
import com.nearmount.APP_FULL_NAME
import com.nearmount.REPOSITORY_URL
import com.nearmount.WINDOWS_DOWNLOAD_URL
import com.nearmount.appVersionName
import com.nearmount.language.AppLang
import com.nearmount.language.AppLanguage
import com.nearmount.language.Keys

data class ThirdPartyLibrary(
    val name: String,
    val purpose: String,
    val license: String,
    val url: String,
)

val ABOUT_LIBRARIES = listOf(
    ThirdPartyLibrary(
        "AndroidX & Jetpack Compose",
        "Arayüz, Material 3 ve yaşam döngüsü",
        "Apache-2.0",
        "https://github.com/androidx/androidx",
    ),
    ThirdPartyLibrary(
        "Kotlin",
        "Dil ve standart kütüphane",
        "Apache-2.0",
        "https://github.com/JetBrains/kotlin",
    ),
    ThirdPartyLibrary(
        "ZXing Core",
        "QR kod çözme",
        "Apache-2.0",
        "https://github.com/zxing/zxing",
    ),
    ThirdPartyLibrary(
        "ZXing Android Embedded",
        "QR tarama ekranı",
        "Apache-2.0",
        "https://github.com/journeyapps/zxing-android-embedded",
    ),
    ThirdPartyLibrary(
        "Tokio",
        "Asenkron ağ çalışma zamanı",
        "MIT",
        "https://github.com/tokio-rs/tokio",
    ),
    ThirdPartyLibrary(
        "Quinn",
        "QUIC aktarım katmanı",
        "MIT OR Apache-2.0",
        "https://github.com/quinn-rs/quinn",
    ),
    ThirdPartyLibrary(
        "rustls",
        "TLS 1.3",
        "Apache-2.0 OR ISC OR MIT",
        "https://github.com/rustls/rustls",
    ),
    ThirdPartyLibrary(
        "if-addrs",
        "Yerel ağ arayüzü adresleri",
        "MIT OR BSD-3-Clause",
        "https://github.com/messense/if-addrs",
    ),
    ThirdPartyLibrary(
        "ed25519-dalek",
        "İmzalı cihaz kimliği",
        "BSD-3-Clause",
        "https://github.com/dalek-cryptography/curve25519-dalek/tree/main/ed25519-dalek",
    ),
    ThirdPartyLibrary(
        "AES-GCM",
        "Uçtan uca şifreli kanal",
        "Apache-2.0 OR MIT",
        "https://github.com/RustCrypto/AEADs",
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    onBack: () -> Unit,
    checking: Boolean,
    skipStartupCheck: Boolean,
    onCheckUpdates: () -> Unit,
    onSkipStartupChange: (Boolean) -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val version = remember { appVersionName(context) }
    val uriHandler = LocalUriHandler.current
    var showLanguageDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Hakkında", style = MaterialTheme.typography.titleLarge)
                        Text(
                            APP_FULL_NAME,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = AppLanguage.tr("Geri"),
                        )
                    }
                },
                actions = {},
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(R.mipmap.ic_launcher),
                            contentDescription = APP_FULL_NAME,
                            modifier = Modifier.size(56.dp),
                        )
                        Spacer(Modifier.size(16.dp))
                        Column {
                            Text(
                                APP_FULL_NAME,
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Text(
                                AppLanguage.tr(Keys.K104_SURUM, version),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Text(
                        "Cihazlar arası sürücü erişimi.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Aynı ağdaki diğer cihazların bu cihazdaki depolamaya sürücü olarak erişmesini sağlar.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { uriHandler.openUri(REPOSITORY_URL) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_link),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            "github.com/NearMount/nearmount-android",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { uriHandler.openUri(WINDOWS_DOWNLOAD_URL) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_download),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Column {
                            Text(
                                "Windows uygulamasını indir",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                "github.com/NearMount/nearmount-windows/releases",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showLanguageDialog = true },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Dil",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (AppLanguage.current == AppLang.EN) "English" else "Türkçe",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            UpdateCard(
                checking = checking,
                skipStartupCheck = skipStartupCheck,
                onCheckUpdates = onCheckUpdates,
                onSkipStartupChange = onSkipStartupChange,
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Üçüncü taraf bileşenler",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    "Kaynak kod deposunu açmak için bileşene dokunun.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            ABOUT_LIBRARIES.forEach { library ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { uriHandler.openUri(library.url) },
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                library.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                library.license,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            library.purpose,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            library.url.removePrefix("https://"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            Text(
                "Compose, Kotlin ve Rust çekirdeğiyle cihaz üzerinde yerel olarak çalışır.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = { Text("Dil", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column {
                    listOf(AppLang.EN to "English", AppLang.TR to "Türkçe").forEach { (lang, label) ->
                        val selected = AppLanguage.current == lang
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    AppLanguage.set(context, lang)
                                    showLanguageDialog = false
                                    (context as? android.app.Activity)?.recreate()
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected, onClick = {
                                AppLanguage.set(context, lang)
                                showLanguageDialog = false
                                (context as? android.app.Activity)?.recreate()
                            })
                            Spacer(Modifier.size(8.dp))
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) {
                    Text("Vazgeç")
                }
            },
        )
    }
}

@Composable
private fun UpdateCard(
    checking: Boolean,
    skipStartupCheck: Boolean,
    onCheckUpdates: () -> Unit,
    onSkipStartupChange: (Boolean) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_refresh),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Güncellemeler", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (checking) "Denetleniyor…" else "Güncellemeleri GitHub üzerinden denetleyin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(onClick = onCheckUpdates, enabled = !checking) {
                    Text(if (checking) "Bekleyin…" else "Denetle")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = skipStartupCheck,
                    onCheckedChange = onSkipStartupChange,
                )
                Spacer(Modifier.size(4.dp))
                Text(
                    "Açılışta güncellemeleri denetle",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
