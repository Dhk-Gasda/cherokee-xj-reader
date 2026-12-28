// Pedido na linha SCI da Chrysler (SAE J2610): envia bytes e devolve tudo o que voltar.
#pragma once
#include "linha.h"

namespace leitor {

constexpr size_t kMaxRespostaSci = 500;

struct PedidoSci {
  bool configB = false;
  bool esperaEco = false;
  uint16_t prazoMs = 0, maximo = 0, silencioMs = 0;
  uint8_t bytes[8];
  size_t n = 0;
};

struct RespostaSci {
  Codigo codigo = kFalhaInterna;
  uint8_t dados[kMaxRespostaSci];
  size_t n = 0;
};

// Só as leituras com efeito conhecido e documentado; tamanho exato, porque um byte a mais seria outro comando.
bool leituraSciPermitida(const uint8_t* b, size_t n);

void pedeSci(Linha& l, const PedidoSci& p, RespostaSci& r);

}  // namespace leitor
