#include "guarda_esp.h"

#include <sys/time.h>

#include "esp_attr.h"
#include "esp_log.h"
#include "esp_partition.h"
#include "esp_random.h"
#include "esp_system.h"

namespace {

// Passa pelo sono e por um reinício; só se perde sem energia.
RTC_NOINIT_ATTR struct { uint32_t epoca, copia; } relogio;

class GuardaEsp : public leitor::Guarda {
 public:
  GuardaEsp() {
    p_ = esp_partition_find_first(ESP_PARTITION_TYPE_DATA, ESP_PARTITION_SUBTYPE_ANY, "viagens");
    if (!p_) ESP_LOGE("viagens", "sem lugar na memória: não vai gravar");
    esp_reset_reason_t r = esp_reset_reason();
    bool parou = r == ESP_RST_POWERON || r == ESP_RST_BROWNOUT || r == ESP_RST_UNKNOWN;
    if (parou || relogio.copia != ~relogio.epoca) {
      relogio.epoca = esp_random();
      relogio.copia = ~relogio.epoca;
    }
  }
  size_t tamanho() override { return p_ ? p_->size : 0; }
  bool le(size_t onde, uint8_t* b, size_t n) override { return esp_partition_read(p_, onde, b, n) == ESP_OK; }
  bool grava(size_t onde, const uint8_t* b, size_t n) override { return esp_partition_write(p_, onde, b, n) == ESP_OK; }
  bool apaga(size_t setor) override {
    return esp_partition_erase_range(p_, setor * leitor::kSetor, leitor::kSetor) == ESP_OK;
  }
  uint32_t agora() override {
    // Ninguém acerta este relógio: conta desde que a placa recebeu energia.
    timeval t;
    gettimeofday(&t, nullptr);
    return (uint32_t)((uint64_t)t.tv_sec * 10 + t.tv_usec / 100'000);
  }
  uint32_t epoca() override { return relogio.epoca; }

 private:
  const esp_partition_t* p_ = nullptr;
};

}  // namespace

leitor::Guarda& guardaDaPlaca() {
  static GuardaEsp g;
  return g;
}
