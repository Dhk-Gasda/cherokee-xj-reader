#include "placa_esp.h"

#include <atomic>
#include <cstdio>
#include <cstring>
#include <mutex>

#include "ccd.h"
#include "driver/rtc_io.h"
#include "driver/uart.h"
#include "driver/usb_serial_jtag.h"
#include "esp_adc/adc_cali_scheme.h"
#include "esp_adc/adc_oneshot.h"
#include "esp_check.h"
#include "esp_private/gpio.h"
#include "esp_rom_gpio.h"
#include "esp_sleep.h"
#include "esp_system.h"
#include "esp_task_wdt.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/task.h"
#include "pinos.h"
#include "pulso.h"
#include "sdkconfig.h"
#include "soc/gpio_sig_map.h"
#include "soc/io_mux_reg.h"

using bancada::Medida;

namespace {

constexpr uart_port_t U = UART_NUM_1;

void saida(gpio_num_t p, int nivel) {
  gpio_set_level(p, nivel);  // antes de virar saída, para não soltar um pulso
  gpio_set_direction(p, GPIO_MODE_OUTPUT);
  gpio_func_sel(p, PIN_FUNC_GPIO);
}

uint32_t agora() { return (uint32_t)(esp_timer_get_time() / 1000); }

// ---------------------------------------------------------------- conversa
bool ultimoFoiCr = false;

int leByte(uint32_t ms) {
  uint8_t b;
#if CONFIG_TESTE_SIMULADO
  int n = uart_read_bytes(UART_NUM_0, &b, 1, pdMS_TO_TICKS(ms));
#else
  int n = usb_serial_jtag_read_bytes(&b, 1, pdMS_TO_TICKS(ms));
#endif
  if (n != 1) return -1;
  bool par = b == '\n' && ultimoFoiCr;  // o LF que alguns terminais mandam depois do CR não é uma tecla nova
  ultimoFoiCr = b == '\r';
  return par ? -1 : b;
}

bool usbLigada() {
#if CONFIG_TESTE_SIMULADO
  return true;
#else
  return usb_serial_jtag_is_connected();
#endif
}

// ---------------------------------------------------------------- rede CCD
QueueHandle_t fila;
std::mutex guarda;
bancada::Ccd contagem;
uint32_t ultimaDeFora = 0;
std::string ultimas;
std::atomic<uint32_t> nossaAte{0};

void entrega(const uint8_t* b, size_t n, bool certa) {
  std::lock_guard<std::mutex> g(guarda);
  certa ? contagem.certas++ : contagem.erradas++;
  if (certa && (int32_t)(agora() - nossaAte.load()) > 0) ultimaDeFora = agora();
  char t[4];
  std::string s = certa ? "" : "(erro) ";
  for (size_t i = 0; i < n && i < 16; i++) {
    snprintf(t, sizeof t, "%02X ", b[i]);
    s += t;
  }
  ultimas += "[" + s.substr(0, s.size() - 1) + "] ";
  if (ultimas.size() > 180) ultimas.erase(0, ultimas.find('[', ultimas.size() - 160));
}

void ouveCcd(void*) {
  static uint8_t b[leitor::kMaxBlocoCcd];
  size_t n = 0;
  bool erro = false;
  auto fecha = [&] {
    if (n) leitor::separaCcd(b, n, erro, entrega);
    n = 0;
    erro = false;
  };
  uart_event_t ev;
  for (;;) {
    xQueueReceive(fila, &ev, portMAX_DELAY);
    if (ev.type == UART_DATA) {
      for (size_t falta = ev.size; falta;) {
        if (n == sizeof b) {
          erro = true;
          fecha();
        }
        int k = uart_read_bytes(U, b + n, falta < sizeof b - n ? falta : sizeof b - n, 0);
        if (k <= 0) break;
        n += k;
        falta -= k;
      }
      if (ev.timeout_flag) fecha();
    } else if (ev.type == UART_FIFO_OVF || ev.type == UART_BUFFER_FULL) {
      uart_flush_input(U);
      xQueueReset(fila);
      erro = true;
      fecha();
    } else {
      erro = true;
    }
  }
}

// ---------------------------------------------------------------- medidas
struct Canal {
  gpio_num_t pino;
  adc_oneshot_unit_handle_t unidade;
  adc_channel_t canal;
  adc_cali_handle_t calibracao;
};
[[maybe_unused]] Canal canais[] = {{PINO_VBAT, {}, {}, {}}, {PINO_VBAT2, {}, {}, {}}, {PINO_REFERENCIA, {}, {}, {}}, {PINO_VBB, {}, {}, {}}, {PINO_VPP, {}, {}, {}}};

void iniciaMedidas() {
#if !CONFIG_TESTE_SIMULADO
  adc_oneshot_unit_handle_t unidades[2] = {};
  for (Canal& c : canais) {
    adc_unit_t u;
    ESP_ERROR_CHECK(adc_oneshot_io_to_channel(c.pino, &u, &c.canal));
    if (!unidades[u]) {
      adc_oneshot_unit_init_cfg_t i = {};
      i.unit_id = u;
      ESP_ERROR_CHECK(adc_oneshot_new_unit(&i, &unidades[u]));
    }
    c.unidade = unidades[u];
    adc_oneshot_chan_cfg_t k = {};
    k.atten = ADC_ATTEN_DB_12;
    k.bitwidth = ADC_BITWIDTH_12;
    ESP_ERROR_CHECK(adc_oneshot_config_channel(c.unidade, c.canal, &k));
    adc_cali_curve_fitting_config_t f = {};
    f.unit_id = u;
    f.chan = c.canal;
    f.atten = k.atten;
    f.bitwidth = k.bitwidth;
    if (adc_cali_create_scheme_curve_fitting(&f, &c.calibracao) != ESP_OK) c.calibracao = nullptr;
  }
#endif
}

// ---------------------------------------------------------------- a placa
class PlacaEsp : public bancada::Placa {
 public:
  uint32_t agoraMs() override { return agora(); }

