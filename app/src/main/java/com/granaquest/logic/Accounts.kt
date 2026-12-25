package com.granaquest.logic

import com.granaquest.data.Account
import com.granaquest.data.AccountMove
import com.granaquest.data.AccountRole
import com.granaquest.data.AppData
import com.granaquest.data.BillLine
import com.granaquest.data.Categories
import com.granaquest.data.FixedExpense
import com.granaquest.data.MoveKind
import com.granaquest.data.Source
import com.granaquest.data.TxnType
import com.granaquest.nubank.NubankParser
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.max
import kotlin.math.roundToLong

data class BillSuggestion(val amount: Double, val source: String)

/** Contas bancárias: saldo, salário que cai e o pagamento mensal dos gastos. */
object Accounts {
    /** Saldo = último valor informado por você + o que entrou e saiu depois disso. */
    fun balance(d: AppData, a: Account): Double =
        round2(a.base + d.accountMoves.filter { it.accountId == a.id && it.at > a.baseAt }.sumOf { it.amount })

    /** Conta onde cai o salário e de onde saem os pagamentos. */
    fun paying(d: AppData): Account? = d.accounts.firstOrNull { it.role == AccountRole.SALARIO }

    /** Tudo menos a zona segura. */
    fun available(d: AppData): Double = d.accounts.filter { it.role != AccountRole.SEGURA }.sumOf { balance(d, it) }

    fun move(d: AppData, kind: MoveKind, month: String): AccountMove? =
        d.accountMoves.firstOrNull { it.kind == kind && it.month == month }

    // ---- Salário no 5º dia útil ----

    private fun easter(y: Int): LocalDate {
        val a = y % 19; val b = y / 100; val c = y % 100
        val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
        val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val n = h + l - 7 * m + 114
        return LocalDate.of(y, n / 31, n % 31 + 1)
    }

    /** Feriados bancários nacionais (os estaduais e municipais ficam de fora). */
    fun holidays(y: Int): Set<LocalDate> {
        val e = easter(y)
        return setOf(
            LocalDate.of(y, 1, 1), e.minusDays(48), e.minusDays(47), e.minusDays(2), LocalDate.of(y, 4, 21),
            LocalDate.of(y, 5, 1), e.plusDays(60), LocalDate.of(y, 9, 7), LocalDate.of(y, 10, 12),
            LocalDate.of(y, 11, 2), LocalDate.of(y, 11, 15), LocalDate.of(y, 11, 20), LocalDate.of(y, 12, 25),
        )
    }

    fun isBusinessDay(d: LocalDate): Boolean =
        d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY && d !in holidays(d.year)

    /** Quinto dia útil do mês. */
    fun payday(month: String): LocalDate =
        generateSequence(YearMonth.parse(month).atDay(1)) { it.plusDays(1) }.filter(::isBusinessDay).elementAt(4)

    /** Próximo salário que ainda não foi somado: mês e data prevista. */
    fun nextSalary(d: AppData, today: LocalDate): Pair<String, LocalDate>? {
        val a = paying(d) ?: return null
        val current = Budget.monthOf(today)
        val waiting = move(d, MoveKind.SALARY, current) == null &&
            (current in d.salarySkipped || payday(current).isAfter(Budget.dateOf(a.baseAt)))
        val m = if (waiting) current else Budget.ym(current).plusMonths(1).toString()
        return m to payday(m)
    }

    fun salaryAmount(d: AppData, month: String): Double = d.closedIncome[month] ?: d.incomes.sumOf { it.amount }

    // ---- Pagamento dos gastos no início do mês ----

    /** O pagamento feito em [month] cobre os gastos do mês anterior. */
    fun covered(month: String): String = Budget.ym(month).minusMonths(1).toString()

    fun billPending(d: AppData, today: LocalDate): Boolean {
        val m = Budget.monthOf(today)
        return paying(d) != null && d.billsFrom.isNotEmpty() && m >= d.billsFrom && move(d, MoveKind.BILL, m) == null
    }

    /**
     * Fixo pago no Pix, fora da fatura. Sem resposta sua, deduz: já apareceu cobrança no cartão = cartão;
     * nunca apareceu enquanto outros fixos apareceram = Pix.
     */
    fun isPix(d: AppData, f: FixedExpense): Boolean {
        f.viaPix?.let { return it }
        val linked = d.txns.filter { it.fixedId == f.id }
        if (linked.isNotEmpty()) return linked.any { "pix" in NubankParser.norm(it.raw.orEmpty()) }
        return d.txns.any { it.fixedId != null }
    }

    /** Fixos do mês coberto, com o valor que foi pago (ou o cadastrado). */
    fun fixedOf(d: AppData, month: String): List<Pair<FixedExpense, Double>> {
        val m = covered(month)
        return d.fixed.filter { Budget.isActive(it, m) }.map { f ->
            f to (d.payments.firstOrNull { it.fixedId == f.id && it.month == m }?.amount ?: f.amount)
        }
    }

