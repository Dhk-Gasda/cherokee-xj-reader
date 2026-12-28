# Programa da placa (versão 0.1.7, só leitura)

É o programa que fica dentro do ESP32-S3 da placa própria. Ele ouve o carro e manda os dados para o celular (Bluetooth) ou para o computador (USB-C), no [protocolo versão 1](../protocolo/protocolo-placa-celular.md).

**Situação: compilado e testado só no computador. Nunca rodou em uma placa nem em um carro.**

## O que faz

| Parte | O que faz |
|---|---|
| Rede CCD | Ouve, separa as mensagens (até 8 que cheguem juntas, pelo tamanho conhecido de cada ID), confere a soma, conta erros e percebe rede calada ou em curto |
| OBD-II (ISO 9141-2) | Desperta o módulo do motor, pergunta e devolve as respostas |
| SCI do motor | Quatro leituras em 7812,5 bits/s: códigos guardados (`10`), pendentes (`11`), de uma viagem (`2E`) e um dado (`14` e o número dele) |
| Bateria | Mede a tensão e avisa abaixo de 9 V |
| Viagens | Com o motor ligado e nenhum celular ou computador conversando, grava na memória da placa o que ouve na CCD. Quando enche, as mais antigas dão lugar às novas |
| Bluetooth LE | Um celular por vez, pareado com a senha da placa |
| USB-C | A mesma conversa, por porta serial. Se o programa do computador fechar com o cabo ligado, a placa percebe em 30 s e volta a gravar sozinha |

## O que não faz, de propósito

- Não apaga códigos (modo 04), não aciona peças (modo 08) e não fala na rede CCD. Quando o envio existir, só vai funcionar com a chave da placa ligada. O pino de envio da CCD fica parado.
- Não grava nada no carro. Os pinos das tensões de 12 V e 20 V ficam desligados e nenhum comando os alcança.
- Não lê a rede PCI nem o câmbio pela SCI. A XJ 98 não usa a PCI. O câmbio espera uma tabela de códigos documentada, que ainda não achei.
- Não grava viagens com o app conectado: nesse caso quem grava é o app.

## Viagens na memória

- **O que fica:** só mensagens conhecidas da CCD. Rotação e velocidade, no máximo 1 vez por segundo; as outras, a cada 5 s; o que não mudou, a cada 10 s. Códigos de falha não entram, porque exigem perguntar ao carro.
- **Quanto cabe:** 4,9 MB, cerca de 70 horas pela conta. Depende de quanto a XJ fala.
- **Começo e fim:** começa com a rotação acima de 400 rpm ou a bateria a 13,5 V; termina 30 s depois de o motor parar, quando o app conecta ou quando a placa dorme.
- **Falta de energia:** cada página de 256 bytes tem soma própria. Perde-se no máximo a página do momento, uns 25 s.
- **Data:** a placa não tem calendário. O app põe a data pela diferença entre os relógios. Se a placa ficar sem energia antes de o celular ter conectado, a data fica incerta e o app avisa. Dormindo por muitos dias, o relógio da placa pode se desviar.

## Uso

- **Senha do Bluetooth:** sorteada na primeira vez que a placa liga. Para ver, ligue a USB-C no computador, abra um programa de terminal serial, digite `SENHA` e Enter. Anote na etiqueta.
- **Parear:** toque no botão BOOT e pareie em até 2 minutos. Vale para todo celular, até o primeiro; ligar a placa não abre o pareamento. Depois de 5 senhas erradas ela para de aceitar até um novo toque. Celular já pareado conecta sozinho.
- **Esquecer todos os celulares:** segurar o BOOT por 5 segundos. No celular, apagar também a placa da lista do Bluetooth.
- **Luzes:** azul fixa, celular conectado; azul piscando, aceitando celular novo; amarela, carro falando na rede CCD; vermelha, bateria abaixo de 9 V.
- **Sono:** o pino 16 do carro tem 12 V o tempo todo. Depois de 15 minutos com o carro parado, a placa dorme, mesmo com o celular conectado. Carro parado quer dizer: nenhuma conversa válida na CCD, nenhuma resposta do carro ao diagnóstico e bateria abaixo de 13,2 V. Se a bateria ficar abaixo de 12,0 V, a espera cai para 2 minutos. Com um computador ligado na USB-C ela não dorme, então tire o cabo ao terminar. Antes de dormir com o celular conectado, ela avisa o app. Ela acorda quando o carro volta a falar na CCD, com um toque no BOOT ou, em até 1 minuto, quando o alternador carrega. Dormindo, ela não aparece no Bluetooth. Pela conta, a placa 0.2 inteira gasta cerca de 1 mA dormindo, menos de 1 Ah por mês; falta medir. Para o carro parado por semanas, desligar a chave LIGA.

