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
import androidx.compose.material3.FilledTonalIconButton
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
                            val spent = txs.filter { it.type == TxnType.EXPENSE }.sumOf { it.amount }
                            if (spent > 0) Muted("-${money(spent)}")
                        }
                    }
                    items(txs, key = { it.id }) { t ->
                        TxnRow(t, data, onClick = { editing = t }, onConfirm = { repo.update { it.confirmTxn(t.id) } })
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
            onSave = { old, new -> repo.update { it.saveTxn(old, new) }; creating = false; editing = null },
            onDelete = { id -> repo.update { it.deleteTxn(id) }; editing = null },
        )
    }
}

@Composable
private fun TxnRow(t: Txn, data: AppData, onClick: () -> Unit, onConfirm: () -> Unit) {
    val c = Categories.byId(t.categoryId)
    val fixedName = t.fixedId?.let { id -> data.fixed.firstOrNull { it.id == id }?.name }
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
                val income = t.type == TxnType.INCOME
                Text(
                    (if (income) "+" else "-") + money(t.amount),
                    fontWeight = FontWeight.Bold,
                    color = if (income) Good else MaterialTheme.colorScheme.onSurface,
                )
            }
            if (t.needsReview) {
                Spacer(Modifier.width(8.dp))
                FilledTonalIconButton(onClick = onConfirm) { Icon(Icons.Filled.Check, "Confirmar") }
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
    onSave: (Txn?, Txn) -> Unit,
    onDelete: (String) -> Unit,
) {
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
                }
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
                                label = { Text(f.name) })
                        }
                    }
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
                ))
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
