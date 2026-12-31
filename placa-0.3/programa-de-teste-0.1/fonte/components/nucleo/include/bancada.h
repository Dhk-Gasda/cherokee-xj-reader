// Teste de bancada da placa 0.3: comandos digitados e as travas de 12 V e 20 V. Sem nada do chip, para testar no computador.
#pragma once
#include <cstdint>
#include <string>

namespace bancada {

enum class Medida { Bateria, Bateria2, Referencia, Vbb, Vpp };  // tensão no pino do chip, em mV

// Linhas da tomada OBD que o chip lê e puxa para baixo.
constexpr int kLinhas[] = {7, 15, 6, 9, 12, 14};
constexpr int kLinhasGravacao[] = {6, 9, 12, 14};

struct Ccd {
  uint32_t certas, erradas;
};

// O que a placa sabe fazer. Uma versão usa o chip e a outra, nos testes, é uma placa simulada.
class Placa {
 public:
  virtual ~Placa() = default;
  virtual uint32_t agoraMs() = 0;
  // Espera e mantém viva a alternância do IO38. Devolve falso se alguém digitou algo ou o cabo USB saiu.
  virtual bool espera(uint32_t ms) = 0;
  virtual void escreve(const std::string& s) = 0;
  virtual int mede(Medida m) = 0;
  virtual bool chaveGravar() = 0;
  virtual bool botaoBoot() = 0;
  virtual void luz(int qual, bool acesa) = 0;  // 0 azul, 1 amarela, 2 vermelha

  virtual void resistores5V(bool liga) = 0;
  virtual void resistor12V(int linha, bool liga) = 0;  // 7 ou 15
  virtual void puxaBaixo(int linha, bool baixa) = 0;
  virtual bool linhaAlta(int linha) = 0;

  // Comando dos transistores de gravação. Só tem efeito com o ARM presente.
  virtual void comando(int linha, int volts, bool liga) = 0;
  virtual void desligaComandos() = 0;
  // Alterna o IO38 enquanto `espera` for chamada E a chave estiver na posição dada. Se uma das duas falhar, para sozinho e
  // desliga os comandos, sem depender do resto do programa.
  virtual void alterna(bool chaveLigada) = 0;
  virtual bool alternando() = 0;
  virtual void paraAlternar(bool nivel) = 0;  // e deixa o pino parado neste nível

  virtual Ccd ccd() = 0;                    // contadores desde que ligou
  virtual uint32_t ultimaCcdMs() = 0;       // instante da última mensagem certa que não foi enviada por nós; 0 = nunca
  virtual std::string ultimasCcd() = 0;     // as mensagens mais recentes, em hexadecimal
  virtual void enviaCcd(const uint8_t* b, size_t n) = 0;

  virtual void dorme(uint32_t segundos) = 0;   // não volta: reinicia ao acordar
  virtual void reinicia() = 0;                 // não volta
  virtual void travaDeProposito() = 0;         // não volta: para de cuidar de tudo, sem desligar nada
};

class Bancada {
 public:
  explicit Bancada(Placa& p) : p_(p) {}
  void saudacao();
  void linha(const std::string& texto);  // um comando inteiro, sem o Enter
  void tudoDesligado();

 private:
  struct Leitura {
    int bateria, bateria2, referencia, corrigida, vbb, vpp;  // mV, já na escala de fora do chip
  };
  Leitura mede();
  void diga(const char* formato, ...) __attribute__((format(printf, 2, 3)));
  bool confere(bool ok, const char* formato, ...) __attribute__((format(printf, 3, 4)));
  bool semCarro();
  bool prontaParaTensao(bool chave);
  void mostraMedidas(bool umaLinha);
  void luzes();
  void linhas();
  void seguraPino(int qual);
  void linha12(int qual);
  void trava(const std::string& modo);
  void grava(int volts, int pino, const std::string& opcao, int segundos);
  void descarga();
  void ouveCcd(int segundos);
  void enviaCcd();

  Placa& p_;
  bool confirmado_ = false;
};

}  // namespace bancada
