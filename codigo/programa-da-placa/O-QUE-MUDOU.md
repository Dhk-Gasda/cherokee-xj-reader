# Programa da placa 0.1.6 (28/12/2026)

Parte do 0.1.5. A mudança é para o programa do computador, que agora existe.

- **O que mudou:** ligada na USB, a placa não tem como saber se o programa do computador foi fechado. Agora, com 30 segundos sem nenhum pedido pela USB, ela encerra a conversa e volta a gravar as viagens sozinha. Antes, ficava parada até tirarem o cabo.
- **Bluetooth, gravação e protocolo:** iguais aos da 0.1.5. O app 1.6.0 ou mais novo continua servindo.
- **Carro:** nada mudou no que a placa transmite. Continua só lendo.

**Testado:** 5.165.956 conferências no computador, 0 falhas. O programa compilado rodou no chip simulado (QEMU) e conversou com o programa do computador por uma porta serial simulada: entregou uma viagem gravada e, 30 segundos depois de o programa fechar, voltou a gravar sozinho.
**Não testado:** placa real, celular e carro.

Os arquivos para gravar estão em `gravar/`, e o jeito de gravar, em `programa/LEIA-ME.md`.
