package com.granaquest.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.granaquest.BuildConfig
import com.granaquest.update.Updater
import kotlinx.coroutines.launch

@Composable
fun UpdateCard(release: Updater.Release) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    SectionCard(container = MaterialTheme.colorScheme.primaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("✨", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.width(10.dp))
            Title("Nova versão disponível: ${release.tag}")
        }
        Muted("Você está na ${BuildConfig.VERSION_NAME}. Seus dados são mantidos na atualização.")
        if (release.notes.isNotBlank()) {
            Gap(6)
            Text(release.notes.take(400), style = MaterialTheme.typography.bodySmall)
        }
        Gap(10)
        val p = progress
        if (p != null) {
            Bar(p, Gold)
            Muted("Baixando… ${(p * 100).toInt()}%")
        } else {
            Button(onClick = {
                error = null
                if (!Updater.canInstall(context)) {
                    Toast.makeText(context, "Permita \"instalar apps desconhecidos\" para o Grana Quest e toque de novo", Toast.LENGTH_LONG).show()
                    Updater.openInstallPermission(context)
                    return@Button
                }
                progress = 0f
                scope.launch {
                    try {
                        val apk = Updater.download(context, release) { progress = it }
                        Updater.install(context, apk)
                    } catch (e: Exception) {
                        error = e.message ?: "Falha no download"
                    } finally {
                        progress = null
                    }
                }
            }) { Text("Atualizar agora") }
        }
        error?.let { Gap(6); Text(it, color = Bad, style = MaterialTheme.typography.bodySmall) }
    }
}
