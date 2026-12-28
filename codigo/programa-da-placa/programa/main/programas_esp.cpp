#include "programas_esp.h"

#include "esp_log.h"
#include "esp_ota_ops.h"
#include "esp_system.h"

namespace {

bool emProva = false;

class ProgramasEsp : public leitor::Programas {
 public:
  ProgramasEsp() {
    esp_ota_img_states_t e;
    emProva = esp_ota_get_state_partition(esp_ota_get_running_partition(), &e) == ESP_OK && e == ESP_OTA_IMG_PENDING_VERIFY;
  }
  bool comeca(size_t tamanho) override {
    lugar_ = esp_ota_get_next_update_partition(nullptr);
    // Apaga aos poucos, conforme grava: apagar tudo de uma vez pararia a placa por segundos.
    return lugar_ && tamanho <= lugar_->size && esp_ota_begin(lugar_, OTA_WITH_SEQUENTIAL_WRITES, &h_) == ESP_OK;
  }
  bool escreve(const uint8_t* b, size_t n) override { return esp_ota_write(h_, b, n) == ESP_OK; }
  bool termina() override {
    esp_err_t r = esp_ota_end(h_);  // confere a soma SHA-256 que vem no fim do arquivo
    if (r == ESP_OK) r = esp_ota_set_boot_partition(lugar_);
    if (r != ESP_OK) ESP_LOGE("programa", "recusado: %s", esp_err_to_name(r));
    return r == ESP_OK;
  }
  void desiste() override { esp_ota_abort(h_); }
  void aprova() override {
    if (emProva && esp_ota_mark_app_valid_cancel_rollback() == ESP_OK) emProva = false;
  }

 private:
  const esp_partition_t* lugar_ = nullptr;
  esp_ota_handle_t h_ = 0;
};

}  // namespace

leitor::Programas& programasDaPlaca() {
  static ProgramasEsp p;
  return p;
}

bool programaEmProva() { return emProva; }

void voltaAoProgramaAnterior() {
  esp_ota_mark_app_invalid_rollback_and_reboot();
  esp_restart();
}
