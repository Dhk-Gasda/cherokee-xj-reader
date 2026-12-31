#!/bin/sh
# Testa os comandos e as travas no computador, com uma placa simulada.
set -e
cd "$(dirname "$0")"
mkdir -p saida
g++ -std=c++17 -Wall -Wextra -g -O1 -fsanitize=address,undefined -I../components/nucleo/include testes.cpp ../components/nucleo/*.cpp -o saida/testes
./saida/testes
