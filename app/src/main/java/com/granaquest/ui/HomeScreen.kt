package com.granaquest.ui

import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.granaquest.ResumeTick
import com.granaquest.data.AccountRole
import com.granaquest.data.AppData
import com.granaquest.data.Repository
import com.granaquest.logic.BucketStatus
import com.granaquest.logic.MonthSummary
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import kotlin.math.roundToInt
import com.granaquest.logic.Accounts
import com.granaquest.logic.Balance
import com.granaquest.logic.Budget
import com.granaquest.logic.Healths
import com.granaquest.logic.Reminders
import androidx.activity.compose.BackHandler
import com.granaquest.logic.Game
import com.granaquest.nubank.NubankListenerService
import com.granaquest.update.Updater
import java.time.LocalDate

@Composable
fun HomeScreen(
    data: AppData,
    repo: Repository,
    update: Updater.Release?,
    onReview: () -> Unit,
    onGoTo: (Int) -> Unit,
) {
    val context = LocalContext.current
    val today = LocalDate.now()
    val month = Budget.monthOf(today)
    val s = remember(data, month) { Budget.summary(data, month) }
    val player = remember(data, today) { Game.player(data, today) }
    val tick = ResumeTick.value
    val listening = remember(tick) { NubankListenerService.isEnabled(context) }
    // Dá alguns segundos para o Android religar a escuta sozinho antes de avisar.
    var waitedForListener by remember { mutableStateOf(false) }
    LaunchedEffect(tick) { waitedForListener = false; delay(6_000); waitedForListener = true }
    var openBucket by rememberSaveable { mutableStateOf<String?>(null) }

    var openBalance by rememberSaveable { mutableStateOf<String?>(null) }

    var openAchievements by rememberSaveable { mutableStateOf(false) }
    var openReminders by rememberSaveable { mutableStateOf(false) }

    if (openAchievements) {
        BackHandler { openAchievements = false }
        Column(Modifier.fillMaxSize()) {
            TextButton(onClick = { openAchievements = false }, modifier = Modifier.padding(start = 16.dp, top = 8.dp)) { Text("‹ Início") }
            Box(Modifier.weight(1f)) { AchievementsScreen(data) }
        }
        return
    }
    var openForecast by rememberSaveable { mutableStateOf(false) }
    if (openForecast) {
        ForecastScreen(data, repo, today, "‹ Início") { openForecast = false }
        return
    }
    if (openReminders) {
        RemindersScreen(data, repo, today, "‹ Início") { openReminders = false }
        return
    }
    openBucket?.let { id ->
        BucketScreen(data, repo, id, month, onBack = { openBucket = null })
        return
    }

    openBalance?.let { m ->
        BalanceScreen(data, repo, today, m, onBack = { openBalance = null })
        return
    }

    // Conquista nova? Comemora e marca como vista.
    val fresh = player.achievements.firstOrNull { it.unlocked && it.id !in data.achievements }
    if (fresh != null) {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {
                Button(onClick = { repo.update { it.copy(achievements = it.achievements + fresh.id) } }) { Text("Boa! 🎉") }
            },
            title = { Text("Conquista desbloqueada!", textAlign = TextAlign.Center) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 4.dp)) {
                    Text(fresh.emoji, fontSize = 56.sp)
                    Gap(6)
                    Text(fresh.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(fresh.description, textAlign = TextAlign.Center)
                    Gap(6)
                    Text("+${Game.XP_ACHIEVEMENT} XP", color = Gold, fontWeight = FontWeight.Bold)
                }
            },
        )
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Cabeçalho do jogador
        SectionCard(Modifier.clickable { openAchievements = true }, container = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Nível ${player.level}", color = Gold, fontWeight = FontWeight.Bold)
                    Text(player.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("🔥 ${player.streak}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Muted(if (player.streak == 1) "dia na linha" else "dias na linha")
                }
            }
            Gap(10)
            Bar(player.levelProgress, Gold)
            Gap(4)
            Muted("${player.xp} XP · faltam ${player.nextLevelXp - player.xp} para o nível ${player.level + 1}")
            Gap(4)
            Muted("🏆 Toque para ver as conquistas ›")
        }

        update?.takeIf { it.isNewer }?.let { UpdateCard(it) }

        if (!listening && data.settings.nubankEnabled) {
            SectionCard(container = MaterialTheme.colorScheme.primaryContainer) {
                Title("📡 Ative a captura do Nubank")
                Muted("Assim cada compra e Pix entra sozinho aqui. Veja o passo a passo em Ajustes.")
                Gap(8)
                Row {
                    Button(onClick = {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }) { Text("Ativar") }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { onGoTo(5) }) { Text("Passo a passo") }
                }
            }
        }

        if (listening && data.settings.nubankEnabled && waitedForListener && !NubankListenerService.connected) {
            SectionCard(container = MaterialTheme.colorScheme.errorContainer) {
                Title("📡 Captura do Nubank desconectada")
                Muted("A permissão está dada, mas o Android parou de entregar as notificações para o app. Toque em Reconectar; as notificações que ainda estão na barra entram na hora.")
                Gap(8)
                Row {
                    Button(onClick = { NubankListenerService.forceReconnect(context) }) { Text("Reconectar") }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { onGoTo(5) }) { Text("Ajustes") }
                }
            }
        }

        if (s.pendingReview > 0) {
            SectionCard(Modifier.clickable { onReview() }, container = MaterialTheme.colorScheme.secondaryContainer) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("📥", fontSize = 28.sp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Title("${s.pendingReview} ${if (s.pendingReview == 1) "lançamento novo" else "lançamentos novos"}")
                        Muted("Confira a categoria e ganhe +${Game.XP_TXN} XP cada")
                    }
                    Text("›", fontSize = 28.sp)
                }
            }
        }

        if (Accounts.billPending(data, today)) {
            SectionCard(Modifier.clickable { onGoTo(3) }, container = MaterialTheme.colorScheme.secondaryContainer) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("💳", fontSize = 28.sp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Title("Já pagou a fatura deste mês?")
                        Muted("Informe em Contas para descontar do saldo")
                    }
                    Text("›", fontSize = 28.sp)
                }
            }
        }

        val reminderOpen = remember(data, today) { Reminders.open(data, today).isNotEmpty() }
        if (reminderOpen) RemindersCard(data, today) { openReminders = true }

        // Missão do mês
        SectionCard {
            Muted("Missão de ${monthLabel(month)} · ${s.strategy.name}")
            Gap(4)
            if (s.income <= 0) {
                Title("Cadastre sua renda para começar")
                Gap(8)
                Button(onClick = { onGoTo(2) }) { Text("Cadastrar renda") }
            } else {
                val reserved = Reminders.reserved(data, month, today)
                val daily = Budget.dailyAllowance(s, today, reserved)
                val daysLeft = today.lengthOfMonth() - today.dayOfMonth + 1
                Text("Pode gastar hoje", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    money(daily),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = if (daily > 0) Good else Bad,
                )
                Muted("por dia nos próximos $daysLeft dias · renda do mês ${money(s.income)}")
                if (reserved > 0) Muted("já separando ${money(reserved)} para os lembretes")
            }
        }

        if (s.income > 0) {
            val health = remember(data, today) { Healths.of(data, month, today) }
            HealthCard(health, month, closed = false, detailed = false, onClick = { openBalance = month })
            IncomeCard(s)
            ForecastCard(data, today) { openForecast = true }
            BalanceCard(data, today, onClick = { openBalance = Balance.due(data, today) ?: month })
            s.buckets.forEach { b -> BucketCard(b, onClick = { openBucket = b.bucket.id }) }
            ShieldCard(player.reserve, player.reserveTarget, player.shieldMonths, data.settings.emergencyMonths,
                data.accounts.filter { it.role == AccountRole.SEGURA }.map { it.name })
        }
        if (!reminderOpen) RemindersCard(data, today) { openReminders = true }
        Gap(8)
    }
}

