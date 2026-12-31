# Leitor para Jeep Cherokee XJ 98, placa 0.3: roteiro para o revisor

> **Para técnicos.** Placa experimental, desenhada e conferida só no computador. **Nenhuma foi fabricada, montada ou medida.** Montar é por conta e risco de quem monta.
>
> **O contorno é provisório.** Falta medir o espaço em volta da tomada OBD do carro. Por isso os arquivos de fabricação ainda não estão nesta página. **Não fabricar ainda.**

## O que mudou da 0.2 para a 0.3

Os nomes das peças são os mesmos da 0.2. Número que falta é peça retirada; peça nova tem número alto.

| Assunto | Na 0.2 | Na 0.3 | Como foi conferido |
|---|---|---|---|
| Tensão de gravação nos outros pinos SCI | Com 20 V em um pino, os vizinhos subiam a cerca de 14 V por R49, R52, R55 e R58 | Um diodo por resistor (D35 e D36, BAT54A) isola cada pino. O zener D37 (5,6 V) segura a rede PU5 se um diodo falhar em curto. D14 saiu | Simulação: vizinhos em 4,4 V; com um diodo em curto, até 4,9 V |
| Pulso na CCD ao ligar | Os 5 V sobem antes dos 3,3 V e a placa soltava um pulso de cerca de 0,6 V | U8 (74AHCT1G32) e U9 (74AHCT1G02) só enviam com CCD_OFF baixo. CCD_OFF só desce com a chave GRAVAR ligada **e** os 3,3 V firmes há 0,2 s (Q26 e U15, TLV803S) | Simulação ligando e desligando, com a chave nas duas posições: sem pulso |
| Filtro da CCD | C28 de 22 pF | C28 de 47 pF | Limiares iguais aos da 0.2 (+65 e +33 mV) na simulação |
| Medida da bateria | Depois do fusível F1, divisor de 1% | Direto no pino 16, em dois divisores de 0,1% (IO4 e IO15), com referência de 1,225 V no IO16 (U16, LM4041) | Conta: erro estimado de ±0,13 V em 14 V, contra ±0,7 V na 0.2 |
| Ligação com o carro | Cabo e conector JST | Tomada OBD2 macho soldada na placa (J1) | Medidas de dois desenhos independentes; conferir com a peça comprada |
| Tamanho | 120 x 86 mm, 4 camadas, um lado | 45 x 65 mm, 6 camadas, dois lados. A antena passa 6,3 mm da borda | 245 peças montadas (108 em cima, 137 embaixo). Todas as ligações fechadas e zero erros no DRC do KiCad 7, com as bibliotecas instaladas |
| Rede PCI (pino 2) | 14 peças com lugar, sem montar | Retirada: a XJ 98 não usa | |
| Capacitor de entrada C2 | 100 µF, 10,5 mm de altura | 33 µF 50 V híbrido, 7,7 mm (EEH-ZC1H330XP) | Conferir na bancada |
| Resistores e capacitores pequenos | 0603 | 0402 | |
| Serial J2, botões | Barra de pinos, TL3342 | Pontos de teste TX e RX, botões B3U-1000P | |

**Programa da placa:** os pinos usados pelo 0.1.7 não mudaram, então pelo esquema ele deve funcionar na 0.3 só para leitura. Ele ainda não usa a segunda medida nem a referência.

## O que a medida nova da bateria permite

A regra do projeto é só gravar com fonte firme e tensão medida pela placa, sem opção de pular. A placa agora mede o pino 16 por dois caminhos, em dois conversores do chip, e lê uma referência conhecida. O programa de gravação, que ainda não existe, deve:

1. ler IO15 e IO16 no mesmo conversor e calcular bateria = 11 × 1,225 V × (IO15 ÷ IO16);
2. comparar com IO4 e recusar se as duas discordarem;
3. recusar abaixo do limite, **que ainda será definido na bancada**.

É a tensão no conector OBD, não a tensão dentro do módulo do motor.

