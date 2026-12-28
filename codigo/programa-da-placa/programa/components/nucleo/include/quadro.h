// Quadro de mensagem entre a placa e o celular (protocolo versão 1).
#pragma once
#include <cstddef>
#include <cstdint>
#include <functional>

namespace leitor {

constexpr uint8_t kVersao = 1;
constexpr size_t kMaxDados = 512;
constexpr size_t kMaxQuadro = kMaxDados + 10;

struct Quadro {
  uint8_t tipo = 0;
  uint16_t seq = 0;
  uint16_t n = 0;
  uint8_t dados[kMaxDados];
};

uint16_t crc16(const uint8_t* b, size_t n);

// Escreve o quadro inteiro em `saida` (kMaxQuadro bytes) e devolve o tamanho; 0 se os dados não couberem.
size_t montaQuadro(uint8_t* saida, uint8_t tipo, uint16_t seq, const uint8_t* dados, size_t n);

inline void poe16(uint8_t* p, uint16_t v) { p[0] = (uint8_t)v; p[1] = (uint8_t)(v >> 8); }
inline void poe32(uint8_t* p, uint32_t v) { poe16(p, (uint16_t)v); poe16(p + 2, (uint16_t)(v >> 16)); }
inline uint32_t le32(const uint8_t* p) { return p[0] | p[1] << 8 | p[2] << 16 | (uint32_t)p[3] << 24; }
inline uint16_t le16(const uint8_t* p) { return (uint16_t)(p[0] | p[1] << 8); }

// Junta pedaços de qualquer tamanho e entrega só os quadros íntegros.
class LeitorDeQuadros {
 public:
  using Entrega = std::function<void(const Quadro&)>;

  void recebe(const uint8_t* b, size_t n, const Entrega& entrega);
  // Chamar quando o resto de um quadro não chega: um tamanho falso no meio do lixo não pode
  // engolir os pedidos seguintes.
  void desistePedaco(const Entrega& entrega);
  bool pelaMetade() const { return usado_ != 0; }
  void limpa() { usado_ = 0; }

 private:
  void procura(const Entrega& entrega);
  void descarta(size_t n);

  uint8_t buf_[kMaxQuadro];
  size_t usado_ = 0;
  Quadro quadro_;
};

}  // namespace leitor
