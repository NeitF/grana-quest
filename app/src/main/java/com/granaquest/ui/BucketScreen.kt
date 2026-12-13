package com.granaquest.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.granaquest.ai.ClaudeAdvisor
import com.granaquest.data.AppData
import com.granaquest.data.Categories
import com.granaquest.data.Repository
import com.granaquest.logic.BucketEntry
import com.granaquest.logic.Budget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Análises em andamento: continuam mesmo se você sair da tela. Chave = "mês|pote". */
object AnalysisJobs {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val running = mutableStateMapOf<String, Boolean>()
    val errors = mutableStateMapOf<String, String>()

    fun start(context: Context, repo: Repository, month: String, bucketId: String) {
        val k = "$month|$bucketId"
        if (running[k] == true) return
        val key = ClaudeAdvisor.getKey(context) ?: return
        val d = repo.data.value
        val prompt = ClaudeAdvisor.buildPrompt(d, month, bucketId)
        val used = Budget.summary(d, month).buckets.firstOrNull { it.bucket.id == bucketId }?.used ?: 0.0
        running[k] = true
        errors.remove(k)
        scope.launch {
            try {
                val text = ClaudeAdvisor.analyze(key, prompt)
                repo.update { ClaudeAdvisor.store(it, month, bucketId, text, used) }
            } catch (e: ClaudeAdvisor.AdvisorError) {
                errors[k] = e.message ?: "Erro"
            } catch (e: Exception) {
                errors[k] = "Erro inesperado: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                running.remove(k)
            }
        }
    }
}

@Composable
fun BucketScreen(data: AppData, repo: Repository, bucketId: String, initialMonth: String, onBack: () -> Unit) {
    BackHandler { onBack() }
    var month by rememberSaveable { mutableStateOf(initialMonth) }
    var byValue by rememberSaveable { mutableStateOf(false) }
    val s = remember(data, month) { Budget.summary(data, month) }
    val bs = s.buckets.firstOrNull { it.bucket.id == bucketId }
    if (bs == null) {
        // O pote sumiu (ex.: você trocou de estratégia).
        androidx.compose.runtime.LaunchedEffect(Unit) { onBack() }
        return
    }
    val entries = remember(data, month, bucketId) { Budget.bucketEntries(data, month, bucketId) }
    val txns = entries.filter { it.txn != null }
        .let { l -> if (byValue) l.sortedByDescending { it.amount } else l.sortedByDescending { it.date } }
    val fixed = entries.filter { it.fixed != null }.sortedByDescending { it.amount }
    val byCat = entries.groupBy { it.categoryId }.mapValues { (_, v) -> v.sumOf { it.amount } }
        .entries.sortedByDescending { it.value }
    val thisMonth = Budget.monthOf(LocalDate.now())

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Início") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { month = Budget.ym(month).minusMonths(1).toString() }) { Text("‹", fontSize = 22.sp) }
            Text(monthLabel(month), fontWeight = FontWeight.SemiBold)
            TextButton(
                onClick = { month = Budget.ym(month).plusMonths(1).toString() },
                enabled = month < thisMonth,
            ) { Text("›", fontSize = 22.sp) }
        }

        // Resumo do pote
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(bs.bucket.emoji, fontSize = 28.sp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Title("${bs.bucket.name} · ${bs.bucket.percent}%")
                    Muted("${entries.size} ${if (entries.size == 1) "item" else "itens"} em ${monthLabel(month).lowercase(PtBr)}")
                }
                if (bs.over) Pill("ESTOUROU", Bad)
            }
            Gap(10)
            Bar(bs.ratio.toFloat(), if (bs.over) Bad else if (bs.bucket.isFuture) Gold else MaterialTheme.colorScheme.primary)
            Gap(6)
            KeyValue(if (bs.bucket.isFuture) "Guardado" else "Usado", money(bs.used))
            KeyValue(if (bs.bucket.isFuture) "Meta" else "Limite", money(bs.limit))
            if (!bs.bucket.isFuture) {
                KeyValue(
                    if (bs.remaining >= 0) "Sobra" else "Acima do limite",
                    money(kotlin.math.abs(bs.remaining)),
                    if (bs.remaining >= 0) Good else Bad,
                )
            }
        }

        // Por categoria
        if (byCat.isNotEmpty()) {
            SectionCard {
                Title("Por categoria")
                Gap(8)
                val max = byCat.maxOf { it.value }.coerceAtLeast(0.01)
                byCat.forEach { (catId, v) ->
                    val c = Categories.byId(catId)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${c.emoji} ${c.name}", Modifier.weight(1f))
                        val pct = if (bs.used > 0) " · ${(v / bs.used * 100).toInt()}%" else ""
                        Text(money(v) + pct, fontWeight = FontWeight.SemiBold)
                    }
                    Gap(4)
                    Bar((v / max).toFloat(), MaterialTheme.colorScheme.tertiary, height = 6)
                    Gap(8)
                }
            }
        }

        if (!bs.bucket.isFuture) AnalysisCard(data, repo, month, bucketId, bs.used, entries.isEmpty())

        // Fixos
        if (fixed.isNotEmpty()) {
            SectionCard {
                Title("📌 Fixos (${money(fixed.sumOf { it.amount })})")
                Gap(4)
                fixed.forEach { EntryRow(it) }
            }
        }

        // Lançamentos
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Title("💳 Lançamentos (${money(txns.sumOf { it.amount })})", Modifier.weight(1f))
            }
            Gap(4)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !byValue, onClick = { byValue = false }, label = { Text("Mais recentes") })
                FilterChip(selected = byValue, onClick = { byValue = true }, label = { Text("Maiores") })
            }
            Gap(4)
            if (txns.isEmpty()) Muted("Nenhum lançamento variável neste mês.")
            txns.forEachIndexed { i, e ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                EntryRow(e)
            }
        }
        Gap(8)
    }
}

