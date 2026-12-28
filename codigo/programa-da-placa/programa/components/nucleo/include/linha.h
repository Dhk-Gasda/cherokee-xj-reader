// O que os protocolos de diagnóstico precisam da parte elétrica. No chip é a serial; no teste, um carro simulado.
#pragma once
#include <cstddef>
#include <cstdint>

namespace leitor {

// Resultado de cada pedido, como no protocolo.
enum Codigo : uint8_t {
  kCerto = 0,
  kCarroCalado = 1,
  kColisao = 2,
  kPrazoEsgotado = 3,
  kDesconhecido = 4,
  kOcupada = 5,
  kTensaoBaixa = 6,
  kPedidoInvalido = 7,
  kNaoFaz = 8,
  kNaoPermitido = 9,
  kObdFechado = 10,
  kSomaErrada = 11,
  kFalhaInterna = 12,
  kMotorLigado = 13,  // só para trocar o programa da placa
};

// Nenhum pedido prende as linhas por mais que isto, seja qual for o prazo pedido: só há um pedido por vez.
constexpr uint32_t kPrazoMaximoMs = 5000;

enum class Modo {
  Solta,    // nada ligado ao carro
  LinhaK,   // ISO 9141-2, pinos 7 e 15
  SciA,     // envia no pino 6, ouve no 7
  SciB,     // envia no pino 12, ouve no 7
};

class Linha {
 public:
  virtual ~Linha() = default;
  virtual uint64_t agoraUs() = 0;
  virtual void dormeAte(uint64_t us) = 0;
  virtual void modo(Modo m) = 0;
  // Põe as linhas K e L em nível baixo ou solta as duas (só em Modo::LinhaK, fora de envio).
  virtual void baixaKL(bool baixa) = 0;
  virtual bool recepcaoAlta() = 0;
  virtual void envia(uint8_t b) = 0;
  // Próximo byte, ou -1 se nada chegar até o prazo.
  virtual int recebeAte(uint64_t us) = 0;
  virtual void limpaEntrada() = 0;
};

}  // namespace leitor
