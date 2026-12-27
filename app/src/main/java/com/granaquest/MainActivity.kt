package com.granaquest

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.granaquest.data.Repository
import com.granaquest.data.recoverWithdrawals
import com.granaquest.logic.Budget
import com.granaquest.logic.closeMonths
import com.granaquest.logic.creditSalaries
import com.granaquest.logic.expandOldInstallments
import com.granaquest.logic.seedReminders
import com.granaquest.notify.ReminderNotifier
import java.time.LocalDate
import com.granaquest.nubank.NubankListenerService
import com.granaquest.ui.AccountsScreen
import com.granaquest.ui.FixedScreen
import com.granaquest.ui.GranaTheme
import com.granaquest.ui.HomeScreen
import com.granaquest.ui.ReminderBar
import com.granaquest.ui.ReminderDialog
import com.granaquest.ui.WishesScreen
import com.granaquest.ui.WithReminder
import com.granaquest.ui.OnboardingScreen
import com.granaquest.ui.SettingsScreen
import com.granaquest.ui.TransactionsScreen
import com.granaquest.update.Updater

/** Incrementado a cada onResume, para a tela reler permissões (ex.: acesso às notificações). */
object ResumeTick {
    var value by mutableIntStateOf(0)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val repo = Repository.get(this)
        setContent { GranaTheme { App(repo) } }
    }

    override fun onResume() {
        super.onResume()
        ResumeTick.value++
        Repository.get(this).update { it.recoverWithdrawals().closeMonths(Budget.monthOf(System.currentTimeMillis())).creditSalaries(LocalDate.now())
            .seedReminders(LocalDate.now(), System.currentTimeMillis())
            .expandOldInstallments(Budget.monthOf(LocalDate.now())) }
        runCatching { ReminderNotifier.schedule(this) }
        NubankListenerService.ensureConnected(this)
    }
}

private data class Tab(val emoji: String, val label: String)

private val tabs = listOf(
    Tab("🏰", "Início"),
    Tab("💳", "Gastos"),
    Tab("📌", "Fixos"),
    Tab("🏦", "Contas"),
    Tab("🎁", "Desejos"),
    Tab("⚙️", "Ajustes"),
)

@Composable
fun App(repo: Repository) {
    val data by repo.data.collectAsState()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var reviewFilter by rememberSaveable { mutableStateOf(false) }
    var update by remember { mutableStateOf<Updater.Release?>(null) }

    LaunchedEffect(Unit) { update = Updater.checkIfDue(context) }

    var reminderOpen by rememberSaveable { mutableStateOf(false) }

    if (!data.settings.onboardingDone) {
        WithReminder { OnboardingScreen(repo) }
        return
    }

    if (reminderOpen) ReminderDialog { reminderOpen = false }

    Scaffold(
        topBar = { ReminderBar { reminderOpen = true } },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i; if (i != 1) reviewFilter = false },
                        icon = { Text(t.emoji, fontSize = 20.sp) },
                        label = { Text(t.label, fontSize = 10.sp, maxLines = 1, softWrap = false) },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad)) {
            when (tab) {
                0 -> HomeScreen(data, repo, update, onReview = { reviewFilter = true; tab = 1 }, onGoTo = { tab = it })
                1 -> TransactionsScreen(data, repo, reviewFilter, onFilterChange = { reviewFilter = it })
                2 -> FixedScreen(data, repo)
                3 -> AccountsScreen(data, repo)
                4 -> WishesScreen(data, repo)
                else -> SettingsScreen(data, repo, onUpdateFound = { update = it })
            }
        }
    }
}
