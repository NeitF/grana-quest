package com.granaquest.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.granaquest.data.Account
import com.granaquest.data.AccountMove
import com.granaquest.data.AccountRole
import com.granaquest.data.AppData
import com.granaquest.data.BillLine
import com.granaquest.data.MoveKind
import com.granaquest.data.Repository
import com.granaquest.logic.Accounts
import com.granaquest.logic.Budget
import com.granaquest.logic.deleteAccount
import com.granaquest.logic.payBill
import com.granaquest.logic.registerSalary
import com.granaquest.logic.saveAccount
import com.granaquest.logic.setupAccounts
import com.granaquest.logic.undoMove
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val BANKS = listOf("Nubank", "Itaú", "Bradesco", "Banco do Brasil", "Caixa", "Santander", "Inter", "C6", "PicPay", "Mercado Pago")
private val dayMonth = DateTimeFormatter.ofPattern("dd/MM")
private fun monthName(m: String) = monthLabel(m).substringBefore(" ").lowercase(PtBr)

@Composable
fun AccountsScreen(data: AppData, repo: Repository) {
    val today = LocalDate.now()
    val month = Budget.monthOf(today)
    var editing by remember { mutableStateOf<Account?>(null) }
    var creating by remember { mutableStateOf(false) }
    var paying by remember { mutableStateOf(false) }
    var salaryMonth by remember { mutableStateOf<String?>(null) }
    var showSafe by remember { mutableStateOf(false) }

    if (paying) {
        BillScreen(data, repo, month, onDismiss = { paying = false })
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (data.accounts.isEmpty()) {
            SetupCard { list -> repo.update { it.setupAccounts(list, today) } }
            return@Column
        }

        SectionCard(container = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Text("Disponível nas contas", color = MaterialTheme.colorScheme.onSurfaceVariant)
            val v = Accounts.available(data)
            Text(money(v), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = if (v < 0) Bad else Good)
            if (data.accounts.any { it.role == AccountRole.SEGURA }) Muted("Sem contar a zona segura.")
        }

        BillCard(data, today) { paying = true }

        data.accounts.sortedBy { it.role }.forEach { a ->
            val next = if (a.id == Accounts.paying(data)?.id) Accounts.nextSalary(data, today) else null
            AccountCard(data, a, hidden = a.role == AccountRole.SEGURA && !showSafe, onToggle = { showSafe = !showSafe }, onClick = { editing = a }) {
                next?.let { (m, day) ->
                    Gap(6)
                    val late = !day.isAfter(today)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Muted(
                            if (late) "Salário de ${monthName(m)} ainda não somado."
                            else "Próximo salário: ${money(Accounts.salaryAmount(data, m))} em ${day.format(dayMonth)} (5º dia útil).",
                            Modifier.weight(1f),
                        )
                        if (late || ChronoUnit.DAYS.between(today, day) <= 10) TextButton(onClick = { salaryMonth = m }) { Text("Já caiu") }
                    }
                }
            }
        }
        OutlinedButton(onClick = { creating = true }) { Text("+ Adicionar conta") }

        val moves = data.accountMoves.sortedByDescending { it.at }.take(12)
        if (moves.isNotEmpty()) SectionCard {
            Title("Movimentos")
            moves.forEachIndexed { i, m ->
                if (i > 0) HorizontalDivider()
                MoveRow(data, m) { repo.update { it.undoMove(m.id) } }
            }
        }
        Gap(8)
    }

    salaryMonth?.let { m ->
        SalaryDialog(m, Accounts.salaryAmount(data, m), onDismiss = { salaryMonth = null }) { v ->
            repo.update { it.registerSalary(m, v, System.currentTimeMillis()) }
            salaryMonth = null
        }
    }
    if (creating || editing != null) {
        val e = editing
        AccountDialog(e, e?.let { Accounts.balance(data, it) }, onDismiss = { creating = false; editing = null },
            onSave = { a, v -> repo.update { it.saveAccount(a, v, System.currentTimeMillis()) }; creating = false; editing = null },
            onDelete = { id -> repo.update { it.deleteAccount(id) }; editing = null })
    }
}

@Composable
private fun BankChips(selected: String, onPick: (String) -> Unit) {
    FlowRowCompat { BANKS.forEach { b -> FilterChip(selected = b == selected, onClick = { onPick(b) }, label = { Text(b) }) } }
}

