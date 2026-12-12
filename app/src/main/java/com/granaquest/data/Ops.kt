package com.granaquest.data

import com.granaquest.logic.Budget
import com.granaquest.nubank.Categorizer
import com.granaquest.nubank.NubankParser
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.max

/** Operações puras sobre os dados (fáceis de testar). */

fun AppData.upsertTxn(t: Txn): AppData {
    val i = txns.indexOfFirst { it.id == t.id }
    return copy(txns = if (i >= 0) txns.toMutableList().also { it[i] = t } else txns + t)
}

fun AppData.deleteTxn(id: String): AppData =
    copy(txns = txns.filter { it.id != id }, payments = payments.filter { it.txnId != id })

/** Salva um lançamento vindo do editor: cuida do vínculo com gasto fixo e aprende a categoria. */
fun AppData.saveTxn(old: Txn?, new: Txn): AppData {
    var d = this
    if (old?.fixedId != null && (old.fixedId != new.fixedId || Budget.monthOf(old.date) != Budget.monthOf(new.date))) {
        d = d.copy(payments = d.payments.filter { it.txnId != old.id })
    }
    if (new.fixedId != null) {
        val m = Budget.monthOf(new.date)
        val previous = d.payments.firstOrNull { it.fixedId == new.fixedId && it.month == m }
        if (previous?.txnId != null && previous.txnId != new.id) {
            d = d.copy(txns = d.txns.map { if (it.id == previous.txnId) it.copy(fixedId = null) else it })
        }
        d = d.copy(payments = d.payments.filter { !(it.fixedId == new.fixedId && it.month == m) } +
            FixedPayment(new.fixedId, m, new.amount, new.id, new.date))
    }
    if (old != null && old.source != Source.MANUAL && old.type == TxnType.EXPENSE && new.type == TxnType.EXPENSE &&
        old.categoryId != new.categoryId
    ) {
        d = d.learn(old.description, new.categoryId)
    }
    return d.upsertTxn(new)
}

fun AppData.learn(merchant: String, categoryId: String): AppData {
    val k = Categorizer.key(merchant)
    if (k.length < 2) return this
    return copy(settings = settings.copy(merchantRules = settings.merchantRules + (k to categoryId)))
}

fun AppData.confirmTxn(id: String): AppData =
    copy(txns = txns.map { if (it.id == id) it.copy(needsReview = false) else it })

fun AppData.markFixedPaid(f: FixedExpense, month: String, now: Long = System.currentTimeMillis()): AppData =
    copy(payments = payments.filter { !(it.fixedId == f.id && it.month == month) } +
        FixedPayment(f.id, month, f.amount, null, now))

fun AppData.unmarkFixedPaid(f: FixedExpense, month: String): AppData {
    val p = payments.firstOrNull { it.fixedId == f.id && it.month == month } ?: return this
    return copy(
        payments = payments - p,
        txns = if (p.txnId != null) txns.map { if (it.id == p.txnId) it.copy(fixedId = null) else it } else txns,
    )
}

fun AppData.upsertFixed(f: FixedExpense): AppData {
    val i = fixed.indexOfFirst { it.id == f.id }
    return copy(fixed = if (i >= 0) fixed.toMutableList().also { it[i] = f } else fixed + f)
}

/** Remove um gasto fixo a partir do mês [current] (meses passados continuam com ele no histórico). */
fun AppData.endFixed(id: String, current: String): AppData {
    val f = fixed.firstOrNull { it.id == id } ?: return this
    val end = YearMonth.parse(current).minusMonths(1).toString()
    val removeAll = f.startMonth > end
    val newFixed = if (removeAll) fixed.filter { it.id != id } else fixed.map { if (it.id == id) it.copy(endMonth = end) else it }
    val dropped = payments.filter { it.fixedId == id && (removeAll || it.month > end) }
    val droppedTxns = dropped.mapNotNull { it.txnId }.toSet()
    return copy(
        fixed = newFixed,
        payments = payments - dropped.toSet(),
        txns = txns.map { if (it.id in droppedTxns) it.copy(fixedId = null) else it },
    )
}

