package com.granaquest.data

import kotlinx.serialization.Serializable
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

/** Natureza de um gasto: decide em qual "pote" da estratégia ele cai. */
@Serializable
enum class Kind { ESSENCIAL, ESTILO, EDUCACAO, DOACAO, RESERVA, INVESTIMENTO, RENDA }

@Serializable
enum class TxnType { EXPENSE, INCOME, REFUND }

@Serializable
enum class Source { MANUAL, NUBANK, CSV }

@Serializable
data class Txn(
    val id: String = newId(),
    val date: Long,
    val amount: Double,
    val description: String,
    val categoryId: String,
    val type: TxnType = TxnType.EXPENSE,
    val source: Source = Source.MANUAL,
    /** true = capturado automaticamente e ainda não conferido. Entradas só contam depois de conferidas. */
    val needsReview: Boolean = false,
    /** Se este lançamento é o pagamento de um gasto fixo. */
    val fixedId: String? = null,
    val raw: String? = null,
    /** Como foi vinculado ao fixo: null = certeza, [LINK_MISMATCH] ou [LINK_BY_AMOUNT] = aguarda sua resposta. */
    val linkNote: String? = null,
)

const val LINK_MISMATCH = "mismatch"
const val LINK_BY_AMOUNT = "by_amount"

@Serializable
data class IncomeSource(
    val id: String = newId(),
    val name: String,
    val amount: Double,
)

@Serializable
data class FixedExpense(
    val id: String = newId(),
    val name: String,
    val amount: Double,
    val categoryId: String,
    val dueDay: Int = 10,
    /** Mês (yyyy-MM) a partir do qual vale. */
    val startMonth: String,
    /** Último mês (yyyy-MM) em que vale; null = continua valendo. */
    val endMonth: String? = null,
    /** Nomes de cobrança aprendidos (ex.: "joao silva" para o Pix da guitarra). */
    val matchKeys: List<String> = emptyList(),
    /** "nome|centavos" que você disse que NÃO são este fixo. */
    val excludes: List<String> = emptyList(),
    /** Pago no Pix (fora da fatura)? null = o app deduz. */
    val viaPix: Boolean? = null,
)

@Serializable
data class FixedPayment(
    val fixedId: String,
    val month: String,
    val amount: Double,
    val txnId: String? = null,
    val paidAt: Long = System.currentTimeMillis(),
)

@Serializable
data class NubankLogEntry(
    val time: Long,
    val title: String,
    val text: String,
    val result: String,
)

@Serializable
data class Settings(
    val onboardingDone: Boolean = false,
    val startedAt: Long = 0,
    val strategyId: String = "turbo",
    val customPercents: Map<String, Int> = mapOf("essenciais" to 50, "estilo" to 20, "futuro" to 30),
    val emergencyMonths: Int = 6,
    val reserveInitial: Double = 0.0,
    val nubankEnabled: Boolean = true,
    val githubRepo: String = "",
    val lastUpdateCheck: Long = 0,
    /** Comerciante normalizado -> categoria escolhida por você (o app aprende). */
    val merchantRules: Map<String, String> = emptyMap(),
)

/** Última análise do Claude para um pote num mês. */
@Serializable
data class Analysis(
    val month: String,
    val bucketId: String,
    val createdAt: Long,
    val text: String,
    /** Total do pote quando a análise foi feita, para avisar se mudou. */
    val usedAtTime: Double,
)

/** Tipo de linha do balanço: o que você tem ([debt] = false) ou o que você deve. */
@Serializable
enum class BalanceKind(val label: String, val emoji: String, val debt: Boolean) {
    CONTA("Dinheiro em conta", "🏦", false),
    RESERVA("Reserva de emergência", "🛟", false),
    INVESTIMENTO("Investimentos", "📈", false),
    BEM("Bens (carro, imóvel…)", "🏠", false),
    OUTRO_ATIVO("Outros valores", "💼", false),
    CARTAO("Fatura do cartão em aberto", "💳", true),
    PARCELAS("Parcelas futuras do cartão", "🧩", true),
    EMPRESTIMO("Empréstimos e financiamentos", "📉", true),
    OUTRA_DIVIDA("Outras dívidas", "🧾", true),
}

