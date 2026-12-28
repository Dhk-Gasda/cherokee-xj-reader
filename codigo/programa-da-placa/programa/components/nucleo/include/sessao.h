// A conversa com o celular ou o computador: recebe os pedidos, cuida dos avisos e decide o que pode ir ao carro.
// Tudo aqui roda em uma tarefa só; o que demora (diagnóstico) é entregue a outra e volta por `terminou`.
#pragma once
#include <bitset>
#include <utility>

#include "atualizacao.h"
#include "iso9141.h"
#include "quadro.h"
#include "sci.h"
#include "viagens.h"

namespace leitor {

enum class Elo : uint8_t { Nenhum = 0, Bluetooth = 1, Usb = 2 };

enum LinhaComFalha : uint8_t { kFalhaLigacao = 0, kFalhaCcd = 1, kFalhaSci = 2, kFalhaObd = 3, kFalhaEnergia = 4 };
enum MotivoFalha : uint8_t {
  kSemPedidos = 1,    // 5 s sem pedido: sessão OBD encerrada
  kCarroParou = 2,    // 5 s sem resposta do carro: sessão OBD encerrada
  kLinhaPresa = 3,    // linha em curto ou presa em um nível
  kBateriaBaixa = 4,
  kPerdeuAVez = 5,    // o outro lado (celular ou computador) mandou HELLO e assumiu
  kVaiDormir = 6,     // carro parado há 15 minutos
};

struct Trabalho {
  enum Tipo : uint8_t { AbreObd, PedeObd, Sci, SoltaLinhas } tipo = SoltaLinhas;
  Elo elo = Elo::Nenhum;
  uint8_t mensagem = 0;
  uint16_t seq = 0;
  uint32_t vez = 0;       // identifica a ligação que pediu
  uint8_t endereco = 0;
  uint16_t prazoMs = 0;
  uint8_t bytes[7];
  size_t n = 0;
  PedidoSci sci;
};

struct Resultado {
  Trabalho trabalho;
  Codigo codigo = kFalhaInterna;
  uint8_t dados[kMaxRespostaSci];
  size_t n = 0;
};

// O que o carro só responde, sem mudar nada nele. Lista fechada: o que não está nela é tratado como gravação.
bool soLeitura(uint8_t tipo, const uint8_t* dados, size_t n);

// Faz o trabalho nas linhas do carro; roda na tarefa de diagnóstico. Confere de novo que é leitura.
void executa(const Trabalho& t, Iso9141& iso, Linha& l, Resultado& r);

class Vizinhos {
 public:
  virtual ~Vizinhos() = default;
  // `aviso`: pode ser descartado; a implementação guarda espaço para as respostas. Falso se não coube.
  virtual bool envia(Elo elo, const uint8_t* quadro, size_t n, bool aviso) = 0;
  virtual void diagnostica(const Trabalho& t) = 0;
};

struct Identidade {
  const char* programa;
  const char* numero;
};

class Sessao {
 public:
  static constexpr uint8_t kModelo = 1;
  // CCD, SCI do motor, OBD ISO 9141-2 e tensão da bateria. SCI do câmbio, PCI e gravação não existem nesta versão.
  static constexpr uint32_t kCapacidades = 1u << 0 | 1u << 1 | 1u << 3 | 1u << 5;
  static constexpr uint16_t kBateriaMinimaMv = 9000;

  static constexpr uint32_t kCapacidadeViagens = 1u << 7;
  static constexpr uint32_t kCapacidadeAtualizacao = 1u << 8;
  static constexpr uint16_t kMotorLigadoMv = 13200;

  // `viagens` e `atualizacao` são opcionais: sem elas, a placa só não grava ou não troca de programa.
  Sessao(Vizinhos& v, Identidade id, Viagens* viagens = nullptr, Atualizacao* atualizacao = nullptr)
      : v_(v), id_(id), viagens_(viagens), atualizacao_(atualizacao) {}

  void recebe(Elo elo, const uint8_t* b, size_t n, uint32_t agoraMs);
  void caiu(Elo elo);
  void blocoCcd(const uint8_t* b, size_t n, bool erroDeLinha, uint32_t agoraMs);
  void terminou(const Resultado& r, uint32_t agoraMs);
  // A cada 10 ms, mais ou menos. `ccdBaixa`: nível da rede CCD neste instante.
  void tique(uint32_t agoraMs, uint16_t bateriaMv, bool ccdBaixa);

  void avisaSono(uint32_t agoraMs) { falha(kFalhaEnergia, kVaiDormir, agoraMs); }

  // Posição da chave física, lida no pino; nenhuma mensagem do celular ou do computador muda isto. Desligar vale na
  // hora; ligar só depois de 1 s firme, para um pulso no fio não passar por chave ligada.
  void chaveGravar(bool ligada, uint32_t agoraMs) {
    if (!ligada) desligadaEm_ = agoraMs;
    chaveGravar_ = ligada && (chaveGravar_ || agoraMs - desligadaEm_ >= 1000);
  }

  // Verdadeiro uma vez, se o carro respondeu a algum pedido desde a última consulta.
  bool carroRespondeu() { return std::exchange(carroRespondeu_, false); }
  Elo dono() const { return dono_; }
  bool ccdViva(uint32_t agoraMs) const { return estadoCcd(agoraMs) == 2; }

 private:
  void atende(Elo elo, const Quadro& q, uint32_t agoraMs);
  void responde(Elo elo, uint8_t tipo, uint16_t seq, uint8_t codigo, const uint8_t* dados = nullptr, size_t n = 0);
  bool avisa(uint8_t tipo, const uint8_t* dados, size_t n);
  void falha(uint8_t linha, uint8_t motivo, uint32_t agoraMs);
  void trocaDono(Elo elo);
  void desligaCcd();
  uint8_t estadoCcd(uint32_t agoraMs) const;
  void situacao(uint8_t* p, uint32_t agoraMs) const;
  void respondeViagens(Elo elo, const Quadro& q);
  void atendeAtualizacao(Elo elo, const Quadro& q, uint32_t agoraMs);
  void enviaTrabalho(Trabalho& t, Elo elo, const Quadro& q);

  Vizinhos& v_;
  Identidade id_;
  Viagens* viagens_;
  Atualizacao* atualizacao_;
  LeitorDeQuadros leitores_[2];
  uint32_t ultimoPedaco_[2] = {};
  uint32_t ultimoPedidoUsb_ = 0;
  uint8_t montagem_[kMaxQuadro];

  Elo dono_ = Elo::Nenhum;
  uint32_t vez_ = 0;
  uint16_t seqAviso_ = 0;
  uint32_t ultimoBatimento_ = 0;
  uint16_t bateriaMv_ = 0;
  bool avisouBateria_ = false;
  bool chaveGravar_ = false;
  uint32_t desligadaEm_ = 0;

  bool ccdLigada_ = false, ccdPresa_ = false, ccdOuviu_ = false;
  uint32_t ccdBaixaDesde_ = 0;
  bool ccdBaixa_ = false;
  uint32_t ultimaValida_ = 0, ligadaEm_ = 0;
  uint32_t validas_ = 0, erradas_ = 0, descartadas_ = 0;
  std::bitset<256> filtro_;
  bool filtrando_ = false;

  bool ocupada_ = false;
  bool carroRespondeu_ = false;
  bool obdAberto_ = false, sciUsada_ = false;
  uint8_t chaves_[2] = {};
  uint32_t ultimoPedidoObd_ = 0, ultimaRespostaObd_ = 0, ultimaSci_ = 0;
};

}  // namespace leitor