## O que revisar no papel

1. **Pinagem das peças novas.** Lidas nas folhas do fabricante: U8, U9, U15 e U16. **D35 e D36 (BAT54A) seguem a pinagem padrão, 1 e 2 catodos e 3 anodo comum: conferir na folha.**
2. **J1.** O desenho segue pinos a 4,00 mm e fileiras a 3,00 mm, com o corpo a 2,25 mm da primeira fileira. Há versões parecidas à venda com outras medidas. Comprar a peça antes de fabricar a placa.
3. **U4 (LGS6302):** a folha usa 4,7 µH e 10 µF, e o circuito tem 10 µH. Não consegui abrir a folha para rever. Conferir estabilidade e corrente de pico.
4. **Traçado feito por programa.** Posição por otimização automática e trilhas pelo Freerouting. As trilhas de força têm 0,4 mm ou mais, com 1 mm no total abaixo disso. Do pino 16 até D1 há cobre largo em quatro camadas. Conferir os laços dos três conversores, o retorno dos capacitores e se 0,4 mm basta em +12V, +5V, +6V, VPP e VBB, principalmente nas camadas internas, de cobre mais fino.
5. **Aquecimento.** A área é menos de um terço da 0.2, com quase as mesmas peças. Nada foi simulado sobre temperatura. Atenção a D1, U1, U2, U3 e aos resistores R66, R67, R77 e R78.
6. **C2 menor:** conferir partida, ruído e queda ao ligar a gravação.
7. **24 V na bateria com uma linha em curto:** R66, R67, R77 e R78 passam de 0,5 W, e aguentam 0,25 W. Já era assim na 0.2. Não ocorre em uso normal.
8. **Pico do alternador:** D1 é o mesmo da 0.2. Não foi testado nem simulado.
9. **Antena:** a caixa não pode ter metal em volta da ponta que sai da placa.
10. **Consumo dormindo:** pela conta, cerca de 0,2 mA a mais que na 0.2, por causa das medidas novas. Medir.

## Teste de bancada

Precisa do programa de teste, na pasta `programa-de-teste-0.1`. Os comandos abaixo, `ASSIM`, são digitados nele, em um terminal serial pela USB-C. **Ele também nunca rodou em uma placa:** se um resultado parecer estranho, desconfiar dos dois.

Três pontos de teste ficaram sem nome escrito, por falta de espaço: TP1 (12V), TP10 (VPP) e TP12 (TRAVA). Achar pelo número no [PDF de montagem da face de baixo](montagem/montagem-face-de-baixo.pdf).

Usar fonte com limite de corrente e notebook sem o carregador. Parar se algum valor sair da faixa. Os passos 1 a 11 vêm antes de qualquer carro.

