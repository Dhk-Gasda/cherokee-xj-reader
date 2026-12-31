# Leitor novo para Jeep Cherokee XJ 98, placa 0.2: roteiro para o revisor

> **Para técnicos.** Dono de XJ sem experiência em eletrônica: comece por [A placa](../docs/pt/4-a-placa.md).

**Situação: projeto feito só no computador. Nenhuma placa foi montada ou medida. Montar é por sua conta e risco: [leia isto antes](READ-BEFORE-BUILDING.md#leia-antes-de-montar-a-placa-02). Não ligar no carro antes dos testes de bancada.**

## O que a placa faz

| Função | Pinos do conector OBD2 |
|---|---|
| Energia do carro (12 V) | 16; terra em 4 e 5 |
| Rede CCD, ler e enviar | 3 (+) e 11 (-) |
| Linhas SCI, padrão Chrysler | 6, 7, 9, 12, 14 e 15 |
| OBD-II ISO 9141-2 | 7 (linha K) e 15 (linha L) |
| Rede PCI (outros Chrysler), sem montar | 2 |
| Tensões de gravação de 12,85 V e 20,6 V | saem em 6, 9, 12 ou 14 |
| Celular | Bluetooth LE e USB-C |

São 235 peças montadas, todas na face de cima, em placa de 120 × 86 mm com 4 camadas: sinais, GND, 3,3 V e sinais. A placa tem um recorte sob a antena do ESP32-S3. O cabo do OBD2 entra por um conector JST XH de 12 vias. A rede PCI (14 peças) tem lugar na placa, mas não é montada, porque a XJ 98 não a usa.

## O que mudou da 0.1 para a 0.2

| Achado da revisão | O que foi feito |
|---|---|
| Cobre sob a antena na camada 3 | Recorte na placa de 48 × 6,3 mm e área sem cobre nas quatro camadas, com verificação própria |
| Placa desligada carrega a rede CCD | Diodo no envio (D10), terminação retirada, entradas de 100 kΩ e diodo nas linhas SCI (D14) |
| Leitura da linha K só abaixo de 0,8 V | Comparador próprio no pino 7 (U12), com limiar que acompanha a bateria |
| Linha L sem resistor para a bateria | 500 Ω com chave própria (Q13), separada da linha K |
| Protetor de entrada pequeno | SM5S24CA, ligado antes do fusível; fusível trocado por um de 60 V |
| Curto na gravação sem limite de corrente | Chave eletrônica U6, com limite de 0,51 A e desligamento travado |
| Leitura da chave GRAVAR perto de acionar a trava | Terceiro contato da chave, lido pelo IO18 com resistores altos |
| Capacitores longe de U2 e U3 | Aproximados, com mais quatro de 100 nF |
| Dados de fábrica | Três marcas de alinhamento, acabamento e cobre definidos, posição de J1 e J2 pelo centro |

A gravação de 12 V e 20 V é montada desde já, por decisão do projeto.

## Decisões que o revisor precisa conhecer

1. **Trava de gravação, em quatro barreiras.**
   - A chave física GRAVAR abre o sinal `ARM`. Sem ela, nada abaixo funciona.
   - O programa precisa alternar o `PROG_EN` (IO38) a 10 kHz ou mais. Um capacitor (C26) e um diodo duplo (D9) transformam isso no `ARM`. Pino parado em qualquer nível, chip travado ou reiniciando: o `ARM` cai em cerca de 20 ms.
   - Sem `ARM`, U6 fica aberto e os trilhos de 12,85 V e 20,6 V ficam sem energia. Na 0.1 eles ficavam na tensão da bateria.
   - Os oito comandos têm o retorno em comum (`PROG_RTN`), que só vai ao GND com o `ARM`.
   - Limite: se o programa travar só em parte e uma rotina ou periférico continuar alternando o IO38, a trava segue ligada. Por isso o pulso não pode vir de um gerador automático (PWM) do chip.
2. **Tudo desligado ao ligar.** Cada comando tem resistor para GND. O IO18, que pode soltar pulso ao ligar, só lê a chave, atrás de 220 kΩ.
3. **Receptor CCD com limiar deslocado.** Muda em +65 mV e volta em +33 mV (CCD+ menos CCD-), com filtro de cerca de 4 µs (conta: 200 kΩ e 22 pF). O repouso da rede fica perto de -11 mV. O chip original da Chrysler (CDP68HC68S1) usa um limiar de até cerca de 120 mV.
4. **Sem terminação CCD.** A rede do carro já tem a dela. Na bancada, pôr 120 Ω entre os fios.
5. **USB e carro ligados juntos.** O diodo D5 impede que o 5 V do notebook volte para o 12 V, e o D34 impede que a energia do carro chegue ao notebook. O terra é comum, sem isolação: com o carro ligado, o notebook deve ficar na bateria, sem carregador, ou usar um isolador USB externo.
6. **Entrada:** protetor SM5S24CA direto no pino 16, depois PTC de 0,75 A e 60 V, diodo contra inversão e chave geral com MOSFET de 60 V. O protetor fica antes do PTC porque a corrente do pior pico passaria dos 10 A que o PTC suporta. Se ele falhar em curto, quem abre é o fusível do carro.
7. **Linhas K e L** têm chaves separadas (IO3 e IO6). O pino 15 pode ir ao módulo do câmbio na XJ 98; por isso a linha L começa desligada e só deve ser usada depois de confirmar isso no carro.

## Valores calculados e simulados

| Ponto | Esperado | Origem |
|---|---|---|
| +6V | 6,37 V | conta |
| +5V | 5,0 V (4,5 a 4,8 V só com USB) | conta |
| +3V3 | 3,3 V | regulador fixo |
| +7V5 | sem tensão (não montado) | |
| VPP | 20,6 V com ARM ligado; cai para zero em alguns segundos com ARM desligado | conta |
| VBB | 12,85 V com VPP em 20,6 V | conta |
| Medidas de bateria, VBB e VPP | tensão dividida por 11 | conta |
| CCD ao enviar, com 60 Ω | 320 mV | simulação |
| CCD com a placa plugada e a chave LIGA desligada | cada fio perto de 2,3 V (2,5 V sem a placa) | simulação |
| Linha K em repouso | perto da bateria | simulação |
| Leitura da linha K | zero até 30% e um a partir de 70% da bateria, de 8 a 16 V | simulação |
| ARM com IO38 alternando a 10 kHz | 2,7 V | simulação |
| ARM com um único pulso em IO38 | no máximo 0,29 V | simulação |
| ARM depois que o IO38 para | abaixo de 0,8 V em cerca de 12 ms e de 0,4 V em cerca de 18 ms | simulação |
| Linha SCI com 20 V ligado e carga de 1 kΩ | 19,8 V | simulação |
| A mesma linha com ARM desligado | 0,9 V (só o resistor de 5 V) | simulação |

As simulações usam modelos simplificados de transistor. Servem para conferir a lógica e os limiares, não o aquecimento nem o ruído.

## O que revisar no papel

1. **Peças novas da 0.2:** U6 (TPS1H200A), U12 (TLV1701 da linha K), D1 (SM5S24CA, encapsulamento desenhado à mão pela folha 98458 da Vishay) e D9 (BAT54S, 1 anodo, 2 catodo, 3 meio). A numeração de U6 e as medidas de D1 foram lidas nas folhas dos fabricantes; a do BAT54S segue o padrão. Os pinos das outras peças já foram conferidos na revisão da 0.1.
2. **Elevador LGS6302 (U4):** indutor de 10 µH e saída cerâmica. A folha usa 4,7 µH e 10 µF. Conferir estabilidade e corrente de pico (limite de 1,5 a 2,1 A). É a única peça importante de um fabricante só.
3. Traçado dos três conversores: área do nó de chaveamento, retorno dos capacitores e trilha de realimentação.
4. Aquecimento de U2, U3 e dos resistores das linhas K (R66 e R67) e L (R77 e R78).
5. Capacitores cerâmicos perdem valor com tensão aplicada. Escolher as peças de 10 µF e 22 µF com isso em conta.
6. Largura das trilhas de 12 V e do retorno, para o pico do elevador.
   A placa tem 912 mm de trilhas de força, das quais 275 mm têm menos de 0,5 mm, em trechos curtos ou de corrente baixa. Conferir cada um. O 20 V troca de face por furos de 0,4 mm, em alguns pontos um só.
7. Área sem cobre em volta da antena, e a caixa: nada de metal em cima dela.
8. Encaixe das peças: USB-C, chaves e conector JST nas bordas.
9. Furos de 0,2 mm sob U2, U3, U6 e U13 (dissipação). São os menores da placa; conferir se o fabricante os faz sem custo extra. As trilhas mais finas têm 0,2 mm e a menor distância é de 0,15 mm, no encapsulamento de U6.
10. Par USB sem impedância controlada. A distância é curta e a velocidade é de 12 Mbit/s, mas convém conferir.
11. **Consumo com a placa dormindo.** O pino 16 tem 12 V o tempo todo. Pela conta, cerca de 1 mA com a chave LIGA ligada (a 0.1 dava cerca de 7 mA), ou menos de 1 Ah por mês. Medir na bancada.
12. **Limite e tempo de U6.** 0,51 A pela conta (R18 de 3,9 kΩ) e cerca de 30 ms até desligar (C24 de 100 nF). Conferir se a carga dos capacitores do elevador ao ligar não dispara a proteção. Depois de um disparo, só volta quando o `ARM` cai e sobe.
13. **Pico do alternador.** O protetor é o que a Vishay indica para esse tipo de pico, mas a conta depende do alternador desta XJ. **Isso não foi testado nem simulado.**
14. **Pulso na CCD ao ligar.** O 5 V sobe antes do 3,3 V, e por um instante a placa pode mandar um nível ativo. Medir com osciloscópio.
15. **Tensão de gravação nos outros pinos SCI.** Na simulação, com 12 V ou 20 V em um pino SCI, R49, R52, R55 e R58 levantam a rede PU5 e levam cerca de 12 a 14 V aos outros pinos SCI. Só ocorre com a GRAVAR ligada e um programa de gravação, que ainda não existe. A 0.3 corrige isso, na simulação, com um diodo por pino e um zener de 5,6 V. Quando o passo 9 for possível, medir também os pinos não escolhidos.

## Verificação automática já feita

- KiCad 7.0.11: nenhuma ligação faltando, nenhum curto e nenhuma distância abaixo do limite. Sobram 207 avisos: 199 de biblioteca não instalada no computador que verificou, 6 do desenho branco de conectores que passam da borda e 2 de rótulo sobre terminal.
- Esquema, placa e lista de ligações conferem entre si, nos 680 terminais.
- Os Gerbers abrem em outro programa (gerbv) e a imagem da face de cima bate com a placa.
- Nomes de 51 peças pequenas não couberam na placa. Estão no desenho de montagem e no arquivo de posições.
- Nenhum cobre na área da antena, nas quatro camadas.
- Conferidas por regra própria: a trava de gravação, a proteção de cada linha e a ausência de caminho do carro para a placa pelo interior dos transistores.
- As posições de montagem são contadas a partir do canto inferior esquerdo da placa. Os Gerbers usam outra origem; alinhar pela borda ou pelas marcas FD1 a FD3. Conferir a rotação das peças na prévia da fábrica.

## Teste de bancada

Usar fonte com limite de corrente. Parar se algum valor sair da faixa.

1. **Sem energia:** medir curto entre GND e cada ponto de teste (+12V, +6V, +5V, +3V3, VPP, VBB).
2. **USB, sem 12 V:** conferir +5V e +3V3. O ponto +12V deve ficar perto de zero.
   Depois, com 12 V ligados e a USB vazia, medir o pino VBUS do conector: deve ficar perto de zero. Repetir com os dois ligados e conferir que não sai corrente para o notebook.
3. **12 V com limite de 100 mA, chave geral desligada:** corrente abaixo de 1 mA. Com a rede CCD simulada (2,5 V por fio, 6,5 kΩ), a tensão em CCD+ e CCD- não pode cair mais de 0,4 V.
4. **Chave geral ligada:** conferir as tensões da tabela, exceto VPP e VBB. Repetir com 9 V, 14,4 V e 16 V.
5. **Inverter a polaridade da fonte, com limite de 100 mA:** a placa não pode consumir nem esquentar.
6. **Gravar o programa da placa**, que só lê (pasta `codigo/programa-da-placa/gravar`, instruções em [LEIA-ME](../codigo/programa-da-placa/programa/LEIA-ME.md)), e conferir o Bluetooth e o USB.
7. **CCD:** injetar 7812,5 bits/s por outra interface CCD ou por um gerador, com 120 Ω entre os fios. Conferir a leitura com 150 mV, com ruído e com um fio solto.
8. **OBD e SCI:** ligar a um simulador ou a outra placa. Conferir níveis e forma de onda. Na linha K, conferir a leitura com o zero em 30% da bateria.
9. **Trava de gravação, com resistor de 1 kΩ em cada pino e nenhum carro.** O programa atual nunca liga essas tensões, então este passo precisa de um programa de teste, que ainda não existe.
   - Chave GRAVAR desligada, todos os comandos ligados: nenhum pino passa de 5,5 V, e VPP e VBB ficam em zero.
   - Chave ligada e IO38 parado em nível alto, depois em nível baixo: o mesmo resultado.
   - Chave ligada e IO38 alternando: conferir um pino de cada vez.
10. **Falhas durante o passo 9:** reiniciar a placa, travar o programa de propósito, cortar a energia e pôr um pino em curto com o GND. A tensão no pino deve sumir em todos os casos, sem peça queimada.
11. **Uma hora ligada em 14,4 V:** medir a temperatura de U1, U2, U3 e L1. Com a gravação ligada, também U4, U5, U6, L2 e L3.
12. **Primeira vez no carro:** só escutar a CCD, com a chave GRAVAR desligada e a linha comparada com um osciloscópio antes e depois de ligar a placa. No teste do OBD, o programa (0.1.2 em diante) usa só a linha K. Se o motor não responder, confirmar primeiro onde o pino 15 está ligado neste carro; só então compilar com a opção `LEITOR_LINHA_L`, que usa também a linha L.

## Antes de gravar no módulo do motor

**Hoje não existe programa para isso: não tente gravar nenhum módulo.** Estas são as regras do projeto para quando a gravação existir. Elas se somam às anteriores: chave GRAVAR ligada, motor desligado, cópia do original guardada e, na primeira vez, um módulo reserva.

1. **Módulo reserva compatível:** comparar com o módulo do carro o código da peça e também a versão do programa gravado nele. Peça igual pode ter programa diferente ou já alterado.
2. **Tensão:** usar fonte firme, ligada durante todo o processo. Quem confere é a medida da própria placa, antes e durante a gravação, e não uma resposta da pessoa. Fora do limite, a placa não começa, e nenhuma tela oferece pular essa conferência. O limite ainda será definido na bancada; o aviso atual de 9 V não serve para isso.
3. **Cópia:** fazer duas leituras completas e só continuar se forem idênticas. Guardar o original antes de apagar qualquer coisa.
4. **Conferência:** verificar cada bloco depois de gravar e, no fim, reler tudo e comparar com o arquivo enviado.
5. **Falhas simuladas no módulo reserva, antes da primeira gravação de verdade:** resposta perdida, demora na resposta e comunicação interrompida. Registrar o resultado.

## O que o revisor deve devolver

- Lista de erros e mudanças, com o motivo.
- Aprovação ou não para fabricar a primeira unidade.
- Medidas da bancada, passo a passo, com o número da placa.
- Preço e prazo para montar 1 e 5 unidades.

## Arquivos do pacote

- `esquema.pdf`: esquema completo.
- `fabricacao/`: Gerbers, furos, lista de peças, posições e desenho de montagem.
- `projeto-kicad/`: esquema e placa editáveis, feitos no KiCad 7.
- `simulacoes/`: circuitos do ngspice.
- `fabricacao/dados-para-a-fabrica.txt`: espessura, cobre, acabamento e observações.
- `fonte/`: programas em Python que geram tudo.
- [Protocolo](../codigo/programa-da-placa/protocolo/protocolo-placa-celular.md): como a placa conversa com o app.

## Licença

O projeto é novo, mas usou como referência o esquema do Chrysler Scanner V2.40, de László Dániel, publicado sob GPLv3. Por segurança, este projeto dá o crédito e segue a mesma licença. Quem vender ou distribuir a placa deve entregar também estes arquivos.
