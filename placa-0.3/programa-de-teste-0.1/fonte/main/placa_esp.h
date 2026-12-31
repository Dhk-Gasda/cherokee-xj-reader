#pragma once
#include "bancada.h"

void pinosSeguros();          // antes de tudo, ao ligar
bancada::Placa& placaReal();  // e os periféricos
int leTecla(uint32_t esperaMs);  // próximo caractere, ou -1