private val shortDay = DateTimeFormatter.ofPattern("d MMM", PtBr)

@Composable
private fun EntryRow(e: BucketEntry) {
    val c = Categories.byId(e.categoryId)
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(c.emoji, fontSize = 20.sp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(e.label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            val sub = when {
                e.fixed != null -> if (e.paid) "Pago · dia ${e.fixed.dueDay}" else "A pagar · vence dia ${e.fixed.dueDay}"
                else -> (e.date?.let { Budget.dateOf(it).format(shortDay) } ?: "") + " · ${c.name}" +
                    if (e.txn?.needsReview == true) " · para conferir" else ""
            }
            Muted(sub)
        }
        Text(
            if (e.amount < 0) "−${money(-e.amount)}" else money(e.amount),
            fontWeight = FontWeight.SemiBold,
            color = when {
                e.amount < 0 -> Good
                e.fixed != null && !e.paid -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

private val stampFmt = DateTimeFormatter.ofPattern("d 'de' MMM 'às' HH:mm", PtBr)

@Composable
private fun AnalysisCard(data: AppData, repo: Repository, month: String, bucketId: String, used: Double, empty: Boolean) {
    val context = LocalContext.current
    val k = "$month|$bucketId"
    var hasKey by remember { mutableStateOf(ClaudeAdvisor.getKey(context) != null) }
    val running = AnalysisJobs.running[k] == true
    val error = AnalysisJobs.errors[k]
    val last = data.analyses.lastOrNull { it.month == month && it.bucketId == bucketId }

    SectionCard(container = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Title("✨ Análise com Claude")
        Gap(4)
        when {
            !hasKey -> {
                Muted("Para analisar, cole uma chave da API da Anthropic. Ela fica guardada só neste celular.")
                Gap(8)
                ClaudeKeyEditor(onSaved = { hasKey = true })
            }
            running -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("O Claude está analisando…")
                        Muted("Pode levar 1 a 2 minutos. Pode sair desta tela; o resultado fica salvo aqui.")
                    }
                }
            }
            else -> {
                if (last == null) {
                    Muted(
                        "O Claude (Sonnet 5.5, esforço alto) olha os lançamentos deste pote, mostra onde está o dinheiro " +
                            "e sugere onde dá para economizar.",
                    )
                    Gap(4)
                    Muted("Vão para a Anthropic: a renda, os totais dos potes e os lançamentos deste pote (data, nome, categoria e valor).")
                }
                if (error != null) {
                    Gap(6)
                    Text(error, color = Bad, style = MaterialTheme.typography.bodyMedium)
                }
                Gap(8)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { AnalysisJobs.start(context, repo, month, bucketId) }, enabled = !empty) {
                        Text(if (last == null) "Analisar ${monthLabel(month).substringBefore(" ").lowercase(PtBr)}" else "Analisar de novo")
                    }
                    if (empty) {
                        Spacer(Modifier.width(8.dp))
                        Muted("Nada para analisar neste mês.")
                    }
                }
            }
        }
        if (last != null) {
            Gap(12)
            HorizontalDivider()
            Gap(8)
            Muted("Análise de " + java.time.Instant.ofEpochMilli(last.createdAt).atZone(Budget.zone).format(stampFmt))
            if (kotlin.math.abs(last.usedAtTime - used) > 0.01) {
                Muted("O pote mudou desde então (${money(last.usedAtTime)} → ${money(used)}).")
            }
            Gap(8)
            MarkdownText(last.text)
        }
    }
}

/** Campo para colar a chave da API (usado aqui e em Ajustes). */
@Composable
fun ClaudeKeyEditor(onSaved: () -> Unit) {
    val context = LocalContext.current
    var key by remember { mutableStateOf("") }
    OutlinedTextField(
        value = key,
        onValueChange = { key = it.trim() },
        label = { Text("Chave da API (sk-ant-…)") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        isError = key.isNotEmpty() && !key.startsWith("sk-ant-"),
        modifier = Modifier.fillMaxWidth(),
    )
    Gap(8)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { ClaudeAdvisor.setKey(context, key); key = ""; onSaved() }, enabled = key.startsWith("sk-ant-")) {
            Text("Salvar chave")
        }
        OutlinedButton(onClick = {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://platform.claude.com/keys/api-keys")))
        }) { Text("Criar chave") }
    }
}

/** Mostra o markdown simples que o Claude devolve: ## títulos, listas com "- " e **negrito**. */
@Composable
fun MarkdownText(text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        text.lines().forEach { raw ->
            val line = raw.trimEnd()
            val t = line.trimStart()
            when {
                t.isEmpty() -> Gap(2)
                t.startsWith("#") -> {
                    Gap(4)
                    Text(inline(t.trimStart('#').trim()), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Gold)
                }
                t.startsWith("- ") || t.startsWith("* ") || t.startsWith("• ") -> Row {
                    val indent = (line.length - t.length).coerceAtMost(8)
                    Spacer(Modifier.width((indent * 4).dp))
                    Text("•  ")
                    Text(inline(t.drop(2)), style = MaterialTheme.typography.bodyMedium)
                }
                else -> Text(inline(t), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun inline(s: String): AnnotatedString = buildAnnotatedString {
    var bold = false
    s.split("**").forEachIndexed { i, part ->
        if (i > 0) bold = !bold
        if (bold) pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
        append(part)
        if (bold) pop()
    }
}
