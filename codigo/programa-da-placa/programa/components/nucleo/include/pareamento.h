// Quando a placa aceita um celular novo: só por 2 minutos depois de um toque no BOOT. A senha é sempre a mesma,
// então ninguém pode ficar tentando adivinhá-la sem ter a placa na mão.
#pragma once
#include <atomic>
#include <cstdint>

namespace leitor {

class Pareamento {  // usado por duas tarefas: a central e a do Bluetooth
 public:
  static constexpr uint32_t kJanelaMs = 2 * 60 * 1000;
  static constexpr int kMaxErros = 5;

  void toque(uint32_t agoraMs) {
    erros_ = 0;
    abriuEm_ = agoraMs;
    aberta_ = true;
  }
  void errou() { erros_++; }
  void acertou() { erros_ = 0; }
  // Chamado o tempo todo por causa da luz azul; assim a janela é fechada muito antes de o relógio dar a volta.
  bool aceita(uint32_t agoraMs) {
    if (aberta_ && agoraMs - abriuEm_ >= kJanelaMs) aberta_ = false;
    return aberta_ && erros_ < kMaxErros;
  }

 private:
  std::atomic<bool> aberta_{false};
  std::atomic<uint32_t> abriuEm_{0};
  std::atomic<int> erros_{0};
};

}  // namespace leitor
