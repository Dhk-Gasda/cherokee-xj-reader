// Pinos do ESP32-S3 na placa própria, versão 0.2. A fonte é placa/fonte/circuito.py; mudou lá, muda aqui.
#pragma once
#include "driver/gpio.h"
#include "driver/uart.h"
#include "sdkconfig.h"

#if CONFIG_LEITOR_BANCADA_DIAGNOSTICO  // o QEMU só liga ao mundo as UARTs 0 e 1
constexpr uart_port_t SERIAL_CCD = UART_NUM_2, SERIAL_DIAGNOSTICO = UART_NUM_1;
#else
constexpr uart_port_t SERIAL_CCD = UART_NUM_1, SERIAL_DIAGNOSTICO = UART_NUM_2;
#endif

constexpr gpio_num_t PINO_VBAT = GPIO_NUM_4;       // bateria dividida por 11
constexpr gpio_num_t PINO_CCD_TX = GPIO_NUM_5;     // alto = rede em repouso
constexpr gpio_num_t PINO_CCD_RX = GPIO_NUM_7;
constexpr gpio_num_t PINO_PCI_TX = GPIO_NUM_15;
constexpr gpio_num_t PINO_LED_AZUL = GPIO_NUM_17;
constexpr gpio_num_t PINO_LED_AMARELO = GPIO_NUM_41;
constexpr gpio_num_t PINO_LED_VERMELHO = GPIO_NUM_42;
constexpr gpio_num_t PINO_BOOT = GPIO_NUM_0;

constexpr gpio_num_t PINO_5V_SCI = GPIO_NUM_8;     // liga os resistores de 5 V das linhas SCI
constexpr gpio_num_t PINO_12V_K = GPIO_NUM_3;      // liga o resistor de 12 V da linha K
constexpr gpio_num_t PINO_12V_L = GPIO_NUM_6;      // o mesmo para a linha L
constexpr gpio_num_t PINO_K_TX = GPIO_NUM_46;      // alto = linha K em nível baixo
constexpr gpio_num_t PINO_L_TX = GPIO_NUM_45;      // alto = linha L em nível baixo
constexpr gpio_num_t PINO_SCI7 = GPIO_NUM_9;       // pino 7 do OBD2, só entrada; pode ficar baixo sem os resistores
constexpr gpio_num_t PINO_SCI6 = GPIO_NUM_11;      // pino 6: envia, configuração A
constexpr gpio_num_t PINO_SCI12 = GPIO_NUM_13;     // pino 12: envia, configuração B

constexpr gpio_num_t PINO_GRAVAR = GPIO_NUM_38;    // só arma a gravação se alternar a 10 kHz; parado, nunca
constexpr gpio_num_t PINO_CHAVE_GRAVAR = GPIO_NUM_18;  // alto = chave GRAVAR ligada; só entrada
constexpr gpio_num_t PINOS_GRAVACAO[] = {
    GPIO_NUM_21, GPIO_NUM_47, GPIO_NUM_48, GPIO_NUM_35, GPIO_NUM_36, GPIO_NUM_37, GPIO_NUM_39, GPIO_NUM_40,
};
