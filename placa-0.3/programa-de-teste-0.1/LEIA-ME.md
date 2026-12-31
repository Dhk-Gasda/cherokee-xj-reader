# Teste de bancada da placa 0.3 (versão 0.1)

Programa separado, só para a bancada. **Não usar no carro.** Conversa em texto, em português, por qualquer programa de terminal serial, pela USB-C. Não tem Bluetooth e não guarda nada.

**Situação: compilado e testado só no computador. Nunca rodou em uma placa.**

## Usar

1. Gravar: ligar a USB-C segurando BOOT, tocar RESET, soltar BOOT e rodar `python -m esptool --chip esp32s3 write-flash 0x0 teste-de-bancada-completo.bin`
2. Tocar RESET, abrir a porta serial em um terminal e apertar Enter. `AJUDA` mostra os comandos.
3. Seguir o roteiro-revisao-e-bancada-0.3.md. Ele diz qual comando usar em cada passo.
4. No fim, gravar o programa normal, com o arquivo completo: `python -m esptool --chip esp32s3 write-flash 0x0 leitor-xj-completo.bin`. Este teste ocupa o lugar dele.

Qualquer tecla interrompe um teste em andamento e desliga tudo. Tirar o cabo USB também.

## O que protege os testes de 12 V e 20 V

- Só começam depois de digitar `SEM CARRO`, que vale até reiniciar, e com a rede CCD calada há 10 segundos.
- Exigem a chave GRAVAR ligada, a fonte entre 11 e 15 V, as duas medidas da bateria de acordo e a referência de 1,225 V no lugar. Na placa 0.2, que não tem essa peça, o teste recusa.
- Um pino de cada vez, por no máximo 30 segundos. VPP e VBB são conferidos antes de a tensão ir ao pino e o tempo todo depois. Saiu da faixa, desliga.
- O IO38 é alternado pelo programa, e não por um gerador automático do chip. Cada pulso gasta um crédito, que só o programa vivo repõe. Congelado, para em cerca de 20 ms.

As faixas (11 a 15 V na fonte, 19,4 a 21,8 V em VPP e 12,1 a 13,6 V em VBB) são deste teste. **O limite para gravar um módulo de verdade continua por definir.** Este programa não grava módulo nenhum.

## O que ele não vê

- A tensão nos pinos da tomada OBD. Essa medida é do multímetro ou do osciloscópio.
- Em 6, 9, 12 e 14, `LINHAS` lê o lado do chip. Acha curto entre pinos, mas não prova que o pino desceu do lado do carro. Para isso, `PINO 6` segura o pino em nível baixo enquanto se mede.

## Conferido no computador

- `testes/roda.sh`: comandos e travas contra uma placa simulada, com defeitos de propósito (chave mexida, fonte caindo, tecla em vários instantes, trava furada, U6 aberto, VPP alto, linhas em curto) e sequências ao acaso. 23 mil conferências, nenhuma falha.
- `bancada/roda_qemu.py`: o programa compilado em um ESP32-S3 simulado. 11 de 11.
- Os pinos foram comparados com o `circuito.py` da placa 0.3.

**Não conferido:** USB, medidor de tensão, sono e a reinicialização automática da placa congelada. O simulador não tem essas partes.

## Compilar

ESP-IDF 5.5.7 com o ambiente carregado: `./compila.sh`. O resultado fica em `build/teste-de-bancada-completo.bin`.

Licença GPLv3.
