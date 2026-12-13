package com.granaquest.ui

import android.app.DatePickerDialog
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.granaquest.data.Category
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

val PtBr: Locale = Locale.forLanguageTag("pt-BR")

val Good = Color(0xFF69F0AE)
val Warn = Color(0xFFFFD54F)
val Bad = Color(0xFFFF7B7B)
val Gold = Color(0xFFFFC93C)
val NuPurple = Color(0xFF9C5CF5)

private val Scheme = darkColorScheme(
    primary = Color(0xFFB794FF),
    onPrimary = Color(0xFF1D0B42),
    primaryContainer = Color(0xFF45277F),
    onPrimaryContainer = Color(0xFFEDE2FF),
    secondary = Gold,
    onSecondary = Color(0xFF3A2C00),
    secondaryContainer = Color(0xFF574300),
    onSecondaryContainer = Color(0xFFFFE8A3),
    tertiary = Good,
    background = Color(0xFF110E1A),
    onBackground = Color(0xFFECE6F5),
    surface = Color(0xFF110E1A),
    onSurface = Color(0xFFECE6F5),
    surfaceVariant = Color(0xFF2A2340),
    onSurfaceVariant = Color(0xFFC9C0DC),
    surfaceContainerLowest = Color(0xFF0C0A13),
    surfaceContainerLow = Color(0xFF17131F),
    surfaceContainer = Color(0xFF1C1727),
    surfaceContainerHigh = Color(0xFF241E33),
    surfaceContainerHighest = Color(0xFF2E2740),
    error = Bad,
    outline = Color(0xFF6E6585),
    outlineVariant = Color(0xFF3A3350),
)

@Composable
fun GranaTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Scheme, content = content)

private val brl = NumberFormat.getCurrencyInstance(PtBr)

fun money(v: Double): String = brl.format(v).replace(' ', ' ')

fun moneyInput(v: Double): String = if (v == 0.0) "" else String.format(PtBr, "%.2f", v)

/** Aceita "1.234,56", "1234,56", "1234.56" e "1.234". */
fun parseMoney(s: String): Double? {
    var t = s.trim().replace("R$", "").replace(" ", "").replace(" ", "")
    if (t.isEmpty()) return null
    t = when {
        t.contains(',') -> t.replace(".", "").replace(',', '.')
        Regex("""\d{1,3}(\.\d{3})+""").matches(t) -> t.replace(".", "")
        else -> t
    }
    return t.toDoubleOrNull()?.takeIf { it >= 0 }
}

fun monthLabel(m: String): String =
    YearMonth.parse(m).format(DateTimeFormatter.ofPattern("MMMM 'de' yyyy", PtBr)).replaceFirstChar { it.titlecase(PtBr) }

fun dayLabel(d: LocalDate, today: LocalDate = LocalDate.now()): String = when (d) {
    today -> "Hoje"
    today.minusDays(1) -> "Ontem"
    else -> d.format(DateTimeFormatter.ofPattern("EEE, d 'de' MMM", PtBr)).replaceFirstChar { it.titlecase(PtBr) }
}

fun pickDate(context: Context, initial: LocalDate, onPick: (LocalDate) -> Unit) {
    DatePickerDialog(context, { _, y, m, d -> onPick(LocalDate.of(y, m + 1, d)) },
        initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
}

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}

@Composable
fun Bar(progress: Float, color: Color, modifier: Modifier = Modifier, height: Int = 10) {
    LinearProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        modifier = modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(50)),
        color = color,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
        drawStopIndicator = {},
        gapSize = 0.dp,
    )
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.18f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Title(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun MoneyField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { s -> onChange(s.filter { it.isDigit() || it == ',' || it == '.' }) },
        label = { Text(label) },
        prefix = { Text("R$ ") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        isError = value.isNotEmpty() && parseMoney(value) == null,
        modifier = modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryPicker(categories: List<Category>, selected: String, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        categories.forEach { c ->
            FilterChip(
                selected = c.id == selected,
                onClick = { onSelect(c.id) },
                label = { Text("${c.emoji} ${c.name}") },
            )
        }
    }
}

@Composable
fun KeyValue(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, color = valueColor, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Gap(h: Int = 12) = Spacer(Modifier.height(h.dp))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlowRowCompat(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
}

/** Barra de limite em duas partes: o que já saiu (cheio) e o que ainda vai sair (mais claro). */
@Composable
fun MeterBar(spent: Double, pending: Double, limit: Double, color: Color, height: Int = 10) {
    val total = maxOf(limit, spent + pending, 0.01)
    val s = (spent.coerceAtLeast(0.0) / total).toFloat()
    val p = (pending.coerceAtLeast(0.0) / total).toFloat()
    Row(
        Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (s > 0.001f) Box(Modifier.weight(s).height(height.dp).background(color))
        if (p > 0.001f) Box(Modifier.weight(p).height(height.dp).background(color.copy(alpha = 0.38f)))
        val rest = 1f - s - p
        if (rest > 0.001f) Spacer(Modifier.weight(rest))
    }
}

/** Barra fina de uma soma dividida em partes, com 2dp de respiro entre elas. */
@Composable
fun SegmentBar(parts: List<Pair<Double, Color>>, height: Int = 10) {
    val shown = parts.filter { it.first > 0.0 }
    val total = shown.sumOf { it.first }
    if (total <= 0) return
    Row(Modifier.fillMaxWidth().height(height.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        shown.forEach { (v, c) ->
            Box(Modifier.weight((v / total).toFloat().coerceAtLeast(0.002f)).height(height.dp).clip(RoundedCornerShape(50)).background(c))
        }
    }
}

/** Cores das partes da renda (paleta categórica para tema escuro, na ordem fixa). */
object Slice {
    val Essencial = Color(0xFF338CED)
    val Estilo = Color(0xFFE76624)
    val Guardado = Color(0xFF00A888)
    val AFixos = Color(0xFFD28E05)
}
