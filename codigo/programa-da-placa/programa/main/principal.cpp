// Leitor XJ: programa da placa. Só leitura; ver LEIA-ME.md.
#include <cstdio>
#include <cstring>

#include "ble.h"
#include "ccd.h"
#include "energia.h"
#include "esp_app_desc.h"
#include "esp_log.h"
#include "esp_mac.h"
#include "esp_system.h"
#include "esp_task_wdt.h"
#include "esp_timer.h"
#include "eventos.h"
#include "freertos/FreeRTOS.h"
#include "freertos/message_buffer.h"
#include "freertos/queue.h"
#include "freertos/task.h"
#include "guarda_esp.h"
#include "linha_esp.h"
#include "nvs_flash.h"
#include "placa.h"
#include "programas_esp.h"

using namespace leitor;

Aparelho aparelho;

namespace {

constexpr size_t kSaida = 8192;
#if CONFIG_LEITOR_BANCADA
constexpr uint32_t kProvaMs = 20 * 1000;
#else
constexpr uint32_t kProvaMs = 5 * 60 * 1000;  // programa novo sem ninguém conversar: volta o anterior
#endif
constexpr size_t kReserva = 2 * (kMaxQuadro + 8);  // espaço que os avisos deixam para as respostas

QueueHandle_t eventos, trabalhos;
MessageBufferHandle_t saida;
Resultado resultado;  // um pedido por vez: quem escreve é o diagnóstico, e a central só lê depois do aviso

uint32_t agoraMs() { return (uint32_t)(esp_timer_get_time() / 1000); }

class VizinhosEsp : public Vizinhos {
 public:
  bool envia(Elo elo, const uint8_t* q, size_t n, bool aviso) override {
    static uint8_t m[1 + kMaxQuadro];
    if (aviso && xMessageBufferSpacesAvailable(saida) < n + 5 + kReserva) return false;
    m[0] = (uint8_t)elo;
    memcpy(m + 1, q, n);
    return xMessageBufferSend(saida, m, n + 1, 0) == n + 1;
  }
  void diagnostica(const Trabalho& t) override { xQueueSend(trabalhos, &t, 0); }  // nunca há dois na fila
};

void tarefaSaida(void*) {
  static uint8_t m[1 + kMaxQuadro];
  for (;;) {
    size_t n = xMessageBufferReceive(saida, m, sizeof m, portMAX_DELAY);
    if (n < 2) continue;
    if ((Elo)m[0] == Elo::Bluetooth) ble::envia(m + 1, n - 1);
    else enviaUsb(m + 1, n - 1);
  }
}

void tarefaDiagnostico(void*) {
  static LinhaEsp linha;
  static Iso9141 iso(linha);
  static Evento pronto;
  pronto.tipo = Evento::Terminou;
  linha.inicia();
  Trabalho t;
  for (;;) {
    xQueueReceive(trabalhos, &t, portMAX_DELAY);
    executa(t, iso, linha, resultado);
    publica(pronto, portMAX_DELAY);
  }
}

// Um toque no BOOT abre o pareamento e autoriza trocar o programa; segurar 5 s esquece todos os celulares.
// Devolve verdadeiro no instante em que é apertado: preso, ele não pode manter a placa acordada.
bool cuidaDoBotao(uint32_t agora, Atualizacao& atualizacao) {
  static uint32_t desde = 0;
  static bool apertado = false, esqueceu = false;
  if (placa::botaoApertado()) {
    if (!apertado) {
      apertado = true;
      esqueceu = false;
      desde = agora;
      return true;
    }
    if (!esqueceu && agora - desde >= 5000) {
      esqueceu = true;
      ble::esqueceTodos();
    }
  } else if (apertado) {
    apertado = false;
    if (!esqueceu && agora - desde >= 50) {
      ble::abreJanela();
      atualizacao.toque(agora);
    }
  }
  return false;
}

void central(void*) {
  static VizinhosEsp vizinhos;
  static Viagens viagens(guardaDaPlaca());
  viagens.inicia();
  static Atualizacao atualizacao(programasDaPlaca());
  static Sessao sessao(vizinhos, {esp_app_get_description()->version, aparelho.numero}, &viagens, &atualizacao);
  static Energia energia;
  static Evento e;
  uint32_t ultimoTique = 0, ultimaMedida = 0;
  uint16_t bateria = placa::bateriaMv();
  bool usbAntes = false;
  sessao.tique(agoraMs(), bateria, false);
  esp_task_wdt_add(nullptr);

  for (;;) {
    esp_task_wdt_reset();
    if (xQueueReceive(eventos, &e, pdMS_TO_TICKS(10))) {
      switch (e.tipo) {
        case Evento::Bytes: sessao.recebe(e.elo, e.b, e.n, agoraMs()); break;
        case Evento::Caiu: sessao.caiu(e.elo); break;
        case Evento::BlocoCcd:
          if (e.n > 1) energia.ouviuRede(!e.erroDeLinha && somaCerta(e.b, e.n), agoraMs());
          sessao.blocoCcd(e.b, e.n, e.erroDeLinha, agoraMs());
          break;
        case Evento::Terminou: sessao.terminou(resultado, agoraMs()); break;
      }
    }
    uint32_t agora = agoraMs();
    if (agora - ultimoTique < 10) continue;
    ultimoTique = agora;
    sessao.tique(agora, bateria, placa::ccdBaixa());

    if (agora - ultimaMedida < 100) continue;
    ultimaMedida = agora;
    bateria = placa::bateriaMv();
    bool usb = usbLigada();
    if (usbAntes && !usb) sessao.caiu(Elo::Usb);
    usbAntes = usb;
    sessao.chaveGravar(placa::chaveGravar(), agora);
    bool botao = cuidaDoBotao(agora, atualizacao);
    ble::vigia();
#if CONFIG_LEITOR_BANCADA
    atualizacao.toque(agora);  // o chip simulado não tem botão
#endif
    bool pisca = agora / 250 % 2;
    placa::luzes(ble::conectado() || (pisca && ble::aceitandoCelularNovo()), sessao.ccdViva(agora),
                 bateria < Sessao::kBateriaMinimaMv);
    if (atualizacao.horaDeReiniciar(agora) || (programaEmProva() && agora >= kProvaMs)) {
      viagens.encerra();
      if (programaEmProva()) voltaAoProgramaAnterior();
      esp_restart();
    }
    if (energia.deveDormir({agora, bateria, usb || atualizacao.ativa(), sessao.carroRespondeu(), botao})) {
      sessao.avisaSono(agora);
      viagens.encerra();
      vTaskDelay(pdMS_TO_TICKS(300));  // tempo de o aviso sair pelo rádio
      placa::dorme();
    }
  }
}

void identifica() {
  uint8_t mac[6];
  ESP_ERROR_CHECK(esp_read_mac(mac, ESP_MAC_BT));
  snprintf(aparelho.numero, sizeof aparelho.numero, "XJ-%02X%02X%02X", mac[3], mac[4], mac[5]);
  snprintf(aparelho.nome, sizeof aparelho.nome, "XJ-Leitor-%02X%02X", mac[4], mac[5]);
}

}  // namespace

