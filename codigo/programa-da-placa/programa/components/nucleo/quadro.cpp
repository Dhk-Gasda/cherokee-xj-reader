#include "quadro.h"

#include <cstring>

namespace leitor {

uint16_t crc16(const uint8_t* b, size_t n) {
  uint16_t crc = 0xFFFF;
  while (n--) {
    crc ^= (uint16_t)(*b++ << 8);
    for (int i = 0; i < 8; i++) crc = crc & 0x8000 ? (uint16_t)(crc << 1 ^ 0x1021) : (uint16_t)(crc << 1);
  }
  return crc;
}

size_t montaQuadro(uint8_t* s, uint8_t tipo, uint16_t seq, const uint8_t* dados, size_t n) {
  if (n > kMaxDados) return 0;
  s[0] = 0xAA;
  s[1] = 0x55;
  s[2] = kVersao;
  s[3] = tipo;
  poe16(s + 4, seq);
  poe16(s + 6, (uint16_t)n);
  if (n) memcpy(s + 8, dados, n);
  poe16(s + 8 + n, crc16(s + 2, 6 + n));
  return n + 10;
}

void LeitorDeQuadros::descarta(size_t n) {
  usado_ -= n;
  memmove(buf_, buf_ + n, usado_);
}

void LeitorDeQuadros::recebe(const uint8_t* b, size_t n, const Entrega& entrega) {
  while (n) {
    size_t cabe = sizeof buf_ - usado_;
    if (cabe > n) cabe = n;
    memcpy(buf_ + usado_, b, cabe);
    usado_ += cabe;
    b += cabe;
    n -= cabe;
    procura(entrega);  // sempre abre espaço: um quadro completo nunca passa de kMaxQuadro
  }
}

void LeitorDeQuadros::desistePedaco(const Entrega& entrega) {
  while (usado_) {
    descarta(1);
    procura(entrega);
  }
}

void LeitorDeQuadros::procura(const Entrega& entrega) {
  for (;;) {
    size_t i = 0;
    while (i < usado_ && !(buf_[i] == 0xAA && (i + 1 == usado_ || buf_[i + 1] == 0x55))) i++;
    if (i) descarta(i);
    if (usado_ < 8) return;
    size_t n = le16(buf_ + 6);
    if (buf_[2] != kVersao || n > kMaxDados) {
      descarta(1);
      continue;
    }
    if (usado_ < n + 10) return;
    if (crc16(buf_ + 2, 6 + n) != le16(buf_ + 8 + n)) {
      descarta(1);
      continue;
    }
    quadro_.tipo = buf_[3];
    quadro_.seq = le16(buf_ + 4);
    quadro_.n = (uint16_t)n;
    memcpy(quadro_.dados, buf_ + 8, n);
    descarta(n + 10);
    entrega(quadro_);
  }
}

}  // namespace leitor