  bool espera(uint32_t ms) override {
    uint32_t t = agora();
    do {
      pulso::renova();
      esp_task_wdt_reset();
      if (leByte(1) >= 0) {
        while (leByte(0) >= 0) {
        }
        return false;
      }
      if (!usbLigada()) return false;
    } while (agora() - t < ms);
    return true;
  }

  void escreve(const std::string& s) override {
    std::string r;
    for (char c : s) {
      if (c == '\n') r += '\r';
      r += c;
    }
#if CONFIG_TESTE_SIMULADO
    uart_write_bytes(UART_NUM_0, r.data(), r.size());
#else
    // Em pedaços e com prazo: computador que não lê não pode segurar um teste com tensão ligada.
    for (size_t i = 0; i < r.size(); i += 512) {
      size_t k = r.size() - i < 512 ? r.size() - i : 512;
      if (usb_serial_jtag_write_bytes(r.data() + i, k, pdMS_TO_TICKS(pulso::ligado() ? 5 : 100)) <= 0) break;
    }
#endif
  }

  int mede(Medida m) override {
#if CONFIG_TESTE_SIMULADO
    switch (m) {
      case Medida::Bateria: case Medida::Bateria2: return 1145;  // 12,6 V
      case Medida::Referencia: return 1225;
      case Medida::Vpp: return pulso::ligado() ? 1873 : 0;
      case Medida::Vbb: return pulso::ligado() ? 1168 : 0;
    }
    return 0;
#else
    Canal& c = canais[(int)m];
    int soma = 0, lidas = 0;
    for (int i = 0; i < 16; i++) {
      int v = 0;
      if (adc_oneshot_read(c.unidade, c.canal, &v) == ESP_OK) soma += v, lidas++;
    }
    if (!lidas) return 0;
    int mv = 0;
    if (!c.calibracao || adc_cali_raw_to_voltage(c.calibracao, soma / lidas, &mv) != ESP_OK) mv = soma / lidas * 3100 / 4095;
    return mv;
#endif
  }

#if CONFIG_TESTE_SIMULADO
  bool chaveGravar() override { return true; }
  bool botaoBoot() override { return false; }
#else
  bool chaveGravar() override { return gpio_get_level(PINO_CHAVE) == 1; }
  bool botaoBoot() override { return gpio_get_level(PINO_BOOT) == 0; }
#endif
  void luz(int q, bool a) override { gpio_set_level(PINOS_LUZ[q], a); }

  void resistores5V(bool l) override { gpio_set_level(PINO_5V_SCI, l); }
  void resistor12V(int n, bool l) override { gpio_set_level(n == 7 ? PINO_12V_K : PINO_12V_L, l); }
  void puxaBaixo(int n, bool b) override {
    // 7 e 15 têm transistor próprio, que aguenta também o resistor de 12 V.
    if (n == 7) gpio_set_level(PINO_K_TX, b);
    if (n == 15) gpio_set_level(PINO_L_TX, b);
    for (const Sci& s : SCI)
      if (s.linha == n && n != 15) gpio_set_level(s.pino, !b);  // dreno aberto: 1 = solto
  }
  bool linhaAlta(int n) override {
    if (n == 7) return gpio_get_level(PINO_SCI7);
    for (const Sci& s : SCI)
      if (s.linha == n) return gpio_get_level(s.pino);
    return false;
  }

