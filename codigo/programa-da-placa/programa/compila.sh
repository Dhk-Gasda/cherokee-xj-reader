#!/bin/sh
# Compila o programa. Uso: ./compila.sh (placa) ou ./compila.sh bancada (chip simulado).
# Precisa do ESP-IDF 5.5.7 com o ambiente já carregado (export.sh).
set -e
cd "$(dirname "$0")"
if [ "$1" = bancada ]; then
  # O QEMU só tem duas seriais: uma versão ouve a rede CCD, a outra usa as linhas K e SCI.
  base="sdkconfig.defaults;bancada/sdkconfig.bancada"
  idf.py -B build-bancada -D SDKCONFIG=build-bancada/sdkconfig -D "SDKCONFIG_DEFAULTS=$base" build
  exec idf.py -B build-diagnostico -D SDKCONFIG=build-diagnostico/sdkconfig \
    -D "SDKCONFIG_DEFAULTS=$base;bancada/sdkconfig.diagnostico" build
fi
idf.py -B build -D SDKCONFIG=build/sdkconfig build
python -m esptool --chip esp32s3 merge-bin -o build/leitor-xj-completo.bin --flash-size 8MB \
  0x0 build/bootloader/bootloader.bin 0x8000 build/partition_table/partition-table.bin \
  0xf000 build/ota_data_initial.bin 0x20000 build/leitor-xj.bin
