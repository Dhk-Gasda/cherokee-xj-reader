#include "sci.h"

#include <algorithm>

namespace leitor {

bool leituraSciPermitida(const uint8_t* b, size_t n) {
  if (n == 0) return false;
  switch (b[0]) {
    case 0x10:  // códigos de falha guardados
    case 0x11:  // códigos pendentes
    case 0x2E:  // códigos vistos em uma viagem
      return n == 1;
    case 0x14:  // um dado de diagnóstico
      return n == 2;
    default:
      return false;
  }
}

void pedeSci(Linha& l, const PedidoSci& p, RespostaSci& r) {
  r.n = 0;
  l.modo(p.configB ? Modo::SciB : Modo::SciA);
  l.limpaEntrada();
  uint64_t fim = l.agoraUs() + std::min<uint64_t>(p.prazoMs, kPrazoMaximoMs) * 1000;
  size_t maximo = p.maximo < kMaxRespostaSci ? p.maximo : kMaxRespostaSci;

  for (size_t i = 0; i < p.n; i++) {
    l.envia(p.bytes[i]);
    if (!p.esperaEco) continue;
    int b = l.recebeAte(fim);
    if (b < 0) {
      r.codigo = r.n ? kPrazoEsgotado : kCarroCalado;
      return;
    }
    if (r.n < maximo) r.dados[r.n++] = (uint8_t)b;
    if (b != p.bytes[i]) {  // não mandar o resto: o módulo entendeu outra coisa
      r.codigo = kColisao;
      return;
    }
  }
  while (r.n < maximo) {
    uint64_t ate = r.n ? l.agoraUs() + p.silencioMs * 1000ull : fim;
    bool peloPrazo = ate >= fim;
    int b = l.recebeAte(peloPrazo ? fim : ate);
    if (b < 0) {
      r.codigo = r.n == 0 ? kCarroCalado : peloPrazo ? kPrazoEsgotado : kCerto;
      return;
    }
    r.dados[r.n++] = (uint8_t)b;
  }
  r.codigo = kCerto;
}

}  // namespace leitor
