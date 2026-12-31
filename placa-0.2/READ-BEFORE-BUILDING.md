# Read this before building board 0.2

*[Em português, mais abaixo](#leia-antes-de-montar-a-placa-02)*

**You are welcome to build it and test it. Please do, and tell us what happened.** Just know what you are getting.

> **Experimental board, at your own risk.** Nobody has built or tested version 0.2. It exists only as a design, checked by calculation and simulation. It may not work, and it may damage the vehicle, the computer or itself.
>
> - It has circuits that generate **12 V and 20 V programming voltages**. On the vehicle, a fault in them can burn the engine module.
> - It is provided **as is, with no warranty of any kind**. To the extent the law allows, the author is not liable for any damage from building or using it. See sections 15 and 16 of the [GPLv3](LICENCA-GPLv3.txt).
> - If you are not used to electronics, build it with someone who is.

## The safe order

1. **Review** the schematic and the known open points in the [reviewer's guide](../docs/en/technical/board-review-guide.md).
2. **Order one unit first**, using the [factory data](../docs/en/technical/board-files.md).
3. **Test on the bench, with no vehicle**, following the guide's bench test in order: steps 1 to 8, then step 11. Use a supply with a current limit. Stop if any value leaves its range. Skip steps 9 and 10: they need test firmware that does not exist yet.
4. **Only then go to the vehicle**, at first just listening to the CCD network. Avoid starting with your only car. Run the laptop on battery, without the charger, because the ground is shared.
5. **Report the result**, good or bad, with the measurements: [open an issue](https://github.com/Dhk-Gasda/cherokee-xj-reader/issues/new/choose).

**Keep the GRAVAR (program) switch off at all times on the vehicle, and do not try to program any module.** There is no software for it, and today nobody can validate those circuits or their interlock.

## Recommended: build it read-only, without U6

If you only want to read the vehicle, leave out **U6 (TPS1H200A)**. By the schematic, it is the only part that feeds the 12.85 V and 20.6 V circuits, so without it those voltages should never exist on the board. CCD, OBD2 and SCI reading do not depend on it. This was checked on the schematic, not on a built board.

- Ask the factory to leave out **the part and its solder paste**. Pins 7 and 8 are neighbors, and a solder bridge between them would power the circuit even without the part.
- On the bench, with 12 V on and GRAVAR off, measure the VPP and VBB test points. **Both must read zero** before the board goes near a vehicle.
- Keep GRAVAR off anyway.
- This board will not be able to program modules in the future, unless U6 is soldered later.

## Which firmware to use

Flash version **0.1.7** over USB from the start: the complete file is in `codigo/programa-da-placa/gravar`, and the steps are in the [firmware notes](../docs/en/technical/board-firmware.md). From then on, the app can update the board over Bluetooth.

## What we already know

None of this was measured. It comes from calculation and simulation.

- **C28:** use 47 pF, 50 V, 0603 (the same part as C35) instead of the 22 pF in the parts list. In simulation with heavy noise, the CCD receiver read 713 of 720 messages, against 657 with 22 pF.
- **Known fault: programming voltage reaches the other SCI pins.** In simulation, with 12 V or 20 V on one SCI pin, the 5 V pull-up resistors (R49, R52, R55 and R58) carry about 12 to 14 V to the other SCI pins. It takes the GRAVAR switch on and programming software, which does not exist yet. It does not affect reading. [Version 0.3](../placa-0.3/READ-FIRST.md) fixes this, in simulation, with one diode per pin and a 5.6 V zener. Board 0.2 has no place for them, so do not use 0.2 for programming.
- **Pulse at power-up:** the 5 V rises before the 3.3 V, and in simulation the board sends a pulse of about 0.6 V on the CCD network. Measure it with an oscilloscope on the bench before going to the vehicle.
- **Alternator surge:** the input protector was neither tested nor simulated.
- **PCI network:** leave its 14 parts out. They are not in the parts list.
- **Assembly:** check the rotation of the parts in the factory's preview.
- **Note in the schematic:** it says, in Portuguese, not to manufacture before an engineer's review. That review is still the best first step.

---

# Leia antes de montar a placa 0.2

**Pode fabricar e testar à vontade. Queremos que você faça isso e conte o que aconteceu.** Só saiba o que está recebendo.

> **Placa experimental, por sua conta e risco.** Ninguém montou nem testou a versão 0.2. Ela só existe como projeto, conferido por conta e simulação. Pode não funcionar, e pode danificar o carro, o computador ou ela mesma.
>
> - Ela tem circuitos que geram **tensões de gravação de 12 V e 20 V**. No carro, um defeito neles pode queimar o módulo do motor.
> - Ela é fornecida **como está, sem nenhum tipo de garantia**. Até onde a lei permitir, o autor não responde por danos causados por montar ou usar a placa. Veja as seções 15 e 16 da [GPLv3](LICENCA-GPLv3.txt).
> - Se você não tem prática com eletrônica, monte com alguém que tenha.

## A ordem segura

1. **Revise** o esquema e os pontos em aberto no [roteiro do revisor](roteiro-revisao-e-bancada.md).
2. **Peça uma unidade primeiro**, com os [dados para a fábrica](fabricacao/dados-para-a-fabrica.txt).
3. **Teste na bancada, sem carro**, seguindo na ordem o teste de bancada do roteiro: passos 1 a 8 e depois o 11. Use fonte com limite de corrente. Pare se algum valor sair da faixa. Pule os passos 9 e 10: eles pedem um programa de teste que ainda não existe.
4. **Só então vá para o carro**, primeiro apenas escutando a rede CCD. Evite começar pelo seu único carro. Use o notebook na bateria, sem carregador, porque o terra é comum.
5. **Conte o resultado**, bom ou ruim, com as medidas: [abra um relato](https://github.com/Dhk-Gasda/cherokee-xj-reader/issues/new/choose).

**No carro, deixe a chave GRAVAR sempre desligada e não tente gravar nenhum módulo.** Não existe programa para isso, e hoje ninguém consegue validar esses circuitos nem a trava deles.

## Recomendado: montar só para leitura, sem o U6

Se você só quer ler o carro, deixe de fora o **U6 (TPS1H200A)**. Pelo esquema, ele é a única peça que alimenta os circuitos de 12,85 V e 20,6 V. Sem ele, essas tensões não devem existir na placa. A leitura da CCD, do OBD2 e da SCI não depende dele. Isso foi conferido no esquema, não em uma placa montada.

- Peça à fábrica para deixar de fora **a peça e a pasta de solda dela**. Os pinos 7 e 8 são vizinhos, e um pingo de solda entre eles ligaria o circuito mesmo sem a peça.
- Na bancada, com 12 V ligados e a GRAVAR desligada, meça os pontos VPP e VBB. **Os dois têm que dar zero** antes de a placa chegar perto de um carro.
- Deixe a GRAVAR desligada do mesmo jeito.
- Essa placa não poderá gravar módulos no futuro, a não ser que o U6 seja soldado depois.

## Qual programa gravar

Grave já a versão **0.1.7** pela USB: o arquivo completo está em `codigo/programa-da-placa/gravar`, e o passo a passo, no [LEIA-ME](../codigo/programa-da-placa/programa/LEIA-ME.md). Dali em diante, o app consegue atualizar a placa por Bluetooth.

## O que já sabemos

Nada disto foi medido. Vem de conta e simulação.

- **C28:** use 47 pF, 50 V, 0603 (a mesma peça do C35) no lugar dos 22 pF da lista. Na simulação com ruído alto, o receptor da CCD leu 713 de 720 mensagens, contra 657 com 22 pF.
- **Defeito conhecido: a tensão de gravação chega aos outros pinos SCI.** Na simulação, com 12 V ou 20 V em um pino SCI, os resistores de 5 V (R49, R52, R55 e R58) levam cerca de 12 a 14 V aos outros pinos SCI. Só acontece com a chave GRAVAR ligada e um programa de gravação, que ainda não existe. Não atrapalha a leitura. A [versão 0.3](../placa-0.3/READ-FIRST.md#leia-antes-placa-03) corrige isso, na simulação, com um diodo por pino e um zener de 5,6 V. A placa 0.2 não tem lugar para eles, então não use a 0.2 para gravar.
- **Pulso ao ligar:** os 5 V sobem antes dos 3,3 V e, na simulação, a placa solta um pulso de cerca de 0,6 V na rede CCD. Meça com osciloscópio na bancada antes de ir para o carro.
- **Pico do alternador:** o protetor de entrada não foi testado nem simulado.
- **Rede PCI:** não monte as 14 peças dela. Elas não estão na lista.
- **Montagem:** confira a rotação das peças na prévia da fábrica.
- **Nota no esquema:** ele diz para não fabricar antes da revisão de um técnico. Essa revisão continua sendo o melhor primeiro passo.
