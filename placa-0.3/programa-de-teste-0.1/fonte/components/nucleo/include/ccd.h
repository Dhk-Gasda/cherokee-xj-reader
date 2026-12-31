// Rede CCD: separa em mensagens os bytes que chegaram entre dois silêncios da rede.
#pragma once
#include <cstddef>
#include <cstdint>
#include <functional>

namespace leitor {

constexpr size_t kMaxBlocoCcd = 64;

// Tamanho da mensagem inteira, com ID e soma, dos IDs conhecidos; 0 se não se sabe.
// Vem do projeto ChryslerScanner, de László Dániel. Confirmar na XJ 98.
uint8_t tamanhoCcd(uint8_t id);

bool somaCerta(const uint8_t* b, size_t n);

// Entrega cada mensagem com `certa` = soma confere. `erroDeLinha` marca o bloco em que a serial viu
// ruído ou colisão: nada dele pode ser tomado como bom.
// Um byte sozinho não é mensagem (o FF que acorda a rede, por exemplo) e não é entregue.
void separaCcd(const uint8_t* b, size_t n, bool erroDeLinha,
               const std::function<void(const uint8_t*, size_t, bool certa)>& entrega);

}  // namespace leitor
