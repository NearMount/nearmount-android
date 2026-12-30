package com.nearmount

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import com.nearmount.language.AppLanguage
import com.nearmount.language.Keys
import com.nearmount.ui.LocalizedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import java.security.MessageDigest

/**
 * Approval sheet.
 * - Quick mode: both ends derive and show the same verification code from the
 *   TLS session; the user approves when the two codes match.
 * - Secure mode: the desktop generated a one-time text/QR code. The phone user
 *   enters or scans it; it unwraps the random long session key used for the
 *   encrypted channel.
 */
@Composable
fun AccessApprovalContent(
    request: PendingAccess,
    onDecision: (granted: Boolean, code: String?, trust: Boolean) -> Unit,
) {
    if (request.codeHash != null) {
        SecureAccessContent(request, onDecision)
    } else {
        QuickApprovalContent(request, onDecision)
    }
}

@Composable
private fun QuickApprovalContent(
    request: PendingAccess,
    onDecision: (granted: Boolean, code: String?, trust: Boolean) -> Unit,
) {
    // Remember the device by default so later quick/secure connections do not
    // ask for a code again; the user can still opt out per device.
    var trust by remember(request) { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Bağlantı isteği", style = MaterialTheme.typography.titleLarge)
        Text(
            AppLanguage.tr(Keys.K095_BILGISAYARI_BA_LANTI_KURMAK_ISTIYOR, request.clientName),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "Doğrulama kodunun diğer cihazda görüntülenen kodla aynı olması gerekir:",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        ) {
            Text(
                formatVerificationCode(request.verificationCode),
                style = MaterialTheme.typography.headlineMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 18.dp),
            )
        }

        Text(
            "Kodlar eşleşiyorsa onaylayın; eşleşmiyorsa reddedin.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        TrustCheckbox(checked = trust, onCheckedChange = { trust = it })

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = { onDecision(false, null, false) },
                modifier = Modifier.weight(1f),
            ) { Text("Reddet") }
            Button(
                onClick = { onDecision(true, null, trust) },
                modifier = Modifier.weight(1f),
            ) { Text("Onayla") }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SecureAccessContent(
    request: PendingAccess,
    onDecision: (granted: Boolean, code: String?, trust: Boolean) -> Unit,
) {
    var code by remember { mutableStateOf("") }
    // Remember the device by default so later quick/secure connections do not
    // ask for a code again; the user can still opt out per device.
    var trust by remember(request) { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        if (result.contents != null) {
            code = extractCode(result.contents)
            error = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Güvenli bağlantı isteği", style = MaterialTheme.typography.titleLarge)
        Text(
            AppLanguage.tr(Keys.K096_SIFRELI_BA_LANMAK_ISTIYOR, request.clientName),
            style = MaterialTheme.typography.bodyMedium,
        )

        OutlinedTextField(
            value = code,
            onValueChange = { value ->
                code = value.filter { it.isLetterOrDigit() }.uppercase().take(8)
                error = null
            },
            label = { Text("Kod") },
            placeholder = { Text("ABCD-EFGH") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                keyboardType = KeyboardType.Ascii,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        TrustCheckbox(checked = trust, onCheckedChange = { trust = it })

        OutlinedButton(
            onClick = {
                scanner.launch(
                    ScanOptions()
                        .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                        .setPrompt(AppLanguage.tr(Keys.K112_QR_KODU_OKUT))
                        .setBeepEnabled(false)
                        .setOrientationLocked(true)
                )
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(AppLanguage.tr(Keys.K113_QR_TARA))
        }

        error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = { onDecision(false, null, false) },
                modifier = Modifier.weight(1f),
            ) { Text("Reddet") }
            Button(
                onClick = {
                    val normalized = code.filter { it.isLetterOrDigit() }.uppercase()
                    when {
                        normalized.length != 8 -> error = "Kod 8 karakter olmalı."
                        request.codeHash != null &&
                            !sha256(normalized).equals(request.codeHash, ignoreCase = true) ->
                            error = AppLanguage.tr(Keys.K097_KOD_ESLESMIYOR)
                        else -> onDecision(true, normalized, trust)
                    }
                },
                modifier = Modifier.weight(1f),
            ) { Text("Doğrula ve izin ver") }
        }
        Spacer(Modifier.height(16.dp))
    }
}

private fun extractCode(raw: String): String {
    val query = Regex("[?&]code=([A-Za-z0-9-]+)").find(raw)?.groupValues?.getOrNull(1)
    return (query ?: raw).filter { it.isLetterOrDigit() }.uppercase().take(8)
}

private fun sha256(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

/** Raw 8-character code -> grouped display like `ABCD-EFGH`. */
fun formatVerificationCode(raw: String): String {
    val normalized = raw.trim().uppercase()
    return if (normalized.length == 8 && normalized.all { it.isLetterOrDigit() }) {
        "${normalized.substring(0, 4)}-${normalized.substring(4)}"
    } else {
        normalized
    }
}

@Composable
fun TrustCheckbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(
            "Bu cihaza güven",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}
