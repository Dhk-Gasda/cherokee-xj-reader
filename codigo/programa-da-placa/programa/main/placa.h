// Pinos em estado seguro, tensão da bateria, luzes, botão e sono.
#pragma once
#include <cstdint>

namespace placa {

void pinosSeguros();
void iniciaMedidas();
uint16_t bateriaMv();
bool ccdBaixa();
bool botaoApertado();
bool chaveGravar();  // posição da chave física; esta versão só informa, nunca grava
void luzes(bool azul, bool amarela, bool vermelha);

// Ao acordar pelo relógio, volta a dormir se o carro continua parado. Chamar antes de ligar o resto.
void voltaADormirSeParado();
bool acordouPeloBotao();
[[noreturn]] void dorme();

}  // namespace placa
