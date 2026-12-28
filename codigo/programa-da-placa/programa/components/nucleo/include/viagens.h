// Caixa-preta: guarda na memória da placa o que passou na rede CCD com o motor ligado e nenhum celular conversando.
// Guarda as mensagens como vieram; quem sabe o que significam é o app.
//
// A memória é um anel de páginas de 256 bytes. Cada página se entende sozinha e tem soma própria: faltar energia no
// meio de uma gravação perde só aquela página. Quando enche, as viagens mais antigas dão lugar às novas.
#pragma once
#include <cstddef>
#include <cstdint>

namespace leitor {

constexpr size_t kPagina = 256;
constexpr size_t kSetor = 4096;  // a menor parte que se apaga
constexpr size_t kPaginasPorSetor = kSetor / kPagina;

// Início da página; os números têm o byte menos significativo primeiro. A soma fica nos 2 últimos bytes.
enum CampoPagina : size_t {
  kPagMarca = 0,     // 1: 'V'
  kPagUsados = 1,    // 1: bytes de registros
  kPagNumero = 2,    // 4: cresce sempre; o lugar na memória é o resto da divisão pelo total de páginas
  kPagViagem = 6,    // 4
  kPagHora = 10,     // 4: décimos de segundo no relógio da placa
  kPagEpoca = 14,    // 4: identifica o relógio; muda quando a placa fica sem energia
  kPagBateria = 18,  // 2: mV
  kPagRegistros = 20,
  kPagSoma = kPagina - 2,
};
constexpr uint8_t kMarcaPagina = 'V';

// A memória e o relógio que não para no sono.
class Guarda {
 public:
  virtual ~Guarda() = default;
  virtual size_t tamanho() = 0;
  virtual bool le(size_t onde, uint8_t* b, size_t n) = 0;
  virtual bool grava(size_t onde, const uint8_t* b, size_t n) = 0;
  virtual bool apaga(size_t setor) = 0;
  virtual uint32_t agora() = 0;  // décimos de segundo
  virtual uint32_t epoca() = 0;
};

struct Viagem {
  uint32_t numero, epoca, inicio, fim;  // início e fim em décimos de segundo; o fim é o começo da última página
  uint32_t primeira, paginas;
};

class Viagens {
 public:
  static constexpr size_t kMaxViagens = 200;
  static constexpr uint32_t kFimDepoisDe = 300;  // 30 s com o motor desligado, como no app

  explicit Viagens(Guarda& g) : g_(g) {}

  // Acha onde a gravação parou e quais viagens há.
  void inicia();

  // Com alguém conversando, quem grava é o app: a viagem aberta aqui termina.
  void pausa(bool p);
  // Uma mensagem inteira de soma certa, com ID e soma.
  void mensagem(const uint8_t* m, size_t n);
  void tique(uint16_t bateriaMv);
  // Antes de dormir.
  void encerra();

  size_t quantas() const { return n_; }
  const Viagem& viagem(size_t i) const { return lista_[i]; }
  uint32_t ultima() const { return ultimaViagem_; }
  bool gravando() const { return aberta_; }
  bool pagina(uint32_t numero, uint8_t* b);
  uint32_t agora() { return g_.agora(); }
  uint32_t epoca() { return g_.epoca(); }

 private:
  void comecaPagina(uint32_t agora);
  void fechaPagina();
  void conta(const uint8_t* p);
  void esqueceSetor(uint32_t primeiraPagina);

  Guarda& g_;
  uint32_t total_ = 0;  // páginas
  uint32_t proxima_ = 0;
  bool falhou_ = false, pausada_ = false, aberta_ = false;
  uint32_t numero_ = 0, ultimaViagem_ = 0;
  uint32_t ultimoMotor_ = 0;
  uint16_t bateriaMv_ = 0;

  uint8_t pag_[kPagina];
  bool temPagina_ = false;

  struct Ultima { bool ha; uint32_t quando; uint8_t dados[8]; };
  Ultima ultimas_[256] = {};

  Viagem lista_[kMaxViagens];
  size_t n_ = 0;
};

}  // namespace leitor