/** Uma linha do balanço. O [id] se repete de um mês para o outro, para comparar a mesma linha. */
@Serializable
data class BalanceItem(
    val id: String = newId(),
    val name: String,
    val kind: BalanceKind,
    /** Sempre positivo; [BalanceKind.debt] diz se soma ou subtrai. */
    val value: Double,
)

/** Fotografia do patrimônio num mês (yyyy-MM). Depois de salva, só muda se você editar. */
@Serializable
data class Snapshot(
    val month: String,
    val takenAt: Long,
    val items: List<BalanceItem>,
) {
    val assets: Double get() = items.filter { !it.kind.debt }.sumOf { it.value }
    val debts: Double get() = items.filter { it.kind.debt }.sumOf { it.value }
    val net: Double get() = assets - debts
}

@Serializable
enum class AccountRole(val label: String, val emoji: String, val hint: String) {
    SALARIO("Salário e pagamentos", "💼", "O salário cai aqui e daqui saem a fatura e os fixos no Pix."),
    COMPRAS("Compras do dia a dia", "💳", "O app não desconta compras deste saldo. Atualize quando mudar."),
    SEGURA("Zona segura", "🔒", "Dinheiro de emergência. Fica fora do disponível."),
    OUTRA("Outra conta", "🏦", "Atualize o saldo quando mudar."),
}

/** Conta bancária. [base] é o saldo informado em [baseAt]; o saldo atual soma os movimentos depois disso. */
@Serializable
data class Account(
    val id: String = newId(),
    val name: String,
    val role: AccountRole,
    val base: Double = 0.0,
    val baseAt: Long = 0,
)

@Serializable
enum class MoveKind { SALARY, BILL }

@Serializable
data class BillLine(val label: String, val amount: Double)

/** Entrada (+) ou saída (−) numa conta. Não é um gasto: não mexe nos potes. */
@Serializable
data class AccountMove(
    val id: String = newId(),
    val accountId: String,
    val kind: MoveKind,
    /** Mês do salário ou do pagamento (yyyy-MM). */
    val month: String,
    val amount: Double,
    val at: Long,
    val lines: List<BillLine> = emptyList(),
)

/** Algo que você quer comprar. */
@Serializable
data class Wish(
    val id: String = newId(),
    val name: String,
    val price: Double,
    val categoryId: String,
    /** Máximo de parcelas sem juros que a loja oferece. */
    val maxInstallments: Int = 12,
    val boughtAt: Long? = null,
)

/** Obrigação com prazo. Datas em yyyy-MM-dd. */
@Serializable
data class Reminder(
    val id: String = newId(),
    val title: String,
    val date: String,
    val yearly: Boolean,
    val leadDays: Int,
    val amount: Double? = null,
    val note: String = "",
    val createdAt: Long,
    /** Último prazo já resolvido. */
    val doneUntil: String? = null,
    /** Última etapa notificada. */
    val notified: String? = null,
)

@Serializable
data class AppData(
    val settings: Settings = Settings(),
    val incomes: List<IncomeSource> = emptyList(),
    val fixed: List<FixedExpense> = emptyList(),
    val payments: List<FixedPayment> = emptyList(),
    val txns: List<Txn> = emptyList(),
    val nubankLog: List<NubankLogEntry> = emptyList(),
    val seenKeys: List<String> = emptyList(),
    val achievements: Set<String> = emptySet(),
    val analyses: List<Analysis> = emptyList(),
    val snapshots: List<Snapshot> = emptyList(),
    /** Renda mensal congelada dos meses fechados: mudar o salário hoje não reescreve o passado. */
    val closedIncome: Map<String, Double> = emptyMap(),
    val accounts: List<Account> = emptyList(),
    val accountMoves: List<AccountMove> = emptyList(),
    /** Meses em que você desfez o salário automático. */
    val salarySkipped: Set<String> = emptySet(),
    /** Primeiro mês em que o app pergunta se a fatura foi paga. */
    val billsFrom: String = "",
    val wishes: List<Wish> = emptyList(),
    val reminders: List<Reminder> = emptyList(),
    val remindersSeeded: Boolean = false,
    /** As próximas parcelas das compras antigas já foram criadas. */
    val installmentsExpanded: Boolean = false,
)