fun AppData.upsertIncome(i: IncomeSource): AppData {
    val idx = incomes.indexOfFirst { it.id == i.id }
    return copy(incomes = if (idx >= 0) incomes.toMutableList().also { it[idx] = i } else incomes + i)
}

/** Se um gasto capturado bate com um fixo ainda não pago no mês, vincula automaticamente. */
fun AppData.autoLinkFixed(t: Txn): Pair<AppData, Txn> {
    if (t.type != TxnType.EXPENSE) return this to t
    val m = Budget.monthOf(t.date)
    val candidates = fixed.filter { f ->
        Budget.isActive(f, m) &&
            payments.none { it.fixedId == f.id && it.month == m } &&
            abs(f.amount - t.amount) <= max(0.01, f.amount * 0.02)
    }
    if (candidates.size != 1) return this to t
    val f = candidates.first()
    val linked = t.copy(fixedId = f.id, categoryId = f.categoryId)
    return copy(payments = payments + FixedPayment(f.id, m, t.amount, t.id, t.date)) to linked
}

/** Processa uma notificação do Nubank. [key] evita contar a mesma notificação duas vezes. */
fun AppData.ingestNubank(key: String, title: String, text: String, time: Long): AppData {
    if (key in seenKeys) return this
    val result = NubankParser.parse(title, text)
    val label = when (result) {
        is NubankParser.Result.Expense -> "gasto de R$ %.2f em %s".format(result.amount, result.merchant)
        is NubankParser.Result.Income -> "entrada de R$ %.2f (aguarda conferência)".format(result.amount)
        is NubankParser.Result.Saving -> "guardou R$ %.2f (Reserva)".format(result.amount)
        is NubankParser.Result.Ignored -> "ignorada: ${result.reason}"
    }
    var d = copy(
        seenKeys = (seenKeys + key).takeLast(400),
        nubankLog = (listOf(NubankLogEntry(time, title, text, if (settings.nubankEnabled) label else "captura desligada")) + nubankLog).take(80),
    )
    if (!settings.nubankEnabled) return d
    val raw = "$title | $text"
    val txn = when (result) {
        is NubankParser.Result.Expense -> Txn(
            date = time, amount = result.amount, description = result.merchant, source = Source.NUBANK,
            needsReview = true, raw = raw,
            categoryId = Categorizer.guess(result.merchant, result.transfer, settings.merchantRules),
        )
        is NubankParser.Result.Saving -> Txn(
            date = time, amount = result.amount, description = "Caixinha Nubank", source = Source.NUBANK,
            needsReview = true, raw = raw, categoryId = "reserva",
        )
        is NubankParser.Result.Income -> Txn(
            date = time, amount = result.amount, description = result.from, source = Source.NUBANK,
            needsReview = true, raw = raw, categoryId = "renda_extra", type = TxnType.INCOME,
        )
        is NubankParser.Result.Ignored -> null
    } ?: return d
    val (linkedData, linked) = d.autoLinkFixed(txn)
    d = linkedData
    return d.copy(txns = d.txns + linked)
}

/** Importa lançamentos do CSV, pulando os que já existem (mesmo dia, valor e tipo). */
fun AppData.importTxns(list: List<Txn>): Pair<AppData, Int> {
    var d = this
    var added = 0
    for (t in list) {
        val day = Budget.dateOf(t.date)
        val dup = d.txns.any { it.type == t.type && abs(it.amount - t.amount) < 0.005 && Budget.dateOf(it.date) == day }
        if (dup) continue
        val (ld, lt) = d.autoLinkFixed(t)
        d = ld.copy(txns = ld.txns + lt)
        added++
    }
    return d to added
}
