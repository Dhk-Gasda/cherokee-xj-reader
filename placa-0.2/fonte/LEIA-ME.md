# Como gerar a placa de novo

Precisa do KiCad 7.0.11 com o módulo `pcbnew` do Python. Rodar nesta ordem:

1. `python3 esquema.py leitor-novo.kicad_sch`
2. `python3 placa.py sem-trilhas.kicad_pcb`
3. `python3 finalizar.py sem-trilhas.kicad_pcb trilhas.ses leitor-novo.kicad_pcb verificacao.txt`
4. `python3 verificar.py leitor-novo.kicad_sch leitor-novo.kicad_pcb`
5. `sh fabricar.sh leitor-novo.kicad_pcb fabricacao`

`circuito.py` é a fonte única: peças, ligações e posições. `leitor.pretty` tem o desenho de D1, feito pela folha da Vishay. `trilhas.ses` traz as trilhas feitas pelo Freerouting. Se uma peça mudar de lugar ou de ligação, as trilhas precisam ser refeitas: exportar o DSN, manter as camadas internas fora do roteamento (`use_layer F.Cu B.Cu` na classe) e salvar um novo `trilhas.ses`.
