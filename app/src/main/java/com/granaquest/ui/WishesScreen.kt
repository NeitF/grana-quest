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
import androidx.compose.material3.Button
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.granaquest.data.AppData
import com.granaquest.data.Categories
import com.granaquest.data.Repository
import com.granaquest.data.Wish
import com.granaquest.logic.Budget
import com.granaquest.logic.Fit
import com.granaquest.logic.Reminders
import com.granaquest.logic.WishCheck
import com.granaquest.logic.Wishes
import com.granaquest.logic.deleteWish
import com.granaquest.logic.saveWish
import java.time.LocalDate

private fun monthName(m: String) = monthLabel(m).substringBefore(" ").lowercase(PtBr)

/** O veredito em frases. */
fun wishText(c: WishCheck): String {
    val plan = if (c.installments == 1) "à vista" else "em ${c.installments}x de ${money(c.perMonth)}"
    val habit = if (c.tight) " Mas você costuma gastar ${money(c.habit)} por mês neste pote, então teria que cortar no resto." else ""
    return when (c.fit) {
        Fit.CASH -> "Cabe à vista em ${c.bucketName}. Depois da compra sobram ${money(c.left)} para o resto do mês."
        Fit.INSTALLMENTS -> "À vista não cabe: ${freeText(c)}. Cabe $plan, sem juros. " +
            "Nos próximos meses sobrariam ${money(c.left)} no pote para o resto.$habit"
        Fit.LATER -> "Agora não: ${freeText(c)}. Espere ${monthName(c.month)}: cabe $plan" +
            (if (c.installments > 1) ", sem juros" else "") + ", e sobrariam ${money(c.left)} no pote para o resto.$habit"
        Fit.NO -> "Não cabe agora nem nos próximos meses" + (if (c.installments > 1) ", mesmo em ${c.installments}x de ${money(c.perMonth)}" else " à vista") +
            ". ${freeText(c).replaceFirstChar { it.uppercase() }}."
    }
}

private fun freeText(c: WishCheck) =
    if (c.freeNow > 0) "restam ${money(c.freeNow)} livres neste mês" else "não há espaço livre neste mês"

@Composable
fun WishesScreen(data: AppData, repo: Repository) {
    val today = LocalDate.now()
    val month = Budget.monthOf(today)
    var editing by remember { mutableStateOf<Wish?>(null) }
    var reminders by remember { mutableStateOf(false) }
    var forecast by remember { mutableStateOf(false) }
    if (forecast) {
        ForecastScreen(data, repo, today, "‹ Desejos") { forecast = false }
        return
    }
    if (reminders) {
        RemindersScreen(data, repo, today, "‹ Desejos") { reminders = false }
        return
    }
    editing?.let { w ->
        WishEditor(w, isNew = data.wishes.none { it.id == w.id }, onCancel = { editing = null },
            onSave = { n -> repo.update { it.saveWish(n) }; editing = null },
            onDelete = { repo.update { it.deleteWish(w.id) }; editing = null })
        return
    }
    val s = remember(data, month) { Budget.summary(data, month) }
    val (bought, wanted) = data.wishes.partition { it.boughtAt != null }
    val checks = remember(data, today) { wanted.map { it to Wishes.check(data, it, today) }.sortedWith(compareBy({ it.second.fit }, { it.first.price })) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (Reminders.open(data, today).isNotEmpty()) RemindersCard(data, today) { reminders = true }
        SectionCard(container = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Title("🎁 Livre para desejos neste mês")
            if (s.income <= 0) Muted("Cadastre sua renda em Fixos para o app calcular.")
            else s.spendBuckets.forEach { b ->
                val v = Wishes.room(data, b.bucket.kinds.first(), month, today)
                KeyValue("${b.bucket.emoji} ${b.bucket.name}", money(v.coerceAtLeast(0.0)), if (v > 0) Good else Bad)
            }
            Gap(4)
            Muted("Já descontei as parcelas do cartão e os fixos a pagar" + (if (Reminders.reserved(data, month, today) > 0) " e o que precisa separar para os lembretes" else "") +
                ". Cada desejo é avaliado sozinho.")
        }
        if (s.income > 0) ForecastCard(data, today) { forecast = true }
        if (wanted.isEmpty()) Muted("Nenhum desejo ainda. Adicione um curso, um jogo, uma viagem…")
        checks.forEach { (w, c) -> WishCard(w, c, onEdit = { editing = w }) { repo.update { it.saveWish(w.copy(boughtAt = System.currentTimeMillis())) } } }
        Button(onClick = { editing = Wish(name = "", price = 0.0, categoryId = "lazer") }) { Text("+ Adicionar desejo") }

        if (bought.isNotEmpty()) SectionCard {
            Title("Comprados")
            bought.sortedByDescending { it.boughtAt }.take(5).forEach { w ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${w.name} · ${money(w.price)}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { repo.update { it.saveWish(w.copy(boughtAt = null)) } }) { Text("Voltar") }
                }
            }
        }
        Gap(8)
    }
}

