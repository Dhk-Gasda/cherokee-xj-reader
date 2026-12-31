#!/bin/sh
# Gera os arquivos para revisão e orçamento. Uso: sh fabricar.sh leitor-0.3.kicad_pcb pasta-de-saida
set -e
aqui=$(dirname "$0")
mkdir -p "$2/gerber"
kicad-cli pcb export gerbers --subtract-soldermask -l F.Cu,In1.Cu,In2.Cu,In3.Cu,In4.Cu,B.Cu,F.Paste,B.Paste,F.SilkS,B.SilkS,F.Mask,B.Mask,Edge.Cuts -o "$2/gerber/" "$1"
kicad-cli pcb export drill --format excellon --excellon-separate-th --generate-map --map-format pdf -o "$2/gerber/" "$1"
python3 "$aqui/lista.py" "$2/lista-de-pecas.csv" "$2/posicoes-montagem.csv"
kicad-cli pcb export pdf -l F.Fab,Edge.Cuts --include-border-title -o "$2/montagem-face-de-cima.pdf" "$1"
kicad-cli pcb export pdf -l B.Fab,Edge.Cuts --mirror --include-border-title -o "$2/montagem-face-de-baixo.pdf" "$1" || kicad-cli pcb export pdf -l B.Fab,Edge.Cuts --include-border-title -o "$2/montagem-face-de-baixo.pdf" "$1"
cat > "$2/dados-para-a-fabrica.txt" <<'FIM'
Leitor XJ, placa 0.3 (prototipo experimental, nunca montado nem testado; por conta e risco de quem fabrica)

CONTORNO PROVISORIO: serve para revisao e orcamento. NAO FABRICAR antes de confirmar as medidas em volta da tomada OBD.

Placa: 45 x 65 mm, 6 camadas, FR-4, 1,6 mm. A antena do modulo ESP32 passa 6,3 mm da borda de cima.
Cobre: 1 oz (35 um) nas faces externas e 0,5 oz (17,5 um) nas internas.
Ordem das camadas: F_Cu (sinais), In1_Cu (GND), In2_Cu (sinais), In3_Cu (sinais), In4_Cu (3,3 V), B_Cu (sinais).
Acabamento: ENIG. Mascara verde, desenho branco. Vias cobertas pela mascara.
Menor trilha 0,15 mm, menor distancia 0,13 mm, menor furo 0,2 mm (so nas areas de dissipacao de U2, U3, U6 e U13).
Teste eletrico de todas as ligacoes: sim.

Montagem: pecas nas DUAS faces. J1 (tomada OBD), as abas de J3 (USB) e os pinos-guia de SW1 e SW2 passam pela placa.
J1 e soldado a mao depois da montagem automatica.
As posicoes contam do canto inferior esquerdo da placa, vista de cima, nas duas faces.
Tres marcas de alinhamento em cada face: FD1 a FD3 em cima, FD4 a FD6 embaixo.
Conferir a rotacao das pecas na previa da montagem, principalmente as da face de baixo.
O codigo de fabricante dos resistores, capacitores e LEDs fica a escolha do montador, dentro da especificacao da lista.
FIM
