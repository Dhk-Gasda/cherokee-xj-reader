#include "atualizacao.h"

#include <cstring>

namespace leitor {

bool programaDestaPlaca(const uint8_t* b, size_t n) {
  // Formato do ESP-IDF: marca E9, chip na posição 12 (9 = ESP32-S3) e a ficha do programa a partir da 32.
  static const uint8_t kFicha[4] = {0x32, 0x54, 0xCD, 0xAB};
  static const char kNome[] = "leitor-xj";
  return n >= Atualizacao::kInicioMinimo && b[0] == 0xE9 && b[12] == 9 && b[13] == 0 &&
         memcmp(b + 32, kFicha, sizeof kFicha) == 0 && memcmp(b + 80, kNome, sizeof kNome) == 0;
}

bool Atualizacao::comeca(size_t tamanho, uint32_t agoraMs) {
  desiste();
  if (tamanho < kInicioMinimo || !p_.comeca(tamanho)) return false;
  estado_ = Recebendo;
  tamanho_ = tamanho;
  recebido_ = 0;
  ultimo_ = agoraMs;
  return true;
}

Atualizacao::Bloco Atualizacao::bloco(size_t posicao, const uint8_t* b, size_t n, uint32_t agoraMs) {
  if (estado_ != Recebendo) return ForaDeOrdem;
  if (posicao < recebido_ && n <= recebido_ - posicao) return Aceito;  // repetido: a resposta anterior se perdeu
  if (posicao != recebido_ || n == 0 || n > tamanho_ - recebido_) return ForaDeOrdem;
  if ((posicao == 0 && !programaDestaPlaca(b, n)) || !p_.escreve(b, n)) {
    desiste();
    return Recusado;
  }
  recebido_ += n;
  ultimo_ = agoraMs;
  return Aceito;
}

bool Atualizacao::termina(uint32_t agoraMs) {
  estado_ = Parada;
  autorizada_ = false;  // uma troca por toque
  if (!p_.termina()) return false;
  estado_ = Pronta;
  ultimo_ = agoraMs;
  return true;
}

void Atualizacao::desiste() {
  if (estado_ != Recebendo) return;  // depois de conferido, não tem volta: a placa já vai reiniciar
  p_.desiste();
  estado_ = Parada;
}

void Atualizacao::tique(uint32_t agoraMs) {
  if (autorizada_ && estado_ == Parada && agoraMs - autorizadaEm_ >= kJanelaMs) autorizada_ = false;
  if (estado_ == Recebendo && agoraMs - ultimo_ >= kSemDadosMs) desiste();
}

}  // namespace leitor
