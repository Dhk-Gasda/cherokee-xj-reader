# Robôs que procuram erros · Bug-hunting robots

**Programa da placa · Board firmware.** Copie `bot.cpp` e `bot.sh` para `testes/` do programa da placa 0.1.7 e rode `sh bot.sh 60`
(segundos). Precisa de clang com libFuzzer. *Copy both files into the firmware's `testes/` folder and run `sh bot.sh 60`.*

**Circuito da placa 0.2 · Board circuit.** `python3 robo.py PASTA-fonte 3000` monta a placa inteira no ngspice a partir de `placa-0.2/fonte/circuito.py`.
`NORMAL=1` sorteia só situações de uso normal; `ZENER=1` inclui a correção proposta para a 0.3. Precisa de Python 3.12 ou mais novo e ngspice.
*Builds the whole board in ngspice from `circuito.py`. `NORMAL=1` draws only everyday situations; `ZENER=1` adds the fix proposed for 0.3.*

**App e Windows.** Os robôs estão nos testes do código (`bot/` e `RoboTest.kt`). `BOT_SECONDS` aumenta o tempo e `BOT_SEED` muda o sorteio.
*The app and Windows robots live with the tests in the source code. `BOT_SECONDS` makes them run longer, `BOT_SEED` changes the draw.*

É simulação com modelos simplificados: não substitui a bancada nem o carro. *Simulation only: it does not replace the bench or the car.*
