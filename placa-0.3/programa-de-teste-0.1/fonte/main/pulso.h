// Alternância do IO38, que arma os 12 V e 20 V. Feita por programa, de propósito: um gerador automático do chip continuaria
// alternando com o programa travado. Cada pulso gasta um crédito, e só quem está vivo repõe.
#pragma once

namespace pulso {
void inicia();
void liga(bool chaveEsperada);
void renova();                // chamar a cada 1 ms; sem isso, para sozinho em 20 ms
bool ligado();
void para(bool nivel);
}  // namespace pulso
