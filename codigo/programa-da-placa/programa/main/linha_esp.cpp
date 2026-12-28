#include "linha_esp.h"

#include <initializer_list>

#include "driver/uart.h"
#include "esp_check.h"
#include "esp_private/gpio.h"
#include "esp_rom_gpio.h"
#include "esp_rom_sys.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "pinos.h"
#include "sdkconfig.h"
#include "soc/io_mux_reg.h"
#include "soc/gpio_sig_map.h"

using leitor::Modo;

namespace {

constexpr uart_port_t U = SERIAL_DIAGNOSTICO;
constexpr uint32_t kSinalEnvio = SERIAL_DIAGNOSTICO == UART_NUM_2 ? U2TXD_OUT_IDX : U1TXD_OUT_IDX;
#if CONFIG_LEITOR_LINHA_L
constexpr bool kUsaLinhaL = true;
#else
constexpr bool kUsaLinhaL = false;
#endif
constexpr int kBaudK = 10400;
constexpr int kBaudSci = 7812;  // o padrão é 7812,5; a diferença é de 0,006%

void soltaPino(gpio_num_t p) {
  gpio_set_level(p, 1);
  gpio_set_direction(p, GPIO_MODE_INPUT);
  esp_rom_gpio_connect_out_signal(p, SIG_GPIO_OUT_IDX, false, false);
}

}  // namespace

void LinhaEsp::inicia() {
  for (gpio_num_t p : {PINO_SCI6, PINO_SCI12, PINO_SCI7}) gpio_func_sel(p, PIN_FUNC_GPIO);
  soltaPino(PINO_SCI6);
  soltaPino(PINO_SCI12);
  uart_config_t c = {};
  c.baud_rate = kBaudK;
  c.data_bits = UART_DATA_8_BITS;
  c.parity = UART_PARITY_DISABLE;
  c.stop_bits = UART_STOP_BITS_1;
  c.source_clk = UART_SCLK_XTAL;
  ESP_ERROR_CHECK(uart_driver_install(U, 1024, 0, 0, nullptr, 0));
  ESP_ERROR_CHECK(uart_param_config(U, &c));
  // Só a recepção tem pino fixo. O envio é ligado ao pino certo em `modo` e fica solto no resto do tempo.
  ESP_ERROR_CHECK(uart_set_pin(U, UART_PIN_NO_CHANGE, PINO_SCI7, UART_PIN_NO_CHANGE, UART_PIN_NO_CHANGE));
  ESP_ERROR_CHECK(uart_set_rx_full_threshold(U, 1));  // cada byte na hora em que chega
}

uint64_t LinhaEsp::agoraUs() { return (uint64_t)esp_timer_get_time(); }

void LinhaEsp::dormeAte(uint64_t us) {
  for (;;) {
    int64_t falta = (int64_t)us - esp_timer_get_time();
    if (falta <= 0) return;
    // O relógio do sistema anda de 1 em 1 ms; o fim é contado com precisão, sem prender o chip por mais de 2 ms.
    if (falta > 2000) vTaskDelay(pdMS_TO_TICKS(falta / 1000 - 1));
    else esp_rom_delay_us((uint32_t)falta);
  }
}

void LinhaEsp::modo(Modo m) {
  if (m == modo_) return;
  uart_wait_tx_done(U, pdMS_TO_TICKS(100));

  // Primeiro solta tudo.
  gpio_set_level(PINO_K_TX, 0);
  gpio_set_level(PINO_L_TX, 0);
  esp_rom_gpio_connect_out_signal(PINO_K_TX, SIG_GPIO_OUT_IDX, false, false);
  soltaPino(PINO_SCI6);
  soltaPino(PINO_SCI12);
  gpio_set_level(PINO_12V_K, m == Modo::LinhaK);
  gpio_set_level(PINO_12V_L, kUsaLinhaL && m == Modo::LinhaK);
  gpio_set_level(PINO_5V_SCI, m == Modo::SciA || m == Modo::SciB);

  if (m == Modo::LinhaK) {
    uart_set_baudrate(U, kBaudK);
    // Invertido: o repouso da UART é alto e o transistor da linha K puxa para baixo com nível alto.
    esp_rom_gpio_connect_out_signal(PINO_K_TX, kSinalEnvio, true, false);
  } else if (m != Modo::Solta) {
    uart_set_baudrate(U, kBaudSci);
    gpio_num_t p = m == Modo::SciA ? PINO_SCI6 : PINO_SCI12;
    gpio_set_direction(p, GPIO_MODE_INPUT_OUTPUT_OD);  // só puxa para baixo; o alto vem dos resistores
    esp_rom_gpio_connect_out_signal(p, kSinalEnvio, false, false);
    // Sem os resistores a entrada fica baixa; ao subir, a serial entrega um byte falso, que `limpaEntrada` joga fora.
    esp_rom_delay_us(2000);
  }
  modo_ = m;
}

void LinhaEsp::baixaKL(bool baixa) {
  if (modo_ != Modo::LinhaK) return;
  gpio_set_level(PINO_L_TX, kUsaLinhaL && baixa);
  if (baixa) {
    gpio_set_level(PINO_K_TX, 1);
    esp_rom_gpio_connect_out_signal(PINO_K_TX, SIG_GPIO_OUT_IDX, false, false);
  } else {
    // A UART parada e invertida deixa o pino em nível baixo: linha solta e pronta para enviar.
    esp_rom_gpio_connect_out_signal(PINO_K_TX, kSinalEnvio, true, false);
    gpio_set_level(PINO_K_TX, 0);
  }
#if CONFIG_LEITOR_BANCADA
  // O carro simulado não vê os pinos do chip simulado: cada nível vira um byte na serial.
  envia(baixa ? 0xB0 : 0xB1);
#endif
}

bool LinhaEsp::recepcaoAlta() {
#if CONFIG_LEITOR_BANCADA
  return true;  // o chip simulado não tem nada nos pinos
#else
  return gpio_get_level(PINO_SCI7);
#endif
}

void LinhaEsp::envia(uint8_t b) { uart_write_bytes(U, &b, 1); }

int LinhaEsp::recebeAte(uint64_t us) {
  for (;;) {
    int64_t falta = (int64_t)us - esp_timer_get_time();
    uint8_t b;
    // Arredonda para cima, para nunca desistir antes do prazo.
    TickType_t espera = falta > 0 ? pdMS_TO_TICKS((falta + 999) / 1000) : 0;
    if (uart_read_bytes(U, &b, 1, espera) == 1) return b;
    if (esp_timer_get_time() >= (int64_t)us) return -1;
  }
}

void LinhaEsp::limpaEntrada() { uart_flush_input(U); }
