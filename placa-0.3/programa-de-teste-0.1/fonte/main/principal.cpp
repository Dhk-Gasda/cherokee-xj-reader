// Teste de bancada da placa 0.3. Conversa em texto pela USB-C. Não é o programa do carro.
#include <string>

#include "bancada.h"
#include "esp_system.h"
#include "esp_task_wdt.h"
#include "placa_esp.h"
#include "sdkconfig.h"

extern "C" void app_main() {
  pinosSeguros();
  esp_reset_reason_t motivo = esp_reset_reason();
  bancada::Placa& p = placaReal();
  static bancada::Bancada b(p);
#if CONFIG_ESP_TASK_WDT_INIT
  ESP_ERROR_CHECK(esp_task_wdt_add(nullptr));
#endif

  bool saudou = false;
  std::string linha;
  for (;;) {
    esp_task_wdt_reset();
    int c = leTecla(500);
    if (c < 0) continue;
    if (!saudou) {  // só agora se sabe que há um terminal aberto
      saudou = true;
      b.saudacao();
      if (motivo == ESP_RST_TASK_WDT || motivo == ESP_RST_INT_WDT || motivo == ESP_RST_PANIC)
        p.escreve("A placa tinha travado e reiniciou sozinha. E o esperado depois de CONGELA.\n");
      if (motivo == ESP_RST_BROWNOUT) p.escreve("A placa reiniciou por queda de tensao.\n");
    }
    if (c == '\r' || c == '\n') {
      p.escreve("\n");
      b.linha(linha);
      linha.clear();
      p.escreve("> ");
    } else if (c == 8 || c == 127) {
      if (!linha.empty()) {
        linha.pop_back();
        p.escreve("\b \b");
      }
    } else if (c >= 32 && c < 127 && linha.size() < 60) {
      linha += (char)c;
      p.escreve(std::string(1, (char)c));
    }
  }
}
