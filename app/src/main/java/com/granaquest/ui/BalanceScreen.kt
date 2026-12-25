package com.granaquest.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.granaquest.data.AppData
import com.granaquest.data.BalanceItem
import com.granaquest.data.BalanceKind
import com.granaquest.data.Repository
import com.granaquest.data.Snapshot
import com.granaquest.data.newId
import com.granaquest.logic.Balance
import com.granaquest.logic.Budget
import com.granaquest.logic.DraftItem
import com.granaquest.logic.Health
import com.granaquest.logic.Healths
import com.granaquest.logic.MonthRecord
import com.granaquest.logic.MonthSummary
import com.granaquest.logic.NetChange
import com.granaquest.logic.Trend
import com.granaquest.logic.deleteSnapshot
import com.granaquest.logic.saveSnapshot
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private fun monthName(m: String) = monthLabel(m).substringBefore(" ").lowercase(PtBr)
private fun monthShort(m: String) = Budget.ym(m).format(DateTimeFormatter.ofPattern("MMM", PtBr)).trimEnd('.')
private fun signedMoney(v: Double) = (if (v > 0) "+" else if (v < 0) "−" else "") + money(abs(v))
private fun percentOf(part: Double, whole: Double) = if (whole > 0) (part / whole * 100).roundToInt() else 0

@Composable
private fun TrendPill(t: Trend) = when (t) {
    Trend.UP -> Pill("▲ AVANÇOU", Good)
    Trend.FLAT -> Pill("= ESTÁVEL", Warn)
    Trend.DOWN -> Pill("▼ RECUOU", Bad)
}

private fun changeText(c: NetChange): String =
    signedMoney(c.amount) + (c.percent?.let { " (" + "%+.1f%%".format(PtBr, it) + ")" } ?: "") + " desde ${monthName(c.since)}"

/** Cartão do Início: último patrimônio, se subiu ou caiu, e lembrete quando falta o snapshot. */
@Composable
fun BalanceCard(data: AppData, today: LocalDate, onClick: () -> Unit) {
    val last = data.snapshots.maxByOrNull { it.month }
    val due = Balance.due(data, today)
    SectionCard(Modifier.clickable { onClick() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Title("📊 Balanço patrimonial", Modifier.weight(1f))
            last?.let { Balance.change(data, it.month) }?.let { TrendPill(it.trend) }
        }
        if (last == null) {
            Muted("Tire uma foto por mês do que você tem e do que deve, e veja se está avançando.")
        } else {
            Gap(4)
            Text(money(last.net), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Muted(Balance.change(data, last.month)?.let(::changeText) ?: "patrimônio líquido em ${monthName(last.month)}")
        }
        if (due != null) {
            Gap(6)
            Text("📸 Hora do snapshot de ${monthName(due)}", color = Gold, fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.bodyMedium)
        }
        Gap(6)
        Muted("Toque para ver mês a mês ›")
    }
}

@Composable
fun BalanceScreen(data: AppData, repo: Repository, today: LocalDate, initialMonth: String, onBack: () -> Unit) {
    val history = remember(data, today) { Balance.history(data, today) }
    var month by rememberSaveable { mutableStateOf(initialMonth) }
    val health = remember(data, today) { history.associate { it.month to Healths.of(data, it.month, today) } }
    var editing by rememberSaveable { mutableStateOf(false) }

    if (editing) {
        SnapshotEditor(data, month, onCancel = { editing = false },
            onSave = { items -> repo.update { it.saveSnapshot(month, items, System.currentTimeMillis()) }; editing = false },
            onDelete = { repo.update { it.deleteSnapshot(month) }; editing = false })
        return
    }
    BackHandler { onBack() }

    val i = history.indexOfFirst { it.month == month }.let { if (it >= 0) it else history.lastIndex }
    val rec = history[i]

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Início") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { month = history[i - 1].month }, enabled = i > 0) { Text("‹", fontSize = 22.sp) }
            Text(monthLabel(rec.month), fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { month = history[i + 1].month }, enabled = i < history.lastIndex) { Text("›", fontSize = 22.sp) }
        }

        NetCard(rec, onEdit = { editing = true })
        if (data.snapshots.size >= 2) NetChart(history, rec.month) { month = it }
        rec.snapshot?.let { SheetCard(it, Balance.previous(data, rec.month)) }
        rec.flow?.let { f ->
            HealthCard(health[rec.month], rec.month, rec.closed, detailed = true)
            FlowCard(f, history.getOrNull(i - 1)?.flow, rec.closed, firstMonth = Budget.monthOf(data.settings.startedAt) == rec.month)
        }
        HistoryCard(history, health, rec.month) { month = it }
        Gap(8)
    }
}

