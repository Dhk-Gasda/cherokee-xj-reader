# Como testar o app

O app tem português e inglês e segue o idioma do celular. Para trocar, use **Idioma · Language** na aba **Carro**. Na mesma aba, **Unidades** troca entre métrico e imperial; sem escolha, segue o país do celular.

![Três telas do app: painel, check-up com possíveis falhas e análise de viagem](../imagens/telas-do-app-simuladas.png)

*Telas reais do app 1.8.0, com dados simulados: painel, check-up e análise de viagem. Nenhum carro foi lido. Esta simulação usa a nossa placa; um leitor comum mostra menos, sem pressão do óleo nem nível do tanque. O "(?)" marca leituras ainda não confirmadas no carro.*

## O que precisa

- Celular com **Android 8** ou mais novo.
- Cherokee XJ com tomada OBD2. Os limites do app foram pensados para a 4.0 de 1998. De outros anos, conte como foi.
- Leitor compatível com **ELM327**, de **Bluetooth clássico**, que aceite **ISO 9141-2**.

**Cuidado na compra do leitor:** os de Wi-Fi e os que são só Bluetooth LE (também chamado BLE ou 4.0, muito usado com iPhone) não funcionam com este app. Pergunte ao vendedor se ele aparece na lista de Bluetooth do Android para parear.

## 1. Conheça sem o carro

1. No celular, abra `instalar/cherokee-xj-1.9.0.apk`. O Android vai pedir permissão para instalar um app de fora da loja.
2. Na aba **Carro**, ligue **Modo de teste**, perto do fim da tela.
3. Na lista de leitores, escolha **Cherokee simulada** e toque em **Conectar**.
4. Passeie pelas abas. Os números são inventados.
5. Desligue o **Modo de teste** antes de ir para o carro.

Só isso já ajuda: conte se o app abriu, o modelo do celular e o que ficou confuso.

## 2. Ligue no carro, parado

1. Com a chave desligada, encaixe o leitor na tomada OBD2.
2. Vire a chave, sem dar partida.
3. Pareie o leitor nas configurações de Bluetooth do Android. A senha costuma ser 1234 ou 0000.
4. No app, escolha o leitor e toque em **Conectar**.
5. Com o motor frio, veja se a temperatura da água está perto da temperatura do dia.
6. Dê a partida. Compare rotação e temperatura com os ponteiros até o motor esquentar.

Faça a partida em lugar aberto. Não use outro aparelho de diagnóstico ao mesmo tempo.

## 3. Rode um pouco

1. Confira se a faixa no alto do app diz **Vigiando**.
2. Deixe o celular no suporte e não mexa nele dirigindo.
3. Depois, com o carro parado, compare a velocidade gravada com a de um GPS.

**Se o app e o painel discordarem, confie no painel.**

### Consertou alguma coisa? Compare antes e depois

Desde a 1.9.0, o app compara duas viagens. Grave uma antes do conserto e outra depois. Na aba **Check-up**, abra a mais nova e toque em **Antes e depois: comparar com…**. Ele mostra o que sumiu, o que melhorou ou piorou, o próximo suspeito, um teste barato antes de trocar peça e o que ainda falta.

- **O que gravar:** nas duas viagens, com o motor quente, faça três acelerações até o fim do pedal, de uns 10 segundos, saindo da mesma velocidade. Só em lugar seguro, dentro do limite e sem ninguém mexer no celular. Não faça se o carro estiver esquentando ou com problema de freio, direção ou pneu.
- **Para conhecer sem o carro:** com o **Modo de teste** ligado, grave uma viagem com a **Placa própria simulada, fraca com o pé embaixo** e outra com a **Placa própria simulada, depois do conserto**.
- **Quanto vale:** só foi testado com viagens simuladas. O resultado é uma pista, não um diagnóstico.

![Duas telas da comparação: uma viagem que piorou e outra que melhorou](../imagens/comparacao-simulada.png)

*Telas reais do app 1.9.0, com viagens simuladas. Nenhum carro foi lido.*

## 4. Tire o leitor

Ao terminar, tire o leitor da tomada. Ela tem energia o tempo todo, e o leitor pode gastar a bateria com o carro parado.

## Se não conectar

| O que acontece | Tente |
|---|---|
| O leitor não aparece no Bluetooth | Confira se a luz dele acende. Se não, veja o encaixe e o fusível da tomada |
| Aparece, mas o app não conecta | Feche outros aplicativos que usem o leitor |
| Conecta, mas não traz dados | Confira se a chave está ligada. Teste o leitor em outro carro |

Anote o que aconteceu, mesmo sem resolver. Leitor que não funciona também é resultado.

## O que contar

Mande pelo [formulário de relato](https://github.com/Dhk-Gasda/cherokee-xj-reader/issues/new/choose). Ele pede uma conta gratuita do GitHub, e o que você mandar fica público. Se veio de um grupo ou fórum, pode responder por lá também.

Copie e preencha:

```
Ano e motor da XJ:
Câmbio:
Celular e versão do Android:
Versão, idioma e unidades do app:
Marca e modelo do leitor:
Conectou? Qual protocolo apareceu?
Dados que apareceram:
Dados que não apareceram:
O que estava diferente do painel:
O que ficou confuso ou o que você mudaria:
```

## Antes de mandar um arquivo ou uma foto

- As viagens guardam **por onde você passou**. Desde a 1.8.2, elas ficam fora do backup do Android na nuvem. Se você usou uma versão mais antiga, atualize.
- O app pode mostrar o **número do chassi**, e o registro da rede pode guardá-lo.
- Não publique isso em grupo ou fórum. Uma foto da tela sem o chassi costuma bastar.
- Deixe **Acesso pela internet** desligado durante os testes.
