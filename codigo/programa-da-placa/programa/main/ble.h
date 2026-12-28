// Bluetooth LE: um celular por vez, só depois de pareado com a senha da etiqueta.
#pragma once
#include <cstddef>
#include <cstdint>

namespace ble {

void inicia();  // também define a senha em `aparelho`
void envia(const uint8_t* b, size_t n);
bool conectado();
bool aceitandoCelularNovo();

// Botão BOOT: um toque abre 2 minutos para parear outro celular; 5 s esquecem todos.
void abreJanela();
void esqueceTodos();

// Chamar de vez em quando: derruba quem ocupa a vaga sem se identificar.
void vigia();

}  // namespace ble
