// Bot que procura erros na lógica da placa: sorteia pedidos, lixo, mensagens da rede, quedas de energia e de conexão,
// e confere o que nunca pode acontecer. Ver bot.sh.
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <map>
#include <memory>
#include <vector>

#include "ccd.h"
#include "energia.h"
#include "sessao.h"

using namespace leitor;
using Bytes = std::vector<uint8_t>;
#define NUNCA(x) do { if (x) { fprintf(stderr, "BOT: %s (linha %d)\n", #x, __LINE__); abort(); } } while (0)

struct Dado {  // o que o sorteio mandou
  const uint8_t* p; size_t n;
  uint8_t um() { if (!n) return 0; n--; return *p++; }
  uint16_t dois() { uint16_t a = um(); return (uint16_t)(a | um() << 8); }
  Bytes varios(size_t k) { if (k > n) k = n; Bytes b(p, p + k); p += k; n -= k; return b; }
};

// Carro que responde qualquer coisa a qualquer hora. Cobra que só leitura chegue às linhas.
struct CarroLouco : Linha {
  uint64_t t = 1'000'000; uint32_t estado = 1; Modo m = Modo::Solta;
  int jeito = 0; Bytes obd, sci; std::vector<uint8_t> eco; uint64_t ultimoObd = 0;
  uint8_t r() { estado = estado * 1103515245u + 12345; return (uint8_t)(estado >> 16); }
  uint64_t agoraUs() override { return t; }
  void dormeAte(uint64_t u) override { if (u > t) t = u; }
  void modo(Modo x) override { m = x; obd.clear(); sci.clear(); }
  void baixaKL(bool) override { NUNCA(m != Modo::LinhaK); }
  bool recepcaoAlta() override { return jeito != 3; }
  void limpaEntrada() override { eco.clear(); }
  int fase = 0; Bytes resposta;
  void envia(uint8_t b) override {
    NUNCA(m == Modo::Solta);
    t += 1000;
    if (m == Modo::LinhaK) {
      if (fase == 3) { fase = 4; eco.push_back(b); resposta = {0xCC}; return; }
      // cada mensagem que sai tem 3 de cabeçalho, o modo na quarta posição
      if (t - ultimoObd > 30'000) obd.clear();
      ultimoObd = t;
      obd.push_back(b);
      if (obd.size() == 1) NUNCA(b != 0x68);
      if (obd.size() == 4) NUNCA(b != 1 && b != 2 && b != 3 && b != 7 && b != 9 && b != 10);
      resposta.clear();
      if (jeito == 0) { Bytes x{0x48, 0x6B, 0x10, (uint8_t)(obd.size() > 3 ? obd[3] + 0x40 : 0), r(), r()}; uint8_t s = 0; for (auto y : x) s += y; x.push_back(s); resposta = x; }
      else if (jeito == 1) for (int i = r(); i > 0; i--) resposta.push_back(r());
    } else {
      sci.push_back(b);
      if (sci.size() == 1) NUNCA(b != 0x10 && b != 0x11 && b != 0x2E && b != 0x14);
      else NUNCA(sci.size() > 2 || sci[0] != 0x14);
      if (jeito != 2) for (int i = r() * (jeito == 1 ? 4 : 1); i > 0; i--) resposta.push_back(r());
    }
    eco.push_back(jeito == 1 && r() < 20 ? r() : b);
  }
  int recebeAte(uint64_t u) override {
    if (jeito == 2 && eco.empty()) { t = u > t ? u : t; return -1; }
    if (!eco.empty()) { uint8_t b = eco[0]; eco.erase(eco.begin()); t += 500; return b; }
    if (jeito == 0 && m == Modo::LinhaK && fase < 3) { t += 1000; return fase++ == 0 ? 0x55 : 0x08; }
    if (resposta.empty()) { fase = fase == 4 ? 4 : fase; if (u > t) t = u; return -1; }
    uint8_t b = resposta[0]; resposta.erase(resposta.begin()); t += 1500; return b;
  }
};

struct Memoria : Guarda {
  Bytes m; uint32_t t = 1000, ep = 7; long sobra = -1; bool caiu = false; int falhaGrava = 0;
  std::map<uint32_t, Bytes> boas;  // o que foi gravado inteiro e ainda não foi apagado
  explicit Memoria(size_t s) : m(s * kSetor, 0xFF) {}
  size_t tamanho() override { return m.size(); }
  bool le(size_t o, uint8_t* b, size_t n) override { NUNCA(o + n > m.size()); memcpy(b, &m[o], n); return true; }
  bool gasta() { if (sobra == 0) caiu = true; if (sobra > 0) sobra--; return !caiu; }
  bool grava(size_t o, const uint8_t* b, size_t n) override {
    NUNCA(o + n > m.size() || o % kPagina || n != kPagina);
    if (caiu) return false;
    size_t ate = n; if (falhaGrava) { falhaGrava--; ate = n / 3; }
    for (size_t i = 0; i < ate; i++) { if (!gasta()) return false; NUNCA(m[o + i] != 0xFF); m[o + i] = b[i]; }
    if (ate < n) return false;
    uint32_t num = le32(b + kPagNumero);
    NUNCA(!boas.empty() && num <= boas.rbegin()->first);
    boas[num] = Bytes(b, b + n);
    return true;
  }
  bool apaga(size_t s) override {
    NUNCA((s + 1) * kSetor > m.size());
    if (caiu) return false;
    for (auto i = boas.begin(); i != boas.end();) if (i->first * kPagina % m.size() / kSetor == s) i = boas.erase(i); else ++i;
    for (size_t i = 0; i < kSetor; i++) { if (!gasta()) return false; m[s * kSetor + i] = 0xFF; }
    return true;
  }
  uint32_t agora() override { return t; }
  uint32_t epoca() override { return ep; }
};

struct Lugar : Programas {
  Bytes e; bool aberto = false, pronto = false; int tocou = 0;
  bool comeca(size_t n) override { NUNCA(aberto); NUNCA(!tocou); if (n > 5000) return false; e.clear(); return aberto = true; }
  bool escreve(const uint8_t* b, size_t n) override { NUNCA(!aberto); e.insert(e.end(), b, b + n); return e.size() < 4000; }
  bool termina() override { NUNCA(!aberto); aberto = false; tocou = 0; return pronto = e.back() != 0xEE; }
  void desiste() override { NUNCA(!aberto); aberto = false; }
  void aprova() override {}
};

struct Mundo : Vizinhos {
  Memoria& g; CarroLouco& carro; Lugar lugar;
  Atualizacao atu{lugar}; Viagens via; Iso9141 iso{carro}; Sessao s;
  std::vector<Trabalho> fila; uint16_t mv = 12600; bool baixa = false, cheio = false;
  int respostas = 0; Elo ultimoElo{}; uint8_t ultimoTipo = 0; uint16_t ultimaSeq = 0; uint8_t ultimoCodigo = 0; Bytes corpo;
  Mundo(Memoria& g, CarroLouco& c) : g(g), carro(c), via(g), s(*this, {"0.1.7", "XJ-000001"}, &via, &atu) { via.inicia(); confereViagens(); passa(1); }
  uint32_t ms() { return (uint32_t)(carro.t / 1000); }
  bool envia(Elo e, const uint8_t* q, size_t n, bool aviso) override {
    NUNCA(e == Elo::Nenhum || n < 10 || n > kMaxQuadro);
    NUNCA(le16(q + 6) + 10u != n || crc16(q + 2, n - 4) != le16(q + n - 2));
    if (aviso) { NUNCA(q[3] < 0x40 || q[3] > 0x42); return !cheio; }
    respostas++; ultimoElo = e; ultimoTipo = q[3]; ultimaSeq = le16(q + 4); ultimoCodigo = q[8]; corpo.assign(q + 9, q + n - 2);
    return true;
  }
  void diagnostica(const Trabalho& t) override { NUNCA(!fila.empty()); fila.push_back(t); }  // a fila do chip só tem um lugar
  void carroTrabalha() {
    if (fila.empty()) return;
    Trabalho t = fila[0];
    uint64_t antes = carro.t;
    static Resultado r;
    carro.fase = 0;
    executa(t, iso, carro, r);
    NUNCA(r.n > sizeof r.dados);
    NUNCA(carro.t - antes > 9'000'000);
    fila.clear();  // o chip tira da fila antes de executar; a sessão é que não pode mandar outro
    s.terminou(r, ms());
  }
  void passa(int vezes) {
    for (int i = 0; i < vezes; i++) { carro.t += 10'000; if (carro.t / 100'000 != (carro.t - 10'000) / 100'000) g.t++; s.tique(ms(), mv, baixa); NUNCA(atu.ativa() && atu.recebido() > 5000); }
  }
  void confereViagens() {
    if (g.caiu) return;
    uint32_t ant = 0, fim = 0;
    for (size_t i = 0; i < via.quantas(); i++) {
      const Viagem& v = via.viagem(i);
      NUNCA(i && v.numero <= ant); ant = v.numero;
      NUNCA(i && v.primeira < fim); fim = v.primeira + v.paginas;
      NUNCA(v.paginas == 0 || v.paginas * kPagina > g.m.size());
      NUNCA(v.numero > via.ultima());
    }
    for (auto& [num, b] : g.boas) {
      uint8_t p[kPagina];
      NUNCA(!via.pagina(num, p)); NUNCA(memcmp(p, b.data(), kPagina));
      if (via.quantas() == Viagens::kMaxViagens) continue;
      bool ha = false;
      for (size_t i = 0; i < via.quantas(); i++) { auto& v = via.viagem(i); if (num >= v.primeira && num < v.primeira + v.paginas) { ha = true; NUNCA(v.numero != le32(p + kPagViagem)); } }
      NUNCA(!ha);
    }
  }
  bool sujo[3] = {};
  void manda(Elo e, uint8_t tipo, uint16_t seq, const Bytes& d) {
    uint8_t q[kMaxQuadro];
    size_t n = montaQuadro(q, tipo, seq, d.data(), d.size());
    int antes = respostas; bool haviaTrabalho = !fila.empty(); Elo dono = s.dono();
    s.recebe(e, q, n, ms());
    if (sujo[(int)e]) return;
    // Pedido inteiro: uma resposta na hora, ou um trabalho novo que vai responder depois.
    bool novo = !haviaTrabalho && !fila.empty();
    NUNCA(respostas - antes + (novo ? 1 : 0) != 1);
    if (respostas > antes) { NUNCA(ultimoElo != e || ultimoTipo != (tipo | 0x80) || ultimaSeq != seq); }
    if (tipo != 1 && dono != e) NUNCA(novo || ultimoCodigo != kOcupada);
    if (tipo >= 0x60 && tipo <= 0x6F) NUNCA(novo || ultimoCodigo == kCerto);
    if (tipo == 0x12) NUNCA(novo || ultimoCodigo == kCerto);
  }
};

extern "C" int LLVMFuzzerTestOneInput(const uint8_t* dados, size_t n) {
  Dado d{dados, n};
  Memoria g(2 + d.um() % 5);
  CarroLouco carro; carro.t = (uint64_t)d.dois() * 70'000'000ull + 1'000'000;  // perto e longe de o relógio dar a volta
  auto w = std::make_unique<Mundo>(g, carro);
  Energia en;
  static const uint8_t tipos[] = {1, 2, 0x10, 0x11, 0x12, 0x20, 0x30, 0x31, 0x32, 0x50, 0x51, 0x60, 0x70, 0x71, 0x72, 0x73};
  while (d.n) {
    uint8_t op = d.um();
    Elo e = op & 0x80 ? Elo::Usb : Elo::Bluetooth;
    switch (op & 0x1F) {
      case 0: case 1: case 2: { uint8_t t = d.um(); w->manda(e, t < 224 ? tipos[t % 16] : t, d.dois(), d.varios(d.um() % 24)); break; }
      case 3: { Bytes b = d.varios(d.um()); w->sujo[(int)e] = true; w->s.recebe(e, b.data(), b.size(), w->ms()); break; }
      case 4: w->passa(1 + d.um()); break;
      case 5: w->passa(110); w->sujo[1] = w->sujo[2] = false; break;  // silêncio: a placa larga o pedaço perdido
      case 6: case 7: case 8: {  // rede com mensagens certas
        static const uint8_t ids[] = {0xE4, 0x24, 0x8C, 0x0C, 0x25, 0xCE, 0xEE, 0x42};
        Bytes b; uint8_t id = d.um(); id = id < 240 ? ids[id % 8] : id;
        size_t k = tamanhoCcd(id); if (!k) k = 3 + d.um() % 8;
        b.push_back(id); for (size_t i = 0; i < k - 2; i++) b.push_back(d.um());
        uint8_t s = 0; for (auto x : b) s += x; b.push_back(s);
        int vezes = 1 + d.um() % 60;
        for (int i = 0; i < vezes; i++) { b[1]++; b.back()++; w->s.blocoCcd(b.data(), b.size(), false, w->ms()); w->passa(20); }
        break;
      }
      case 9: { Bytes b = d.varios(d.um() % 65); w->s.blocoCcd(b.data(), b.size(), op & 0x40, w->ms()); en.ouviuRede(b.size() > 1 && somaCerta(b.data(), b.size()), w->ms()); break; }
      case 10: w->s.caiu(e); w->sujo[(int)e] = false; NUNCA(w->s.dono() == e); break;
      case 11: { static const uint16_t v[] = {0, 5000, 8900, 9400, 11800, 12600, 13300, 14100}; w->mv = v[d.um() % 8]; w->passa(1); break; }
      case 12: w->baixa = op & 0x40; w->cheio = op & 0x80; break;
      case 13: w->s.chaveGravar(op & 0x40, w->ms()); break;
      case 14: w->atu.toque(w->ms()); w->lugar.tocou = 1; break;
      case 15: case 16: case 17: w->carroTrabalha(); break;
      case 18: carro.jeito = d.um() % 4; carro.estado = d.dois(); break;
      case 19: g.sobra = d.dois() % 9000; break;           // falta de energia depois de tantos bytes
      case 20: if (d.um() < 40) g.falhaGrava = 1; break;
      case 21: case 22: {                                    // religa: dormiu ou ficou sem energia
        if (!g.caiu && (op & 0x40)) w->via.encerra(); else { g.t = 5; g.ep++; }
        g.caiu = false; g.sobra = -1;
        w = std::make_unique<Mundo>(g, carro);
        break;
      }
      case 23: case 24: {                                    // atualização bem feita, do começo a um ponto qualquer
        if (w->sujo[(int)e]) break;
        w->manda(e, 1, 1, {1}); w->mv = 12600; w->passa(1); w->atu.toque(w->ms()); w->lugar.tocou = 1;
        size_t tam = 112 + d.dois() % 3000, pedaco = 112 + d.um();
        Bytes p(tam, 0x11); p[0] = 0xE9; p[12] = 9; p[13] = 0; memcpy(&p[32], "\x32\x54\xCD\xAB", 4); memcpy(&p[80], "leitor-xj", 10);
        p.back() = d.um();
        Bytes q(4); poe32(q.data(), (uint32_t)tam); w->manda(e, 0x70, 2, q);
        if (w->ultimoCodigo != kCerto) break;
        size_t para = op & 0x40 ? tam : d.dois() % tam;
        for (size_t i = 0; i < para; i += pedaco) {
          Bytes b(4); poe32(b.data(), (uint32_t)i); b.insert(b.end(), p.begin() + i, p.begin() + std::min(tam, i + pedaco));
          int repete = d.um() < 30 ? 2 : 1;
          while (repete--) { w->manda(e, 0x71, 3, b); NUNCA(w->ultimoCodigo != kCerto); }
        }
        if (para == tam) {
          w->manda(e, 0x72, 4, {});
          NUNCA((w->ultimoCodigo == kCerto) != (p.back() != 0xEE));
          NUNCA(w->lugar.e != p);
          if (w->ultimoCodigo == kCerto) { w->passa(101); NUNCA(!w->atu.horaDeReiniciar(w->ms())); w = std::make_unique<Mundo>(g, carro); }
        }
        break;
      }
      case 25: en.deveDormir({w->ms(), w->mv, (op & 0x40) != 0, w->s.carroRespondeu(), false}); break;
      case 26: carro.t += (uint64_t)d.dois() * 1'000'000; g.t += d.dois(); break;
      case 27: case 28: {                                    // diagnóstico bem pedido, às vezes com outro ainda no carro
        if (w->sujo[(int)e]) break;
        if (w->s.dono() != e) w->manda(e, 1, 5, {1});
        uint8_t q = d.um();
        static const Bytes sci[] = {{0x10}, {0x11}, {0x2E}, {0x14, 0x07}, {0x14}, {0x12}, {0x10, 0x10}, {0x13, 0x01}};
        if (q % 4 == 0) w->manda(e, 0x30, 6, {0x33});
        else if (q % 4 == 1) w->manda(e, 0x31, 6, {0xF4, 1, (uint8_t)(q >> 4), d.um()});
        else if (q % 4 == 2) w->manda(e, 0x32, 6, {});
        else { Bytes b{1, (uint8_t)(q >> 7), 1, (uint8_t)(q >> 6 & 1), 0xF4, 1, d.um(), 2, 50, 0}; auto& c = sci[q >> 3 & 7]; b.insert(b.end(), c.begin(), c.end()); w->manda(e, 0x20, 6, b); }
        if (op & 0x40) w->carroTrabalha();
        break;
      }
      default: {                                            // celular bem comportado: tem de conseguir ler
        if (w->sujo[(int)e]) break;
        w->carroTrabalha();
        w->manda(e, 1, 9, {1}); NUNCA(w->ultimoCodigo != kCerto || w->s.dono() != e);
        w->manda(e, 2, 10, {}); NUNCA(w->ultimoCodigo != (kCerto)); NUNCA(w->corpo.size() != 24);
        if (g.caiu) break;
        if (w->atu.ativa()) w->manda(e, 0x73, 12, {});
        if (w->atu.ativa()) break;  // vai reiniciar
        // Todas as viagens, como o app pede.
        uint32_t de = 0; size_t vistas = 0;
        for (;;) {
          Bytes q(4); poe32(q.data(), de); w->manda(e, 0x50, 11, q); NUNCA(w->ultimoCodigo != kCerto);
          Bytes c = w->corpo; if (c.size() <= 12) break;
          for (size_t i = 12; i < c.size(); i += 24) { vistas++; NUNCA(le32(&c[i]) < de); de = le32(&c[i]) + 1; }
        }
        NUNCA(vistas != w->via.quantas());
      }
    }
    if (!w->lugar.pronto) w->confereViagens();
  }
  return 0;
}
