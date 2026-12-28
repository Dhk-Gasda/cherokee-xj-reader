#include <cstdio>
#include <cstring>
#include <random>

#include "atualizacao.h"
#include "carro_simulado.h"
#include "ccd.h"
#include "energia.h"
#include "exemplos.h"
#include "pareamento.h"
#include "sessao.h"
#include "viagens.h"

static int falhas = 0, conferidas = 0;
#define CONFERE(x) do { conferidas++; if (!(x)) { falhas++; printf("FALHOU %s:%d  %s\n", __FILE__, __LINE__, #x); } } while (0)

static Bytes hex(const char* s) {
  Bytes b;
  for (; *s; s += 2) { unsigned v; sscanf(s, "%2x", &v); b.push_back((uint8_t)v); }
  return b;
}
static std::vector<Bytes> partes(const uint8_t* d, size_t n) {
  std::vector<Bytes> r;
  for (size_t i = 0; i < n; i += 1 + d[i]) r.emplace_back(d + i + 1, d + i + 1 + d[i]);
  return r;
}
static std::vector<std::pair<Bytes, bool>> separa(Bytes b, bool erro = false) {
  std::vector<std::pair<Bytes, bool>> r;
  separaCcd(b.data(), b.size(), erro, [&](const uint8_t* m, size_t n, bool c) { r.push_back({Bytes(m, m + n), c}); });
  return r;
}
static Bytes junta(Bytes a, const Bytes& b) { a.insert(a.end(), b.begin(), b.end()); return a; }

// ------------------------------------------------------------------ quadro
struct Lido { int tipo, seq; Bytes dados; bool operator==(const Lido& o) const { return tipo == o.tipo && seq == o.seq && dados == o.dados; } };

static void testaQuadro() {
  CONFERE(crc16((const uint8_t*)"123456789", 9) == 0x29B1);
  Bytes tudo;
  std::vector<Lido> esperado;
  for (auto& e : kExemplos) {
    Bytes d = hex(e.dados), q = hex(e.quadro);
    uint8_t s[kMaxQuadro];
    size_t n = montaQuadro(s, (uint8_t)e.tipo, (uint16_t)e.seq, d.data(), d.size());
    CONFERE(Bytes(s, s + n) == q);
    tudo = junta(tudo, q);
    esperado.push_back({e.tipo, e.seq, d});
  }
  std::mt19937 sorte(1);
  for (int volta = 0; volta < 300; volta++) {
    LeitorDeQuadros l;
    std::vector<Lido> lidos;
    auto guarda = [&](const Quadro& q) { lidos.push_back({q.tipo, q.seq, Bytes(q.dados, q.dados + q.n)}); };
    Bytes fluxo;
    if (volta % 2) for (int i = 0; i < 40; i++) fluxo.push_back((uint8_t)(sorte() % 0xA0));  // lixo sem início falso
    fluxo = junta(fluxo, tudo);
    for (size_t i = 0; i < fluxo.size();) {
      size_t n = std::min<size_t>(1 + sorte() % 300, fluxo.size() - i);
      l.recebe(&fluxo[i], n, guarda);
      i += n;
    }
    CONFERE(lidos == esperado);
  }
  // Início falso com tamanho grande engole os pedidos até a placa desistir dele; aí eles aparecem todos.
  LeitorDeQuadros l;
  std::vector<Lido> lidos;
  auto guarda = [&](const Quadro& q) { lidos.push_back({q.tipo, q.seq, Bytes(q.dados, q.dados + q.n)}); };
  Bytes falso = {0xAA, 0x55, 1, 1, 0, 0, 0xFF, 1};
  l.recebe(falso.data(), falso.size(), guarda);
  l.recebe(hex(kExemplos[0].quadro).data(), 11, guarda);
  CONFERE(lidos.empty() && l.pelaMetade());
  l.desistePedaco(guarda);
  CONFERE(lidos.size() == 1 && lidos[0].tipo == 1);
}

// ------------------------------------------------------------------ CCD
static void testaCcd() {
  Bytes a = hex("E400F4D8"), b = comSoma({0x24, 40, 64}), c = comSoma({0x0C, 110, 90, 150, 100});
  CONFERE((separa(a) == std::vector<std::pair<Bytes, bool>>{{a, true}}));
  CONFERE((separa(junta(a, b)) == std::vector<std::pair<Bytes, bool>>{{a, true}, {b, true}}));
  CONFERE((separa(junta(junta(a, c), b)) == std::vector<std::pair<Bytes, bool>>{{a, true}, {c, true}, {b, true}}));
  Bytes ruim = a; ruim[1] ^= 4;
  CONFERE((separa(ruim) == std::vector<std::pair<Bytes, bool>>{{ruim, false}}));
  CONFERE((separa(a, true) == std::vector<std::pair<Bytes, bool>>{{a, false}}));
  CONFERE(separa({0xFF}).empty());
  // Quatro ou mais juntas, e um par cuja soma do bloco inteiro também fecha por acaso.
  Bytes muitas = junta(junta(junta(a, b), junta(c, a)), junta(b, c));
  CONFERE((separa(muitas) == std::vector<std::pair<Bytes, bool>>{{a, true}, {b, true}, {c, true}, {a, true}, {b, true}, {c, true}}));
  int acasos = 0;
  for (int x = 0; x < 256; x++) {
    Bytes p = comSoma({0x24, 40, (uint8_t)x}), q = comSoma({0x25, 7}), j = junta(p, q);
    acasos += somaCerta(j.data(), j.size());
    CONFERE((separa(j) == std::vector<std::pair<Bytes, bool>>{{p, true}, {q, true}}));
  }
  CONFERE(acasos > 0);
  // Se o carro usar outro tamanho para um ID da tabela, a mensagem continua valendo.
  Bytes outra = comSoma({0x24, 1, 2, 3, 4});
  CONFERE((separa(outra) == std::vector<std::pair<Bytes, bool>>{{outra, true}}));
}

