// Linhas K e SCI pela UART de diagnóstico. Usada só pela tarefa de diagnóstico.
#pragma once
#include "linha.h"

class LinhaEsp : public leitor::Linha {
 public:
  void inicia();

  uint64_t agoraUs() override;
  void dormeAte(uint64_t us) override;
  void modo(leitor::Modo m) override;
  void baixaKL(bool baixa) override;
  bool recepcaoAlta() override;
  void envia(uint8_t b) override;
  int recebeAte(uint64_t us) override;
  void limpaEntrada() override;

 private:
  leitor::Modo modo_ = leitor::Modo::Solta;
};
