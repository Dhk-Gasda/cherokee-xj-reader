#!/bin/sh
# Compila o teste de bancada. Uso: ./compila.sh (placa) ou ./compila.sh simulada (chip simulado, não gravar na placa).
# Precisa do ESP-IDF 5.5.7 com o ambiente já carregado (export.sh).
set -e
cd "$(dirname "$0")"
if [ "$1" = simulada ]; then
  exec idf.py -B build-simulada -D SDKCONFIG=build-simulada/sdkconfig \
    -D "SDKCONFIG_DEFAULTS=sdkconfig.defaults;bancada/sdkconfig.simulada" build
fi
idf.py -B build -D SDKCONFIG=build/sdkconfig build
python -m esptool --chip esp32s3 merge-bin -o build/teste-de-bancada-completo.bin --flash-size 8MB \
  0x0 build/bootloader/bootloader.bin 0x8000 build/partition_table/partition-table.bin 0x20000 build/teste-de-bancada.bin
