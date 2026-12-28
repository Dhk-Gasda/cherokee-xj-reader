#!/bin/sh
# Roda o bot. Uso: testes/bot.sh [segundos]   (precisa de clang com libFuzzer)
set -e
cd "$(dirname "$0")"
mkdir -p saida/bot
clang++ -std=c++17 -g -O1 -fsanitize=fuzzer,address,undefined -fno-sanitize-recover=undefined -I../components/nucleo/include \
  bot.cpp ../components/nucleo/*.cpp -o saida/bot-placa
cd saida
./bot-placa -max_total_time="${1:-300}" -max_len=600 -timeout=20 -print_final_stats=1 bot
