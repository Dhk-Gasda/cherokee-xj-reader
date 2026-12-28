# Programa da placa 0.1.7 (28/12/2026)

Parte do 0.1.6. A mudança é a atualização pelo celular.

- **Atualizar por Bluetooth:** o app 1.8.0 ou mais novo envia o programa da placa. Precisa do motor desligado e de um toque no botão BOOT, dado nos últimos 2 minutos. A placa confere o arquivo inteiro antes de usar.
- **Volta sozinha:** se o programa novo não conversar com o celular, a placa volta ao anterior.
- **Quem já tem a 0.1.6 ou mais antiga** grava a 0.1.7 uma vez pela USB, com três arquivos, para manter a senha e os celulares. O comando está em `programa/LEIA-ME.md`.
- **Carro:** nada mudou no que a placa transmite. Continua só lendo.

**Testado:** 5.166.502 conferências no computador, 0 falhas. No chip simulado (QEMU), 23 conferências, 0 falhas: recusou um programa estragado, trocou pelo novo, voltou ao anterior e manteve o novo quando ele funcionou.
**Não testado:** placa real, celular e carro. O envio por Bluetooth de verdade ainda não aconteceu.