@Composable
private fun SetupCard(onSave: (List<Account>) -> Unit) {
    val roles = listOf(AccountRole.SALARIO, AccountRole.COMPRAS, AccountRole.SEGURA)
    var names by remember { mutableStateOf(mapOf(AccountRole.COMPRAS to "Nubank")) }
    var values by remember { mutableStateOf(emptyMap<AccountRole, String>()) }
    SectionCard {
        Title("🏦 Suas contas")
        Muted("Escolha o banco de cada uma e quanto tem nela agora. Se não usa alguma, deixe o valor vazio.")
    }
    roles.forEach { r ->
        SectionCard {
            Title("${r.emoji} ${r.label}")
            Muted(r.hint)
            Gap(6)
            BankChips(names[r].orEmpty()) { names = names + (r to it) }
            MoneyField(values[r].orEmpty(), { values = values + (r to it) }, "Saldo: ${names[r] ?: r.label}")
        }
    }
    val filled = roles.filter { values[it].orEmpty().isNotBlank() }
    val ok = filled.isNotEmpty() && filled.all { parseMoney(values[it].orEmpty()) != null && names[it] != null }
    if (filled.any { names[it] == null }) Muted("Escolha o banco das contas com saldo.")
    Button(enabled = ok, modifier = Modifier.fillMaxWidth(), onClick = {
        val now = System.currentTimeMillis()
        onSave(filled.map { Account(name = names.getValue(it), role = it, base = parseMoney(values.getValue(it))!!, baseAt = now) })
    }) { Text("Salvar contas") }
}

@Composable
private fun AccountCard(
    data: AppData, a: Account, hidden: Boolean, onToggle: () -> Unit, onClick: () -> Unit, extra: @Composable () -> Unit,
) {
    SectionCard(Modifier.clickable { onClick() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(a.role.emoji, fontSize = 24.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Title(a.name)
                Muted(a.role.label)
            }
            val v = Accounts.balance(data, a)
            Text(if (hidden) "••••••" else money(v), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                color = if (!hidden && v < 0) Bad else MaterialTheme.colorScheme.onSurface)
        }
        Gap(4)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Muted("${a.role.hint} Saldo informado em ${Budget.dateOf(a.baseAt).format(dayMonth)}. Toque para atualizar.", Modifier.weight(1f))
            if (a.role == AccountRole.SEGURA) TextButton(onClick = onToggle) { Text(if (hidden) "Mostrar" else "Esconder") }
        }
        extra()
    }
}

@Composable
private fun BillCard(data: AppData, today: LocalDate, onPay: () -> Unit) {
    val account = Accounts.paying(data)
    val month = Budget.monthOf(today)
    val paid = Accounts.move(data, MoveKind.BILL, month)
    val pending = Accounts.billPending(data, today)
    SectionCard(container = if (pending) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
        when {
            account == null -> {
                Title("💳 Pagamento da fatura")
                Muted("Defina uma conta como \"${AccountRole.SALARIO.label}\" para descontar a fatura dela.")
            }
            paid != null -> {
                Title("✅ Gastos de ${monthName(Accounts.covered(month))} pagos")
                Muted("${money(-paid.amount)} saíram de ${account.name} em ${Budget.dateOf(paid.at).format(dayMonth)}.")
            }
            pending -> {
                Title("💳 Já pagou os gastos de ${monthName(Accounts.covered(month))}?")
                Muted("Fatura do Nubank e fixos no Pix. O total sai de ${account.name}.")
                Gap(8)
                Button(onClick = onPay) { Text("Informar pagamento") }
            }
            else -> {
                Title("💳 Pagamento da fatura")
                Muted("No início de ${monthName(data.billsFrom.ifEmpty { Budget.ym(month).plusMonths(1).toString() })} o app pergunta se você pagou. " +
                    "Os gastos de ${monthName(Accounts.covered(month))} já devem estar descontados do saldo que você informou.")
                Gap(4)
                TextButton(onClick = onPay) { Text("Ainda não estão: informar agora") }
            }
        }
    }
}

