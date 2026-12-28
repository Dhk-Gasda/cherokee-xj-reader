// Porta serial da USB-C, pela interface que o próprio ESP32-S3 já tem.
#include <cstdio>
#include <cstring>

#include "driver/uart.h"
#include "driver/usb_serial_jtag.h"
#include "esp_check.h"
#include "eventos.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "sdkconfig.h"

namespace {

#if CONFIG_LEITOR_BANCADA
void abre() { ESP_ERROR_CHECK(uart_driver_install(UART_NUM_0, 2048, 4096, 0, nullptr, 0)); }
int le(uint8_t* b, size_t n) {
  int k = uart_read_bytes(UART_NUM_0, b, 1, portMAX_DELAY);
  size_t mais = 0;
  uart_get_buffered_data_len(UART_NUM_0, &mais);
  if (mais > n - 1) mais = n - 1;
  return k + (mais ? uart_read_bytes(UART_NUM_0, b + 1, mais, 0) : 0);
}
#else
void abre() {
  usb_serial_jtag_driver_config_t c = {};
  c.tx_buffer_size = 4096;
  c.rx_buffer_size = 2048;
  ESP_ERROR_CHECK(usb_serial_jtag_driver_install(&c));
}
int le(uint8_t* b, size_t n) { return usb_serial_jtag_read_bytes(b, n, portMAX_DELAY); }
#endif

// Quem digita SENHA e Enter em um programa de terminal recebe o que vai na etiqueta da placa.
void ouveTexto(const uint8_t* b, size_t n) {
  static char fim[5];  // só os últimos 5 caracteres: antes deles pode ter passado uma conversa do app
  for (size_t i = 0; i < n; i++) {
    char c = (char)b[i];
    if (c != '\r' && c != '\n') {
      memmove(fim, fim + 1, sizeof fim - 1);
      fim[sizeof fim - 1] = c;
    } else {
      if (strncasecmp(fim, "SENHA", sizeof fim) == 0) {
        char t[96];
        int k = snprintf(t, sizeof t, "\r\n%s  numero %s  senha %06lu\r\n", aparelho.nome, aparelho.numero,
                         (unsigned long)aparelho.senha);
        enviaUsb((const uint8_t*)t, k);
      }
      memset(fim, 0, sizeof fim);
    }
  }
}

void tarefa(void*) {
  static uint8_t b[256];
  for (;;) {
    int n = le(b, sizeof b);
    if (n <= 0) continue;
    ouveTexto(b, n);
    publicaBytes(leitor::Elo::Usb, b, n);
  }
}

}  // namespace

void iniciaUsb() {
  abre();
  xTaskCreate(tarefa, "usb", 3072, nullptr, 10, nullptr);
}

bool usbLigada() {
#if CONFIG_LEITOR_BANCADA
  return true;
#else
  return usb_serial_jtag_is_connected();
#endif
}

void enviaUsb(const uint8_t* b, size_t n) {
#if CONFIG_LEITOR_BANCADA
  uart_write_bytes(UART_NUM_0, b, n);
#else
  // Computador que não lê não pode parar a placa: o quadro que não couber em 50 ms é perdido.
  usb_serial_jtag_write_bytes(b, n, pdMS_TO_TICKS(50));
#endif
}
