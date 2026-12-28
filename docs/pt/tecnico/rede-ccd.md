# Rede CCD da Cherokee XJ 98

As contas vêm de fontes que cobrem vários Chrysler. **Nenhuma foi confirmada em uma XJ 98 por este projeto.**

## Parte elétrica

| Item | Valor |
|---|---|
| Fios | CCD+ no pino 3 da OBD2, CCD- no pino 11 |
| Terra | Pinos 4 e 5 |
| 12 V permanente | Pino 16 |
| Velocidade | 7812,5 bits por segundo, 8 bits, sem paridade, 1 bit de parada |
| Repouso (bit 1) | Os dois fios perto de 2,5 V, com CCD- cerca de 0,02 V acima de CCD+ |
| Bit 0 | CCD+ sobe e CCD- desce |
| Terminação | 120 Ω em dois módulos do carro. O leitor não deve ter terminação |
| Fim de mensagem | Silêncio de 10 bits, cerca de 1,3 ms |

Formato: ID, dados, soma. A soma é o último byte da adição de todos os anteriores. Exemplo: `E4 00 F4 D8`.

## Mensagens

d1 é o primeiro byte depois do ID.

| ID | Conteúdo | Conta | Confiança |
|---|---|---|---|
| E4 | Rotação; pressão do coletor | d1 × 32 rpm; d2 × 0,412 kPa | Alta |
| 24 | Velocidade | d1 em mph; d2 em km/h | Alta no formato |
| D4 | Bateria; tensão de carga desejada | d1 e d2 × 0,0625 V | Alta. Pode faltar em alguns carros |
| 8C | Água; segundo sensor | d1 − 128 °C; d2 − 128 °C | Alta na água. Pode faltar em alguns carros |
| 0C | Bateria; óleo; água; ar | d1 × 0,125 V; d2 × 0,5 psi; d3 − 64 °C; d4 − 64 °C | Confirmar. As fontes divergem entre ar da admissão e de fora |
| 42 | Acelerador; piloto automático | d1 × 0,0196 V; d2 × 0,5 mph | Média |
| A4 | Estados | d1: bit 5 injeção, bit 3 ar-condicionado, bit 2 freio, bit 1 acelerador | Confirmar cada bit |
| 25 | Combustível | d1 × 100 / 255 %. O valor 255 indica boia desligada | Confirmar |
| EC | Modo de emergência | d1: bit 0 água, 1 acelerador, 2 tensão de carga, 3 carga, 6 ar da admissão, 7 ambiente | Média |
| 54 | Pressão atmosférica | d1 × 0,412 kPa | Média |
| FE | Iluminação interna | d1 × 100 / 255 % | Confirmar |
| 84 | Tempo de injeção e distância | d2 × 0,000125 milha | Explorar |
| CC | Quilometragem do módulo e marcha lenta desejada | | Explorar |
| CE | Hodômetro de 4 bytes | | Talvez não exista na XJ |
| 6D | Um caractere do chassi por mensagem | | **Dado pessoal: não publicar** |

## Fontes

- [Tabela da rede CCD](https://chryslerccdsci.wordpress.com/ccd-bus/) e [Chrysler Scanner](https://github.com/laszlodaniel/ChryslerScanner), de László Dániel
- [CCDBusTransceiver](https://github.com/laszlodaniel/CCDBusTransceiver): tensões e terminação
- [tj-cluster](https://github.com/sgmiller/tj-cluster) e [discussão no NAXJA](https://naxja.org/threads/can-bus-to-ccd-bus-protocol-translator-chrysler-pcm-simulator.1131637/): mensagens usadas em painéis de XJ e TJ
- [Resumo da rede e do chip CDP68HC68S1](https://www.cnblogs.com/shangdawei/p/3570499.html)
