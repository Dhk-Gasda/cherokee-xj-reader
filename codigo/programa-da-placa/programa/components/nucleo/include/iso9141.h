// OBD-II pela linha K, ISO 9141-2. Tempos da norma ISO 9141-2:1994 (ver FONTES.md).
#pragma once
#include "linha.h"

namespace leitor {

struct RespostaObd {
  Codigo codigo = kFalhaInterna;
  // Abertura: os dois bytes-chave. Pedido: para cada resposta, tamanho (1) e mensagem inteira.
  uint8_t dados[384];
  size_t n = 0;
};

class Iso9141 {
 public:
  explicit Iso9141(Linha& l) : l_(l) {}

  void abre(uint8_t endereco, RespostaObd& r);
  // `pedido` tem de 1 a 7 bytes: modo e o que o acompanha.
  void pede(const uint8_t* pedido, size_t n, uint32_t prazoMs, RespostaObd& r);
  void fecha();

 private:
  Codigo despertar(uint8_t endereco, uint8_t chaves[2]);
  bool enviaConferindo(uint8_t b);

  Linha& l_;
  uint64_t proximoEnvio_ = 0;
};

}  // namespace leitor