## Atualizar pelo celular

A partir da 0.1.7, o app 1.8.0 ou mais novo traz o programa da placa e o envia por Bluetooth. Desligue o motor, toque no BOOT e, em até 2 minutos, toque em "Atualizar a placa", na aba Carro. A senha, os celulares pareados e as viagens ficam. Se o programa novo não funcionar, a placa volta sozinha ao anterior.

Placas com a 0.1.6 ou mais antiga precisam ir para a 0.1.7 uma vez pela USB-C, abaixo: quem devolve o programa anterior é o iniciador, que também mudou.

## Gravar na placa

Pela USB-C, segurando BOOT, tocando RESET e soltando BOOT. Com o [esptool](https://github.com/espressif/esptool):

- Primeira vez: `python -m esptool --chip esp32s3 write-flash 0x0 leitor-xj-completo.bin`
- Atualização, mantendo a senha e os celulares: `python -m esptool --chip esp32s3 write-flash 0x0 bootloader.bin 0xf000 ota_data_initial.bin 0x20000 leitor-xj.bin`. Os três arquivos são necessários: depois de uma troca pelo celular, a placa pode estar usando o segundo lugar da memória, e gravar só o `leitor-xj.bin` não mudaria nada

O arquivo completo apaga a senha e os celulares pareados.

## Para o revisor

- Feito para a placa 0.2. Pinos: `main/pinos.h`, copiados de [circuito.py](../../../placa-0.2/fonte/circuito.py).
- Mensagens de depuração saem na barra "Serial", em 115200.
- Testar primeiro sem carro. Conferir com osciloscópio, ao ligar e ao reiniciar, que os pinos 3, 6, 7, 9, 11, 12, 14 e 15 não recebem pulso.
- Conferir o sono: com 12,5 V, sem carro e com o app conectado, a placa deve dormir em 15 minutos. Com ela dormindo, conferir que ruído na CCD não a acorda sem parar: qualquer nível baixo no pino acorda, e ela fica mais 15 minutos ligada.
- Conferir a linha K: endereço 33 em bits de 200 ms e pedidos em 10400 bits/s.
- Com um tom de 7812,5 bits/s na CCD, comparar os contadores do HEARTBEAT com o que foi enviado.
- Um programa no computador que mexa nos sinais DTR e RTS da porta pode reiniciar a placa. É próprio da USB do ESP32-S3.
- Chave GRAVAR: com ela desligada, todo pedido que não é de leitura recebe `9`, venha do celular ou do computador. Nenhuma mensagem muda isso: a posição só vem do IO18. Com a chave ligada a resposta passa a ser `8`, porque esta versão não tem comando de gravação; a placa continua só lendo. A recusa é conferida duas vezes, na conversa e junto das linhas do carro. Conferir na bancada o bit 2 das opções do HEARTBEAT nas duas posições.
- Linha L (pino 15): fica desligada, porque na XJ 98 esse pino pode ir ao módulo do câmbio. O despertar do OBD usa só a linha K. Se o motor não responder e o pino 15 for confirmado no carro, ligar `LEITOR_LINHA_L` no `idf.py menuconfig` e compilar de novo.

## Compilar e testar

Precisa do ESP-IDF 5.5.7 (`export.sh` carregado).

- `./compila.sh` gera `build/leitor-xj-completo.bin`.
- `testes/roda.sh` (dentro da pasta do projeto, ou com o caminho de `exemplos.json`) testa a lógica no computador com um carro simulado que cobra os tempos da norma.
- `./compila.sh bancada` e `bancada/roda_qemu.py` rodam o programa compilado em um ESP32-S3 simulado ([QEMU da Espressif](https://github.com/espressif/qemu)), com um carro de mentira nas seriais.

**Coberto:** quadros, filtro, contadores, sessão OBD, recusas, SCI, tempos, bytes perdidos ou estragados, troca do programa e gravação de viagens, inclusive com memória cheia, estragada e queda de energia no meio.
**Não coberto:** Bluetooth e USB de verdade, medida da bateria, sono, relógio das viagens através do sono, níveis elétricos e o comportamento da XJ 98.
