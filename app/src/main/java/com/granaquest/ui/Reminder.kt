package com.granaquest.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

const val REMINDER_LABEL = "Lembre-se do que realmente importa"

/** Faixa fixa no topo de todas as telas; já inclui o espaço da barra de status. */
@Composable
fun ReminderBar(onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Button(
            onClick = onClick,
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF2A1E00)),
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp).heightIn(min = 44.dp),
        ) {
            Text("🕊️  $REMINDER_LABEL", fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
    }
}

/** Tela cheia com a mensagem. */
@Composable
fun ReminderDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("🕊️", style = MaterialTheme.typography.displaySmall)
                Text(REMINDER_LABEL, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Gold)
                Gap(4)
                MarkdownText(REMINDER_MESSAGE)
                Gap(8)
                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Voltar") }
            }
        }
    }
}

/** Para telas fora do Scaffold principal (ex.: boas-vindas): faixa no topo + conteúdo embaixo. */
@Composable
fun WithReminder(content: @Composable () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ReminderBar { open = true }
        Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.statusBars)) {
            content()
        }
    }
    if (open) ReminderDialog { open = false }
}

const val REMINDER_MESSAGE = """Sua preocupação não é irreal. Inflação, impostos e insegurança econômica pesam de verdade, e sentir medo de perder o que você construiu é humano. Mas há um ponto que talvez te alivie: ansiedade não é pecado nem prova de falta de fé. Pedro afundou na água por causa do medo, e Jesus não o largou. Estendeu a mão primeiro, e só depois falou da pouca fé (Mt 14,29-31). É assim que Ele te vê.

## O que Jesus ensina sobre ansiedade e bens
Em Mt 6,25-34, Ele não diz "não trabalhe nem planeje". Diz para não se afligir, porque o Pai sabe do que você precisa. Dois versículos antes, em Mt 6,19-21, fala dos tesouros: onde está o seu tesouro, aí estará o seu coração. Isso não condena ter bens, mas pergunta o que sustenta a sua paz. Se tudo o que você tem e planeja pode ser derrubado por um governo, seu chão está na mão deles. A fé te convida a colocar o alicerce mais fundo, sem abandonar o cuidado com o que você construiu. Lc 12,15-21 (o rico insensato) vai na mesma linha.

Também vale lembrar que Jesus viveu sob ocupação romana, com impostos pesados, cobradores corruptos e um poder distante. Mesmo assim, não gastou a vida irritado com Roma. Chamou um cobrador de impostos para ser apóstolo, jantou com outro, e respondeu sobre tributo com calma (Mt 22,21). Ele se importava com a justiça, mas não deixou que ela tomasse o lugar do Pai.

## Sobre o ódio e a irritação
Raiva diante da injustiça pode ser legítima, até o próprio Jesus se indignou no Templo. O problema é quando ela vira estado permanente, porque aí te consome mais do que atinge quem você odeia. Jesus pede algo difícil em Mt 5,44: rezar por quem nos prejudica. E São Paulo pede, em 1Tm 2,1-2, orações pelos que governam. Isso não significa aprovar o que fazem nem deixar de cobrar. Significa não deixar que eles ocupem o seu coração. Uma prática concreta é rezar por eles, mesmo que no começo saia seco e sem vontade, pedindo a Deus que cure a sua revolta. Com o tempo isso muda algo por dentro.

## Algumas coisas práticas
* Separe o que você controla do que não controla. Você controla seu voto, sua participação cívica, sua organização financeira, sua comunidade. Não controla Brasília. A famosa oração da serenidade (aceitar o que não posso mudar, coragem para mudar o que posso) cabe muito bem aqui.
* Reduza a dose de notícias e redes políticas. Informar-se é uma coisa, ruminar indignação o dia inteiro é outra. Para muita gente, limitar isso a um horário só já diminui bastante a ansiedade.
* Comece o dia com Deus antes do celular. Algo simples, como o Salmo 23, o Salmo 131 ou Fl 4,6-7 ("não vos inquieteis com nada...").
* Use os sacramentos e um diretor espiritual. A confissão e a Eucaristia ajudam, e conversar com um padre sobre essa relação com os bens materiais pode ser muito esclarecedor.

Se a ansiedade é constante a ponto de afetar seu sono, seu humor ou sua rotina, vale procurar também um psicólogo ou médico. Isso não contradiz a fé. A Igreja valoriza o cuidado da saúde mental, e muitos santos conviveram com angústia profunda. Graça e terapia costumam andar juntas.

Se quiser, posso sugerir uma pequena rotina diária de oração para esses momentos de aflição, ou aprofundar algum desses trechos do Evangelho."""
