package com.granaquest.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.granaquest.data.AppData
import com.granaquest.data.Categories
import com.granaquest.data.FixedExpense
import com.granaquest.data.IncomeSource
import com.granaquest.data.Repository
import com.granaquest.data.endFixed
import com.granaquest.data.markFixedPaid
import com.granaquest.data.unmarkFixedPaid
import com.granaquest.data.upsertFixed
import com.granaquest.data.upsertIncome
import com.granaquest.logic.Accounts
import com.granaquest.logic.Budget
import com.granaquest.logic.Game
import java.time.LocalDate

@Composable
fun FixedScreen(data: AppData, repo: Repository) {
    val month = Budget.monthOf(LocalDate.now())
    var editIncome by remember { mutableStateOf<IncomeSource?>(null) }
    var newIncome by remember { mutableStateOf(false) }
    var editFixed by remember { mutableStateOf<FixedExpense?>(null) }
    var newFixed by remember { mutableStateOf(false) }

    val income = data.incomes.sumOf { it.amount }
    val active = data.fixed.filter { Budget.isActive(it, month) }.sortedBy { it.dueDay }
    val s = Budget.summary(data, month)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Title("💰 Renda mensal", Modifier.weight(1f))
                Text(money(income), fontWeight = FontWeight.Bold, color = Good)
            }
            Muted("Quanto entra todo mês (salário, freelas fixos…)")
            Gap(8)
            data.incomes.forEach { i ->
                Row(Modifier.fillMaxWidth().clickable { editIncome = i }.padding(vertical = 8.dp)) {
                    Text(i.name, Modifier.weight(1f))
                    Text(money(i.amount), fontWeight = FontWeight.SemiBold)
                }
            }
            OutlinedButton(onClick = { newIncome = true }) { Text("+ Adicionar renda") }
        }

        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Title("📌 Gastos fixos de ${monthLabel(month).substringBefore(" ")}", Modifier.weight(1f))
                Text(money(s.fixedTotal), fontWeight = FontWeight.Bold)
            }
            val pct = if (income > 0) (s.fixedTotal / income * 100).toInt() else 0
            Muted("${s.fixedPaid}/${s.fixedCount} pagos · $pct% da renda · marque como pago para ganhar +${Game.XP_FIXED_PAID} XP")
            Gap(8)
            active.forEach { f ->
                val c = Categories.byId(f.categoryId)
                val paid = data.payments.firstOrNull { it.fixedId == f.id && it.month == month }
                Row(Modifier.fillMaxWidth().clickable { editFixed = f }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = paid != null, onCheckedChange = { checked ->
                        repo.update { if (checked) it.markFixedPaid(f, month) else it.unmarkFixedPaid(f, month) }
                    })
                    Text(c.emoji, fontSize = 20.sp)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.name, fontWeight = FontWeight.SemiBold)
                        Muted("Dia ${f.dueDay} · ${c.name}" + if (paid?.txnId != null) " · vinculado ao Nubank" else "")
                    }
                    Text(money(paid?.amount ?: f.amount))
                }
            }
            OutlinedButton(onClick = { newFixed = true }) { Text("+ Adicionar gasto fixo") }
        }

        SectionCard(container = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Title("💡 Pague-se primeiro")
            Muted(
                "Cadastre seu aporte mensal como gasto fixo na categoria \"Reserva de emergência\" ou \"Investimentos\", " +
                    "com vencimento no dia em que o salário cai. Assim você guarda antes de gastar."
            )
        }
        Gap(8)
    }

    if (newIncome || editIncome != null) {
        IncomeEditor(editIncome, onDismiss = { newIncome = false; editIncome = null },
            onSave = { repo.update { d -> d.upsertIncome(it) }; newIncome = false; editIncome = null },
            onDelete = { id -> repo.update { d -> d.copy(incomes = d.incomes.filter { it.id != id }) }; editIncome = null })
    }
    if (newFixed || editFixed != null) {
        FixedEditor(editFixed, month, editFixed?.let { Accounts.isPix(data, it) } ?: false, onDismiss = { newFixed = false; editFixed = null },
            onSave = { repo.update { d -> d.upsertFixed(it) }; newFixed = false; editFixed = null },
            onDelete = { id -> repo.update { d -> d.endFixed(id, month) }; editFixed = null })
    }
}

@Composable
fun IncomeEditor(initial: IncomeSource?, onDismiss: () -> Unit, onSave: (IncomeSource) -> Unit, onDelete: (String) -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "Salário") }
    var amount by remember { mutableStateOf(initial?.let { moneyInput(it.amount) } ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Nova renda" else "Editar renda") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Nome") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                MoneyField(amount, { amount = it }, "Valor líquido por mês")
                if (initial != null) TextButton(onClick = { onDelete(initial.id) }) { Text("Excluir", color = Bad) }
            }
        },
        confirmButton = {
            val v = parseMoney(amount)
            Button(enabled = v != null && v > 0 && name.isNotBlank(), onClick = {
                onSave((initial ?: IncomeSource(name = "", amount = 0.0)).copy(name = name.trim(), amount = v!!))
            }) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun FixedEditor(initial: FixedExpense?, month: String, pixGuess: Boolean, onDismiss: () -> Unit, onSave: (FixedExpense) -> Unit, onDelete: (String) -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var amount by remember { mutableStateOf(initial?.let { moneyInput(it.amount) } ?: "") }
    var day by remember { mutableStateOf((initial?.dueDay ?: 10).toString()) }
    var category by remember { mutableStateOf(initial?.categoryId ?: "moradia") }
    var viaPix by remember { mutableStateOf(initial?.viaPix) }
    var forget by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Novo gasto fixo" else "Editar gasto fixo") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Nome (ex.: Aluguel, Internet)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                MoneyField(amount, { amount = it }, "Valor mensal")
                OutlinedTextField(day, { s -> day = s.filter { it.isDigit() }.take(2) }, label = { Text("Dia do vencimento") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth())
                Text("Como é pago?", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !(viaPix ?: pixGuess), onClick = { viaPix = false }, label = { Text("💳 Na fatura") })
                    FilterChip(selected = viaPix ?: pixGuess, onClick = { viaPix = true }, label = { Text("⚡ No Pix") })
                }
                Text("Categoria", fontWeight = FontWeight.Bold)
                CategoryPicker(Categories.expense, category) { category = it }
                Muted("Cobranças com o nome parecido com \"${name.ifBlank { "…" }}\" são reconhecidas como este fixo e não contam em dobro.")
                if (initial != null && !forget && (initial.matchKeys.isNotEmpty() || initial.excludes.isNotEmpty())) {
                    if (initial.matchKeys.isNotEmpty()) Muted("Também reconheço: ${initial.matchKeys.joinToString(", ")}")
                    TextButton(onClick = { forget = true }) { Text("Esquecer o que aprendi sobre este fixo") }
                }
                if (initial != null) {
                    TextButton(onClick = { onDelete(initial.id) }) { Text("Remover a partir deste mês", color = Bad) }
                }
            }
        },
        confirmButton = {
            val v = parseMoney(amount)
            val d = day.toIntOrNull()
            Button(enabled = v != null && v > 0 && name.isNotBlank() && d != null && d in 1..31, onClick = {
                onSave((initial ?: FixedExpense(name = "", amount = 0.0, categoryId = category, startMonth = month))
                    .copy(name = name.trim(), amount = v!!, dueDay = d!!, categoryId = category, viaPix = viaPix)
                    .let { if (forget) it.copy(matchKeys = emptyList(), excludes = emptyList()) else it })
            }) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
