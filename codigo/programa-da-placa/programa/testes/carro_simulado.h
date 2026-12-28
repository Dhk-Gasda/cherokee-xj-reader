// Um módulo de motor de mentira na linha K e na SCI, com relógio próprio. Cobra os tempos da norma:
// se a placa errar um deles, o carro não responde e o teste falha.
#pragma once
#include <deque>
#include <functional>
#include <map>
#include <string>
#include <vector>

#include "linha.h"

using namespace leitor;
using Bytes = std::vector<uint8_t>;

inline Bytes comSoma(Bytes b) {
  uint8_t s = 0;
  for (uint8_t x : b) s = (uint8_t)(s + x);
  b.push_back(s);
  return b;
}

class CarroSimulado : public Linha {
 public:
  // Defeitos e variações, ligados pelos testes.
  bool calado = false, linhaPresa = false, ecoErrado = false, somaErrada = false, emendaRespostas = false;
  bool ecoSciErrado = false, sciCalado = false;
  uint8_t chave = 0x08;
  uint64_t atrasoResposta = 30'000, atrasoSync = 100'000;
  std::map<Bytes, std::vector<Bytes>> respostas;   // pedido sem cabeçalho nem soma -> mensagens sem soma
  std::map<Bytes, Bytes> sci;

  std::string queixa;       // primeiro tempo fora da norma
  std::vector<Bytes> pedidos;
  std::vector<uint8_t> enviadosSci;
  Modo modoAtual = Modo::Solta;
  uint64_t t = 1'000'000;
  bool acordado = false;

  uint64_t agoraUs() override { return t; }
  void dormeAte(uint64_t us) override { if (us > t) t = us; }
  void modo(Modo m) override { modoAtual = m; }
  bool recepcaoAlta() override { return !linhaPresa; }
  void limpaEntrada() override {
    while (!fila.empty() && fila.front().first <= t) fila.pop_front();
  }
  int recebeAte(uint64_t us) override {
    if (fila.empty() || fila.front().first > us) {
      if (us > t) t = us;
      return -1;
    }
    auto [quando, b] = fila.front();
    fila.pop_front();
    if (quando > t) t = quando;
    return b;
  }

  void baixaKL(bool baixa) override {
    bordas.push_back({t, baixa});
    if (!baixa) confereEndereco();
  }

  void envia(uint8_t b) override {
    if (modoAtual == Modo::SciA || modoAtual == Modo::SciB) return enviaSci(b);
    const uint64_t byte = 962;
    uint64_t comeco = t, fim = t + byte;
    poe(fim, ecoErrado ? (uint8_t)(b ^ 1) : b);
    if (esperaInversa) {
      uint64_t w4 = comeco - fimDasChaves;
      if (w4 < 25'000 || w4 > 50'000) reclama("W4 " + std::to_string(w4));
      if (b != (uint8_t)~chave) reclama("byte-chave invertido errado");
      esperaInversa = false;
      acordado = true;
      poe(fim + 30'000, (uint8_t)~0x33);
      ultimaAtividade = fim + 30'000;
      return;
    }
    if (!acordado) return;
    if (pedido.empty()) {
      uint64_t p3 = comeco - ultimaAtividade;
      if (p3 > 5'000'000) { acordado = false; return; }
      if (p3 < 55'000) reclama("P3 " + std::to_string(p3));
    } else {
      uint64_t p4 = comeco - ultimoByte;
      if (p4 < 5'000 || p4 > 20'000) reclama("P4 " + std::to_string(p4));
    }
    pedido.push_back(b);
    ultimoByte = fim;
    if (pedido.size() >= 5 && comSoma(Bytes(pedido.begin(), pedido.end() - 1)) == pedido) respondeObd(fim);
  }

 private:
  void poe(uint64_t quando, uint8_t b) { fila.push_back({quando, b}); }
  void reclama(const std::string& s) { if (queixa.empty()) queixa = s; }

  void confereEndereco() {
    // 10 bits de 200 ms: reconstrói o nível no meio de cada um a partir das bordas.
    if (bordas.empty()) return;
    uint64_t inicio = bordas.front().first;
    if (t < inicio + 1'990'000) return;
    if (calado) return bordas.clear();
    int valor = 0;
    for (int i = 0; i < 10; i++) {
      uint64_t meio = inicio + 200'000ull * i + 100'000;
      bool baixa = false;
      for (auto& [q, b] : bordas) if (q <= meio) baixa = b;
      if (i == 0 && !baixa) return reclama("sem bit de início");
      if (i == 9 && baixa) return reclama("sem bit de parada");
      if (i > 0 && i < 9 && !baixa) valor |= 1 << (i - 1);
    }
    bordas.clear();
    if (valor != 0x33) return reclama("endereço " + std::to_string(valor));
    uint64_t q = t + atrasoSync;
    poe(q, 0x55);
    poe(q += 12'000, chave);
    poe(q += 10'000, chave);
    fimDasChaves = q;
    esperaInversa = true;
    pedido.clear();
  }

  void respondeObd(uint64_t fim) {
    if (Bytes(pedido.begin(), pedido.begin() + 3) != Bytes{0x68, 0x6A, 0xF1}) reclama("cabeçalho");
    Bytes miolo(pedido.begin() + 3, pedido.end() - 1);
    pedido.clear();
    pedidos.push_back(miolo);
    ultimaAtividade = fim;
    auto r = respostas.find(miolo);
    if (calado || r == respostas.end()) return;
    uint64_t q = fim;
    bool primeira = true;
    for (Bytes m : r->second) {
      m.insert(m.begin(), {0x48, 0x6B, 0x10});
      m = comSoma(m);
      if (somaErrada && !primeira) m[4] ^= 0x10;
      q += emendaRespostas && !primeira ? 0 : atrasoResposta;
      for (uint8_t b : m) poe(q += 962 + 1'000, b);
      primeira = false;
    }
    ultimaAtividade = q;
  }

  void enviaSci(uint8_t b) {
    enviadosSci.push_back(b);
    if (sciCalado) return;
    uint64_t q = t + 2 * 1280;
    poe(q, ecoSciErrado ? (uint8_t)(b + 1) : b);
    pedido.push_back(b);
    auto r = sci.find(pedido);
    if (r == sci.end()) return;
    for (uint8_t x : r->second) poe(q += 3'000, x);
    pedido.clear();
  }

  std::deque<std::pair<uint64_t, uint8_t>> fila;
  std::vector<std::pair<uint64_t, bool>> bordas;
  Bytes pedido;
  bool esperaInversa = false;
  uint64_t fimDasChaves = 0, ultimaAtividade = 0, ultimoByte = 0;
};
