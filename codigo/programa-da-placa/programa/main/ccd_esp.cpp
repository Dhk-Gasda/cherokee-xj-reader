// Escuta da rede CCD pela UART1: 7812,5 bits/s, mensagem termina com 10 bits de silêncio.
#include <cstring>

#include "ccd.h"
#include "driver/uart.h"
#include "esp_check.h"
#include "eventos.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/task.h"
#include "pinos.h"

namespace {

constexpr uart_port_t U = SERIAL_CCD;
QueueHandle_t fila;

void tarefa(void*) {
  static Evento e;
  e.tipo = Evento::BlocoCcd;
  auto fecha = [&] {
    if (e.n) publica(e, 20);
    e.n = 0;
    e.erroDeLinha = false;
  };
  e.n = 0;
  e.erroDeLinha = false;
  uart_event_t ev;
  for (;;) {
    xQueueReceive(fila, &ev, portMAX_DELAY);
    switch (ev.type) {
      case UART_DATA: {
        size_t falta = ev.size;
        while (falta) {
          if (e.n == leitor::kMaxBlocoCcd) {  // a rede nunca fala tanto sem pausa
            e.erroDeLinha = true;
            fecha();
          }
          size_t cabe = leitor::kMaxBlocoCcd - e.n;
          int lidos = uart_read_bytes(U, e.b + e.n, falta < cabe ? falta : cabe, 0);
          if (lidos <= 0) break;
          e.n += lidos;
          falta -= lidos;
        }
        if (ev.timeout_flag) fecha();
        break;
      }
      case UART_FRAME_ERR:
      case UART_PARITY_ERR:
      case UART_BREAK:
        e.erroDeLinha = true;
        break;
      case UART_FIFO_OVF:
      case UART_BUFFER_FULL:
        uart_flush_input(U);
        xQueueReset(fila);
        e.erroDeLinha = true;
        fecha();
        break;
      default:
        break;
    }
  }
}

}  // namespace

void iniciaCcd() {
  uart_config_t c = {};
  c.baud_rate = 7812;
  c.data_bits = UART_DATA_8_BITS;
  c.parity = UART_PARITY_DISABLE;
  c.stop_bits = UART_STOP_BITS_1;
  c.source_clk = UART_SCLK_XTAL;
  ESP_ERROR_CHECK(uart_driver_install(U, 1024, 0, 32, &fila, 0));
  ESP_ERROR_CHECK(uart_param_config(U, &c));
  // Sem pino de envio: esta versão não tem como falar na rede CCD.
  ESP_ERROR_CHECK(uart_set_pin(U, UART_PIN_NO_CHANGE, PINO_CCD_RX, UART_PIN_NO_CHANGE, UART_PIN_NO_CHANGE));
  ESP_ERROR_CHECK(uart_set_rx_timeout(U, 1));  // cerca de 11 bits de silêncio
  uart_set_always_rx_timeout(U, true);
  xTaskCreate(tarefa, "ccd", 3072, nullptr, 12, nullptr);
}
