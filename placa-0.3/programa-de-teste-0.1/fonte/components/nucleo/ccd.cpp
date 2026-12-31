#include "ccd.h"

namespace leitor {
namespace {

constexpr size_t kMenor = 3;  // ID, um dado e a soma

constexpr size_t kMaxJuntas = 8;

// Tenta dividir b[0..n) em mensagens de soma certa. Mais de uma acontece se o chip se atrasou e mensagens
// vizinhas chegaram juntas. Com `medidas`, os IDs da tabela só valem no tamanho deles: sem isso, um em cada
// 256 blocos juntados passa por uma mensagem só, porque a soma tem 8 bits.
bool divide(const uint8_t* b, size_t n, bool medidas, size_t* cortes, size_t vagas, size_t& usados) {
  size_t tamanho = medidas ? tamanhoCcd(b[0]) : 0;
  if ((!tamanho || tamanho == n) && somaCerta(b, n)) {
    cortes[usados++] = n;
    return true;
  }
  if (vagas <= 1) return false;
  for (size_t k = tamanho ? tamanho : kMenor; k + kMenor <= n; k++) {
    if (tamanho && k != tamanho) break;
    if (!somaCerta(b, k)) continue;
    size_t antes = usados;
    cortes[usados++] = k;
    if (divide(b + k, n - k, medidas, cortes, vagas - 1, usados)) return true;
    usados = antes;
  }
  return false;
}

}  // namespace

uint8_t tamanhoCcd(uint8_t id) {
  switch (id) {
    case 0x25: return 3;
    case 0x24: case 0x42: case 0x54: case 0x84: case 0x8C: case 0x95: case 0xA4: case 0xAC: case 0xB4:
    case 0xCC: case 0xD4: case 0xE4: case 0xEC: return 4;
    case 0xEE: return 5;
    case 0x0C: case 0xCE: return 6;
    default: return 0;
  }
}

bool somaCerta(const uint8_t* b, size_t n) {
  if (n < 2) return false;
  uint8_t s = 0;
  for (size_t i = 0; i + 1 < n; i++) s = (uint8_t)(s + b[i]);
  return s == b[n - 1];
}

void separaCcd(const uint8_t* b, size_t n, bool erroDeLinha,
               const std::function<void(const uint8_t*, size_t, bool)>& entrega) {
  if (n < 2) return;
  size_t cortes[kMaxJuntas], usados = 0;
  // Os tamanhos da tabela não foram confirmados na XJ 98. Se não servirem, vale só a soma, em até 3 mensagens.
  if (!erroDeLinha && (divide(b, n, true, cortes, kMaxJuntas, usados) || divide(b, n, false, cortes, 3, usados))) {
    for (size_t i = 0; i < usados; b += cortes[i++]) entrega(b, cortes[i], true);
    return;
  }
  entrega(b, n, false);
}

}  // namespace leitor
