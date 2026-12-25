package com.granaquest.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.granaquest.data.AppData
import com.granaquest.data.Categories
import com.granaquest.data.Repository
import com.granaquest.data.Source
import com.granaquest.data.Txn
import com.granaquest.data.TxnType
import com.granaquest.data.confirmTxn
import com.granaquest.data.deleteTxn
import com.granaquest.data.saveTxn
import com.granaquest.data.resolveFixedLink
import com.granaquest.data.FixAction
import com.granaquest.data.FixedMatcher
import com.granaquest.data.LINK_BY_AMOUNT
import com.granaquest.data.LINK_MISMATCH
import com.granaquest.logic.Budget
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

@Composable
fun TransactionsScreen(data: AppData, repo: Repository, reviewOnly: Boolean, onFilterChange: (Boolean) -> Unit) {
    var month by rememberSaveable { mutableStateOf(Budget.monthOf(LocalDate.now())) }
    var editing by remember { mutableStateOf<Txn?>(null) }
    var creating by remember { mutableStateOf(false) }

    val list = remember(data, month, reviewOnly) {
        data.txns.filter { (Budget.monthOf(it.date) == month) && (!reviewOnly || it.needsReview) }
            .sortedByDescending { it.date }
    }
    val pendingAll = data.txns.count { it.needsReview }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { month = YearMonth.parse(month).minusMonths(1).toString() }) {
                    Icon(Icons.Filled.KeyboardArrowLeft, "Mês anterior")
                }
                Text(monthLabel(month), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                IconButton(onClick = { month = YearMonth.parse(month).plusMonths(1).toString() }) {
                    Icon(Icons.Filled.KeyboardArrowRight, "Próximo mês")
                }
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !reviewOnly, onClick = { onFilterChange(false) }, label = { Text("Todos") })
                FilterChip(selected = reviewOnly, onClick = { onFilterChange(true) },
                    label = { Text("Para conferir" + if (pendingAll > 0) " ($pendingAll)" else "") })
            }
            if (list.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (reviewOnly) "🎉" else "🪙", fontSize = 48.sp)
                    Gap(8)
                    Muted(if (reviewOnly) "Tudo conferido neste mês!" else "Nenhum lançamento neste mês. Toque em + para adicionar.")
                }
            }
            LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp)) {
                val byDay = list.groupBy { Budget.dateOf(it.date) }
                byDay.forEach { (day, txs) ->
                    item(key = "h$day") {
                        Row(Modifier.padding(top = 12.dp, bottom = 4.dp)) {
                            Text(dayLabel(day), Modifier.weight(1f), fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val spent = txs.sumOf { Budget.signed(it) }
                            if (spent > 0) Muted("-${money(spent)}")
                        }
                    }
                    items(txs, key = { it.id }) { t ->
                        TxnRow(
                            t, data,
                            onClick = { editing = t },
                            onConfirm = { repo.update { it.confirmTxn(t.id) } },
                            onResolve = { action -> repo.update { it.resolveFixedLink(t.id, action) } },
                        )
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = { creating = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
            containerColor = MaterialTheme.colorScheme.secondary,
        ) { Icon(Icons.Filled.Add, "Adicionar") }
    }

    if (creating || editing != null) {
        TxnEditor(
            initial = editing,
            data = data,
            defaultMonth = month,
            onDismiss = { creating = false; editing = null },
            onSave = { old, new, updateFixed -> repo.update { it.saveTxn(old, new, updateFixed) }; creating = false; editing = null },
            onDelete = { id -> repo.update { it.deleteTxn(id) }; editing = null },
        )
    }
}

@Composable
private fun TxnRow(t: Txn, data: AppData, onClick: () -> Unit, onConfirm: () -> Unit, onResolve: (FixAction) -> Unit) {
    val c = Categories.byId(t.categoryId)
    val fixed = t.fixedId?.let { id -> data.fixed.firstOrNull { it.id == id } }
    val fixedName = fixed?.name
    SectionCard(Modifier.padding(vertical = 4.dp).clickable { onClick() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(c.emoji, fontSize = 24.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t.description, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Muted(if (fixedName != null) "Fixo: $fixedName" else c.name)
                    if (t.source == Source.NUBANK) Pill("Nubank", NuPurple)
                    if (t.source == Source.CSV) Pill("CSV", NuPurple)
                    if (t.needsReview) Pill("NOVO", Gold)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                val back = t.type != TxnType.EXPENSE
                Text(
                    (if (back) "+" else "-") + money(t.amount),
                    fontWeight = FontWeight.Bold,
                    color = if (back) Good else MaterialTheme.colorScheme.onSurface,
                )
                if (t.type == TxnType.REFUND) Muted(if (Categories.isFuture(c.kind)) "resgate" else "estorno")
            }
            if (t.needsReview && t.linkNote == null) {
                Spacer(Modifier.width(8.dp))
                FilledTonalIconButton(onClick = onConfirm) { Icon(Icons.Filled.Check, "Confirmar") }
            }
        }
        if (fixed != null && t.linkNote == LINK_MISMATCH) {
            Gap(8)
            Text(
                "Parece ser o fixo \"${fixed.name}\" (${money(fixed.amount)}), mas veio ${money(t.amount)}. O que aconteceu?",
                style = MaterialTheme.typography.bodySmall, color = Warn,
            )
            Gap(4)
            FlowRowCompat {
                FilledTonalButton(onClick = { onResolve(FixAction.UPDATE_FIXED) }) { Text("Preço mudou: usar ${money(t.amount)}") }
                OutlinedButton(onClick = { onResolve(FixAction.THIS_MONTH) }) { Text("É o fixo, só este mês") }
                OutlinedButton(onClick = { onResolve(FixAction.NOT_FIXED) }) { Text("É outra cobrança") }
            }
        }
        if (fixed != null && t.linkNote == LINK_BY_AMOUNT) {
            Gap(8)
            Text(
                "Vinculei ao fixo \"${fixed.name}\" porque o valor é igual. Está certo?",
                style = MaterialTheme.typography.bodySmall, color = Warn,
            )
            Gap(4)
            FlowRowCompat {
                FilledTonalButton(onClick = { onResolve(FixAction.THIS_MONTH) }) { Text("Sim, é ${fixed.name}") }
                OutlinedButton(onClick = { onResolve(FixAction.NOT_FIXED) }) { Text("Não, é outra cobrança") }
            }
        }
        if (t.needsReview && t.type == TxnType.INCOME) {
            Gap(4)
            Muted("Entradas só contam na renda depois de confirmadas (evita contar o salário duas vezes).")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TxnEditor(
    initial: Txn?,
    data: AppData,
    defaultMonth: String,
    onDismiss: () -> Unit,
    onSave: (Txn?, Txn, Boolean) -> Unit,
    onDelete: (String) -> Unit,
) {
    var updateFixed by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val today = LocalDate.now()
    val defaultDate = if (Budget.monthOf(today) == defaultMonth) today else YearMonth.parse(defaultMonth).atDay(1)
    var type by remember { mutableStateOf(initial?.type ?: TxnType.EXPENSE) }
    var amount by remember { mutableStateOf(initial?.let { moneyInput(it.amount) } ?: "") }
    var desc by remember { mutableStateOf(initial?.description ?: "") }
    var date by remember { mutableStateOf(initial?.let { Budget.dateOf(it.date) } ?: defaultDate) }
    var category by remember { mutableStateOf(initial?.categoryId ?: "mercado") }
    var fixedId by remember { mutableStateOf(initial?.fixedId) }
    var confirmDelete by remember { mutableStateOf(false) }

    val month = Budget.monthOf(date)
    val fixedOptions = data.fixed.filter { f ->
        Budget.isActive(f, month) &&
            (f.id == fixedId || data.payments.none { it.fixedId == f.id && it.month == month && it.txnId != initial?.id })
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Novo lançamento" else "Editar lançamento") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = type == TxnType.EXPENSE, onClick = {
                        type = TxnType.EXPENSE
                        if (Categories.byId(category).kind == com.granaquest.data.Kind.RENDA) category = "outros"
                    }, label = { Text("💸 Gasto") })
                    FilterChip(selected = type == TxnType.INCOME, onClick = {
                        type = TxnType.INCOME; category = "renda_extra"; fixedId = null
                    }, label = { Text("💰 Entrada") })
                    FilterChip(selected = type == TxnType.REFUND, onClick = {
                        type = TxnType.REFUND; fixedId = null
                        if (Categories.byId(category).kind == com.granaquest.data.Kind.RENDA) category = "outros"
                    }, label = { Text("↩️ Estorno") })
                }
                if (type == TxnType.REFUND) Muted("Para um resgate, escolha Reserva ou Investimentos: o valor sai do que você guardou.")
                MoneyField(amount, { amount = it }, "Valor")
                OutlinedTextField(desc, { desc = it }, label = { Text("Descrição") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = { pickDate(context, date) { date = it } }) { Text("📅 ${dayLabel(date)}") }
                if (initial?.raw != null) Muted("Notificação: ${initial.raw}")
                Text("Categoria", fontWeight = FontWeight.Bold)
                CategoryPicker(if (type == TxnType.INCOME) Categories.income else Categories.expense, category) {
                    category = it
                }
                if (type == TxnType.EXPENSE && fixedOptions.isNotEmpty()) {
                    Text("É o pagamento de uma conta fixa?", fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = fixedId == null, onClick = { fixedId = null }, label = { Text("Não") })
                        fixedOptions.forEach { f ->
                            FilterChip(selected = fixedId == f.id, onClick = { fixedId = f.id; category = f.categoryId },
                                label = { Text("${f.name} · ${money(f.amount)}") })
                        }
                    }
                    val chosen = fixedOptions.firstOrNull { it.id == fixedId }
                    val v = parseMoney(amount)
                    if (chosen != null && v != null && !FixedMatcher.close(v, chosen.amount)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("O valor do fixo é ${money(chosen.amount)}. Atualizar para ${money(v)}?",
                                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            Switch(checked = updateFixed, onCheckedChange = { updateFixed = it })
                        }
                    }
                    if (chosen != null) Muted("Vou lembrar que \"${initial?.description ?: desc}\" é ${chosen.name} nas próximas cobranças.")
                }
                if (initial != null) {
                    TextButton(onClick = { confirmDelete = true }) { Text("Excluir lançamento", color = Bad) }
                }
            }
        },
        confirmButton = {
            val value = parseMoney(amount)
            Button(enabled = value != null && value > 0, onClick = {
                val time = Budget.startOfDay(date) + (initial?.let {
                    if (Budget.dateOf(it.date) == date) it.date - Budget.startOfDay(date) else null
                } ?: LocalTime.now().toSecondOfDay() * 1000L)
                val cat = Categories.byId(category)
                val base = initial ?: Txn(date = time, amount = 0.0, description = "", categoryId = category)
                onSave(initial, base.copy(
                    date = time,
                    amount = value!!,
                    description = desc.ifBlank { cat.name },
                    categoryId = category,
                    type = type,
                    fixedId = if (type == TxnType.EXPENSE) fixedId else null,
                    needsReview = false,
                ), updateFixed && type == TxnType.EXPENSE && fixedId != null)
            }) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )

    if (confirmDelete && initial != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Excluir lançamento?") },
            text = { Text("\"${initial.description}\" de ${money(initial.amount)} será removido.") },
            confirmButton = { Button(onClick = { confirmDelete = false; onDelete(initial.id) }) { Text("Excluir") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}
