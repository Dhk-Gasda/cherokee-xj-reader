#include "placa.h"

#include <initializer_list>

#include "energia.h"
#include "driver/rtc_io.h"
#include "esp_adc/adc_cali_scheme.h"
#include "esp_adc/adc_oneshot.h"
#include "esp_check.h"
#include "esp_log.h"
#include "esp_private/gpio.h"
#include "esp_rom_sys.h"
#include "esp_sleep.h"
#include "pinos.h"
#include "sdkconfig.h"
#include "soc/io_mux_reg.h"

namespace placa {
namespace {

constexpr uint64_t kEspiadaUs = 60ull * 1000 * 1000;
adc_oneshot_unit_handle_t adc;
adc_cali_handle_t calibracao;
adc_channel_t canal;

void saida(gpio_num_t p, int nivel) {
  gpio_set_level(p, nivel);  // antes de virar saída, para não soltar um pulso
  gpio_set_direction(p, GPIO_MODE_OUTPUT);
  gpio_func_sel(p, PIN_FUNC_GPIO);  // alguns pinos começam ligados a outras funções do chip
}

}  // namespace

void pinosSeguros() {
  // Esta versão não grava nada: as tensões de gravação ficam desligadas para sempre.
  saida(PINO_GRAVAR, 0);
  for (gpio_num_t p : PINOS_GRAVACAO) saida(p, 0);
  saida(PINO_CCD_TX, 1);  // e a rede CCD só é ouvida: o envio fica parado em repouso
  for (gpio_num_t p : {PINO_PCI_TX, PINO_5V_SCI, PINO_12V_K, PINO_12V_L, PINO_K_TX, PINO_L_TX}) saida(p, 0);
  for (gpio_num_t p : {PINO_LED_AZUL, PINO_LED_AMARELO, PINO_LED_VERMELHO}) saida(p, 0);
  for (gpio_num_t p : {PINO_CCD_RX, PINO_BOOT}) {
    rtc_gpio_deinit(p);  // quem acorda o chip volta do sono preso ao circuito de baixo consumo
    gpio_set_direction(p, GPIO_MODE_INPUT);
  }
  gpio_func_sel(PINO_CHAVE_GRAVAR, PIN_FUNC_GPIO);
  gpio_set_pull_mode(PINO_CHAVE_GRAVAR, GPIO_FLOATING);  // o sinal vem por 1 Mohm: qualquer resistor interno o mudaria
  gpio_set_direction(PINO_CHAVE_GRAVAR, GPIO_MODE_INPUT);
}

void iniciaMedidas() {
#if !CONFIG_LEITOR_BANCADA
  adc_unit_t unidade;
  ESP_ERROR_CHECK(adc_oneshot_io_to_channel(PINO_VBAT, &unidade, &canal));
  adc_oneshot_unit_init_cfg_t u = {};
  u.unit_id = unidade;
  ESP_ERROR_CHECK(adc_oneshot_new_unit(&u, &adc));
  adc_oneshot_chan_cfg_t c = {};
  c.atten = ADC_ATTEN_DB_12;
  c.bitwidth = ADC_BITWIDTH_12;
  ESP_ERROR_CHECK(adc_oneshot_config_channel(adc, canal, &c));
  adc_cali_curve_fitting_config_t k = {};
  k.unit_id = unidade;
  k.chan = canal;
  k.atten = c.atten;
  k.bitwidth = c.bitwidth;
  if (adc_cali_create_scheme_curve_fitting(&k, &calibracao) != ESP_OK) {
    calibracao = nullptr;
    ESP_LOGW("placa", "chip sem calibração do medidor: tensão aproximada");
  }
#endif
}

uint16_t bateriaMv() {
#if CONFIG_LEITOR_BANCADA
  return 12600;
#else
  int soma = 0;
  for (int i = 0; i < 16; i++) {
    int v = 0;
    adc_oneshot_read(adc, canal, &v);
    soma += v;
  }
  int mv = 0;
  if (!calibracao || adc_cali_raw_to_voltage(calibracao, soma / 16, &mv) != ESP_OK) mv = soma / 16 * 3100 / 4095;
  return (uint16_t)(mv * 11);  // R de 100k e 10k; o medidor vai até cerca de 3,1 V, 34 V na bateria
#endif
}

#if CONFIG_LEITOR_BANCADA  // o chip simulado não tem nada nos pinos
bool ccdBaixa() { return false; }
bool botaoApertado() { return false; }
bool chaveGravar() { return false; }
#else
bool ccdBaixa() { return gpio_get_level(PINO_CCD_RX) == 0; }
bool botaoApertado() { return gpio_get_level(PINO_BOOT) == 0; }
bool chaveGravar() { return gpio_get_level(PINO_CHAVE_GRAVAR) == 1; }
#endif

void luzes(bool azul, bool amarela, bool vermelha) {
  gpio_set_level(PINO_LED_AZUL, azul);
  gpio_set_level(PINO_LED_AMARELO, amarela);
  gpio_set_level(PINO_LED_VERMELHO, vermelha);
}

void dorme() {
  // Acorda com o carro falando na rede, com o botão BOOT ou de minuto em minuto para olhar a bateria.
  // Pino já em nível baixo acordaria na hora: fica de fora, e a espiada seguinte tenta de novo.
  uint64_t pinos = 0;
  if (!botaoApertado()) pinos |= 1ull << PINO_BOOT;
  if (!ccdBaixa()) pinos |= 1ull << PINO_CCD_RX;
  if (pinos) esp_sleep_enable_ext1_wakeup_io(pinos, ESP_EXT1_WAKEUP_ANY_LOW);
  esp_sleep_enable_timer_wakeup(kEspiadaUs);
  esp_deep_sleep_start();
}

bool acordouPeloBotao() {
  return esp_sleep_get_wakeup_cause() == ESP_SLEEP_WAKEUP_EXT1 &&
         (esp_sleep_get_ext1_wakeup_status() & 1ull << PINO_BOOT);
}

void voltaADormirSeParado() {
  if (esp_sleep_get_wakeup_cause() != ESP_SLEEP_WAKEUP_TIMER) return;
  if (bateriaMv() >= leitor::Energia::kMotorLigadoMv || botaoApertado()) return;
  dorme();
}

}  // namespace placa
