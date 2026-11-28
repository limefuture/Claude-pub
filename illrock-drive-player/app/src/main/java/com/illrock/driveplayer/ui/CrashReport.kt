package com.illrock.driveplayer.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val INTRO = "Az app legutóbb hibával leállt. Kérlek, másold ki az alábbi hibajelentést, és küldd el a fejlesztőnek (Claude-nak)."

@Composable
private fun ReportText(text: String, modifier: Modifier = Modifier) {
    Text(
        text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp,
        modifier = modifier.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()),
    )
}

/** Shown after a crash on the next start. */
@Composable
fun CrashReportDialog(text: String, onDismiss: () -> Unit) {
    @Suppress("DEPRECATION") val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Hibajelentés") },
        text = {
            Column {
                Text(INTRO)
                Spacer(Modifier.height(12.dp))
                ReportText(text, Modifier.fillMaxWidth().heightIn(max = 320.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = { clipboard.setText(AnnotatedString(text)); copied = true }) {
                Text(if (copied) "Kimásolva ✓" else "Másolás")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Bezárás") } },
    )
}

/** Full screen variant when the app could not start at all. */
@Composable
fun CrashReportScreen(text: String, onClose: () -> Unit) {
    @Suppress("DEPRECATION") val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.systemBarsPadding().padding(20.dp)) {
            Text("Az app nem tudott elindulni", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text(INTRO)
            Spacer(Modifier.height(12.dp))
            ReportText(text, Modifier.weight(1f).fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            Row {
                Button(onClick = { clipboard.setText(AnnotatedString(text)); copied = true }) {
                    Text(if (copied) "Kimásolva ✓" else "Másolás")
                }
                Spacer(Modifier.padding(6.dp))
                OutlinedButton(onClick = onClose) { Text("Bezárás") }
            }
        }
    }
}
