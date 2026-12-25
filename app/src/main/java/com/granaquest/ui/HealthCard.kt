package com.granaquest.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.granaquest.logic.Health
import com.granaquest.logic.HealthLevel
import com.granaquest.logic.HealthPart
import com.granaquest.logic.Healths

fun healthColor(l: HealthLevel): Color = when (l) {
    HealthLevel.INDISCIPLINADO -> Bad
    HealthLevel.INSTAVEL -> Color(0xFFFFA45C)
    HealthLevel.MEDIANO -> Warn
    HealthLevel.DISCIPLINADO -> Color(0xFFA5E887)
    HealthLevel.EXEMPLAR -> Good
}

/** Medidor da saúde financeira de um mês. [detailed] mostra de onde veio cada ponto. */
@Composable
fun HealthCard(h: Health?, month: String, closed: Boolean, detailed: Boolean, onClick: (() -> Unit)? = null) {
    SectionCard(if (onClick != null) Modifier.clickable { onClick() } else Modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Title("🩺 Saúde financeira", Modifier.weight(1f))
            if (h?.partial == true) Pill("PARCIAL", Warn)
        }
        Muted(monthLabel(month))
        Gap(8)
        if (h == null) {
            Muted(
                if (closed) "Sem lançamentos suficientes para medir este mês."
                else "Medindo… A nota aparece a partir do dia ${Healths.MIN_DAY}, quando houver renda e lançamentos no mês.",
            )
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${h.level.emoji} ${h.level.label}", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold, color = healthColor(h.level))
                Text("${h.score}/100", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Gap(8)
            HealthMeter(h)
            Gap(8)
            Text(advice(h), style = MaterialTheme.typography.bodyMedium)
            if (detailed) {
                Gap(10)
                h.parts.forEach { p ->
                    KeyValue(p.part.label, "${p.points} de ${p.max}")
                    Bar(if (p.max > 0) p.points.toFloat() / p.max else 0f, MaterialTheme.colorScheme.primary, height = 6)
                    Gap(6)
                }
                Muted("${h.daysOk} de ${h.days} dias dentro do orçamento diário.")
                if (h.overspent) Muted("Gastou mais do que ganhou: a nota fica no máximo em ${Healths.OVERSPENT_CAP}.")
                if (h.partial) Muted("Mês em andamento: a nota compara o seu ritmo com o esperado até hoje.")
                Gap(4)
                Muted(HealthLevel.entries.joinToString(" · ") { "${it.label} ${it.from}+" })
            }
        }
        if (onClick != null) {
            Gap(6)
            Muted("Toque para ver a nota em detalhe e mês a mês ›")
        }
    }
}

private fun advice(h: Health): String = when {
    h.overspent -> "Os gastos passaram da renda. Esse é o primeiro ponto a resolver."
    h.weakest == null -> "Tudo dentro do plano. Continue assim!"
    h.level == HealthLevel.EXEMPLAR -> "Mês muito bem controlado."
    h.weakest == HealthPart.LIMITES -> "O que mais pesou: gastos acima do limite dos potes."
    h.weakest == HealthPart.GUARDAR -> "O que mais pesou: guardou menos do que a meta."
    else -> "O que mais pesou: muitos dias acima do orçamento diário."
}

/** Régua de 0 a 100 dividida nas cinco faixas, com um marcador na nota. */
@Composable
private fun HealthMeter(h: Health) {
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Nota ${h.score} de 100: ${h.level.label}" }) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(12.dp)) {
            val x = (maxWidth * (h.score / 100f) - 2.dp).coerceIn(0.dp, maxWidth - 4.dp)
            Box(Modifier.offset(x = x).width(4.dp).height(10.dp).clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.onSurface))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            HealthLevel.entries.forEach { l ->
                Box(Modifier.weight((l.to - l.from).toFloat()).height(10.dp).clip(RoundedCornerShape(3.dp))
                    .background(healthColor(l).copy(alpha = if (l == h.level) 1f else 0.25f)))
            }
        }
        Spacer(Modifier.padding(top = 2.dp))
    }
}
