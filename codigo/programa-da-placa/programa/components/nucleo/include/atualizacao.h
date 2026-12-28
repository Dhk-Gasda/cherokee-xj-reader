// Troca do programa da placa pela própria conversa. A placa tem dois lugares para o programa: o novo vai para o lugar
// livre, e o antigo só deixa de valer depois de o novo chegar inteiro, ser conferido e atender alguém.
#pragma once
#include <cstddef>
#include <cstdint>

namespace leitor {

// O lugar livre da memória.
class Programas {
 public:
  virtual ~Programas() = default;
  virtual bool comeca(size_t tamanho) = 0;  // falso se não couber
  virtual bool escreve(const uint8_t* b, size_t n) = 0;
  // Confere o programa inteiro e o deixa para o próximo reinício. Falso se veio estragado: segue valendo o atual.
  virtual bool termina() = 0;
  virtual void desiste() = 0;
  // Alguém conversou com este programa: ele funciona, e a placa não precisa mais voltar ao anterior.
  virtual void aprova() = 0;
};

class Atualizacao {
 public:
  static constexpr uint32_t kJanelaMs = 2 * 60 * 1000;  // depois do toque no BOOT
  static constexpr uint32_t kSemDadosMs = 30 * 1000;
  static constexpr uint32_t kReinicioMs = 1000;  // tempo de a resposta sair pelo rádio
  static constexpr size_t kInicioMinimo = 112;   // onde termina o nome do programa, no começo do arquivo

  explicit Atualizacao(Programas& p) : p_(p) {}

  void toque(uint32_t agoraMs) { autorizadaEm_ = agoraMs; autorizada_ = true; }
  bool autorizada() const { return autorizada_; }

  bool comeca(size_t tamanho, uint32_t agoraMs);
  enum Bloco { Aceito, ForaDeOrdem, Recusado };
  Bloco bloco(size_t posicao, const uint8_t* b, size_t n, uint32_t agoraMs);
  bool completa() const { return estado_ == Recebendo && recebido_ == tamanho_; }
  bool termina(uint32_t agoraMs);
  void desiste();
  void aprova() { p_.aprova(); }
  void tique(uint32_t agoraMs);

  size_t recebido() const { return recebido_; }
  // Enquanto recebe ou espera o reinício, a placa não faz mais nada.
  bool ativa() const { return estado_ != Parada; }
  bool horaDeReiniciar(uint32_t agoraMs) const { return estado_ == Pronta && agoraMs - ultimo_ >= kReinicioMs; }

 private:
  Programas& p_;
  enum { Parada, Recebendo, Pronta } estado_ = Parada;
  bool autorizada_ = false;
  uint32_t autorizadaEm_ = 0, ultimo_ = 0;
  size_t tamanho_ = 0, recebido_ = 0;
};

// O começo do arquivo diz para que chip e que placa ele é. Uma placa de pinos diferentes terá outro nome de programa.
bool programaDestaPlaca(const uint8_t* b, size_t n);

}  // namespace leitor
