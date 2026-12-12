package com.granaquest.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.granaquest.data.IncomeSource
import com.granaquest.data.Repository

@Composable
fun OnboardingScreen(repo: Repository) {
    var income by remember { mutableStateOf("") }
    var strategy by remember { mutableStateOf("turbo") }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("🪙", fontSize = 64.sp)
                Text("Grana Quest", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Muted("Suas finanças viram um jogo: missões mensais, XP, conquistas e um escudo de emergência para encher.")
            }
            SectionCard {
                Title("1. Quanto você recebe por mês?")
                Muted("Valor líquido (o que cai na conta). Dá para adicionar outras rendas depois.")
                Gap(8)
                MoneyField(income, { income = it }, "Renda mensal")
            }
            SectionCard {
                Title("2. Escolha sua estratégia")
                Muted("Dá para trocar quando quiser em Ajustes.")
                Gap(8)
                StrategyPicker(strategy) { strategy = it }
            }
            val value = parseMoney(income)
            Button(
                enabled = value != null && value > 0,
                onClick = {
                    repo.update { d ->
                        d.copy(
                            incomes = if (d.incomes.isEmpty()) listOf(IncomeSource(name = "Salário", amount = value!!)) else d.incomes,
                            settings = d.settings.copy(onboardingDone = true, strategyId = strategy),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Começar a jornada", modifier = Modifier.padding(6.dp)) }
            Muted("Seus dados ficam só no seu celular.", Modifier.fillMaxWidth().padding(bottom = 8.dp))
        }
    }
}