@Composable
private fun MoveRow(data: AppData, m: AccountMove, onUndo: () -> Unit) {
    var confirm by remember(m.id) { mutableStateOf(false) }
    val account = data.accounts.firstOrNull { it.id == m.accountId }
    val label = if (m.kind == MoveKind.SALARY) "Salário de ${monthName(m.month)}" else "Gastos de ${monthName(Accounts.covered(m.month))}"
    Column(Modifier.padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, fontWeight = FontWeight.SemiBold)
                Muted("${Budget.dateOf(m.at).format(dayMonth)} · ${account?.name.orEmpty()}")
            }
            Column(horizontalAlignment = Alignment.End) {
                Text((if (m.amount > 0) "+" else "−") + money(kotlin.math.abs(m.amount)), fontWeight = FontWeight.Bold,
                    color = if (m.amount > 0) Good else MaterialTheme.colorScheme.onSurface)
                TextButton(onClick = { confirm = true }) { Text("Desfazer") }
            }
        }
        m.lines.forEach { Muted("${it.label}: ${money(it.amount)}") }
    }
    if (confirm) {
        val counted = account != null && m.at > account.baseAt
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Desfazer \"$label\"?") },
            text = {
                Text(if (counted) "O saldo de ${account?.name} volta ao valor de antes."
                else "Você informou o saldo de ${account?.name} depois disso, então ele não muda. Só o registro é apagado.")
            },
            confirmButton = { Button(onClick = { confirm = false; onUndo() }) { Text("Sim, desfazer") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun BillScreen(data: AppData, repo: Repository, month: String, onDismiss: () -> Unit) {
    val account = Accounts.paying(data) ?: return
    val suggestion = remember(month) { Accounts.suggestBill(data, month, System.currentTimeMillis()) }
    var bill by remember(month) { mutableStateOf(moneyInput(suggestion.amount)) }
    var skipped by remember(month) { mutableStateOf(emptySet<String>()) }
    val (pix, card) = Accounts.fixedOf(data, month).partition { (f, _) -> Accounts.isPix(data, f) }
    val value = parseMoney(bill)
    val lines = listOfNotNull(value?.takeIf { it > 0 }?.let { BillLine("Fatura do Nubank", it) }) +
        pix.filter { (f, _) -> f.id !in skipped }.map { (f, v) -> BillLine(f.name, v) }
    val total = lines.sumOf { it.amount }
    val now = Accounts.balance(data, account)

    BackHandler { onDismiss() }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("💳 Gastos de ${monthName(Accounts.covered(month))}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        SectionCard {
            MoneyField(bill, { bill = it }, "Total da fatura do Nubank")
            Gap(4)
            Muted(suggestion.source)
        }
        SectionCard {
            Title("⚡ Fixos pagos no Pix")
            if (pix.isEmpty()) Muted("Nenhum.")
            pix.forEach { (f, v) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = f.id !in skipped, onCheckedChange = { on -> skipped = if (on) skipped - f.id else skipped + f.id })
                    Text(f.name, Modifier.weight(1f))
                    Text(money(v))
                }
            }
            if (pix.isNotEmpty()) Muted("Desmarque o que já saiu de ${account.name}. Se algum vem na fatura, mude em Fixos para não contar duas vezes.")
            if (card.isNotEmpty()) {
                Gap(8)
                Muted("Falta algum? Toque no que é pago no Pix:")
                FlowRowCompat {
                    card.forEach { (f, _) ->
                        FilterChip(selected = false, label = { Text(f.name) }, onClick = {
                            repo.update { d -> d.copy(fixed = d.fixed.map { if (it.id == f.id) it.copy(viaPix = true) else it }) }
                        })
                    }
                }
            }
        }
        SectionCard(container = MaterialTheme.colorScheme.surfaceContainerHigh) {
            KeyValue("Total", money(total))
            KeyValue("${account.name} hoje", money(now))
            KeyValue("${account.name} depois", money(now - total), if (now - total < 0) Bad else Good)
            Gap(8)
            Button(enabled = total > 0 && (value != null || bill.isBlank()), modifier = Modifier.fillMaxWidth(), onClick = {
                repo.update { it.payBill(month, lines, System.currentTimeMillis()) }
                onDismiss()
            }) { Text("Paguei, descontar") }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Cancelar") }
        }
        Gap(8)
    }
}

@Composable
private fun SalaryDialog(month: String, suggested: Double, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var text by remember { mutableStateOf(moneyInput(suggested)) }
    val v = parseMoney(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Salário de ${monthName(month)}") },
        text = { MoneyField(text, { text = it }, "Quanto caiu") },
        confirmButton = { Button(enabled = v != null && v > 0, onClick = { onSave(v!!) }) { Text("Somar ao saldo") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun AccountDialog(
    initial: Account?, balance: Double?, onDismiss: () -> Unit, onSave: (Account, Double) -> Unit, onDelete: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var role by remember { mutableStateOf(initial?.role ?: AccountRole.OUTRA) }
    var text by remember { mutableStateOf(balance?.let { if (it == 0.0) "0" else if (it < 0) "" else moneyInput(it) }.orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val v = parseMoney(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Nova conta" else "Editar ${initial.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                MoneyField(text, { text = it }, "Saldo agora")
                if (initial != null) Muted("O valor que você digitar passa a ser o saldo real desta conta.")
                Gap(8)
                OutlinedTextField(name, { name = it }, label = { Text("Nome") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (initial == null) BankChips(name) { name = it }
                Gap(8)
                Text("Para que serve", fontWeight = FontWeight.Bold)
                FlowRowCompat {
                    AccountRole.entries.forEach { r -> FilterChip(selected = r == role, onClick = { role = r }, label = { Text("${r.emoji} ${r.label}") }) }
                }
                if (initial != null) TextButton(onClick = { confirmDelete = true }) { Text("Excluir conta", color = Bad) }
            }
        },
        confirmButton = {
            Button(enabled = v != null && name.isNotBlank(), onClick = {
                onSave((initial ?: Account(name = "", role = role)).copy(name = name.trim(), role = role), v!!)
            }) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
    if (confirmDelete && initial != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Excluir ${initial.name}?") },
        text = { Text("O saldo e os movimentos desta conta serão apagados do app.") },
        confirmButton = { Button(onClick = { confirmDelete = false; onDelete(initial.id) }) { Text("Excluir") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
    )
}
