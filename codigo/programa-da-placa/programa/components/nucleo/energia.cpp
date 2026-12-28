#include "energia.h"

namespace leitor {
namespace {

constexpr uint32_t kJanelaMs = 10'000;
constexpr uint32_t kMinimoCertas = 3;  // a soma tem 8 bits: um bloco de ruído em 256 passa por certo

}  // namespace

void Energia::ouviuRede(bool somaCerta, uint32_t agoraMs) {
  if (agoraMs - janelaMs_ >= kJanelaMs) {
    janelaMs_ = agoraMs;
    certas_ = erradas_ = 0;
  }
  (somaCerta ? certas_ : erradas_)++;
  if (certas_ >= kMinimoCertas && certas_ > erradas_) ultimaVidaMs_ = agoraMs;
}

bool Energia::deveDormir(const Situacao& s) {
  if (s.usb || s.carroRespondeu || s.botao || s.bateriaMv >= kMotorLigadoMv) ultimaVidaMs_ = s.agoraMs;
  if (s.bateriaMv >= kFracaMv || s.bateriaMv < kSemBateriaMv) ultimaBoaMs_ = s.agoraMs;
  uint32_t parado = s.agoraMs - ultimaVidaMs_;
  bool fraca = s.agoraMs - ultimaBoaMs_ >= kEsperaFracaMs;
  return parado >= (fraca ? kEsperaFracaMs : kEsperaMs);
}

}  // namespace leitor
