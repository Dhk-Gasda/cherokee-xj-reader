// Tudo o que acontece na placa chega à tarefa central por esta fila.
#pragma once
#include <cstdint>

#include "sessao.h"

struct Evento {
  enum Tipo : uint8_t { Bytes, Caiu, BlocoCcd, Terminou } tipo;
  leitor::Elo elo;
  bool erroDeLinha;
  uint16_t n;
  uint8_t b[256];
};

// Falso se a central estiver atrasada demais para receber.
bool publica(const Evento& e, uint32_t esperaMs);
void publicaBytes(leitor::Elo elo, const uint8_t* b, size_t n);

void iniciaCcd();
void iniciaUsb();
void enviaUsb(const uint8_t* b, size_t n);
bool usbLigada();

struct Aparelho {
  char numero[12];   // XJ-1A2B3C, do endereço do chip
  char nome[20];     // XJ-Leitor-2B3C
  uint32_t senha;    // 6 dígitos, sorteada na primeira vez que a placa liga
};
extern Aparelho aparelho;
