package com.granaquest.data

data class Category(val id: String, val name: String, val emoji: String, val kind: Kind)

object Categories {
    val all = listOf(
        Category("moradia", "Moradia", "🏠", Kind.ESSENCIAL),
        Category("contas", "Contas da casa", "💡", Kind.ESSENCIAL),
        Category("mercado", "Mercado", "🛒", Kind.ESSENCIAL),
        Category("transporte", "Transporte", "🚌", Kind.ESSENCIAL),
        Category("saude", "Saúde", "💊", Kind.ESSENCIAL),
        Category("impostos", "Impostos e seguros", "🧾", Kind.ESSENCIAL),
        Category("restaurante", "Restaurante e delivery", "🍔", Kind.ESTILO),
        Category("lazer", "Lazer", "🎮", Kind.ESTILO),
        Category("compras", "Compras", "🛍️", Kind.ESTILO),
        Category("assinaturas", "Assinaturas", "📺", Kind.ESTILO),
        Category("viagem", "Viagem", "✈️", Kind.ESTILO),
        Category("pessoal", "Cuidados pessoais", "💇", Kind.ESTILO),
        Category("transferencias", "Pix e transferências", "💸", Kind.ESTILO),
        Category("outros", "Outros", "❓", Kind.ESTILO),
        Category("educacao", "Educação", "📚", Kind.EDUCACAO),
        Category("doacao", "Doações e presentes", "🎁", Kind.DOACAO),
        Category("reserva", "Reserva de emergência", "🛟", Kind.RESERVA),
        Category("investimento", "Investimentos", "📈", Kind.INVESTIMENTO),
        Category("salario", "Salário", "💰", Kind.RENDA),
        Category("renda_extra", "Renda extra", "🪙", Kind.RENDA),
    )

    private val byId = all.associateBy { it.id }

    fun byId(id: String): Category = byId[id] ?: byId.getValue("outros")

    val expense: List<Category> get() = all.filter { it.kind != Kind.RENDA }
    val income: List<Category> get() = all.filter { it.kind == Kind.RENDA }

    fun isFuture(kind: Kind) = kind == Kind.RESERVA || kind == Kind.INVESTIMENTO
}
