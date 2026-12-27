# 🪙 Grana Quest

App Android pessoal para organizar as finanças como um jogo: missões mensais, XP, níveis, conquistas e um escudo de emergência para encher.

## O que ele faz

- **Renda e gastos fixos/variáveis**, divididos em potes conforme a estratégia escolhida.
- **Estratégias**: 70/30 turbinado (50 essenciais · 20 estilo de vida · 30 futuro, recomendada), 70/30 clássico, 50/30/20, 6 potes e personalizada.
- **Quanto posso gastar hoje**: o que sobra dos potes de gasto ÷ dias restantes do mês.
- **Balanço patrimonial mês a mês**: um snapshot por mês do que você tem e do que deve, com a evolução e o controle de gastos de cada mês.
- **Medidor de saúde financeira**: nota de 0 a 100 por mês, de Indisciplinado a Exemplar, com o que mais pesou.
- **Contas**: saldo de cada conta, salário somado no 5º dia útil e desconto da fatura e dos fixos no Pix quando você informa o pagamento.
- **Próximos meses**: a fatura importada já cria as parcelas que faltam; somadas aos fixos, mostram quanto sobra em cada mês.
- **Desejos**: diz se o preço cabe no pote da categoria à vista, parcelado ou só mais para frente.
- **Lembretes**: Imposto de Renda, IPVA, IPTU e outros, com aviso no celular e o dinheiro separado antes dos gastos.
- **Captura automática do Nubank**: lê as notificações de compra, Pix e caixinha. Nada sai do celular.
- **Aprende suas categorias**: corrigiu "JOSE DIARISTA" para Contas uma vez, nas próximas já vem certo.
- **Contas fixas pagas pelo Nubank são reconhecidas** (valor igual a um fixo em aberto) e não contam em dobro.
- **Importação de CSV** da fatura ou do extrato do Nubank, para trazer o histórico.
- **Atualização pelo GitHub**: o app checa as Releases deste repositório e instala a versão nova por cima, mantendo os dados.
- **Backup** em JSON.

## A estratégia, em resumo

1. **50% essenciais**: moradia, contas, mercado, transporte, saúde.
2. **20% estilo de vida**: o seu "fazer o que quero".
3. **30% futuro**, nesta ordem:
   1. quitar dívidas caras (rotativo, cheque especial);
   2. reserva de emergência = 6 × gastos essenciais, com liquidez diária;
   3. investimentos de longo prazo.
- **Pague-se primeiro**: cadastre o aporte como gasto fixo (categoria Reserva ou Investimentos) no dia do salário.
- Se os essenciais passarem de 50%, corte do estilo de vida, não do futuro.

## Como publicar uma versão nova

Todo push na branch `main` roda os testes, compila o APK assinado e cria uma Release `v1.0.N`. O app no celular encontra a versão nova sozinho (ou em Ajustes › Verificar agora).

Secrets necessários no repositório: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
A chave (`granaquest-release.jks`) **não pode ser perdida**: sem ela, as atualizações não instalam por cima.

## Compilar localmente

```
./gradlew testDebugUnitTest assembleRelease
```
Requer JDK 17 e Android SDK 35. A assinatura local vem de `keystore.properties` (fora do git).
