package com.granaquest.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.granaquest.data.AppData
import com.granaquest.data.FixedMatcher
import com.granaquest.data.Repository
import com.granaquest.logic.Budget
import com.granaquest.logic.CsvResult
import com.granaquest.logic.Forecast
import com.granaquest.logic.Installments
import com.granaquest.logic.MonthForecast
import com.granaquest.logic.Purchase
import com.granaquest.logic.dropInstallments
import com.granaquest.logic.importCsv
import com.granaquest.logic.setBillTotal
import com.granaquest.nubank.CsvImport
import java.time.LocalDate
import kotlin.math.abs

private fun shortMonth(m: String) = monthLabel(m).substringBefore(" ").lowercase(PtBr)

/** Abre o seletor de arquivo e importa a fatura ou o extrato em CSV. */
@Composable
fun rememberCsvImporter(repo: Repository): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) Toast.makeText(context, importFiles(context, repo, uris), Toast.LENGTH_LONG).show()
    }
    return { launcher.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "*/*")) }
}

private fun importFiles(context: Context, repo: Repository, uris: List<Uri>): String {
    val rules = repo.data.value.settings.merchantRules
    val list = uris.flatMap { uri ->
        val text = runCatching { context.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
            ?: return "Não consegui ler o arquivo"
        CsvImport.parse(text, rules)
    }
    if (list.isEmpty()) return "Nenhum lançamento reconhecido no CSV"
    val before = repo.data.value.txns.map { it.id }.toSet()
    var result: CsvResult? = null
    repo.update { d -> d.importCsv(list, Budget.monthOf(LocalDate.now())).also { result = it }.data }
    val r = result!!
    val ask = repo.data.value.txns.count { it.id !in before && it.linkNote != null }
    return "${r.added} importados (${list.size - r.added} já existiam)" +
        (if (r.installments > 0) " · ${r.installments} parcelas futuras criadas" else "") +
        if (ask > 0) " · $ask perguntas para você em Gastos" else ""
}

/** Resumo dos próximos 3 meses, no Início e em Desejos. */
@Composable
fun ForecastCard(data: AppData, today: LocalDate, onClick: () -> Unit) {
    val list = remember(data, today) { Forecast.months(data, today).take(3) }
    SectionCard(Modifier.clickable { onClick() }) {
        Title("📅 Próximos meses")
        Muted("O que já está comprometido com parcelas e fixos")
        list.forEach { f ->
            Gap(8)
            Row {
                Text(monthLabel(f.month), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text(money(f.committed))
            }
            Gap(4)
            CommittedBar(f)
        }
        Gap(8)
        Muted("Toque para ver a previsão e trazer suas faturas ›")
    }
}

@Composable
private fun CommittedBar(f: MonthForecast) {
    val ratio = if (f.income > 0) f.committed / f.income else if (f.committed > 0) 1.0 else 0.0
    Bar(ratio.toFloat().coerceIn(0f, 1f), if (ratio > 0.85) Bad else if (ratio > 0.6) Warn else MaterialTheme.colorScheme.primary, height = 8)
}

@Composable
fun ForecastScreen(data: AppData, repo: Repository, today: LocalDate, backLabel: String, onBack: () -> Unit) {
    var typing by remember { mutableStateOf(false) }
    if (typing) {
        BillTotalsScreen(data, repo, today) { typing = false }
        return
    }
    BackHandler { onBack() }
    val current = Budget.monthOf(today)
    val list = remember(data, today) { Forecast.months(data, today) }
    val purchases = remember(data, today) { Installments.open(data, current) }
    val pickCsv = rememberCsvImporter(repo)
    var expanded by remember { mutableStateOf<String?>(null) }
    var dropping by remember { mutableStateOf<Purchase?>(null) }

    dropping?.let { p ->
        AlertDialog(
            onDismissRequest = { dropping = null },
            title = { Text("Tirar as próximas parcelas?") },
            text = { Text("${p.name}: ${p.left}x de ${money(p.amount)}. Use se você antecipou, quitou ou cancelou a compra.") },
            confirmButton = { TextButton(onClick = { repo.update { it.dropInstallments(p) }; dropping = null }) { Text("Tirar") } },
            dismissButton = { TextButton(onClick = { dropping = null }) { Text("Cancelar") } },
        )
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(backLabel) }
            Spacer(Modifier.weight(1f))
            Text("📅 Próximos meses", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        SectionCard(container = MaterialTheme.colorScheme.surfaceContainerHigh) {
            val owed = data.txns.filter { it.fixedId == null && Budget.monthOf(it.date) > current && Installments.committed(it) }
            Title("💳 Você já deve em parcelas")
            Text(money(owed.sumOf { it.amount }), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Muted(if (owed.isEmpty()) "Traga sua fatura para o app montar os próximos meses."
                else "de ${shortMonth(Budget.monthOf(owed.minOf { it.date }))} até ${monthLabel(Budget.monthOf(owed.maxOf { it.date }))}")
            Gap(8)
            Button(onClick = pickCsv, modifier = Modifier.fillMaxWidth()) { Text("Importar fatura (CSV)") }
            Muted("A fatura mais recente basta: \"Parcela 3/12\" já diz as 9 que faltam.")
            Gap(4)
            OutlinedButton(onClick = { typing = true }, modifier = Modifier.fillMaxWidth()) { Text("Digitar o total das faturas") }
        }
        list.forEach { f ->
            val open = expanded == f.month
            SectionCard(Modifier.clickable { expanded = if (open) null else f.month }) {
                Title(monthLabel(f.month))
                Gap(6)
                CommittedBar(f)
                Gap(8)
                KeyValue("💳 Parcelas do cartão", money(f.cardTotal))
                KeyValue("📌 Gastos fixos", money(f.fixedTotal))
                if (f.reminders > 0) KeyValue("🔔 Lembretes", money(f.reminders))
                KeyValue("Já comprometido", money(f.committed))
                if (f.income > 0) {
                    KeyValue(if (f.left >= 0) "Sobra da renda" else "Falta na renda", money(abs(f.left)), if (f.left >= 0) Good else Bad)
                    if (f.habit > 0) Muted("Com seus gastos de costume (${money(f.habit)}), " +
                        if (f.expected >= 0) "sobrariam ${money(f.expected)}." else "faltariam ${money(-f.expected)}.")
                }
                if (open) {
                    Gap(8)
                    f.buckets.filter { !it.bucket.isFuture }.forEach { b ->
                        KeyValue("Livre em ${b.bucket.name}", money(b.remaining), if (b.remaining > 0) Good else Bad)
                    }
                    Gap(8)
                    f.card.forEach { KeyValue(it.label, money(it.amount)) }
                    f.fixed.forEach { KeyValue("📌 ${it.label}", money(it.amount)) }
                } else {
                    Gap(4)
                    Muted("Toque para ver os detalhes ›")
                }
            }
        }
        if (purchases.isNotEmpty()) SectionCard {
            Title("Compras parceladas")
            purchases.forEach { p ->
                Gap(6)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontWeight = FontWeight.SemiBold)
                        Muted("${if (p.left == 1) "falta 1" else "faltam ${p.left}"}x de ${money(p.amount)} · até ${monthLabel(p.last)}")
                        data.fixed.firstOrNull { Budget.isActive(it, p.last) && FixedMatcher.nameMatches(it, p.name) }?.let {
                            Text("⚠️ Parece o fixo \"${it.name}\". Se for o mesmo, tire um dos dois.", color = Warn, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    TextButton(onClick = { dropping = p }) { Text("Tirar") }
                }
            }
        }
        Gap(8)
    }
}

@Composable
private fun BillTotalsScreen(data: AppData, repo: Repository, today: LocalDate, onClose: () -> Unit) {
    BackHandler { onClose() }
    val current = Budget.ym(Budget.monthOf(today))
    val months = remember { (1L..12L).map { current.plusMonths(it).toString() } }
    fun known(m: String) = Installments.of(data, m).sumOf { it.amount }
    val texts = remember { mutableStateMapOf<String, String>().apply { months.forEach { put(it, moneyInput(known(it))) } } }
    val changed = months.filter { texts.getValue(it) != moneyInput(known(it)) }
    fun value(m: String) = texts.getValue(m).let { if (it.isBlank()) 0.0 else parseMoney(it) }
    fun parcels(m: String) = Installments.of(data, m).filter { !Installments.isPlan(it) }.sumOf { it.amount }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("💳 Próximas faturas", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Muted("Copie os totais que o app do Nubank mostra. Não some os gastos fixos: o app já faz isso. " +
            "O que passar das parcelas que o app conhece entra como \"${Installments.PLAN_NAME}\", em Compras.")
        months.forEach { m ->
            Column {
                MoneyField(texts.getValue(m), { texts[m] = it }, "Vence em ${monthLabel(Budget.ym(m).plusMonths(1).toString())}")
                Muted("compras de ${shortMonth(m)}")
                val v = value(m)
                if (m in changed && v != null && v < parcels(m) - 0.01) {
                    Text("O app conhece ${money(parcels(m))} em parcelas neste mês. Se você quitou alguma, tire em Compras parceladas.",
                        color = Warn, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Button(enabled = months.all { value(it) != null }, modifier = Modifier.fillMaxWidth(), onClick = {
            val now = System.currentTimeMillis()
            repo.update { d -> changed.fold(d) { acc, m -> acc.setBillTotal(m, value(m)!!, now) } }
            onClose()
        }) { Text("Salvar faturas") }
        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Cancelar") }
        Gap(8)
    }
}