  void comando(int n, int v, bool l) override {
    for (const Comando& c : COMANDOS)
      if (c.linha == n && c.volts == v) gpio_set_level(c.pino, l);
  }
  void desligaComandos() override {
    for (const Comando& c : COMANDOS) gpio_set_level(c.pino, 0);
  }
  void alterna(bool chave) override { pulso::liga(chave); }
  bool alternando() override { return pulso::ligado(); }
  void paraAlternar(bool nivel) override { pulso::para(nivel); }

  bancada::Ccd ccd() override {
    std::lock_guard<std::mutex> g(guarda);
    return contagem;
  }
  uint32_t ultimaCcdMs() override {
    std::lock_guard<std::mutex> g(guarda);
    return ultimaDeFora;
  }
  std::string ultimasCcd() override {
    std::lock_guard<std::mutex> g(guarda);
    return ultimas;
  }
  void enviaCcd(const uint8_t* b, size_t n) override {
    nossaAte = agora() + 25;
    // O pino só fica ligado à serial enquanto envia. O repouso dos dois lados é alto, então a troca não solta pulso.
    esp_rom_gpio_connect_out_signal(PINO_CCD_TX, U1TXD_OUT_IDX, false, false);
    uart_write_bytes(U, b, n);
    uart_wait_tx_done(U, pdMS_TO_TICKS(50));
    esp_rom_gpio_connect_out_signal(PINO_CCD_TX, SIG_GPIO_OUT_IDX, false, false);
  }

  void dorme(uint32_t s) override {
    esp_sleep_enable_timer_wakeup((uint64_t)s * 1000000);
    esp_deep_sleep_start();
  }
  void reinicia() override {
#if CONFIG_TESTE_SIMULADO
    pulso::para(false);  // o QEMU reinicia com a interrupção presa se o relógio estiver andando; o chip não
#endif
    esp_restart();
  }
  void travaDeProposito() override {
    for (;;) {  // sem renovar o pulso e sem avisar o cão de guarda: os dois têm de agir sozinhos
      asm volatile("nop");
    }
  }
};

}  // namespace

void pinosSeguros() {
  saida(PINO_ALTERNA, 0);
  for (const Comando& c : COMANDOS) saida(c.pino, 0);
  saida(PINO_CCD_TX, 1);
  for (gpio_num_t p : {PINO_5V_SCI, PINO_12V_K, PINO_12V_L, PINO_K_TX, PINO_L_TX}) saida(p, 0);
  for (gpio_num_t p : PINOS_LUZ) saida(p, 0);
  for (const Sci& s : SCI) {
    gpio_set_level(s.pino, 1);
    gpio_set_direction(s.pino, GPIO_MODE_INPUT_OUTPUT_OD);
    gpio_func_sel(s.pino, PIN_FUNC_GPIO);
  }
  for (gpio_num_t p : {PINO_SCI7, PINO_CCD_RX, PINO_BOOT, PINO_CHAVE}) {
    gpio_func_sel(p, PIN_FUNC_GPIO);
    gpio_set_direction(p, GPIO_MODE_INPUT);
  }
  gpio_set_pull_mode(PINO_CHAVE, GPIO_FLOATING);  // o sinal vem por resistores altos: um resistor interno o mudaria
}

int leTecla(uint32_t ms) { return leByte(ms); }

bancada::Placa& placaReal() {
  static PlacaEsp p;
#if CONFIG_TESTE_SIMULADO
  ESP_ERROR_CHECK(uart_driver_install(UART_NUM_0, 2048, 0, 0, nullptr, 0));
#else
  usb_serial_jtag_driver_config_t c = {};
  c.tx_buffer_size = 4096;
  c.rx_buffer_size = 1024;
  ESP_ERROR_CHECK(usb_serial_jtag_driver_install(&c));
#endif
  iniciaMedidas();
  pulso::inicia();

  uart_config_t u = {};
  u.baud_rate = 7812;
  u.data_bits = UART_DATA_8_BITS;
  u.parity = UART_PARITY_DISABLE;
  u.stop_bits = UART_STOP_BITS_1;
  u.source_clk = UART_SCLK_XTAL;
  ESP_ERROR_CHECK(uart_driver_install(U, 1024, 0, 32, &fila, 0));
  ESP_ERROR_CHECK(uart_param_config(U, &u));
  ESP_ERROR_CHECK(uart_set_pin(U, UART_PIN_NO_CHANGE, PINO_CCD_RX, UART_PIN_NO_CHANGE, UART_PIN_NO_CHANGE));
  ESP_ERROR_CHECK(uart_set_rx_timeout(U, 1));
  uart_set_always_rx_timeout(U, true);
  xTaskCreate(ouveCcd, "ccd", 4096, nullptr, 12, nullptr);
  return p;
}
