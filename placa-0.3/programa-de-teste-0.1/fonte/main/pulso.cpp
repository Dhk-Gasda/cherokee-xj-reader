#include "pulso.h"

#include <atomic>

#include "driver/gptimer.h"
#include "esp_attr.h"
#include "esp_check.h"
#include "esp_rom_sys.h"
#include "hal/gpio_ll.h"
#include "pinos.h"
#include "sdkconfig.h"
#include "soc/gpio_struct.h"

namespace pulso {
namespace {

constexpr int kPassoUs = 25;          // um lado do pulso; dois fazem 20 kHz
constexpr int kCreditos = 20000 / kPassoUs;
gptimer_handle_t relogio;
std::atomic<int> creditos{0};
std::atomic<bool> ativo{false};
std::atomic<bool> esperada{false};
bool nivel;

inline bool IRAM_ATTR chaveCerta() {
#if CONFIG_TESTE_SIMULADO
  return true;
#else
  return (gpio_ll_get_level(&GPIO, PINO_CHAVE) != 0) == esperada.load(std::memory_order_relaxed);
#endif
}

bool IRAM_ATTR passo(gptimer_handle_t, const gptimer_alarm_event_data_t*, void*) {
  if (!ativo.load(std::memory_order_relaxed)) return false;
  if (creditos.fetch_sub(1, std::memory_order_relaxed) <= 0 || !chaveCerta()) {
    ativo.store(false, std::memory_order_relaxed);
    gpio_ll_set_level(&GPIO, PINO_ALTERNA, 0);
    gpio_ll_set_level(&GPIO, GPIO_NUM_47, 0);  // os oito comandos, um a um: a tabela pode estar na memória flash
    gpio_ll_set_level(&GPIO, GPIO_NUM_21, 0);
    gpio_ll_set_level(&GPIO, GPIO_NUM_37, 0);
    gpio_ll_set_level(&GPIO, GPIO_NUM_36, 0);
    gpio_ll_set_level(&GPIO, GPIO_NUM_35, 0);
    gpio_ll_set_level(&GPIO, GPIO_NUM_48, 0);
    gpio_ll_set_level(&GPIO, GPIO_NUM_39, 0);
    gpio_ll_set_level(&GPIO, GPIO_NUM_40, 0);
#if CONFIG_TESTE_SIMULADO
    esp_rom_printf("[pulso parou]");  // para o teste ver de fora
    gptimer_stop(relogio);            // o QEMU reinicia com a interrupção presa se o relógio estiver andando
#endif
    return false;
  }
  nivel = !nivel;
  gpio_ll_set_level(&GPIO, PINO_ALTERNA, nivel);
  return false;
}

}  // namespace

void inicia() {
  gptimer_config_t c = {};
  c.clk_src = GPTIMER_CLK_SRC_DEFAULT;
  c.direction = GPTIMER_COUNT_UP;
  c.resolution_hz = 1000000;
  ESP_ERROR_CHECK(gptimer_new_timer(&c, &relogio));
  gptimer_event_callbacks_t f = {};
  f.on_alarm = passo;
  ESP_ERROR_CHECK(gptimer_register_event_callbacks(relogio, &f, nullptr));
  gptimer_alarm_config_t a = {};
  a.alarm_count = kPassoUs;
  a.flags.auto_reload_on_alarm = true;
  ESP_ERROR_CHECK(gptimer_set_alarm_action(relogio, &a));
  ESP_ERROR_CHECK(gptimer_enable(relogio));
}

void liga(bool chaveEsperada) {
  para(false);
  esperada = chaveEsperada;
  creditos = kCreditos;
  ativo = true;
  ESP_ERROR_CHECK(gptimer_start(relogio));
}

void renova() {
  if (ativo) creditos = kCreditos;
}

bool ligado() { return ativo; }

void para(bool n) {
  ativo = false;
  gptimer_stop(relogio);  // devolve erro se já estava parado; não importa
  gpio_set_level(PINO_ALTERNA, n);
}

}  // namespace pulso
