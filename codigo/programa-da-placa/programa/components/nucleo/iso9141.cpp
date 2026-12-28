#include "iso9141.h"

#include <algorithm>
#include <cstring>

#include "ccd.h"

namespace leitor {
namespace {

constexpr uint64_t kMs = 1000;
constexpr uint64_t kRepousoAntes = 300 * kMs;   // W5, a maior espera exigida antes do endereço
constexpr uint64_t kBit5Baud = 200 * kMs;
constexpr uint64_t kW1Max = 300 * kMs;
constexpr uint64_t kEntreChaves = 20 * kMs;     // W2 e W3 máximos
constexpr uint64_t kW4 = 30 * kMs;              // a norma pede de 25 a 50
constexpr uint64_t kW4Max = 50 * kMs;
constexpr uint64_t kP1Max = 20 * kMs;           // entre bytes da mesma resposta
constexpr uint64_t kP2Max = 50 * kMs;           // entre respostas
constexpr uint64_t kP3Min = 55 * kMs;           // da última resposta ao próximo pedido
constexpr uint64_t kP4 = 6 * kMs;               // entre bytes do pedido, de 5 a 20
constexpr uint64_t kFolga = 10 * kMs;           // atraso do chip, somado aos prazos de espera
constexpr uint64_t kEco = 8 * kMs;
constexpr size_t kMenorResposta = 5, kMaiorResposta = 11;

}  // namespace

bool Iso9141::enviaConferindo(uint8_t b) {
  l_.envia(b);
  return l_.recebeAte(l_.agoraUs() + kEco) == b;  // K é um fio só: a placa ouve o que manda
}

Codigo Iso9141::despertar(uint8_t endereco, uint8_t chaves[2]) {
  l_.modo(Modo::LinhaK);
  uint64_t t = l_.agoraUs() + kRepousoAntes;
  if (t < proximoEnvio_) t = proximoEnvio_;
  l_.dormeAte(t);
  if (!l_.recepcaoAlta()) return kColisao;  // linha presa em nível baixo

  for (int i = 0; i < 10; i++) {  // início, 8 bits do menos significativo, parada
    bool alto = i == 9 || (i > 0 && (endereco >> (i - 1) & 1));
    l_.baixaKL(!alto);
    t += kBit5Baud;
    l_.dormeAte(t);
  }
  l_.baixaKL(false);
  l_.limpaEntrada();

  int b = l_.recebeAte(t + kW1Max + kFolga);
  if (b < 0) return kCarroCalado;
  if (b != 0x55) return kColisao;
  for (int i = 0; i < 2; i++) {
    b = l_.recebeAte(l_.agoraUs() + kEntreChaves + kFolga);
    if (b < 0) return kPrazoEsgotado;
    chaves[i] = (uint8_t)b;
  }
  if (chaves[0] != chaves[1] || (chaves[0] != 0x08 && chaves[0] != 0x94)) return kNaoFaz;  // outro protocolo

  l_.dormeAte(l_.agoraUs() + kW4);
  if (!enviaConferindo((uint8_t)~chaves[1])) return kColisao;
  b = l_.recebeAte(l_.agoraUs() + kW4Max + kFolga);
  if (b < 0) return kPrazoEsgotado;
  return b == (uint8_t)~endereco ? kCerto : kColisao;
}

void Iso9141::abre(uint8_t endereco, RespostaObd& r) {
  r.codigo = despertar(endereco, r.dados);
  r.n = r.codigo == kCerto ? 2 : 0;
  proximoEnvio_ = l_.agoraUs() + kP3Min;
  if (r.codigo != kCerto) l_.modo(Modo::Solta);
}

void Iso9141::fecha() { l_.modo(Modo::Solta); }

void Iso9141::pede(const uint8_t* pedido, size_t n, uint32_t prazoMs, RespostaObd& r) {
  r.n = 0;
  uint8_t q[11] = {0x68, 0x6A, 0xF1};
  memcpy(q + 3, pedido, n);
  n += 3;
  q[n] = 0;
  for (size_t i = 0; i < n; i++) q[n] = (uint8_t)(q[n] + q[i]);
  n++;

  l_.dormeAte(proximoEnvio_);
  l_.limpaEntrada();
  for (size_t i = 0; i < n; i++) {
    if (i) l_.dormeAte(l_.agoraUs() + kP4);
    if (!enviaConferindo(q[i])) {
      r.codigo = kColisao;
      proximoEnvio_ = l_.agoraUs() + kP3Min;
      return;
    }
  }

  uint8_t buf[256];
  size_t usado = 0, inicio = 0;
  bool alguma = false, ruim = false, cheio = false;
  // Fecha a mensagem que começou em `inicio`. Com bytes-chave 94 o carro pode emendar respostas,
  // então o trecho é dividido onde a soma fecha.
  auto fechaMensagem = [&] {
    if (usado == inicio) return;
    alguma = true;
    separaCcd(buf + inicio, usado - inicio, false, [&](const uint8_t* m, size_t t, bool certa) {
      if (!certa || t < kMenorResposta || t > kMaiorResposta || r.n + 1 + t > sizeof r.dados) {
        ruim = true;
        return;
      }
      r.dados[r.n++] = (uint8_t)t;
      memcpy(r.dados + r.n, m, t);
      r.n += t;
    });
    if (usado - inicio == 1) ruim = true;
    inicio = usado;
  };

  uint64_t limite = l_.agoraUs() + std::min(prazoMs, kPrazoMaximoMs) * kMs;
  uint64_t ultimo = 0;
  for (;;) {
    int b;
    if (usado == 0) {
      b = l_.recebeAte(limite);
      if (b < 0) break;
    } else {
      b = l_.recebeAte(ultimo + kP1Max + 3 * kMs);
      if (b < 0) {
        fechaMensagem();
        b = l_.recebeAte(ultimo + kP2Max + kFolga);
        if (b < 0) break;
      }
    }
    ultimo = l_.agoraUs();
    if (usado == sizeof buf) {
      cheio = true;
      break;
    }
    buf[usado++] = (uint8_t)b;
  }
  fechaMensagem();
  proximoEnvio_ = (alguma ? ultimo : l_.agoraUs()) + kP3Min;

  // Uma resposta estragada entre as boas pode ser justamente a que traz um código de falha:
  // o app precisa saber que a leitura não está completa.
  r.codigo = !alguma ? kCarroCalado : ruim || cheio ? kSomaErrada : kCerto;
}

}  // namespace leitor
