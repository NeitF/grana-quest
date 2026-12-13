package com.granaquest.ui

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
import com.granaquest.data.AppData
import com.granaquest.data.Repository
import com.granaquest.logic.BucketStatus
import com.granaquest.logic.Budget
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
    var openBucket by rememberSaveable { mutableStateOf<String?>(null) }

    openBucket?.let { id ->
        BucketScreen(data, repo, id, month, onBack = { openBucket = null })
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
        SectionCard(container = MaterialTheme.colorScheme.surfaceContainerHigh) {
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
                    TextButton(onClick = { onGoTo(4) }) { Text("Passo a passo") }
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

        // Missão do mês
        SectionCard {
            Muted("Missão de ${monthLabel(month)} · ${s.strategy.name}")
            Gap(4)
            if (s.income <= 0) {
                Title("Cadastre sua renda para começar")
                Gap(8)
                Button(onClick = { onGoTo(2) }) { Text("Cadastrar renda") }
            } else {
                val daily = Budget.dailyAllowance(s, today)
                val daysLeft = today.lengthOfMonth() - today.dayOfMonth + 1
                Text("Pode gastar hoje", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    money(daily),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = if (daily > 0) Good else Bad,
                )
                Muted("por dia nos próximos $daysLeft dias · renda do mês ${money(s.income)}")
            }
        }

        if (s.income > 0) {
            s.buckets.forEach { b -> BucketCard(b, onClick = { openBucket = b.bucket.id }) }
            ShieldCard(player.reserve, player.reserveTarget, player.shieldMonths, data.settings.emergencyMonths)
        }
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
        Bar(b.ratio.toFloat(), color)
        Gap(6)
        Row {
            Text(
                if (b.bucket.isFuture) "Guardado ${money(b.used)}" else "Usado ${money(b.used)}",
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            )
            Text(
                when {
                    b.bucket.isFuture && b.goalMet -> "+${money(b.used - b.limit)} além da meta"
                    b.bucket.isFuture -> "faltam ${money(b.remaining)}"
                    b.over -> "${money(-b.remaining)} acima"
                    else -> "sobram ${money(b.remaining)}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (b.over) Bad else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Gap(6)
        Muted(if (b.bucket.isFuture) "Toque para ver o que entrou ›" else "Toque para ver os lançamentos e analisar ›")
    }
}

@Composable
private fun ShieldCard(reserve: Double, target: Double, months: Double, goalMonths: Int) {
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
    }
}
