// Os dois lugares do programa na memória da placa.
#pragma once
#include "atualizacao.h"

leitor::Programas& programasDaPlaca();

// Programa recém-trocado que ainda não atendeu ninguém.
bool programaEmProva();
[[noreturn]] void voltaAoProgramaAnterior();