@Composable
private fun WishCard(w: Wish, c: WishCheck, onEdit: () -> Unit, onBought: () -> Unit) {
    val cat = Categories.byId(w.categoryId)
    SectionCard(Modifier.clickable { onEdit() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(cat.emoji, fontSize = 24.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Title(w.name)
                Muted("${cat.name} · ${c.bucketName}")
            }
            Text(money(w.price), fontWeight = FontWeight.Bold)
        }
        Gap(6)
        when (c.fit) {
            Fit.CASH -> Pill("✅ CABE À VISTA", Good)
            Fit.INSTALLMENTS -> Pill("💳 CABE EM ${c.installments}X", Warn)
            Fit.LATER -> Pill("⏳ ESPERE ${monthName(c.month).uppercase(PtBr)}", Warn)
            Fit.NO -> Pill("❌ NÃO CABE", Bad)
        }
        Gap(6)
        Text(wishText(c), style = MaterialTheme.typography.bodyMedium)
        Gap(4)
        TextButton(onClick = onBought) { Text("Comprei") }
    }
}

@Composable
private fun WishEditor(initial: Wish, isNew: Boolean, onCancel: () -> Unit, onSave: (Wish) -> Unit, onDelete: () -> Unit) {
    BackHandler { onCancel() }
    var name by remember { mutableStateOf(initial.name) }
    var price by remember { mutableStateOf(moneyInput(initial.price)) }
    var category by remember { mutableStateOf(initial.categoryId) }
    var most by remember { mutableStateOf(initial.maxInstallments) }
    val v = parseMoney(price)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (isNew) "🎁 Novo desejo" else "🎁 Editar desejo", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        OutlinedTextField(name, { name = it }, label = { Text("O que você quer") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        MoneyField(price, { price = it }, "Preço")
        Text("Categoria", fontWeight = FontWeight.Bold)
        CategoryPicker(Categories.expense.filter { !Categories.isFuture(it.kind) }, category) { category = it }
        Text("Até quantas vezes a loja parcela sem juros?", fontWeight = FontWeight.Bold)
        FlowRowCompat {
            listOf(1, 2, 3, 4, 6, 10, 12, 24).forEach { n ->
                FilterChip(selected = most == n, onClick = { most = n }, label = { Text(if (n == 1) "Só à vista" else "${n}x") })
            }
        }
        Button(enabled = name.isNotBlank() && v != null && v > 0, modifier = Modifier.fillMaxWidth(), onClick = {
            onSave(initial.copy(name = name.trim(), price = v!!, categoryId = category, maxInstallments = most))
        }) { Text("Salvar desejo") }
        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancelar") }
        if (!isNew) TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) { Text("Excluir desejo", color = Bad) }
    }
}