    /** Valor da fatura: o que o Nubank avisou ou, sem aviso, a soma das compras do mês coberto. */
    fun suggestBill(d: AppData, month: String, now: Long): BillSuggestion {
        val from = Budget.startOfDay(Budget.ym(covered(month)).atDay(25))
        val notices = d.nubankLog.filter { it.time in from..now }.sortedByDescending { it.time }.mapNotNull { e ->
            val n = NubankParser.norm("${e.title}. ${e.text}")
            if ("fatura" !in n || "compra" in n) return@mapNotNull null
            val v = NubankParser.amountIn("${e.title}. ${e.text}") ?: return@mapNotNull null
            n to v
        }
        notices.firstOrNull { (n, _) -> "pagamento" in n && "receb" in n }
            ?.let { return BillSuggestion(it.second, "Valor do aviso de pagamento do Nubank.") }
        notices.firstOrNull { (n, _) -> "fech" in n }
            ?.let { return BillSuggestion(it.second, "Valor do aviso de fechamento do Nubank.") }

        val m = covered(month)
        val pix = d.fixed.filter { isPix(d, it) }.map { it.id }.toSet()
        val card = d.txns.filter { t ->
            val raw = NubankParser.norm(t.raw.orEmpty())
            t.type != TxnType.INCOME && Budget.monthOf(t.date) == m && t.fixedId !in pix &&
                !Categories.isFuture(Budget.kindOf(t)) && t.categoryId != "transferencias" &&
                (t.source != Source.NUBANK || listOf("pix", "debito", "transferencia").none { it in raw })
        }.sumOf { Budget.signed(it) }
        // Fixo do cartão marcado como pago à mão, sem lançamento.
        val manual = d.payments.filter { p ->
            p.month == m && p.txnId == null && p.fixedId !in pix &&
                d.fixed.firstOrNull { it.id == p.fixedId }?.let { !Categories.isFuture(Categories.byId(it.categoryId).kind) } == true
        }.sumOf { it.amount }
        return BillSuggestion(max(0.0, round2(card + manual)), "Estimativa pelos seus lançamentos. Confira o valor no app do Nubank.")
    }

    internal fun round2(v: Double) = (v * 100).roundToLong() / 100.0
}

/** Primeira configuração das contas. O app começa a perguntar da fatura já neste mês se ele está no começo. */
fun AppData.setupAccounts(list: List<Account>, today: LocalDate): AppData {
    val m = Budget.monthOf(today)
    return copy(accounts = list, accountMoves = emptyList(), salarySkipped = emptySet(),
        billsFrom = if (today.dayOfMonth <= 10) m else Budget.ym(m).plusMonths(1).toString())
}

/** Cria ou edita uma conta. Mudar o saldo vira o novo ponto de partida; o histórico continua, mas já está incluído nele. */
fun AppData.saveAccount(a: Account, balance: Double, now: Long): AppData {
    val old = accounts.firstOrNull { it.id == a.id }
    val same = old != null && kotlin.math.abs(Accounts.balance(this, old) - balance) < 0.005
    val n = if (same) a.copy(base = old!!.base, baseAt = old.baseAt) else a.copy(base = balance, baseAt = now)
    // Só uma conta recebe o salário.
    val rest = accounts.map { if (n.role == AccountRole.SALARIO && it.id != n.id && it.role == AccountRole.SALARIO) it.copy(role = AccountRole.OUTRA) else it }
    return copy(accounts = if (old == null) rest + n else rest.map { if (it.id == n.id) n else it })
}

fun AppData.deleteAccount(id: String): AppData =
    copy(accounts = accounts.filter { it.id != id }, accountMoves = accountMoves.filter { it.accountId != id })

/** Soma os salários cujo 5º dia útil já chegou desde que o saldo foi informado. */
fun AppData.creditSalaries(today: LocalDate): AppData {
    val a = Accounts.paying(this) ?: return this
    val since = Budget.dateOf(a.baseAt)
    val new = Budget.monthsBetween(Budget.monthOf(since), Budget.monthOf(today)).mapNotNull { m ->
        val day = Accounts.payday(m)
        val v = Accounts.salaryAmount(this, m)
        if (day.isAfter(today) || !day.isAfter(since) || v <= 0 || m in salarySkipped || Accounts.move(this, MoveKind.SALARY, m) != null) null
        else AccountMove(accountId = a.id, kind = MoveKind.SALARY, month = m, amount = v, at = Budget.startOfDay(day))
    }
    return if (new.isEmpty()) this else copy(accountMoves = accountMoves + new)
}

/** "Já caiu": soma o salário de [month] agora, com o valor informado. */
fun AppData.registerSalary(month: String, amount: Double, now: Long): AppData {
    val a = Accounts.paying(this) ?: return this
    return copy(
        salarySkipped = salarySkipped - month,
        accountMoves = accountMoves.filter { !(it.kind == MoveKind.SALARY && it.month == month) } +
            AccountMove(accountId = a.id, kind = MoveKind.SALARY, month = month, amount = amount, at = max(now, a.baseAt + 1)),
    )
}

/** Fatura e fixos no Pix pagos: o total sai da conta do salário. */
fun AppData.payBill(month: String, lines: List<BillLine>, now: Long): AppData {
    val a = Accounts.paying(this) ?: return this
    val total = Accounts.round2(lines.sumOf { it.amount })
    return copy(accountMoves = accountMoves.filter { !(it.kind == MoveKind.BILL && it.month == month) } +
        AccountMove(accountId = a.id, kind = MoveKind.BILL, month = month, amount = -total, at = max(now, a.baseAt + 1), lines = lines))
}

/** Desfaz um movimento. Um salário desfeito não volta sozinho; use "Já caiu". */
fun AppData.undoMove(id: String): AppData {
    val m = accountMoves.firstOrNull { it.id == id } ?: return this
    return copy(accountMoves = accountMoves - m, salarySkipped = if (m.kind == MoveKind.SALARY) salarySkipped + m.month else salarySkipped)
}
