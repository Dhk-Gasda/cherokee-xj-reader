// Pinos do ESP32-S3 na placa 0.3. A fonte é fonte/circuito.py da placa; mudou lá, muda aqui.
#pragma once
#include "driver/gpio.h"

constexpr gpio_num_t PINO_VBB = GPIO_NUM_1, PINO_VPP = GPIO_NUM_2;            // divididos por 11
constexpr gpio_num_t PINO_VBAT = GPIO_NUM_4, PINO_VBAT2 = GPIO_NUM_15;        // divididos por 11
constexpr gpio_num_t PINO_REFERENCIA = GPIO_NUM_16;                           // 1,225 V
constexpr gpio_num_t PINO_CCD_TX = GPIO_NUM_5, PINO_CCD_RX = GPIO_NUM_7;      // envio: alto = repouso
constexpr gpio_num_t PINOS_LUZ[] = {GPIO_NUM_17, GPIO_NUM_41, GPIO_NUM_42};   // azul, amarela, vermelha
constexpr gpio_num_t PINO_BOOT = GPIO_NUM_0;
constexpr gpio_num_t PINO_5V_SCI = GPIO_NUM_8, PINO_12V_K = GPIO_NUM_3, PINO_12V_L = GPIO_NUM_6;
constexpr gpio_num_t PINO_K_TX = GPIO_NUM_46, PINO_L_TX = GPIO_NUM_45;        // alto = linha em nível baixo
constexpr gpio_num_t PINO_SCI7 = GPIO_NUM_9;                                  // comparador do pino 7, só entrada
constexpr gpio_num_t PINO_ALTERNA = GPIO_NUM_38;       // só arma a gravação se alternar a 10 kHz ou mais
constexpr gpio_num_t PINO_CHAVE = GPIO_NUM_18;         // alto = chave GRAVAR ligada; só entrada, sem resistor interno

struct Sci {
  int linha;
  gpio_num_t pino;
};
constexpr Sci SCI[] = {{15, GPIO_NUM_10}, {6, GPIO_NUM_11}, {9, GPIO_NUM_12}, {12, GPIO_NUM_13}, {14, GPIO_NUM_14}};

struct Comando {
  int linha, volts;
  gpio_num_t pino;
};
constexpr Comando COMANDOS[] = {
    {6, 12, GPIO_NUM_47},  {6, 20, GPIO_NUM_21},  {9, 12, GPIO_NUM_37},  {9, 20, GPIO_NUM_36},
    {12, 12, GPIO_NUM_35}, {12, 20, GPIO_NUM_48}, {14, 12, GPIO_NUM_39}, {14, 20, GPIO_NUM_40},
};