@Composable
private fun NetCard(rec: MonthRecord, onEdit: () -> Unit) {
    val s = rec.snapshot
    SectionCard(container = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Patrimônio líquido", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            rec.change?.let { TrendPill(it.trend) }
        }
        if (s == null) {
            Title("Sem snapshot de ${monthName(rec.month)}")
            Muted("É a foto do que você tem menos o que você deve. Leva um minuto: o app já preenche o que sabe.")
            Gap(8)
            Button(onClick = onEdit) { Text("📸 Tirar snapshot de ${monthName(rec.month)}") }
        } else {
            Text(money(s.net), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            val c = rec.change
            if (c != null) {
                Text(changeText(c), fontWeight = FontWeight.SemiBold)
            } else {
                Muted("Este é o seu ponto de partida. No próximo snapshot o app mostra se você avançou.")
            }
            Gap(4)
            Muted("Foto de ${Budget.dateOf(s.takenAt).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))}. Para comparar bem, tire sempre na mesma época do mês.")
            Gap(8)
            OutlinedButton(onClick = onEdit) { Text("Atualizar snapshot") }
        }
    }
}

/** Colunas do patrimônio líquido, até 12 meses, a partir do primeiro snapshot. */
@Composable
private fun NetChart(history: List<MonthRecord>, selected: String, onSelect: (String) -> Unit) {
    val shown = history.dropWhile { it.snapshot == null }.takeLast(12)
    val values = shown.mapNotNull { it.snapshot?.net }
    if (values.isEmpty()) return
    val top = max(0.0, values.max())
    val bottom = max(0.0, -values.min())
    val range = (top + bottom).takeIf { it > 0 } ?: return
    val total = 120.0
    val up = (total * top / range).dp
    val down = (total * bottom / range).dp
    SectionCard {
        Title("Evolução do patrimônio")
        Muted("Toque num mês para abrir")
        Gap(12)
        Row(Modifier.fillMaxWidth()) {
            shown.forEach { r ->
                val v = r.snapshot?.net
                val on = r.month == selected
                val color = if (on) Slice.Essencial else Slice.Essencial.copy(alpha = 0.5f)
                Column(
                    Modifier.weight(1f).clickable { onSelect(r.month) }.semantics(mergeDescendants = true) {
                        contentDescription = monthLabel(r.month) + ": " + (v?.let(::money) ?: "sem snapshot")
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth().height(up), contentAlignment = Alignment.BottomCenter) {
                        if (v != null && v > 0) NetColumn((total * v / range), color, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outline))
                    Box(Modifier.fillMaxWidth().height(down), contentAlignment = Alignment.TopCenter) {
                        if (v != null && v < 0) NetColumn((total * -v / range), color, RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp))
                    }
                    Gap(4)
                    Text(
                        monthShort(r.month), fontSize = 10.sp, maxLines = 1,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                        color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (shown.any { it.snapshot == null }) {
            Gap(6)
            Muted("Mês sem coluna = sem snapshot.")
        }
    }
}

@Composable
private fun NetColumn(heightDp: Double, color: Color, shape: RoundedCornerShape) {
    Box(Modifier.padding(horizontal = 2.dp).widthIn(max = 24.dp).fillMaxWidth().height(heightDp.coerceAtLeast(2.0).dp).clip(shape).background(color))
}

@Composable
private fun SheetCard(s: Snapshot, prev: Snapshot?) {
    @Composable
    fun side(title: String, total: Double, prevTotal: Double?, debt: Boolean) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Title(title, Modifier.weight(1f))
            Amount(total, prevTotal, debt, bold = true)
        }
        Gap(4)
        val items = s.items.filter { it.kind.debt == debt }.sortedByDescending { it.value }
        if (items.isEmpty()) Muted(if (debt) "Nenhuma dívida registrada." else "Nada registrado.")
        items.forEach { item ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(item.kind.emoji)
                Spacer(Modifier.width(8.dp))
                Text(item.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Amount(item.value, prev?.let { p -> p.items.firstOrNull { it.id == item.id }?.value ?: 0.0 }, debt)
            }
        }
        // Linha que existia no mês anterior e sumiu (ex.: dívida quitada).
        prev?.items?.filter { p -> p.kind.debt == debt && p.value > 0 && s.items.none { it.id == p.id } }?.forEach { p ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(p.kind.emoji)
                Spacer(Modifier.width(8.dp))
                Text("${p.name} (saiu)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Amount(0.0, p.value, debt)
            }
        }
    }
    SectionCard {
        side("O que você tem", s.assets, prev?.assets, debt = false)
        Gap(8)
        HorizontalDivider()
        Gap(8)
        side("O que você deve", s.debts, prev?.debts, debt = true)
        if (prev != null) {
            Gap(6)
            Muted("As variações são em relação a ${monthName(prev.month)}.")
        }
    }
}

/** Valor com a variação embaixo. Dívida que cresce é ruim, então a cor inverte. */
@Composable
private fun Amount(v: Double, prev: Double?, debt: Boolean, bold: Boolean = false) {
    Column(horizontalAlignment = Alignment.End) {
        Text(money(v), fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold,
            style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium)
        val diff = prev?.let { v - it }
        if (diff != null && abs(diff) >= 0.005) {
            Text(signedMoney(diff), style = MaterialTheme.typography.labelSmall, color = if ((diff > 0) != debt) Good else Bad)
        }
    }
}

@Composable
private fun FlowCard(f: MonthSummary, prev: MonthSummary?, closed: Boolean, firstMonth: Boolean) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Title("Controle de ${monthName(f.month)}", Modifier.weight(1f))
            if (!closed) Pill("EM ANDAMENTO", Warn)
        }
        Muted("Calculado pelos seus lançamentos" + if (closed) "." else ", já com os fixos a pagar.")
        Gap(8)
        KeyValue("Renda", money(f.income))
        KeyValue("Gastos", "${money(f.spendUsed)} · ${percentOf(f.spendUsed, f.income)}%")
        KeyValue("Guardado", "${money(f.futureDone)} · ${percentOf(f.futureDone, f.income)}%")
        KeyValue(if (f.leftover >= 0) "Sobra" else "Falta", money(abs(f.leftover)), if (f.leftover >= 0) Good else Bad)
        val over = f.spendBuckets.filter { it.over }
        KeyValue("Limites", if (over.isEmpty()) "todos respeitados" else "estourou ${over.joinToString(", ") { it.bucket.name }}",
            if (over.isEmpty()) Good else Bad)
        if (prev != null && closed) {
            Gap(6)
            val d = f.spendUsed - prev.spendUsed
            val g = f.futureDone - prev.futureDone
            val name = monthName(prev.month)
            Text(
                when {
                    abs(d) < 1 -> "Gastou o mesmo que em $name"
                    d < 0 -> "Gastou ${money(-d)} a menos que em $name"
                    else -> "Gastou ${money(d)} a mais que em $name"
                } + when {
                    abs(g) < 1 -> " e guardou o mesmo."
                    g > 0 -> " e guardou ${money(g)} a mais."
                    else -> " e guardou ${money(-g)} a menos."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (firstMonth) {
            Gap(4)
            Muted("Primeiro mês no app: pode faltar lançamento de antes da instalação.")
        }
    }
}

@Composable
private fun HistoryCard(history: List<MonthRecord>, health: Map<String, Health?>, selected: String, onSelect: (String) -> Unit) {
    SectionCard {
        Title("Mês a mês")
        Gap(4)
        history.asReversed().forEachIndexed { i, r ->
            if (i > 0) HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().clickable { onSelect(r.month) }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(monthLabel(r.month), fontWeight = if (r.month == selected) FontWeight.Bold else FontWeight.Medium)
                    health[r.month]?.let { h ->
                        Text("${h.level.emoji} ${h.level.label} · ${h.score}", style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold, color = healthColor(h.level))
                    }
                    r.flow?.takeIf { it.income > 0 }?.let { f ->
                        Muted("gastou ${percentOf(f.spendUsed, f.income)}% · guardou ${percentOf(f.futureDone, f.income)}%" +
                            if (r.closed) "" else " (em andamento)")
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    val s = r.snapshot
                    if (s == null) Muted("sem snapshot") else Text(money(s.net), fontWeight = FontWeight.SemiBold)
                    r.change?.let { c ->
                        val (mark, color) = when (c.trend) {
                            Trend.UP -> "▲" to Good
                            Trend.FLAT -> "=" to Warn
                            Trend.DOWN -> "▼" to Bad
                        }
                        Text("$mark ${signedMoney(c.amount)}", style = MaterialTheme.typography.labelMedium, color = color)
                    }
                }
            }
        }
    }
}