1. **Sem energia:** medir curto entre GND e cada ponto de teste (12V, 6V, 5V, 3V3, VPP, VBB).
2. **USB, sem 12 V:** conferir 5V (4,5 a 4,8 V) e 3V3. O ponto 12V deve ficar perto de zero. Gravar o programa de teste e rodar `LUZES` e `MEDE`. Depois, com 12 V e a USB vazia, o VBUS deve ficar perto de zero.
3. **12 V com limite de 100 mA, chave LIGA desligada:** corrente abaixo de 1 mA. Inverter a polaridade: a placa não pode consumir nem esquentar.
4. **Chave LIGA ligada, limite de 500 mA:** conferir 6V (6,37 V), 5V e 3V3 com 9, 12,6, 14,4 e 16 V. VPP e VBB em zero.
5. **Medida da bateria.** Com multímetro no pino 16, anotar o que `MEDE` mostra de 9 a 16 V. A tensão corrigida deve ficar a menos de 0,15 V do multímetro, e a referência perto de 1225 mV.
6. **Pulso na CCD.** Osciloscópio entre os pinos 3 e 11, com 120 Ω entre eles e 2,5 V em cada um por 6,5 kΩ. Ligar e desligar a placa 20 vezes, com a GRAVAR desligada e depois ligada. **Nenhum pulso acima de 20 mV.** O ponto TRAVA deve ficar em 5 V com a GRAVAR desligada e só descer cerca de 0,2 s depois de ligar com ela ligada. Depois, `SEM CARRO` e `CCD ENVIA`: com a GRAVAR desligada, nada pode aparecer no osciloscópio; com ela ligada, as 20 mensagens devem voltar, com cerca de 0,32 V se houver 60 Ω no total.
7. **Leitura da CCD:** injetar 7812,5 bits/s, com 150 mV, com ruído e com um fio solto. `CCD OUVE 30` conta as mensagens certas e as erradas.
8. **Linhas da tomada.** Com nada ligado nos pinos, `SEM CARRO`, `LINHAS`, `LINHA K` e `LINHA L`. Depois `PINO 6`, `PINO 7`, `PINO 9`, `PINO 12`, `PINO 14` e `PINO 15`, com o multímetro: o pino pedido perto de zero e os outros entre 4,4 e 5 V. A conversa OBD com um simulador é feita com o programa normal, no fim.
9. **Trava de gravação, sem carro, com um resistor de 1 kΩ e 1 W do pino ao GND em 6, 9, 12 e 14.** Limite da fonte em 1 A. Digitar `SEM CARRO` antes.
   - `TRAVA CHAVE`, com a GRAVAR desligada: todos os comandos ligados. Nenhum pino passa de 5,5 V, e VPP e VBB ficam em zero.
   - `TRAVA ALTO` e `TRAVA BAIXO`, com a GRAVAR ligada e o IO38 parado: o mesmo resultado. **Se um destes três falhar, não seguir.**
   - `GRAVA 12 6`, `GRAVA 20 6` e o mesmo para 9, 12 e 14: um pino de cada vez, perto de 12 V e de 19,8 V. Os outros três não podem passar de 5,5 V.
   - Trocar os resistores dos três pinos não escolhidos por 47 kΩ e repetir, para cada pino. **Nenhum dos outros pode passar de 5,5 V.** É a correção principal da 0.3.
10. **Falhas com a tensão ligada.** Osciloscópio no pino. A tensão deve sumir em todos os casos.
    - `GRAVA 20 6 REINICIA`.
    - `GRAVA 20 6 CONGELA`: deve sumir em até 0,1 s, e a placa deve reiniciar sozinha em cerca de 3 s.
    - `GRAVA 20 6 30` e, durante o teste, desligar a chave GRAVAR. Repetir cortando a energia, tirando o cabo USB e baixando a fonte para menos de 11 V.
    - `GRAVA 20 6 CURTO`, com o pino em curto com o GND. Só depois de tudo o que vem antes dar certo.
11. **Consumo e calor.** `DORME 60`, tirar a USB e medir a corrente da fonte: pela conta, pouco mais de 1 mA. Depois gravar o programa normal e deixar a placa uma hora ligada em 14,4 V, dentro da caixa. Medir a temperatura de U1, U2, U3, L1 e D1.
12. **Voltar ao programa normal** (`leitor-xj-completo.bin`), se ainda não voltou, e conferir a conversa OBD com um simulador. O programa de teste não vai para o carro.
13. **Primeira vez no carro:** só escutar a CCD, com a GRAVAR desligada.

**Hoje não existe programa para gravar módulo nenhum: não tente.** As regras do projeto para quando existir estão no [roteiro da 0.2](../placa-0.2/roteiro-revisao-e-bancada.md#antes-de-gravar-no-módulo-do-motor), e continuam valendo.

## O que as simulações não cobrem

Usam modelos simplificados. Não provam aquecimento, ruído, picos rápidos, rádio, montagem nem a resposta do carro. A revisão por técnico e a bancada continuam obrigatórias.

## Licença

GPLv3, como a 0.2. O projeto usou como referência o Chrysler Scanner V2.40, de László Dániel.
