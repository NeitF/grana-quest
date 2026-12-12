package com.granaquest.ui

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.granaquest.data.AppData
import com.granaquest.logic.Budget
import com.granaquest.logic.Game
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun AchievementsScreen(data: AppData) {
    val today = LocalDate.now()
    val player = remember(data, today) { Game.player(data, today) }
    val current = YearMonth.from(today)
    val history = remember(data, today) {
        (0..5).map { current.minusMonths(it.toLong()).toString() }
            .map { Budget.summary(data, it) }
            .filter { it.income > 0 || it.spendUsed > 0 }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionCard(container = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("👑", fontSize = 48.sp)
                Text("Nível ${player.level}", color = Gold, fontWeight = FontWeight.Bold)
                Text(player.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Gap(8)
                Bar(player.levelProgress, Gold)
                Gap(4)
                Muted("${player.xp} XP · próximo nível em ${player.nextLevelXp} XP")
                Gap(8)
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Stat("🔥", "${player.streak}", "dias")
                    Stat("🏆", "${player.goldMonths}", "meses de ouro")
                    Stat("🎯", "${player.goalMonths}", "metas")
                }
            }
        }

        SectionCard {
            Title("Como ganhar XP")
            Gap(4)
            KeyValue("Conferir um lançamento", "+${Game.XP_TXN}")
            KeyValue("Pagar uma conta fixa", "+${Game.XP_FIXED_PAID}")
            KeyValue("Bater a meta do Futuro no mês", "+${Game.XP_GOAL_MONTH}")
            KeyValue("Fechar o mês sem estourar limites", "+${Game.XP_GOLD_MONTH}")
            KeyValue("Desbloquear uma conquista", "+${Game.XP_ACHIEVEMENT}")
        }

        Title("Conquistas (${player.achievements.count { it.unlocked }}/${player.achievements.size})")
        player.achievements.forEach { a ->
            SectionCard(Modifier.alpha(if (a.unlocked) 1f else 0.55f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (a.unlocked) a.emoji else "🔒", fontSize = 30.sp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.title, fontWeight = FontWeight.Bold)
                        Muted(a.description)
                    }
                    if (a.unlocked) Pill("✓", Good) else a.progress?.let { Pill(it, Gold) }
                }
            }
        }

        if (history.isNotEmpty()) {
            Title("Histórico")
            history.forEach { s ->
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(monthLabel(s.month), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        if (s.futureGoalMet) Text("🎯")
                        if (s.month < current.toString() && s.income > 0 && s.allWithinLimits) Text("🏆")
                    }
                    KeyValue("Renda", money(s.income), Good)
                    KeyValue("Gastos", money(s.spendUsed), if (s.spendUsed > s.spendLimit) Bad else MaterialTheme.colorScheme.onSurface)
                    KeyValue("Guardado / investido", money(s.futureDone), Gold)
                }
            }
        }
        Gap(8)
    }
}

@Composable
private fun Stat(emoji: String, value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$emoji $value", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        Muted(label)
    }
}