private data class EditRow(val item: DraftItem, val text: String)

@Composable
private fun SnapshotEditor(
    data: AppData,
    month: String,
    onCancel: () -> Unit,
    onSave: (List<BalanceItem>) -> Unit,
    onDelete: () -> Unit,
) {
    BackHandler { onCancel() }
    // Só na abertura: uma notificação que chegue agora não pode apagar o que você está digitando.
    var rows by remember(month) {
        mutableStateOf(Balance.draft(data, month, System.currentTimeMillis()).map { d ->
            EditRow(d, d.value?.let { if (it == 0.0) "0" else moneyInput(it) } ?: "")
        })
    }
    var adding by remember { mutableStateOf<Boolean?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val parsed = rows.map { it to parseMoney(it.text) }
    val missing = parsed.count { it.second == null }
    val net = parsed.sumOf { (r, v) -> (v ?: 0.0) * if (r.item.kind.debt) -1 else 1 }

    @Composable
    fun side(debt: Boolean) {
        SectionCard {
            Title(if (debt) "O que você deve" else "O que você tem")
            Muted(if (debt) "Se não deve nada numa linha, coloque 0." else (if (month < Budget.monthOf(LocalDate.now())) "Use os saldos do fim de ${monthName(month)}."
                else "Use os saldos de hoje.") + " Se não tem nada numa linha, coloque 0.")
            Gap(8)
            rows.filter { it.item.kind.debt == debt }.forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MoneyField(r.text, { t -> rows = rows.map { if (it.item.id == r.item.id) it.copy(text = t) else it } },
                        "${r.item.kind.emoji} ${r.item.name}", Modifier.weight(1f))
                    TextButton(
                        onClick = { rows = rows.filter { it.item.id != r.item.id } },
                        modifier = Modifier.semantics { contentDescription = "Remover ${r.item.name}" },
                    ) { Text("✕") }
                }
                val notes = listOfNotNull(r.item.previous?.let { "No snapshot anterior: ${money(it)}." }, r.item.hint)
                if (notes.isNotEmpty()) Muted(notes.joinToString(" "), Modifier.padding(start = 4.dp, top = 2.dp))
                Gap(8)
            }
            OutlinedButton(onClick = { adding = debt }) { Text(if (debt) "+ Adicionar dívida" else "+ Adicionar bem ou conta") }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("📸 Snapshot de ${monthLabel(month)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        side(debt = false)
        side(debt = true)
        SectionCard(container = MaterialTheme.colorScheme.surfaceContainerHigh) {
            KeyValue("Patrimônio líquido", money(net))
            if (missing > 0) Muted(if (missing == 1) "Falta preencher 1 valor." else "Faltam preencher $missing valores.")
            Gap(8)
            Button(enabled = missing == 0 && rows.isNotEmpty(), modifier = Modifier.fillMaxWidth(), onClick = {
                onSave(parsed.map { (r, v) -> BalanceItem(r.item.id, r.item.name, r.item.kind, v!!) })
            }) { Text("Salvar snapshot") }
            TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancelar") }
            if (Balance.of(data, month) != null) {
                TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Excluir este snapshot", color = Bad, textAlign = TextAlign.Center)
                }
            }
        }
        Gap(8)
    }

    adding?.let { debt ->
        AddItemDialog(debt, onDismiss = { adding = null }) { name, kind ->
            rows = rows + EditRow(DraftItem(newId(), name, kind, null), "")
            adding = null
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Excluir o snapshot de ${monthName(month)}?") },
            text = { Text("Os valores deste mês serão apagados. Seus lançamentos não mudam.") },
            confirmButton = { Button(onClick = { confirmDelete = false; onDelete() }) { Text("Excluir") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun AddItemDialog(debt: Boolean, onDismiss: () -> Unit, onAdd: (String, BalanceKind) -> Unit) {
    val kinds = BalanceKind.entries.filter { it.debt == debt }
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(if (debt) BalanceKind.EMPRESTIMO else BalanceKind.BEM) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (debt) "Nova dívida" else "Novo bem ou conta") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text(if (debt) "Nome (ex.: Financiamento)" else "Nome (ex.: Carro)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Gap(8)
                FlowRowCompat {
                    kinds.forEach { k ->
                        androidx.compose.material3.FilterChip(selected = k == kind, onClick = { kind = k }, label = { Text("${k.emoji} ${k.label}") })
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onAdd(name.trim().ifBlank { kind.label }, kind) }) { Text("Adicionar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
