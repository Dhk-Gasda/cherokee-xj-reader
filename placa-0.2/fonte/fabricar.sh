#!/bin/sh
# Gera os arquivos de fabricação. Uso: sh fabricar.sh leitor-novo.kicad_pcb pasta-de-saida
set -e
aqui=$(dirname "$0")
mkdir -p "$2/gerber"
kicad-cli pcb export gerbers --subtract-soldermask -l F.Cu,In1.Cu,In2.Cu,B.Cu,F.Paste,F.SilkS,B.SilkS,F.Mask,B.Mask,Edge.Cuts -o "$2/gerber/" "$1"
kicad-cli pcb export drill --format excellon --excellon-separate-th --generate-map --map-format pdf -o "$2/gerber/" "$1"
python3 "$aqui/lista.py" "$2/lista-de-pecas.csv" "$2/posicoes-montagem.csv"
kicad-cli pcb export pdf -l F.Fab,F.Courtyard,Edge.Cuts --include-border-title -o "$2/desenho-de-montagem.pdf" "$1" || true
cat > "$2/dados-para-a-fabrica.txt" <<'FIM'
Leitor XJ, placa 0.2 (prototipo experimental, nunca montado nem testado; por conta e risco de quem fabrica)

Placa: 120 x 86 mm, 4 camadas, FR-4, 1,6 mm, com recorte de 48 x 6,3 mm na borda de cima, sob a antena.
Cobre: 1 oz (35 um) nas faces externas e 0,5 oz (17,5 um) nas internas.
Ordem das camadas: F_Cu (sinais), In1_Cu (GND), In2_Cu (3,3 V), B_Cu (sinais).
Acabamento: ENIG. Mascara verde, desenho branco.
Menor trilha 0,2 mm, menor distancia 0,15 mm, menor furo 0,2 mm (so sob U2, U3, U6 e U13).
Teste eletrico de todas as ligacoes: sim.

Montagem: todas as pecas na face de cima. J1, J2 e as abas de J3 passam pela placa.
As posicoes contam do canto inferior esquerdo da placa. J1 e J2 estao pelo centro da peca.
Tres marcas de alinhamento: FD1, FD2 e FD3.
Conferir a rotacao das pecas na previa da montagem.
NAO MONTAR as 14 pecas da rede PCI, marcadas assim no esquema e ausentes da lista e das posicoes.
O codigo de fabricante dos resistores, capacitores e LEDs fica a escolha do montador, dentro da especificacao da lista.
FIM