@Composable
private fun BucketCard(b: BucketStatus, onClick: () -> Unit) {
    SectionCard(Modifier.clickable { onClick() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(b.bucket.emoji, fontSize = 24.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Title("${b.bucket.name} · ${b.bucket.percent}%")
                Muted(if (b.bucket.isFuture) "Meta: guardar ${money(b.limit)}" else "Limite: ${money(b.limit)}")
            }
            when {
                b.goalMet -> Pill("META ✓", Good)
                b.over -> Pill("ESTOUROU", Bad)
                !b.bucket.isFuture && b.ratio > 0.85 -> Pill("ATENÇÃO", Warn)
            }
        }
        Gap(10)
        val color = when {
            b.bucket.isFuture -> if (b.goalMet) Good else Gold
            b.over -> Bad
            b.ratio > 0.85 -> Warn
            else -> MaterialTheme.colorScheme.primary
        }
        MeterBar(b.spent, b.pending, b.limit, color)
        Gap(6)
        Row {
            Text(
                if (b.bucket.isFuture) "Guardado ${money(b.spent)}" else "Usado ${money(b.spent)}",
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            )
            Text(
                when {
                    b.bucket.isFuture && b.goalMet -> "+${money(b.used - b.limit)} além da meta"
                    b.bucket.isFuture -> "faltam ${money(b.remaining)}"
                    b.over -> "${money(-b.remaining)} acima"
                    else -> "sobram ${money(b.remaining)}"
                } + if (b.pending > 0.005) " (previsto)" else "",
                style = MaterialTheme.typography.bodySmall,
                color = if (b.over) Bad else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (b.pending > 0.005) {
            Gap(4)
            Text(
                (if (b.bucket.isFuture) "Previsto guardar " else "Previsto no mês ") + money(b.used),
                style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
            )
            Muted("inclui ${money(b.pending)} de fixos a pagar: ${namesShort(b.pendingNames)}")
        }
        Gap(6)
        Muted(if (b.bucket.isFuture) "Toque para ver o que entrou ›" else "Toque para ver os lançamentos e analisar ›")
    }
}

private fun namesShort(names: List<String>): String =
    if (names.size <= 3) names.joinToString(", ") else names.take(2).joinToString(", ") + " e mais ${names.size - 2}"

/** Quanto da renda do mês sobra, contando gastos, dinheiro guardado e os fixos que ainda vão cair. */
@Composable
private fun IncomeCard(s: MonthSummary) {
    val spend = s.spendBuckets
    val spendParts: List<Triple<String, Double, Color>> = if (spend.size <= 2) {
        spend.mapIndexed { i, b -> Triple(b.bucket.name, b.spent, if (i == 0) Slice.Essencial else Slice.Estilo) }
    } else {
        listOf(Triple("Gastos", spend.sumOf { it.spent }, Slice.Essencial))
    }
    val track = MaterialTheme.colorScheme.surfaceVariant
    val parts = spendParts +
        Triple("Guardado", s.futureBuckets.sumOf { it.spent }, Slice.Guardado) +
        Triple("Fixos a pagar", s.pendingFixed, Slice.AFixos) +
        Triple("Sobra", s.leftover.coerceAtLeast(0.0), track)
    val whole = maxOf(s.income, parts.sumOf { it.second.coerceAtLeast(0.0) })

    SectionCard {
        Title("💰 Para onde vai sua renda")
        Muted("Renda de ${monthLabel(s.month).substringBefore(" ").lowercase(PtBr)}: ${money(s.income)}")
        Gap(8)
        val ok = s.leftover >= 0
        Text(if (ok) "Sobram no fim do mês" else "Faltam no fim do mês", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            money(kotlin.math.abs(s.leftover)),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = if (ok) Good else Bad,
        )
        Muted(
            if (s.pendingFixed > 0.005) "já contando ${money(s.pendingFixed)} de fixos que ainda vão cair"
            else "todos os fixos do mês já foram pagos",
        )
        Gap(12)
        SegmentBar(parts.map { it.second.coerceAtLeast(0.0) to it.third })
        Gap(10)
        parts.forEach { (name, v, c) ->
            Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(c))
                Spacer(Modifier.width(8.dp))
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(money(v), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    if (whole > 0) "%d%%".format((v.coerceAtLeast(0.0) / whole * 100).roundToInt()) else "",
                    Modifier.width(44.dp), textAlign = TextAlign.End,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!ok) {
            Gap(4)
            Muted("Os gastos e o que você guardou passam da renda do mês.")
        }
    }
}

@Composable
private fun ShieldCard(reserve: Double, target: Double, months: Double, goalMonths: Int, safe: List<String>) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🛡️", fontSize = 24.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Title("Escudo de emergência")
                Muted("Meta: $goalMonths meses de gastos essenciais")
            }
            Text("%.1f".format(PtBr, months) + "/$goalMonths", fontWeight = FontWeight.Bold, color = Gold)
        }
        Gap(10)
        Bar(if (target > 0) (reserve / target).toFloat() else 0f, Gold)
        Gap(6)
        Muted("${money(reserve)} de ${money(target)}" + if (reserve < target) " · priorize o escudo antes de investir" else " · escudo completo! Agora é investir 🚀")
        if (safe.isNotEmpty()) Muted("Conta ${safe.joinToString(" e ")} (zona segura) e as caixinhas do Nubank.")
    }
}
