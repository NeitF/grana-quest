package com.granaquest.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.granaquest.BuildConfig
import com.granaquest.ResumeTick
import com.granaquest.data.AppData
import com.granaquest.data.Repository
import com.granaquest.data.Strategies
import com.granaquest.data.importTxns
import com.granaquest.nubank.CsvImport
import com.granaquest.nubank.NubankListenerService
import com.granaquest.update.Updater
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date

@Composable
fun StrategyPicker(selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf<String?>(null) }
    val all = Strategies.presets.map { it.id to it } + ("custom" to Strategies.custom(mapOf()))
    all.forEach { (id, s) ->
        Row(
            Modifier.fillMaxWidth().clickable { onSelect(id); expanded = if (expanded == id) null else id }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.Top,
        ) {
            RadioButton(selected = selected == id, onClick = { onSelect(id); expanded = id })
            Column(Modifier.weight(1f).padding(top = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.name, fontWeight = FontWeight.Bold)
                    if (id == "turbo") { Spacer(Modifier.width(6.dp)); Pill("RECOMENDADA", Gold) }
                }
                Muted(if (id == "custom") "Você define as porcentagens" else s.tagline)
                if (expanded == id || (expanded == null && selected == id)) {
                    Gap(4)
                    Text(s.description, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(data: AppData, repo: Repository, onUpdateFound: (Updater.Release) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val st = data.settings
    val tick = ResumeTick.value
    val listening = remember(tick) { NubankListenerService.isEnabled(context) }
    var showGuide by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var checkResult by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<Updater.Release?>(null) }
    var repoText by remember { mutableStateOf(st.githubRepo.ifBlank { BuildConfig.GITHUB_REPO }) }
    var reserveText by remember { mutableStateOf(moneyInput(st.reserveInitial)) }
    var pendingImport by remember { mutableStateOf<String?>(null) }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val text = readText(context, uri) ?: return@rememberLauncherForActivityResult toast(context, "Não consegui ler o arquivo")
        val list = CsvImport.parse(text, repo.data.value.settings.merchantRules)
        if (list.isEmpty()) return@rememberLauncherForActivityResult toast(context, "Nenhum lançamento reconhecido no CSV")
        var added = 0
        val before = repo.data.value.txns.map { it.id }.toSet()
        repo.update { d -> d.importTxns(list).also { added = it.second }.first }
        val fresh = repo.data.value.txns.filter { it.id !in before }
        val fixedOk = fresh.count { it.fixedId != null && it.linkNote == null }
        val ask = fresh.count { it.linkNote != null }
        toast(context, "$added importados (${list.size - added} já existiam) · $fixedOk reconhecidos como fixos" +
            if (ask > 0) " · $ask perguntas para você em Gastos" else "")
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openOutputStream(uri)!!.use { it.write(repo.exportJson().toByteArray()) }
        }.onSuccess { toast(context, "Backup salvo") }.onFailure { toast(context, "Falha ao salvar backup") }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        pendingImport = readText(context, uri)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Estratégia
        SectionCard {
            Title("🧭 Estratégia")
            Gap(4)
            StrategyPicker(st.strategyId) { id -> repo.update { it.copy(settings = it.settings.copy(strategyId = id)) } }
            if (st.strategyId == "custom") {
                Gap(8)
                val p = st.customPercents
                listOf("essenciais" to "🏠 Essenciais", "estilo" to "🎉 Estilo de vida", "futuro" to "🚀 Futuro").forEach { (key, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f))
                        TextButton(onClick = { setPercent(repo, key, (p[key] ?: 0) - 5) }) { Text("−5") }
                        Text("${p[key] ?: 0}%", fontWeight = FontWeight.Bold)
                        TextButton(onClick = { setPercent(repo, key, (p[key] ?: 0) + 5) }) { Text("+5") }
                    }
                }
                val sum = p.values.sum()
                if (sum != 100) Text("A soma está em $sum%. Ajuste para fechar 100%.", color = Warn, style = MaterialTheme.typography.bodySmall)
            }
            Gap(4)
            TextButton(onClick = { showGuide = true }) { Text("📖 Guia: em que ordem usar os 30% de futuro") }
        }

        // Reserva
        SectionCard {
            Title("🛡️ Reserva de emergência")
            Muted("Quantos meses de gastos essenciais você quer ter guardados?")
            Gap(6)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(3, 6, 12).forEach { m ->
                    FilterChip(selected = st.emergencyMonths == m,
                        onClick = { repo.update { it.copy(settings = it.settings.copy(emergencyMonths = m)) } },
                        label = { Text("$m meses") })
                }
            }
            Gap(6)
            MoneyField(reserveText, { reserveText = it }, "Quanto você já tem guardado hoje")
            Gap(4)
            FilledTonalButton(enabled = parseMoney(reserveText.ifBlank { "0" }) != null, onClick = {
                val v = parseMoney(reserveText.ifBlank { "0" }) ?: 0.0
                repo.update { it.copy(settings = it.settings.copy(reserveInitial = v)) }
                toast(context, "Saldo inicial da reserva salvo")
            }) { Text("Salvar saldo") }
        }

        // Nubank
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Title("📡 Captura automática do Nubank", Modifier.weight(1f))
                Switch(checked = st.nubankEnabled, onCheckedChange = { on ->
                    repo.update { it.copy(settings = it.settings.copy(nubankEnabled = on)) }
                })
            }
            Text(
                if (listening) "✅ Permissão ativa: compras e Pix entram sozinhos." else "⚠️ Permissão de notificações ainda não concedida.",
                color = if (listening) Good else Warn, style = MaterialTheme.typography.bodyMedium,
            )
            Gap(6)
            Text(NUBANK_HELP, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Gap(8)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
                    Text("Acesso às notificações")
                }
                OutlinedButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                }) { Text("Info do app") }
                OutlinedButton(onClick = { showLog = true }) { Text("Diagnóstico (${data.nubankLog.size})") }
                OutlinedButton(onClick = { csvLauncher.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "*/*")) }) {
                    Text("Importar CSV")
                }
            }
            Gap(4)
            Muted("Importar CSV: no app do Nubank, exporte a fatura ou o extrato em CSV e escolha o arquivo aqui. Bom para trazer o histórico antigo.")
        }

        // Claude
        SectionCard {
            var hasKey by remember { mutableStateOf(com.granaquest.ai.ClaudeAdvisor.getKey(context) != null) }
            Title("🤖 Análise com Claude")
            Muted(
                "Na tela Início, toque num pote para ver os lançamentos e pedir uma análise ao Claude " +
                    "(${com.granaquest.ai.ClaudeAdvisor.MODEL}, esforço alto). Precisa de uma chave da API da Anthropic, " +
                    "criada no Claude Console; cada análise custa por volta de US$ 0,05 a 0,10.",
            )
            Gap(8)
            if (hasKey) {
                Text("✅ Chave salva neste celular (fica fora do backup).")
                Gap(6)
                OutlinedButton(onClick = { com.granaquest.ai.ClaudeAdvisor.clearKey(context); hasKey = false }) { Text("Remover chave") }
            } else {
                ClaudeKeyEditor(onSaved = { hasKey = true })
            }
        }

        // Atualizações
        SectionCard {
            Title("✨ Atualizações")
            Muted("Versão instalada: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            Gap(6)
            OutlinedTextField(repoText, { repoText = it.trim() }, label = { Text("Repositório no GitHub (usuário/repo)") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Gap(6)
            Button(enabled = !checking, onClick = {
                checking = true; checkResult = null; found = null
                repo.update { it.copy(settings = it.settings.copy(githubRepo = if (repoText == BuildConfig.GITHUB_REPO) "" else repoText)) }
                scope.launch {
                    try {
                        val r = Updater.fetchLatest(repoText)
                        checkResult = if (r.isNewer) "Nova versão ${r.tag} disponível!" else "Você já está na versão mais recente (${r.tag})."
                        if (r.isNewer) { found = r; onUpdateFound(r) }
                    } catch (e: Exception) {
                        checkResult = e.message ?: "Falha ao verificar"
                    } finally {
                        checking = false
                    }
                }
            }) { Text(if (checking) "Verificando…" else "Verificar agora") }
            checkResult?.let { Gap(4); Muted(it) }
            found?.let { Gap(8); UpdateCard(it) }
        }

        // Backup
        SectionCard {
            Title("💾 Backup")
            Muted("Seus dados ficam só neste celular. Atualizações mantêm tudo, mas se desinstalar o app, perde. Faça backup de vez em quando.")
            Gap(6)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { exportLauncher.launch("grana-quest-backup-${SimpleDateFormat("yyyy-MM-dd").format(Date())}.json") }) {
                    Text("Exportar")
                }
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) }) { Text("Restaurar") }
            }
        }
        Gap(8)
    }

    if (showGuide) {
        AlertDialog(
            onDismissRequest = { showGuide = false },
            title = { Text("Guia da estratégia") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(Strategies.GUIDE) } },
            confirmButton = { TextButton(onClick = { showGuide = false }) { Text("Entendi") } },
        )
    }
    if (showLog) {
        val fmt = remember { SimpleDateFormat("dd/MM HH:mm") }
        AlertDialog(
            onDismissRequest = { showLog = false },
            title = { Text("Últimas notificações do Nubank") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (data.nubankLog.isEmpty()) Muted("Nada capturado ainda. Faça uma compra ou Pix e volte aqui.")
                    data.nubankLog.forEach { e ->
                        Column {
                            Text("${fmt.format(Date(e.time))} · ${e.title}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                            Text(e.text, style = MaterialTheme.typography.bodySmall)
                            Text("→ ${e.result}", style = MaterialTheme.typography.bodySmall, color = Gold)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val text = data.nubankLog.joinToString("\n\n") { "${it.title}\n${it.text}\n→ ${it.result}" }
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("Diagnóstico Nubank", text))
                    toast(context, "Copiado")
                }) { Text("Copiar") }
            },
            dismissButton = { TextButton(onClick = { showLog = false }) { Text("Fechar") } },
        )
    }
    pendingImport?.let { text ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("Restaurar backup?") },
            text = { Text("Isso substitui TODOS os dados atuais do app pelos do arquivo.") },
            confirmButton = {
                Button(onClick = {
                    pendingImport = null
                    toast(context, if (repo.importJson(text)) "Backup restaurado" else "Arquivo de backup inválido")
                }) { Text("Restaurar") }
            },
            dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("Cancelar") } },
        )
    }
}

private const val NUBANK_HELP = """Como ativar (Redmi / HyperOS):
1. Toque em "Acesso às notificações" e ative o Grana Quest.
2. Se aparecer "configuração restrita": toque em "Info do app" › ⋮ (canto superior) › "Permitir configurações restritas", e repita o passo 1.
3. Ainda em "Info do app": Economia de bateria › "Sem restrições", e ligue "Início automático". Sem isso o HyperOS pode desligar a captura.
4. No app do Nubank, deixe as notificações de compras e Pix ligadas.

Compras no cartão, débito, Pix enviados e dinheiro guardado em caixinhas entram sozinhos. Pagamento de fatura é ignorado (as compras já foram contadas). Pix recebidos ficam esperando você confirmar."""

private fun setPercent(repo: Repository, key: String, value: Int) {
    repo.update { it.copy(settings = it.settings.copy(customPercents = it.settings.customPercents + (key to value.coerceIn(0, 100)))) }
}

private fun readText(context: Context, uri: Uri): String? =
    runCatching { context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }.getOrNull()

private fun toast(context: Context, msg: String) = Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
