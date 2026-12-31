// Testa os comandos e as travas contra uma placa simulada, com defeitos de propósito.
#include <cstdio>
#include <cstdlib>
#include <random>
#include <set>

#include "bancada.h"
using namespace bancada;

int falhas = 0, testes = 0;
#define CONFERE(c) do { testes++; if (!(c)) { falhas++; printf("FALHOU linha %d: %s\n---\n%s---\n", __LINE__, #c, p.texto.c_str()); } } while (0)

struct Fim {};

struct Simulada : Placa {
  // Estado físico
  double fonte = 12.6, ref = 1225, erroAdc = 1.0, vpp = 0, vbb = 0, fatorIo4 = 1;
  bool chave = false;
  uint32_t t = 1;
  std::string texto;
  // Defeitos
  bool travaFurada = false, u6Aberto = false, vppAlto = false;
  std::set<int> curtas, presas;    // linhas em curto entre si; linhas presas no alto
  bool ccdVaza = false, ccdMuda = false;
  // Acontecimentos
  uint32_t teclaEm = 0, chaveMudaEm = 0, fonteCaiEm = 0;
  // Saídas
  bool r5 = false, alt = false, nivel38 = false, altChave = false;
  std::set<int> r12, baixas;
  std::set<std::pair<int, int>> cmd;
  Ccd c{};
  uint32_t ultima = 0;
  // Vigias
  double maiorNoPino[16] = {};
  uint32_t maisDeUm = 0, msComTensao = 0, comandoSemChaveMs = 0;
  bool dormiu = false;

  void passo() {
    t++;
    if (chaveMudaEm && t >= chaveMudaEm) { chave = !chave; chaveMudaEm = 0; }
    if (fonteCaiEm && t >= fonteCaiEm) fonte = 9;
    if (alt && chave != altChave) { alt = false; nivel38 = false; cmd.clear(); }
    bool arm = (alt && chave) || (travaFurada && (chave || !cmd.empty()));
    double alvo = arm && !u6Aberto ? (vppAlto ? 24 : 20.6) : 0;
    vpp += (alvo - vpp) * (alvo > vpp ? 0.05 : 0.002);
    vbb = vpp > 12.85 ? 12.85 : vpp;
    int comTensao = 0;
    for (auto [l, v] : cmd) {
      double x = arm ? (v == 12 ? vbb : vpp) : 0;
      if (x > maiorNoPino[l]) maiorNoPino[l] = x;
      comTensao += x > 5.5;
    }
    msComTensao += comTensao > 0;
    maisDeUm += comTensao > 1;
  }
  uint32_t agoraMs() override { return t; }
  bool espera(uint32_t ms) override {
    for (uint32_t i = 0; i < ms; i++) {
      passo();
      if (teclaEm && t >= teclaEm) { teclaEm = 0; return false; }
    }
    return true;
  }
  void escreve(const std::string& s) override { texto += s; }
  int mede(Medida m) override {
    double v = 0;
    switch (m) {
      case Medida::Bateria: v = fonte * 1000 / 11 * erroAdc * fatorIo4; break;
      case Medida::Bateria2: v = fonte * 1000 / 11 * erroAdc; break;
      case Medida::Referencia: v = ref * erroAdc; break;
      case Medida::Vbb: v = vbb * 1000 / 11; break;
      case Medida::Vpp: v = vpp * 1000 / 11; break;
    }
    return (int)v;
  }
  bool chaveGravar() override { return chave; }
  bool botaoBoot() override { return false; }
  void luz(int, bool) override {}
  void resistores5V(bool l) override { r5 = l; }
  void resistor12V(int n, bool l) override { if (l) r12.insert(n); else r12.erase(n); }
  void puxaBaixo(int n, bool b) override { if (b) baixas.insert(n); else baixas.erase(n); }
  bool linhaAlta(int n) override {
    if (presas.count(n)) return true;
    if (baixas.count(n)) return false;
    if (curtas.count(n)) for (int b : baixas) if (curtas.count(b)) return false;
    return n != 7 || r5 || r12.count(7);
  }
  void comando(int l, int v, bool liga) override { if (liga) cmd.insert({l, v}); else cmd.erase({l, v}); }
  void desligaComandos() override { cmd.clear(); }
  void alterna(bool c2) override { alt = true; altChave = c2; }
  bool alternando() override { return alt; }
  void paraAlternar(bool n) override { alt = false; nivel38 = n; }
  Ccd ccd() override { return c; }
  uint32_t ultimaCcdMs() override { return ultima; }
  std::string ultimasCcd() override { return "E4 00 55 39"; }
  void enviaCcd(const uint8_t*, size_t) override { if ((chave || ccdVaza) && !ccdMuda) c.certas++; }
  void dorme(uint32_t) override { dormiu = true; }
  void reinicia() override { throw Fim(); }
  void travaDeProposito() override { throw Fim(); }

