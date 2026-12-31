# Fonte da placa 0.3

Tudo sai de `circuito.py`. Precisa do KiCad 7 com as bibliotecas e do Freerouting 2.6.0. Os arquivos `posicoes.json` e `trilhas.ses` são os usados nesta versão.

1. Só se mudar o circuito ou o contorno: `g++ -O3 -o arruma arruma.cpp` e `python3 posiciona.py ./arruma 130 31 32 33 34`
2. `python3 placa.py base.kicad_pcb base.dsn`
3. `java -jar freerouting-2.6.0.jar --gui.enabled=false -de base.dsn -do trilhas.ses -mp 25 --router.optimizer.enabled=false`. Conferir no texto de saída que restaram 0 ligações.
4. `python3 finalizar.py trilhas.ses leitor-0.3.kicad_pcb drc.txt` e `python3 esquema.py leitor-0.3.kicad_sch`
5. `python3 verificar.py leitor-0.3.kicad_sch leitor-0.3.kicad_pcb`
6. `sh fabricar.sh leitor-0.3.kicad_pcb fabricacao`

O contorno (`W`, `H` no `circuito.py`) é provisório: refazer com as medidas da tomada OBD.

Simulações, na pasta `simulacoes`, com o ngspice: `python3 robo.py ../fonte 300`. Com `NORMAL=1` na frente, só uso normal.