// ------------------------------------------------------------------ OBD
static void testaObd() {
  static RespostaObd r;
  auto novo = [](CarroSimulado& c) {
    c.respostas[{1, 5}] = {{0x41, 5, 0x7B}};
    c.respostas[{3}] = {{0x43, 1, 0x18, 3, 0, 0, 0}, {0x43, 4, 0x20, 0, 0, 0, 0}};
    c.respostas[{2, 5, 0}] = {{0x42, 5, 0, 0x7B}};
  };
  for (uint8_t chave : {0x08, 0x94}) {
    CarroSimulado c; novo(c); c.chave = chave;
    c.emendaRespostas = chave == 0x94;
    Iso9141 iso(c);
    iso.abre(0x33, r);
    CONFERE(r.codigo == kCerto && r.n == 2 && r.dados[0] == chave && r.dados[1] == chave);
    uint8_t agua[] = {1, 5}, codigos[] = {3}, quadro[] = {2, 5, 0};
    iso.pede(agua, 2, 1000, r);
    CONFERE(r.codigo == kCerto && partes(r.dados, r.n) == std::vector<Bytes>{hex("486B1041057B84")});
    uint64_t antes = c.t;
    iso.pede(codigos, 1, 1000, r);
    CONFERE(r.codigo == kCerto && partes(r.dados, r.n).size() == 2);
    CONFERE(c.t - antes < 400'000);  // não espera o prazo inteiro
    iso.pede(quadro, 3, 1000, r);
    CONFERE(r.codigo == kCerto && r.n == 9);
    CONFERE((c.pedidos == std::vector<Bytes>{{1, 5}, {3}, {2, 5, 0}}));
    CONFERE(c.queixa.empty());
    if (!c.queixa.empty()) printf("  carro: %s\n", c.queixa.c_str());
    uint8_t outro[] = {1, 0x5C};
    antes = c.t;
    iso.pede(outro, 2, 300, r);
    CONFERE(r.codigo == kCarroCalado && r.n == 0 && c.t - antes < 450'000);
  }
  { CarroSimulado c; novo(c); c.calado = true; Iso9141 i(c); i.abre(0x33, r);
    CONFERE(r.codigo == kCarroCalado && c.modoAtual == Modo::Solta && c.t < 1'000'000 + 3'000'000); }
  { CarroSimulado c; novo(c); c.linhaPresa = true; Iso9141 i(c); i.abre(0x33, r); CONFERE(r.codigo == kColisao); }
  { CarroSimulado c; novo(c); c.chave = 0x8F; Iso9141 i(c); i.abre(0x33, r); CONFERE(r.codigo == kNaoFaz); }
  { CarroSimulado c; novo(c); Iso9141 i(c); i.abre(0x33, r); c.ecoErrado = true;
    uint8_t p[] = {1, 5}; i.pede(p, 2, 500, r); CONFERE(r.codigo == kColisao && c.pedidos.empty()); }
  // Uma das duas respostas de códigos de falha vem estragada: não pode passar por leitura completa.
  { CarroSimulado c; novo(c); c.somaErrada = true; Iso9141 i(c); i.abre(0x33, r);
    uint8_t p[] = {3}; i.pede(p, 1, 500, r); CONFERE(r.codigo == kSomaErrada && partes(r.dados, r.n).size() == 1); }
  // Carro no limite da norma.
  { CarroSimulado c; novo(c); c.atrasoSync = 299'000; c.atrasoResposta = 49'000; Iso9141 i(c); i.abre(0x33, r); CONFERE(r.codigo == kCerto);
    uint8_t p[] = {3}; i.pede(p, 1, 500, r); CONFERE(r.codigo == kCerto && partes(r.dados, r.n).size() == 2 && c.queixa.empty()); }
}

// ------------------------------------------------------------------ SCI
static void testaSci() {
  RespostaSci r;
  PedidoSci p;
  p.esperaEco = true; p.prazoMs = 500; p.maximo = 64; p.silencioMs = 50; p.bytes[0] = 0x10; p.n = 1;
  CarroSimulado c;
  c.sci[{0x10}] = {0x01, 0x18, 0xFE, 0x27};
  pedeSci(c, p, r);
  CONFERE(r.codigo == kCerto && Bytes(r.dados, r.dados + r.n) == hex("100118FE27") && c.modoAtual == Modo::SciA);
  p.configB = true; p.maximo = 3;
  pedeSci(c, p, r);
  CONFERE(r.codigo == kCerto && r.n == 3 && c.modoAtual == Modo::SciB);
  { CarroSimulado d; d.sciCalado = true; pedeSci(d, p, r); CONFERE(r.codigo == kCarroCalado && r.n == 0); }
  { CarroSimulado d; d.ecoSciErrado = true; p.bytes[0] = 0x14; p.bytes[1] = 5; p.n = 2; pedeSci(d, p, r);
    CONFERE(r.codigo == kColisao && d.enviadosSci.size() == 1); }  // não manda o segundo byte
  int permitidos = 0;
  for (int a = 0; a < 256; a++) {
    uint8_t b[3] = {(uint8_t)a, 5, 5};
    for (size_t n = 1; n <= 3; n++) permitidos += leituraSciPermitida(b, n);
  }
  CONFERE(permitidos == 4);
}

// ------------------------------------------------------------------ sessão inteira, com o carro
struct Mundo : Vizinhos {
  CarroSimulado carro;
  Iso9141 iso{carro};
  Sessao s;
  std::vector<std::pair<Elo, Lido>> saiu;
  std::vector<Trabalho> fila;
  bool semEspaco = false, ccdBaixa = false;
  uint16_t mv = 13820;

  explicit Mundo(Viagens* v = nullptr, Atualizacao* a = nullptr) : s(*this, {"0.1.7", "XJ-0001"}, v, a) { passa(10); }  // a primeira medida da bateria
  uint32_t ms() { return (uint32_t)(carro.t / 1000); }
  bool envia(Elo e, const uint8_t* q, size_t n, bool aviso) override {
    if (aviso && semEspaco) return false;
    LeitorDeQuadros l;
    int antes = (int)saiu.size();
    l.recebe(q, n, [&](const Quadro& x) { saiu.push_back({e, {x.tipo, x.seq, Bytes(x.dados, x.dados + x.n)}}); });
    CONFERE((int)saiu.size() == antes + 1);
    return true;
  }
  void diagnostica(const Trabalho& t) override { fila.push_back(t); }
  void roda() {
    while (!fila.empty()) {
      Trabalho t = fila.front();
      fila.erase(fila.begin());
      static Resultado r;
      executa(t, iso, carro, r);
      s.terminou(r, ms());
    }
  }
  void passa(uint32_t quanto) {
    for (uint32_t i = 0; i < quanto; i += 10) { carro.t += 10'000; s.tique(ms(), mv, ccdBaixa); roda(); }
  }
  void manda(Elo e, int tipo, const Bytes& d, int seq = 7) {
    uint8_t q[kMaxQuadro];
    size_t n = montaQuadro(q, (uint8_t)tipo, (uint16_t)seq, d.data(), d.size());
    s.recebe(e, q, n, ms());
  }
  // Manda, deixa o carro responder e devolve os dados da resposta.
  Bytes pede(int tipo, const Bytes& d, Elo e = Elo::Usb) {
    saiu.clear();
    manda(e, tipo, d);
    roda();
    for (auto& [elo, l] : saiu) if (elo == e && l.tipo == (tipo | 0x80) && l.seq == 7) return l.dados;
    return {};
  }
  std::vector<Lido> avisos(int tipo) {
    std::vector<Lido> r;
    for (auto& [e, l] : saiu) if (l.tipo == tipo) r.push_back(l);
    return r;
  }
};

static void testaSessao() {
  {  // antes do HELLO nada sai e nada é aceito
    Mundo m;
    m.passa(3000);
    CONFERE(m.saiu.empty());
    CONFERE(m.pede(0x02, {}) == Bytes{kOcupada});
    CONFERE(m.pede(0x01, {}) == Bytes{kPedidoInvalido} && m.pede(0x01, {0}) == Bytes{kPedidoInvalido});
    CONFERE(m.pede(0x01, {1}) == junta(hex("0001012B000000"), hex("302E312E3700584A2D3030303100")));
    m.saiu.clear();
    m.passa(3000);
    auto h = m.avisos(0x40);
    CONFERE(h.size() == 3 && h[2].seq == h[0].seq + 2 && h[0].dados.size() == 24);
    CONFERE(h[0].dados[4] == 0xFC && h[0].dados[5] == 0x35 && h[0].dados[6] == 0 && h[0].dados[7] == 0);
    CONFERE(m.pede(0x02, {}).size() == 25);
  }
  {  // o programa do computador fechou com o cabo ligado: depois de 30 s a placa se dá por solta
    Mundo m;
    m.pede(1, {1});
    m.pede(0x10, {1});
    m.passa(29'000);
    CONFERE(m.s.dono() == Elo::Usb && m.pede(2, {}).size() == 25);  // qualquer pedido renova o prazo
    m.passa(29'000);
    CONFERE(m.s.dono() == Elo::Usb);
    m.passa(1'500);
    CONFERE(m.s.dono() == Elo::Nenhum && !m.s.ccdViva(m.ms()));
    m.saiu.clear();
    m.passa(3'000);
    CONFERE(m.saiu.empty() && m.pede(2, {}) == Bytes{kOcupada});
    CONFERE(m.pede(1, {1}).size() > 5 && m.s.dono() == Elo::Usb);
    m.pede(1, {1}, Elo::Bluetooth);  // no Bluetooth quem avisa a saída é a própria ligação
    m.passa(60'000);
    CONFERE(m.s.dono() == Elo::Bluetooth);
  }
  {  // tudo o que não é leitura é recusado e nunca chega ao carro
    Mundo m;
    m.pede(1, {1});
    CONFERE(m.pede(0x12, {0x24, 1}) == Bytes{kNaoPermitido});
    for (int t = 0x60; t <= 0x6F; t++) CONFERE(m.pede(t, {1, 2, 3}) == Bytes{kNaoPermitido});
    CONFERE(m.pede(0x33, {}) == Bytes{kDesconhecido} && m.pede(0x42, {}) == Bytes{kDesconhecido});
    CONFERE(m.pede(0x30, {0x33})[0] == kCerto);
    for (int modo = 0; modo < 256; modo++) {
      bool le = modo == 1 || modo == 2 || modo == 3 || modo == 7 || modo == 9 || modo == 10;
      Bytes r = m.pede(0x31, {0x64, 0, (uint8_t)modo, 0});
      if (!le) CONFERE(r == Bytes{kNaoPermitido});
      if (r == Bytes{kObdFechado}) m.pede(0x30, {0x33});
    }
    for (auto& p : m.carro.pedidos) CONFERE(p[0] != 4 && p[0] != 8);
    CONFERE(m.carro.pedidos.size() == 6);
    m.pede(0x32, {});
    CONFERE(m.pede(0x20, hex("01000101F401400032001400")) != Bytes{kNaoPermitido});
    for (const char* p : {"01000101F40140003200" "17", "01000101F40140003200" "1301", "01000101F40140003200" "1010",
                          "01000101F40140003200" "360401", "01000201F40140003200" "10"}) {
      CONFERE(m.pede(0x20, hex(p)) == Bytes{kNaoPermitido});
    }
    CONFERE(m.pede(0x20, hex("02000101F4014000320010")) == Bytes{kNaoFaz});
    CONFERE(m.pede(0x20, hex("01000101F40140003200")) == Bytes{kPedidoInvalido});
    CONFERE((m.carro.enviadosSci == std::vector<uint8_t>{0x14, 0x00}));
  }
  {  // OBD do começo ao fim, com os tempos da sessão
    Mundo m;
    m.carro.respostas[{1, 5}] = {{0x41, 5, 0x7B}};
    m.pede(1, {1});
    CONFERE(m.pede(0x31, {0xE8, 3, 1, 5}) == Bytes{kObdFechado});
    CONFERE(m.pede(0x30, {0x33}) == hex("000808"));
    CONFERE(m.pede(0x31, {0xE8, 3, 1, 5}) == hex("0007486B1041057B84"));
    CONFERE(m.pede(0x20, hex("01000101F4014000320010")) == Bytes{kOcupada});
    m.manda(Elo::Usb, 0x31, {0xE8, 3, 1, 5});         // ainda na fila do diagnóstico
    CONFERE((m.saiu.clear(), m.manda(Elo::Usb, 0x31, {0xE8, 3, 1, 5}), m.saiu.size() == 1 && m.saiu[0].second.dados == Bytes{kOcupada}));
    m.roda();
    m.saiu.clear();
    m.passa(4900);
    CONFERE(m.avisos(0x42).empty());
    m.passa(200);
    auto f = m.avisos(0x42);
    CONFERE(f.size() == 1 && f[0].dados[4] == kFalhaObd && f[0].dados[5] == kSemPedidos);
    CONFERE(m.carro.modoAtual == Modo::Solta);
    CONFERE(m.pede(0x31, {0xE8, 3, 1, 5}) == Bytes{kObdFechado});
    // Ignição desligada no meio: o app continua perguntando, a placa percebe e manda abrir de novo.
    CONFERE(m.pede(0x30, {0x33})[0] == kCerto);
    m.carro.calado = true;
    Bytes r;
    int voltas = 0;
    do { r = m.pede(0x31, {0xE8, 3, 1, 5}); m.passa(100); } while (r == Bytes{kCarroCalado} && ++voltas < 20);
    CONFERE(r == Bytes{kObdFechado} && voltas >= 3 && voltas <= 6);
    CONFERE(m.pede(0x30, {0x33}) == Bytes{kCarroCalado});
    m.carro.calado = false;
    CONFERE(m.pede(0x30, {0x33}) == hex("000808"));
    CONFERE(m.pede(0x31, {0xE8, 3, 1, 5})[0] == kCerto);
    // Celular cai e volta antes de 5 s: a mesma sessão serve.
    m.s.caiu(Elo::Usb);
    CONFERE(m.pede(1, {1}, Elo::Bluetooth).size() > 5);
    uint64_t antes = m.carro.t;
    CONFERE(m.pede(0x30, {0x33}, Elo::Bluetooth) == hex("000808") && m.carro.t == antes);
    CONFERE(m.pede(0x32, {}, Elo::Bluetooth) == Bytes{kCerto} && m.carro.modoAtual == Modo::Solta);
    CONFERE(m.carro.queixa.empty());
    if (!m.carro.queixa.empty()) printf("  carro: %s\n", m.carro.queixa.c_str());
    m.mv = 8500; m.passa(20);
    CONFERE(m.pede(0x30, {0x33}, Elo::Bluetooth) == Bytes{kTensaoBaixa});
  }
  {  // SCI: responde, solta a linha depois de 5 s, e o silêncio traz só a hora
    Mundo m;
    m.carro.sci[{0x10}] = {0x01, 0xFE, 0x0F};
    m.pede(1, {1}); m.passa(20);
    Bytes r = m.pede(0x20, hex("01000101F4014000320010"));
    CONFERE(r.size() == 9 && r[0] == kCerto && Bytes(r.begin() + 5, r.end()) == hex("1001FE0F"));
    CONFERE(m.carro.modoAtual == Modo::SciA);
    m.passa(5100);
    CONFERE(m.carro.modoAtual == Modo::Solta);
    m.carro.sciCalado = true;
    r = m.pede(0x20, hex("01000101F4014000320010"));
    CONFERE(r.size() == 5 && r[0] == kCarroCalado);
  }
  {  // rede CCD: filtro, contadores e estados
    Mundo m;
    Bytes rpm = hex("E400F4D8"), ruim = {0x8C, 0x80, 0x90, 0};
    auto rede = [&](Bytes b, bool erro = false) { m.s.blocoCcd(b.data(), b.size(), erro, m.ms()); };
    m.pede(1, {1});
    rede(rpm);
    CONFERE(m.avisos(0x41).empty());                  // ainda desligada
    CONFERE(m.pede(0x11, {0xE4}) == Bytes{0} && m.pede(0x10, {1}) == Bytes{0});
    m.saiu.clear();
    m.passa(1000);
    CONFERE(m.avisos(0x40).back().dados[7] == 1);     // calada
    rede(rpm); rede(ruim); rede(comSoma({0x24, 1, 2}));
    CONFERE(m.avisos(0x41).size() == 1);              // só o ID do filtro
    m.pede(0x11, {});
    rede(ruim); rede(rpm, true); rede(junta(rpm, comSoma({0x24, 1, 2})));
    auto q = m.avisos(0x41);
    CONFERE(q.size() == 4 && q[0].dados[4] == 1 && q[1].dados[4] == 1 && q[2].dados[4] == 0);
    CONFERE(Bytes(q[2].dados.begin() + 5, q[2].dados.end()) == rpm);
    m.semEspaco = true; rede(rpm); m.semEspaco = false;
    int seqAntes = q.back().seq;
    m.saiu.clear();
    rede(rpm);
    CONFERE(m.avisos(0x41)[0].seq == seqAntes + 2);   // o salto denuncia a perda
    Bytes s = m.pede(0x02, {});
    CONFERE(s[7] == 1 && s[8] == 2 && s[13] == 6 && s[17] == 3 && s[21] == 1);
    m.saiu.clear();
    m.passa(2100);
    CONFERE(m.pede(0x02, {})[8] == 1);
    m.ccdBaixa = true; m.saiu.clear(); m.passa(300);
    CONFERE(m.avisos(0x42).size() == 1 && m.pede(0x02, {})[8] == 3);
    m.ccdBaixa = false; m.passa(20);
    CONFERE(m.pede(0x02, {})[8] == 1);
    // O outro lado manda HELLO e assume; a escuta recomeça desligada, como o app espera.
    CONFERE(m.pede(1, {1}, Elo::Bluetooth).size() > 5);
    CONFERE(m.pede(0x02, {}) == Bytes{kOcupada} && m.pede(0x02, {}, Elo::Bluetooth)[8] == 0);
    m.s.caiu(Elo::Bluetooth); m.saiu.clear(); m.passa(3000);
    CONFERE(m.saiu.empty());
  }
  {  // quem pediu caiu no meio: a resposta não vai para quem entrou depois
    Mundo m;
    m.pede(1, {1});
    m.manda(Elo::Usb, 0x30, {0x33});
    m.s.caiu(Elo::Usb);
    m.pede(1, {1});
    CONFERE(m.avisos(0xB0).empty());
  }
  {  // bytes ao acaso não derrubam nem fazem a placa transmitir
    Mundo m;
    m.pede(1, {1}); m.passa(20);
    std::mt19937 sorte(2);
    for (int i = 0; i < 20000; i++) {
      Bytes d(sorte() % 20);
      for (auto& x : d) x = (uint8_t)sorte();
      int tipo = (int)(sorte() % 0x70);
      if (tipo == 0x30 || tipo == 0x31 || tipo == 0x20) tipo = 0x12;
      m.manda(Elo::Usb, tipo, d);
      m.s.recebe(Elo::Usb, d.data(), d.size(), m.ms());
      m.roda();
      if (i % 100 == 0) { m.passa(10); m.saiu.clear(); }
    }
    CONFERE(m.carro.pedidos.empty() && m.carro.enviadosSci.empty());
  }
}

static void testaEnergia() {
  Energia e;
  uint32_t t = 0;
  auto anda = [&](uint32_t ate, uint16_t mv, bool usb, bool respondeu, bool rede) {
    for (; t < ate; t += 1000) {
      if (rede) e.ouviuRede(true, t);
      if (e.deveDormir({t, mv, usb, respondeu, false})) return true;
    }
    return false;
  };
  CONFERE(!anda(60 * 60'000, 14000, false, false, false));    // motor ligado
  CONFERE(!anda(120 * 60'000, 12500, true, false, false));    // computador
  CONFERE(!anda(180 * 60'000, 12500, false, true, false));    // carro respondendo ao diagnóstico
  CONFERE(!anda(240 * 60'000, 12500, false, false, true));    // carro falando
  CONFERE(!anda(254 * 60'000, 12500, false, false, false));
  CONFERE(anda(256 * 60'000, 12500, false, false, false));    // 15 min parado

  // Bateria fraca: 2 minutos. Partida, bancada sem bateria e carro em uso não contam.
  auto dormeEm = [](auto tensao, uint32_t usoAte) -> uint32_t {
    Energia f;
    for (uint32_t s = 0; s < 3600; s++) if (f.deveDormir({s * 1000, (uint16_t)tensao(s), false, s < usoAte, false})) return s;
    return 0;
  };
  CONFERE(dormeEm([](uint32_t) { return 11800; }, 1) == 120);
  CONFERE(dormeEm([](uint32_t) { return 11800; }, 600) == 599 + 120);
  CONFERE(dormeEm([](uint32_t) { return 12100; }, 1) == 900);
  CONFERE(dormeEm([](uint32_t) { return 0; }, 1) == 900);
  CONFERE(dormeEm([](uint32_t s) { return s % 100 < 5 ? 12200 : 9500; }, 1) == 900);
  CONFERE(dormeEm([](uint32_t s) { return s < 400 ? 12400 : 11900; }, 1) == 519);

  // Ruído no fio da rede não segura a placa, nem quando um bloco ou outro passa pela soma; o botão segura.
  Energia r;
  std::mt19937 sorte(3);
  uint32_t dormiu = 0;
  for (t = 0; t < 3 * 3600'000 && !dormiu; t += 100) {
    r.ouviuRede(sorte() % 256 == 0, t);
    if (r.deveDormir({t, 12500, false, false, t == 300'000})) dormiu = t;
  }
  CONFERE(dormiu == 300'000 + Energia::kEsperaMs);
}

// Uma noite com o celular por perto: o app religa, manda HELLO, liga a escuta e tenta o diagnóstico.
static uint32_t dormeCom(uint32_t ligadoMs, uint32_t foraMs, bool carroResponde, uint32_t limiteMs) {
  Mundo m;
  m.carro.calado = !carroResponde;
  m.carro.respostas[{1, 5}] = {{0x41, 5, 0x7B}};
  Energia e;
  m.mv = 12500;
  bool ligado = false;
  uint32_t mudaEm = 0, pedeEm = 0;
  while (m.ms() < limiteMs) {
    if (m.ms() >= mudaEm) {
      ligado = !ligado;
      mudaEm = m.ms() + (ligado ? ligadoMs : foraMs);
      if (ligado) { m.pede(1, {1}, Elo::Bluetooth); m.pede(0x10, {1}, Elo::Bluetooth); }
      else m.s.caiu(Elo::Bluetooth);
    }
    if (ligado && m.ms() >= pedeEm) {
      pedeEm = m.ms() + 2000;
      if (m.pede(0x31, {0xE8, 3, 1, 5}, Elo::Bluetooth) == Bytes{kObdFechado}) m.pede(0x30, {0x33}, Elo::Bluetooth);
    }
    m.saiu.clear();
    m.passa(100);
    if (e.deveDormir({m.ms(), 12500, false, m.s.carroRespondeu(), false})) return m.ms();
  }
  return 0;
}

static void testaSonoComCelular() {
  uint32_t dia = 24 * 3600'000;
  for (auto [dentro, fora] : {std::pair<uint32_t, uint32_t>{4000, 5000}, {20000, 5000}, {20000, 60000}, {dia, 0}}) {
    uint32_t t = dormeCom(dentro, fora, false, dia);
    CONFERE(t >= Energia::kEsperaMs && t < Energia::kEsperaMs + 5000);
  }
  CONFERE(dormeCom(dia, 0, true, 2 * 3600'000) == 0);  // chave ligada, motor parado: o módulo responde
}

static void testaPareamento() {
  Pareamento p;
  uint32_t t = 0xFFFFFFFF - 60'000;  // o relógio dá a volta no meio da janela
  CONFERE(!p.aceita(0) && !p.aceita(t));  // ligar a placa não abre nada, nem para o primeiro celular
  p.toque(t);
  CONFERE(p.aceita(t) && p.aceita(t + 119'999) && !p.aceita(t + 120'000) && !p.aceita(t));
  p.toque(t);
  for (int i = 0; i < 5; i++) { CONFERE(p.aceita(t + 1)); p.errou(); }
  CONFERE(!p.aceita(t + 2));
  p.toque(t + 3);
  CONFERE(p.aceita(t + 4));
}

static void testaLimites() {
  {  // a posição da chave GRAVAR aparece no aviso e não libera nada
    Mundo m;
    m.pede(1, {1});
    CONFERE((m.pede(2, {})[7] & 4) == 0);
    auto chave = [&](bool ligada, uint32_t ms) {
      for (uint32_t i = 0; i < ms; i += 100) { m.passa(100); m.s.chaveGravar(ligada, m.ms()); }
    };
    auto bit = [&] { return (m.pede(2, {})[7] & 4) != 0; };
    chave(false, 100); chave(true, 900);
    CONFERE(!bit() && m.pede(0x60, {1}) == Bytes{kNaoPermitido});  // pulso curto não é chave ligada
    chave(true, 200);
    CONFERE(bit() && m.pede(0x60, {1}) == Bytes{kNaoFaz});
    chave(false, 100);
    CONFERE(!bit() && m.pede(0x60, {1}) == Bytes{kNaoPermitido});
  }
  // Todos os tipos, modos, comandos SCI e endereços, vindos dos dois lados: ao carro só chega leitura.
  for (bool ligada : {false, true}) {
    Mundo m;
    m.carro.respostas[{1, 5}] = {{0x41, 5, 0x7B}};
    uint8_t recusa = ligada ? kNaoFaz : kNaoPermitido;
    m.s.chaveGravar(false, m.ms()); m.passa(1100); m.s.chaveGravar(ligada, m.ms());
    for (Elo elo : {Elo::Bluetooth, Elo::Usb}) {
      m.pede(1, {1}, elo);
      for (int x = 0; x < 256; x++) {
        uint8_t b = (uint8_t)x;
        bool obd = b == 1 || b == 2 || b == 3 || b == 7 || b == 9 || b == 10;
        if (b != 0x33) CONFERE(m.pede(0x30, {b}, elo) == Bytes{recusa});
        CONFERE((m.pede(0x31, {50, 0, b, 5}, elo) == Bytes{recusa}) == !obd);
        bool um = b == 0x10 || b == 0x11 || b == 0x2E;
        CONFERE((m.pede(0x20, {1, 0, 1, 1, 50, 0, 64, 0, 10, 0, b}, elo) == Bytes{recusa}) == !um);
        CONFERE((m.pede(0x20, {1, 0, 1, 1, 50, 0, 64, 0, 10, 0, b, 5}, elo) == Bytes{recusa}) == (b != 0x14));
        CONFERE(m.pede(0x20, {1, 0, 2, 1, 50, 0, 64, 0, 10, 0, b}, elo) == Bytes{recusa});
        CONFERE(m.pede(0x12, {b, 1}, elo) == Bytes{recusa});
        if (b >= 0x60 && b <= 0x6F) CONFERE(m.pede(b, {1, 2, 3}, elo) == Bytes{recusa});
        else if (b >= 0x33 || (b > 0x20 && b < 0x30)) CONFERE(m.pede(b, {1, 2, 3}, elo) == Bytes{kDesconhecido});
      }
      m.pede(0x30, {0x33}, elo);
      for (int x = 0; x < 256; x++) { m.pede(0x31, {50, 0, (uint8_t)x}, elo); m.pede(0x30, {0x33}, elo); }
      m.pede(0x32, {}, elo);
    }
    CONFERE(m.carro.pedidos.size() == 12);
    for (auto& p : m.carro.pedidos) CONFERE(p[0] == 1 || p[0] == 2 || p[0] == 3 || p[0] == 7 || p[0] == 9 || p[0] == 10);
    Bytes sci(m.carro.enviadosSci.begin(), m.carro.enviadosSci.end());
    CONFERE(sci == hex("101114052E101114052E"));
  }
  {  // a segunda barreira, sozinha: um trabalho que não é leitura não encosta nas linhas
    CarroSimulado c;
    Iso9141 iso(c);
    static Resultado r;
    for (int x = 0; x < 256; x++) {
      Trabalho t;
      t.tipo = Trabalho::PedeObd; t.n = 1; t.prazoMs = 50; t.bytes[0] = (uint8_t)x;
      if (x == 1 || x == 2 || x == 3 || x == 7 || x == 9 || x == 10) continue;
      executa(t, iso, c, r); CONFERE(r.codigo == kNaoPermitido);
      t.tipo = Trabalho::AbreObd; t.endereco = (uint8_t)x;
      if (x != 0x33) { executa(t, iso, c, r); CONFERE(r.codigo == kNaoPermitido); }
      t.tipo = Trabalho::Sci; t.sci.n = 1; t.sci.bytes[0] = (uint8_t)x; t.sci.prazoMs = 50; t.sci.maximo = 9;
      if (x != 0x10 && x != 0x11 && x != 0x2E) { executa(t, iso, c, r); CONFERE(r.codigo == kNaoPermitido); }
    }
    CONFERE(c.t == CarroSimulado().t && c.pedidos.empty() && c.enviadosSci.empty());
  }
  {  // só o endereço da norma
    Mundo m;
    m.pede(1, {1});
    for (int e = 0; e < 256; e++) if (e != 0x33) CONFERE(m.pede(0x30, {(uint8_t)e}) == Bytes{kNaoPermitido});
    CONFERE(m.carro.t < 1'000'000'000 && m.pede(0x30, {0x33}) == hex("000808"));
  }
  {  // o celular fica sabendo que o computador assumiu, uma vez só, e o contrário também
    Mundo m;
    m.pede(1, {1}, Elo::Bluetooth);
    m.saiu.clear();
    m.pede(1, {1}, Elo::Usb);
    int avisos = 0;
    for (auto& [e, l] : m.saiu) if (e == Elo::Bluetooth) { avisos++; CONFERE(l.tipo == 0x42 && l.dados[4] == 0 && l.dados[5] == kPerdeuAVez); }
    CONFERE(avisos == 1);
    m.saiu.clear();
    m.pede(1, {1}, Elo::Usb);  // HELLO repetido de quem já é o dono
    CONFERE(m.avisos(0x42).empty());
  }
  {  // prazos enormes não prendem o diagnóstico
    CarroSimulado c;
    c.sci[{0x10}] = {1, 0xFE};
    PedidoSci p;
    p.esperaEco = true; p.prazoMs = p.silencioMs = 65535; p.maximo = 500; p.bytes[0] = 0x10; p.n = 1;
    static RespostaSci r;
    uint64_t antes = c.t;
    pedeSci(c, p, r);
    CONFERE(c.t - antes <= 5'000'000 && r.codigo == kPrazoEsgotado && r.n == 3);
    CarroSimulado k;
    Iso9141 iso(k);
    static RespostaObd o;
    iso.abre(0x33, o);
    uint8_t semResposta[] = {1, 0x5C};
    antes = k.t;
    iso.pede(semResposta, 2, 65535, o);
    CONFERE(o.codigo == kCarroCalado && k.t - antes <= 5'200'000);
  }
}

// ------------------------------------------------------------------ viagens
// Memória que apaga por setor, só leva bits de 1 a 0 e pode ficar sem energia no meio de uma operação.
struct MemoriaSimulada : Guarda {
  Bytes m;
  uint32_t t = 1000, ep = 77;
  long sobra = -1;  // bytes até a energia cair; -1 nunca cai
  bool caiu = false, apagaFalha = false;
  int apagadas = 0;
  explicit MemoriaSimulada(size_t setores) : m(setores * kSetor, 0xFF) {}
  size_t tamanho() override { return m.size(); }
  bool le(size_t o, uint8_t* b, size_t n) override { CONFERE(o + n <= m.size()); memcpy(b, &m[o], n); return true; }
  bool gasta() { if (sobra == 0) caiu = true; if (sobra > 0) sobra--; return !caiu; }
  bool grava(size_t o, const uint8_t* b, size_t n) override {
    CONFERE(o + n <= m.size() && o % kPagina == 0);
    for (size_t i = 0; i < n; i++) {
      if (!gasta()) return false;
      CONFERE(m[o + i] == 0xFF);  // gravar por cima sem apagar estraga os dados
      m[o + i] &= b[i];
    }
    return true;
  }
  bool apaga(size_t s) override {
    if (apagaFalha) return false;
    apagadas++;
    for (size_t i = 0; i < kSetor; i++) { if (!gasta()) return false; m[s * kSetor + i] = 0xFF; }
    return true;
  }
  uint32_t agora() override { return t; }
  uint32_t epoca() override { return ep; }
};

struct Registro { uint32_t t; uint8_t id; Bytes dados; };
static std::vector<Registro> leViagem(Viagens& v, const Viagem& q) {
  std::vector<Registro> r;
  uint8_t p[kPagina];
  for (uint32_t k = 0; k < q.paginas; k++) {
    if (!v.pagina(q.primeira + k, p)) continue;
    uint32_t base = le16(p + kPagHora) | (uint32_t)le16(p + kPagHora + 2) << 16;
    CONFERE((uint32_t)(le16(p + kPagViagem) | le16(p + kPagViagem + 2) << 16) == q.numero);
    for (size_t i = 0; i < p[kPagUsados];) {
      const uint8_t* x = p + kPagRegistros + i;
      size_t n = tamanhoCcd(x[1]) - 2u;
      r.push_back({base + x[0], x[1], Bytes(x + 2, x + 2 + n)});
      i += 2 + n;
    }
  }
  return r;
}

static void fala(Viagens& v, Bytes b) { b = comSoma(b); v.mensagem(b.data(), b.size()); }

// Dirige `segundos`, com a rede falando 5 vezes por segundo.
static void dirige(MemoriaSimulada& g, Viagens& v, int segundos, std::mt19937& sorte) {
  for (int i = 0; i < segundos * 5 && !g.caiu; i++) {
    g.t += 2;
    v.tique(14000);
    fala(v, {0xE4, (uint8_t)(25 + sorte() % 60), (uint8_t)(sorte() % 200)});
    fala(v, {0x24, (uint8_t)(i / 10), (uint8_t)(i / 6)});
    fala(v, {0x8C, 210, 160});
    fala(v, {0x0C, 110, (uint8_t)(80 + sorte() % 8), 150, 100});
  }
}
static void para(MemoriaSimulada& g, Viagens& v, int segundos) {
  for (int i = 0; i < segundos * 10; i++) { g.t++; v.tique(12600); if (i % 5 == 0) fala(v, {0xE4, 0, 200}); }
}

static void testaViagens() {
  std::mt19937 sorte(5);
  {  // só com o motor ligado; o que mudou, no ritmo certo; o que não mudou, de 10 em 10 s
    MemoriaSimulada g(8);
    Viagens v(g);
    v.inicia();
    CONFERE(v.quantas() == 0 && v.ultima() == 0);
    para(g, v, 60);
    CONFERE(!v.gravando());
    uint32_t comeco = g.t;
    dirige(g, v, 120, sorte);
    CONFERE(v.gravando());
    para(g, v, 29);
    CONFERE(v.gravando());
    para(g, v, 3);
    CONFERE(!v.gravando() && v.quantas() == 1);
    auto r = leViagem(v, v.viagem(0));
    std::map<int, std::vector<uint32_t>> quando;
    uint32_t antes = 0;
    for (auto& x : r) { CONFERE(x.t >= antes); antes = x.t; quando[x.id].push_back(x.t); }
    CONFERE(r.front().t - comeco <= 2 && v.viagem(0).epoca == 77);
    CONFERE(quando[0xE4].size() >= 120 && quando[0xE4].size() <= 126);
    CONFERE(quando[0x8C].size() == 12);
    CONFERE(quando[0x0C].size() >= 20 && quando[0x0C].size() <= 25);
    for (auto& [id, q] : quando) if (id != 0x0C && id != 0x8C) for (size_t i = 1; i < q.size(); i++) CONFERE(q[i] - q[i - 1] <= 102);
    // Religar a placa acha a mesma viagem e continua a numeração.
    Viagens w(g);
    w.inicia();
    CONFERE(w.quantas() == 1 && w.ultima() == 1 && w.viagem(0).paginas == v.viagem(0).paginas && w.viagem(0).inicio == v.viagem(0).inicio);
    CONFERE(leViagem(w, w.viagem(0)).size() == r.size());
    dirige(g, w, 30, sorte);
    w.pausa(true);  // o celular chegou
    CONFERE(!w.gravando() && w.quantas() == 2 && w.viagem(1).numero == 2);
    dirige(g, w, 30, sorte);
    CONFERE(w.quantas() == 2);
    w.pausa(false);
    dirige(g, w, 30, sorte);
    w.encerra();
    CONFERE(w.quantas() == 3);
  }
  {  // o que não é da tabela, ou veio em tamanho estranho, fica de fora
    MemoriaSimulada g(4);
    Viagens v(g);
    v.inicia();
    v.tique(14000);
    fala(v, {0x77, 1, 2}); fala(v, {0x24, 1, 2, 3});
    CONFERE(!v.gravando());
    fala(v, {0xE4, 30, 90});
    CONFERE(v.gravando());
  }
  {  // memória cheia: somem as mais antigas, sem buraco nas que ficam, e tudo se acha de novo ao religar
    MemoriaSimulada g(6);
    auto* v = new Viagens(g);
    v->inicia();
    for (int i = 0; i < 60; i++) {
      dirige(g, *v, 20 + (int)(sorte() % 200), sorte);
      para(g, *v, 40);
      auto* w = new Viagens(g);
      w->inicia();
      CONFERE(w->quantas() == v->quantas() && w->ultima() == v->ultima() && v->ultima() == (uint32_t)i + 1);
      for (size_t k = 0; k < v->quantas() && k < w->quantas(); k++) {
        const Viagem &a = v->viagem(k), &b = w->viagem(k);
        CONFERE(a.numero == b.numero && a.primeira == b.primeira && a.paginas == b.paginas && a.inicio == b.inicio && a.fim == b.fim);
        uint8_t p[kPagina];
        for (uint32_t x = 0; x < a.paginas; x++) CONFERE(w->pagina(a.primeira + x, p));
        CONFERE(k == 0 || v->viagem(k - 1).primeira + v->viagem(k - 1).paginas == a.primeira);
      }
      if (i % 3 == 0) { delete v; v = w; } else delete w;
    }
    CONFERE(g.apagadas > 12 && v->quantas() >= 2 && v->viagem(0).numero > 1);
    uint8_t p[kPagina];
    CONFERE(!v->pagina(0, p) && !v->pagina(0xFFFFFFFF, p));
    delete v;
  }
  // A energia cai em qualquer ponto de uma gravação ou de um apagamento: só se perde a página do momento.
  for (int caso = 0; caso < 400; caso++) {
    MemoriaSimulada g(4);
    Viagens* v = new Viagens(g);
    v->inicia();
    dirige(g, *v, 300 + (int)(sorte() % 900), sorte);
    v->encerra();
    uint32_t antes = v->ultima();
    g.sobra = (long)(sorte() % 14000);
    dirige(g, *v, 2000, sorte);
    CONFERE(g.caiu);
    delete v;
    g.sobra = -1; g.caiu = false;
    g.ep++; g.t = 5;
    v = new Viagens(g);
    v->inicia();
    CONFERE(v->ultima() >= antes);
    size_t tinha = v->quantas();
    uint32_t ultima = v->ultima();
    dirige(g, *v, 60, sorte);
    v->encerra();
    CONFERE(v->ultima() == ultima + 1 && v->quantas() >= 1 && v->quantas() <= tinha + 1);
    const Viagem& q = v->viagem(v->quantas() - 1);
    CONFERE(q.epoca == g.ep && leViagem(*v, q).size() > 100);
    Viagens* w = new Viagens(g);
    w->inicia();
    CONFERE(w->quantas() == v->quantas() && w->ultima() == v->ultima());
    delete v; delete w;
  }
  {  // memória estragada ou ausente: a placa segue sem gravar
    MemoriaSimulada g(4), nada(0);
    g.apagaFalha = true;
    Viagens v(g), n(nada);
    v.inicia(); n.inicia();
    dirige(g, v, 100, sorte); dirige(nada, n, 100, sorte);
    CONFERE(v.quantas() == 0 && !v.gravando() && n.quantas() == 0 && !n.gravando());
    uint8_t p[kPagina];
    CONFERE(!n.pagina(0, p));
  }
  {  // a conversa: grava sozinha, para quando o celular chega, lista e entrega
    MemoriaSimulada g(1248);
    Viagens* v = new Viagens(g);
    v->inicia();
    Mundo m(v);
    auto roda = [&](int segundos) {
      for (int i = 0; i < segundos * 5; i++) {
        g.t += 2; m.passa(200);
        Bytes b = comSoma({0xE4, (uint8_t)(30 + i % 9), 90});
        m.s.blocoCcd(b.data(), b.size(), false, m.ms());
      }
    };
    for (int i = 0; i < 25; i++) { roda(10); v->encerra(); }
    roda(60);
    CONFERE(m.pede(0x50, {0, 0, 0, 0}) == Bytes{kOcupada});
    CONFERE(m.pede(1, {1})[3] == 0xAB);
    CONFERE(!v->gravando());
    Bytes l = m.pede(0x50, {0, 0, 0, 0});
    CONFERE(l.size() == 1 + 12 + 20 * 24 && l[0] == kCerto && l[1] == 77 && l[9] == 26 && l[13] == 1);
    l = m.pede(0x50, {26, 0, 0, 0});
    CONFERE(l.size() == 1 + 12 + 24 && l[13] == 26);
    CONFERE(m.pede(0x50, {27, 0, 0, 0}).size() == 13);
    Bytes p = m.pede(0x51, Bytes(l.begin() + 29, l.begin() + 33));
    CONFERE(p.size() == 1 + kPagina && p[1] == 'V' && p[7] == 26);
    CONFERE(m.pede(0x51, {0xFF, 0xFF, 0, 0}) == Bytes{kPedidoInvalido} && m.pede(0x51, {}) == Bytes{kPedidoInvalido});
    roda(20);
    CONFERE(v->ultima() == 26);
    m.s.caiu(Elo::Usb);
    roda(20);
    CONFERE(v->gravando() && v->ultima() == 27);
    CONFERE(m.carro.pedidos.empty() && m.carro.enviadosSci.empty());
    delete v;
  }
}

// ------------------------------------------------------------------ troca do programa da placa
struct LugarSimulado : Programas {
  Bytes escrito;
  size_t cabe = 100000;
  int comecos = 0, desistencias = 0, aprovacoes = 0;
  bool aberto = false, pronto = false, estragado = false;
  long falhaEm = -1;
  bool comeca(size_t n) override {
    CONFERE(!aberto);
    if (n > cabe) return false;
    comecos++; aberto = true; pronto = false; escrito.clear();
    return true;
  }
  bool escreve(const uint8_t* b, size_t n) override {
    CONFERE(aberto);
    if (falhaEm >= 0 && (long)escrito.size() >= falhaEm) return false;
    escrito.insert(escrito.end(), b, b + n);
    return true;
  }
  bool termina() override { CONFERE(aberto); aberto = false; return pronto = !estragado; }
  void desiste() override { CONFERE(aberto); aberto = false; desistencias++; }
  void aprova() override { aprovacoes++; }
};

static Bytes programaFalso(size_t n) {
  Bytes b(n);
  std::mt19937 sorte(4);
  for (auto& x : b) x = (uint8_t)sorte();
  b[0] = 0xE9; b[12] = 9; b[13] = 0;
  const uint8_t ficha[] = {0x32, 0x54, 0xCD, 0xAB};
  memcpy(&b[32], ficha, 4);
  memcpy(&b[80], "leitor-xj", 10);
  return b;
}
static Bytes num4(uint32_t v) { Bytes b(4); poe32(b.data(), v); return b; }

static void testaAtualizacao() {
  const Bytes novo = programaFalso(5000);
  auto bloco = [&](Mundo& m, const Bytes& p, size_t de, size_t n) {
    return m.pede(0x71, junta(num4((uint32_t)de), Bytes(p.begin() + de, p.begin() + std::min(p.size(), de + n))));
  };
  auto certo = [](uint32_t onde) { return junta(Bytes{kCerto}, num4(onde)); };
  struct Banca { LugarSimulado lugar; Atualizacao a{lugar}; Mundo m{nullptr, &a}; };
  auto pronta = [&](Banca& b) {
    b.m.mv = 12600; b.m.passa(10);
    CONFERE(b.m.pede(1, {1})[4] == 1);  // capacidade 8
    b.a.toque(b.m.ms());
    CONFERE(b.m.pede(0x70, num4(5000)) == Bytes{kCerto});
  };
  {  // recusas antes de começar
    Banca b;
    CONFERE(b.m.pede(0x70, num4(5000)) == Bytes{kOcupada});  // sem HELLO
    b.m.pede(1, {1});
    CONFERE(b.lugar.aprovacoes == 1);
    b.a.toque(b.m.ms());
    CONFERE(b.m.pede(0x70, num4(5000)) == Bytes{kMotorLigado});
    b.m.mv = 8000; b.m.passa(10);
    CONFERE(b.m.pede(0x70, num4(5000)) == Bytes{kTensaoBaixa});
    b.m.mv = 12600; b.m.passa(10);
    CONFERE(b.m.pede(0x70, {1, 2}) == Bytes{kPedidoInvalido} && b.m.pede(0x70, num4(200000)) == Bytes{kPedidoInvalido});
    CONFERE(b.m.pede(0x70, num4(50)) == Bytes{kPedidoInvalido});
    CONFERE(bloco(b.m, novo, 0, 400)[0] == kPedidoInvalido && b.m.pede(0x72, {}) == Bytes{kPedidoInvalido});
    b.m.passa(Atualizacao::kJanelaMs);
    b.m.pede(1, {1});
    CONFERE(b.m.pede(0x70, num4(5000)) == Bytes{kNaoPermitido});  // a janela do toque fechou
    CONFERE(b.lugar.comecos == 0);
    b.a.toque(b.m.ms());
    b.m.pede(0x30, {0x33});
    CONFERE(b.m.pede(0x70, num4(5000)) == Bytes{kOcupada});  // com o OBD aberto
  }
  {  // sem o recurso, o pedido é desconhecido
    Mundo m;
    m.mv = 12600; m.passa(10);
    CONFERE(m.pede(1, {1})[4] == 0 && m.pede(0x70, num4(5000)) == Bytes{kDesconhecido});
  }
  {  // inteira, com blocos repetidos e fora de ordem
    Banca b;
    b.m.mv = 12600; b.m.passa(10);
    b.m.pede(1, {1}); b.m.pede(0x10, {1});
    pronta(b);
    CONFERE(b.m.pede(2, {})[7] == 0);  // a escuta para
    for (int tipo : {0x01, 0x10, 0x11, 0x20, 0x30, 0x31, 0x50}) if (tipo != 1) CONFERE(b.m.pede(tipo, {1}) == Bytes{kOcupada});
    std::mt19937 sorte(8);
    for (size_t p = 0; p < novo.size();) {
      size_t n = std::min<size_t>(p ? 1 + sorte() % 508 : 472, novo.size() - p);
      CONFERE(bloco(b.m, novo, p, n) == certo((uint32_t)(p + n)));
      if (sorte() % 3 == 0) CONFERE(bloco(b.m, novo, p, n) == certo((uint32_t)(p + n)));
      if (p + n + 50 < novo.size()) {
        Bytes f = bloco(b.m, novo, p + n + 10, 30);
        CONFERE(f[0] == kPedidoInvalido && Bytes(f.begin() + 1, f.end()) == num4((uint32_t)(p + n)));
        CONFERE(b.m.pede(0x72, {}) == Bytes{kPedidoInvalido});
      }
      p += n;
      if (sorte() % 4 == 0) b.m.passa(20000);  // celular lento
    }
    CONFERE(b.lugar.escrito == novo);
    CONFERE(b.m.pede(0x71, junta(num4(5000), {1})) [0] == kPedidoInvalido);  // passa do tamanho
    CONFERE(!b.a.horaDeReiniciar(b.m.ms()));
    CONFERE(b.m.pede(0x72, {}) == Bytes{kCerto} && b.lugar.pronto);
    CONFERE(!b.a.horaDeReiniciar(b.m.ms()) && b.m.pede(0x70, num4(5000)) != Bytes{kCerto});
    b.m.s.caiu(Elo::Usb);  // a ligação cair agora não desfaz nada
    b.m.passa(1000);
    CONFERE(b.a.horaDeReiniciar(b.m.ms()) && b.lugar.desistencias == 0);
    CONFERE(b.m.carro.pedidos.empty() && b.m.carro.enviadosSci.empty());
  }
  // interrompida em qualquer ponto: a placa fica livre e o programa atual segue valendo
  for (int caso = 0; caso < 6; caso++) {
    Banca b;
    pronta(b);
    if (caso == 5) b.lugar.falhaEm = 800;
    size_t p = 0;
    for (; p < 1888; p += 472) {
      Bytes r = bloco(b.m, novo, p, 472);
      if (r[0] != kCerto) { CONFERE(caso == 5 && r == Bytes{kFalhaInterna}); break; }
    }
    if (caso == 0) b.m.s.caiu(Elo::Usb);
    if (caso == 1) b.m.passa(Atualizacao::kSemDadosMs + 1000);
    if (caso == 2) CONFERE(b.m.pede(0x73, {}) == Bytes{kCerto});
    if (caso == 3) b.m.pede(1, {1}, Elo::Bluetooth);  // o outro lado assumiu
    if (caso == 4) CONFERE(b.m.pede(0x70, num4(5000)) == Bytes{kCerto});  // recomeça do zero
    CONFERE(b.lugar.desistencias == 1 && !b.lugar.pronto && b.a.ativa() == (caso == 4));
    if (caso == 4) CONFERE(bloco(b.m, novo, 0, 472) == certo(472));
    b.m.passa(5000);
    CONFERE(!b.a.horaDeReiniciar(b.m.ms()));
  }
  {  // chegou inteira, mas a conferência final recusa
    Banca b;
    pronta(b);
    b.lugar.estragado = true;
    for (size_t p = 0; p < novo.size(); p += 472) bloco(b.m, novo, p, 472);
    CONFERE(b.m.pede(0x72, {}) == Bytes{kFalhaInterna} && !b.a.ativa());
    b.m.passa(3000);
    CONFERE(!b.a.horaDeReiniciar(b.m.ms()));
    CONFERE(b.m.pede(0x70, num4(5000)) == Bytes{kNaoPermitido});  // outra tentativa pede outro toque
    CONFERE(b.m.pede(0x10, {1}) == Bytes{kCerto});
  }
  // arquivo de outro chip, de outro programa ou qualquer
  for (size_t onde : {0, 12, 13, 33, 80, 88, 89}) {
    Banca b;
    pronta(b);
    Bytes outro = novo;
    outro[onde] ^= 0x41;
    CONFERE(bloco(b.m, outro, 0, 472) == Bytes{kFalhaInterna} && b.lugar.escrito.empty() && !b.a.ativa());
  }
  {
    Banca b;
    pronta(b);
    CONFERE(bloco(b.m, novo, 0, 100) == Bytes{kFalhaInterna});  // começo curto demais para conferir
  }
}

// Uma viagem gravada de verdade por este programa, para o teste do app ler: o que foi ouvido e as páginas.
static void exportaViagem(const char* caminho) {
  MemoriaSimulada g(4);
  Viagens v(g);
  v.inicia();
  std::mt19937 sorte(9);
  dirige(g, v, 90, sorte);
  v.encerra();
  FILE* f = fopen(caminho, "w");
  if (!f) return;
  const Viagem& q = v.viagem(0);
  uint8_t p[kPagina];
  for (uint32_t k = 0; k < q.paginas; k++) {
    if (!v.pagina(q.primeira + k, p)) continue;
    fprintf(f, "P ");
    for (uint8_t b : p) fprintf(f, "%02X", b);
    fprintf(f, "\n");
  }
  for (auto& r : leViagem(v, q)) {
    fprintf(f, "M %u %02X", (unsigned)r.t, r.id);
    for (uint8_t b : r.dados) fprintf(f, "%02X", b);
    fprintf(f, "\n");
  }
  fclose(f);
}

int main(int argc, char** argv) {
  if (argc > 1) { exportaViagem(argv[1]); return 0; }
  testaQuadro();
  testaCcd();
  testaObd();
  testaSci();
  testaSessao();
  testaEnergia();
  testaSonoComCelular();
  testaLimites();
  testaPareamento();
  testaViagens();
  testaAtualizacao();
  printf("%d conferências, %d falhas\n", conferidas, falhas);
  return falhas != 0;
}