bool publica(const Evento& e, uint32_t esperaMs) {
  return xQueueSend(eventos, &e, esperaMs == portMAX_DELAY ? portMAX_DELAY : pdMS_TO_TICKS(esperaMs)) == pdTRUE;
}

void publicaBytes(Elo elo, const uint8_t* b, size_t n) {
  Evento e;
  e.tipo = Evento::Bytes;
  e.elo = elo;
  while (n) {
    e.n = (uint16_t)(n < sizeof e.b ? n : sizeof e.b);
    memcpy(e.b, b, e.n);
    publica(e, 200);
    b += e.n;
    n -= e.n;
  }
}

extern "C" void app_main() {
  placa::pinosSeguros();
  placa::iniciaMedidas();
  placa::voltaADormirSeParado();

  esp_err_t r = nvs_flash_init();
  if (r == ESP_ERR_NVS_NO_FREE_PAGES || r == ESP_ERR_NVS_NEW_VERSION_FOUND) {
    ESP_ERROR_CHECK(nvs_flash_erase());
    r = nvs_flash_init();
  }
  ESP_ERROR_CHECK(r);

  identifica();
  eventos = xQueueCreate(24, sizeof(Evento));
  trabalhos = xQueueCreate(1, sizeof(Trabalho));
  saida = xMessageBufferCreate(kSaida);
  configASSERT(eventos && trabalhos && saida);

  ble::inicia();
  if (placa::acordouPeloBotao()) ble::abreJanela();  // o toque que acordou a placa também vale
  iniciaUsb();
  xTaskCreate(tarefaSaida, "saida", 4096, nullptr, 8, nullptr);
  xTaskCreate(tarefaDiagnostico, "diag", 4096, nullptr, 11, nullptr);
  xTaskCreate(central, "central", 6144, nullptr, 9, nullptr);
  iniciaCcd();
  ESP_LOGI("leitor", "%s, programa %s", aparelho.nome, esp_app_get_description()->version);
}
