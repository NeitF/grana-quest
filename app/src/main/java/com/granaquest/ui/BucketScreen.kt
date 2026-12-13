package com.granaquest.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.granaquest.ai.ClaudeAdvisor
import com.granaquest.data.AppData
import com.granaquest.data.Categories
import com.granaquest.data.Repository
import com.granaquest.logic.BucketEntry
import com.granaquest.logic.Budget
import java.time.LocalDate
import java.time.format.DateTimeFormatter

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
            MeterBar(bs.spent, bs.pending, bs.limit, if (bs.over) Bad else if (bs.bucket.isFuture) Gold else MaterialTheme.colorScheme.primary)
            Gap(6)
            KeyValue(if (bs.bucket.isFuture) "Guardado" else "Usado", money(bs.spent))
            if (bs.pending > 0.005) {
                KeyValue("Fixos a pagar", money(bs.pending))
                KeyValue(if (bs.bucket.isFuture) "Previsto guardar" else "Previsto no mês", money(bs.used))
            }
            KeyValue(if (bs.bucket.isFuture) "Meta" else "Limite", money(bs.limit))
            if (!bs.bucket.isFuture) {
                KeyValue(
                    (if (bs.remaining >= 0) "Sobra" else "Acima do limite") + if (bs.pending > 0.005) " (previsto)" else "",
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
    var sent by remember(month, bucketId) { mutableStateOf(false) }
    var info by remember(month, bucketId) { mutableStateOf<String?>(null) }
    val last = data.analyses.lastOrNull { it.month == month && it.bucketId == bucketId }

    SectionCard(container = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Title("✨ Análise com Claude")
        Gap(4)
        Muted(
            "O app monta o pedido com os lançamentos deste pote e abre o app do Claude com ele. " +
                "Usa a sua assinatura, sem custo extra.",
        )
        Gap(8)
        if (empty) {
            Muted("Nada para analisar neste mês.")
        } else {
            Button(onClick = {
                val ok = ClaudeAdvisor.sendToClaude(context, ClaudeAdvisor.fullRequest(data, month, bucketId))
                sent = true
                info = if (ok) null else "Não achei o app do Claude. O pedido foi copiado: cole numa conversa nova em claude.ai."
            }) { Text(if (last == null) "Enviar para o Claude" else "Enviar de novo") }
            Gap(6)
            OutlinedButton(onClick = {
                ClaudeAdvisor.copy(context, ClaudeAdvisor.fullRequest(data, month, bucketId))
                sent = true
                info = "Pedido copiado. Cole numa conversa nova do Claude."
            }) { Text("Só copiar o pedido") }
        }
        if (sent) {
            Gap(8)
            Muted(
                "No Claude, escolha o Sonnet 5.5 e ligue o raciocínio estendido antes de enviar. " +
                    "Quando a resposta chegar, copie o texto e toque em “Colar resposta” para guardar aqui.",
            )
        }
        info?.let { Gap(6); Text(it, style = MaterialTheme.typography.bodyMedium, color = Warn) }
        if (sent || last != null) {
            Gap(6)
            TextButton(onClick = {
                val text = ClaudeAdvisor.clipboardText(context)
                val request = ClaudeAdvisor.fullRequest(data, month, bucketId)
                info = when {
                    text == null -> "A área de transferência está vazia. Copie a resposta do Claude primeiro."
                    text == request.trim() || text.startsWith(ClaudeAdvisor.INSTRUCTIONS.take(40)) ->
                        "Isso ainda é o pedido. Copie a resposta do Claude e tente de novo."
                    else -> {
                        repo.update { ClaudeAdvisor.store(it, month, bucketId, text, used) }
                        sent = false
                        null
                    }
                }
            }) { Text("📋 Colar resposta do Claude") }
        }
        if (last != null) {
            Gap(8)
            HorizontalDivider()
            Gap(8)
            Muted("Análise guardada em " + java.time.Instant.ofEpochMilli(last.createdAt).atZone(Budget.zone).format(stampFmt))
            if (kotlin.math.abs(last.usedAtTime - used) > 0.01) {
                Muted("O pote mudou desde então (${money(last.usedAtTime)} → ${money(used)}).")
            }
            Gap(8)
            MarkdownText(last.text)
        }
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
