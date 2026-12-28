#!/bin/sh
# Compila o núcleo no computador e roda os testes. Uso: testes/roda.sh [caminho/exemplos.json]
set -e
json=${1:+$(realpath "$1")}
cd "$(dirname "$0")"
json=${json:-../../../protocolo/exemplos.json}
mkdir -p saida
python3 gera_exemplos_h.py "$json" > saida/exemplos.h
g++ -std=c++17 -Wall -Wextra -g -O1 -fsanitize=address,undefined -I../components/nucleo/include -Isaida -I. \
  testes.cpp ../components/nucleo/*.cpp -o saida/testes
./saida/testes