  bool tem(const char* s) { return texto.find(s) != std::string::npos; }
  bool quieta() { return cmd.empty() && !alt && !nivel38 && !r5 && r12.empty() && baixas.empty(); }
};

struct Caso {
  Simulada p;
  Bancada b{p};
  void faz(const char* s) { p.texto.clear(); b.linha(s); }
};

int main() {
  { Caso k; auto& p = k.p;  // sem a frase nada de tensão
    p.chave = true;
    for (const char* s : {"GRAVA 20 6", "TRAVA ALTO", "TRAVA BAIXO", "TRAVA CHAVE", "LINHAS", "PINO 6", "LINHA K", "5V LIGA", "CCD ENVIA"}) {
      k.faz(s); CONFERE(p.tem("Recusado") && p.quieta());
    }
    CONFERE(p.msComTensao == 0); }
  { Caso k; auto& p = k.p; p.chave = true; k.faz("sem carro");
    for (int v : {12, 20}) for (int l : {6, 9, 12, 14}) {
      char s[32]; snprintf(s, sizeof s, "grava %d %d", v, l);
      for (double& m : p.maiorNoPino) m = 0;
      p.msComTensao = 0; k.faz(s);
      CONFERE(!p.tem("FALHOU") && p.tem("trilho de") && p.quieta());
      CONFERE(p.msComTensao >= 4990 && p.msComTensao <= 5060);
      for (int o : {6, 9, 12, 14}) CONFERE(o == l ? (v == 12 ? p.maiorNoPino[o] > 12 && p.maiorNoPino[o] < 14 : p.maiorNoPino[o] > 20) : p.maiorNoPino[o] == 0);
      CONFERE(p.vpp < 1.1);
    }
    CONFERE(p.maisDeUm == 0);
    p.msComTensao = 0; k.faz("GRAVA 20 6 CURTO"); CONFERE(p.msComTensao <= 110 && p.tem("pulso terminou") && p.quieta());
    p.msComTensao = 0; k.faz("GRAVA 20 6 30"); CONFERE(p.msComTensao > 29900 && p.msComTensao < 30100);
    for (const char* s : {"GRAVA 20 7", "GRAVA 20 15", "GRAVA 5 6", "GRAVA 20 6 31", "GRAVA 20 6 0", "GRAVA 20", "GRAVA 20 6 5 5", "GRAVA 20 6 X", "GRAVA -20 6", "TRAVA", "MEDE X", "XYZ", "GRAVA 20 6 99999999999"}) {
      p.msComTensao = 0; k.faz(s); CONFERE(p.tem("Nao entendi") && p.msComTensao == 0);
    } }
  { Caso k; auto& p = k.p; k.faz("SEM CARRO"); k.faz("GRAVA 20 6"); CONFERE(p.tem("LIGADA") && p.msComTensao == 0); }
  auto recusa = [](auto prepara) {
    Caso k; auto& p = k.p; p.chave = true; k.faz("SEM CARRO"); prepara(p); k.faz("GRAVA 20 6");
    CONFERE(p.tem("Recusado") && p.quieta() && p.msComTensao == 0); };
  recusa([](Simulada& p) { p.ref = 0; });
  recusa([](Simulada& p) { p.ref = 1400; });
  recusa([](Simulada& p) { p.fatorIo4 = 0.9; });
  recusa([](Simulada& p) { p.fonte = 10.5; });
  recusa([](Simulada& p) { p.fonte = 24; });
  recusa([](Simulada& p) { p.vpp = 5; });
  recusa([](Simulada& p) { p.t = 20000; p.ultima = 15000; });
  { Caso k; auto& p = k.p; p.chave = true; p.u6Aberto = true; k.faz("SEM CARRO"); k.faz("GRAVA 20 6"); CONFERE(p.tem("Nada foi ao pino") && p.msComTensao == 0 && p.quieta()); }
  { Caso k; auto& p = k.p; p.chave = true; p.vppAlto = true; k.faz("SEM CARRO"); k.faz("GRAVA 12 6"); CONFERE(p.tem("Nada foi ao pino") && p.msComTensao == 0 && p.quieta()); }
  // Interrupções em todos os instantes: tecla, chave e fonte caindo
  for (int que = 0; que < 3; que++) for (int em = 1; em < 1200; em += 7) {
    Caso k; auto& p = k.p; p.chave = true; k.faz("SEM CARRO");
    (que == 0 ? p.teclaEm : que == 1 ? p.chaveMudaEm : p.fonteCaiEm) = p.t + em;
    k.faz("GRAVA 20 9"); 
    CONFERE(p.quieta() && p.msComTensao <= (uint32_t)em + 12);
  }
  { Caso k; auto& p = k.p; p.chave = true; k.faz("SEM CARRO"); for (const char* s : {"GRAVA 20 6 REINICIA", "GRAVA 12 6 CONGELA"}) {
      p.texto.clear(); p.vpp = p.vbb = 0; p.cmd.clear(); p.alt = false; bool fim = false; try { k.b.linha(s); } catch (Fim&) { fim = true; }
      CONFERE(fim && p.alt && p.cmd.size() == 1); } }
  // Trava
  { Caso k; auto& p = k.p; k.faz("SEM CARRO"); uint32_t t = p.t; k.faz("TRAVA CHAVE"); CONFERE(p.tem("trava segurou") && p.quieta() && p.msComTensao == 0 && p.t - t >= 60000); k.faz("TRAVA ALTO"); CONFERE(p.tem("Recusado"));
    p.chave = true; k.faz("TRAVA ALTO"); CONFERE(p.tem("trava segurou") && p.quieta()); k.faz("TRAVA BAIXO"); CONFERE(p.tem("trava segurou")); k.faz("TRAVA CHAVE"); CONFERE(p.tem("Recusado")); }
  { Caso k; auto& p = k.p; k.faz("SEM CARRO"); p.chaveMudaEm = p.t + 500; k.faz("TRAVA CHAVE"); CONFERE(p.tem("sem valor") && p.quieta() && p.msComTensao == 0); }
  for (const char* s : {"TRAVA CHAVE", "TRAVA ALTO", "TRAVA BAIXO"}) { Caso k; auto& p = k.p; p.chave = s[6] != 'C'; p.travaFurada = true; k.faz("SEM CARRO"); k.faz(s);
    CONFERE(p.tem("NAO SEGUROU") && p.quieta() && p.vpp < 5.5); }
  // Linhas
  { Caso k; auto& p = k.p; k.faz("SEM CARRO"); k.faz("LINHAS"); CONFERE(p.tem("tudo certo") && !p.tem("FALHOU") && p.quieta());
    p.curtas = {9, 12}; k.faz("LINHAS"); CONFERE(p.tem("junto com o pino 9 desceu: 12") && p.tem("ha falha")); p.curtas.clear();
    p.presas = {14}; k.faz("LINHAS"); CONFERE(p.tem("FALHOU   pino 14 desce")); p.presas.clear();
    k.faz("PINO 8"); CONFERE(p.tem("Nao entendi")); k.faz("PINO 6"); CONFERE(p.tem("solto") && p.quieta()); k.faz("LINHA K"); CONFERE(!p.tem("FALHOU") && p.quieta()); k.faz("LINHA L"); CONFERE(!p.tem("FALHOU") && p.quieta());
    p.fonte = 0; k.faz("LINHA K"); CONFERE(p.tem("Recusado")); }
  // CCD
  { Caso k; auto& p = k.p; k.faz("SEM CARRO"); k.faz("CCD ENVIA"); CONFERE(p.tem("certo    nada saiu")); p.ccdVaza = true; k.faz("CCD ENVIA"); CONFERE(p.tem("FALHOU"));
    p.ccdVaza = false; p.chave = true; k.faz("CCD ENVIA"); CONFERE(p.tem("voltaram 20 de 20") && !p.tem("FALHOU")); p.ccdMuda = true; k.faz("CCD ENVIA"); CONFERE(p.tem("FALHOU")); }
  // Medida: a conta corrige um erro de 4% do medidor
  { Caso k; auto& p = k.p; p.erroAdc = 1.04; p.fonte = 14; k.faz("MEDE"); CONFERE(p.tem("corrigida     13,9") || p.tem("corrigida     14,0")); k.faz("MEDE 3"); CONFERE(p.tem("bateria 1"));
    k.faz("DORME 5"); CONFERE(p.dormiu); k.faz("AJUDA"); CONFERE(p.tem("CONGELA")); k.faz("5V LIGA"); k.faz("DESLIGA"); CONFERE(p.quieta()); }
  // Ao acaso: comandos, chave, fonte e teclas. Nunca dois pinos com tensão, nunca tensão com a chave desligada ou sem a frase.
  std::mt19937 g(1998);
  auto r = [&](int n) { return (int)(g() % n); };
  const char* cs[] = {"GRAVA", "12", "20", "6", "9", "14", "CURTO", "TRAVA", "CHAVE", "ALTO", "BAIXO", "5V", "LIGA", "DESLIGA", "LINHAS", "LINHA", "K", "CCD", "ENVIA", "MEDE", "\x01\xff", "SEM", "CARRO", "7"};
  const char* prontos[] = {"GRAVA 20 6 1", "GRAVA 12 14 1", "GRAVA 20 9 CURTO", "TRAVA ALTO", "TRAVA CHAVE", "SEM CARRO", "LINHAS", "CCD ENVIA"};
  for (int i = 0; i < 300; i++) {
    Caso k; auto& p = k.p; bool frase = false;
    for (int j = 0; j < 25; j++) {
      p.chave = r(3); p.fonte = r(5) ? 12.6 : r(26);
      if (r(3) == 0) p.teclaEm = p.t + 1 + r(3000);
      if (r(4) == 0) p.chaveMudaEm = p.t + 1 + r(3000);
      std::string s;
      if (r(3)) s = prontos[r(8)]; else for (int n = r(5); n >= 0; n--) s += std::string(cs[r(24)]) + " ";
      frase |= s == "SEM CARRO" || s == "SEM CARRO ";
      uint32_t antes = p.msComTensao; bool chaveOk = p.chave || p.chaveMudaEm;
      p.texto.clear(); k.b.linha(s);
      CONFERE(p.cmd.empty() && !p.alt && !p.nivel38);
      CONFERE(p.msComTensao == antes || (frase && chaveOk));
      CONFERE(p.maisDeUm == 0);
      p.teclaEm = p.chaveMudaEm = 0; p.vpp = r(4) ? 0 : p.vpp;
    }
  }
  printf("%d conferencias, %d falhas\n", testes, falhas);
  return falhas != 0;
}
