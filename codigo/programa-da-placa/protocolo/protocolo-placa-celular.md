# Comunicação entre a placa e o celular (versão 1, rascunho)

Vale igual para Bluetooth LE e USB. A placa cuida de tempos, velocidades e colisões. O app cuida do significado dos bytes. Nada aqui foi testado em placa ou carro: os itens marcados com **(confirmar)** dependem disso.

## Ligação

**Bluetooth LE** (a placa usa ESP32-S3, que não tem Bluetooth clássico)

| Item | Valor |
|---|---|
| Serviço | `c81b0001-368e-454f-9400-b4b20e839ad1` |
| Escrita, celular para placa | `c81b0002-368e-454f-9400-b4b20e839ad1` (write e write without response) |
| Notificação, placa para celular | `c81b0003-368e-454f-9400-b4b20e839ad1` |
| Nome anunciado | `XJ-Leitor-` e os 4 últimos dígitos do número da placa, dentro do próprio anúncio, com a placa visível de modo geral (LE General Discoverable). Assim o pareamento é feito na tela de Bluetooth do Android. |
| MTU | O app pede 247. Tudo funciona também com 23. |
| Pareamento | LE Secure Connections, com senha de 6 dígitos própria de cada placa e vínculo salvo. A senha sai por USB e vai numa etiqueta. Sem vínculo, a placa recusa leitura e escrita. |
| Conexões | Um celular por vez |

**USB-C:** porta serial comum (CDC-ACM). A velocidade escolhida no app é ignorada. Se os dois estiverem ligados, só aceita comandos quem mandou o último HELLO; o outro é avisado com FAULT (linha `0`, código `5`) e recebe `5` (ocupada).

**Notebook pela USB-C:** é a mesma porta serial e a mesma conversa. O Windows carrega sozinho o [driver Usbser.sys](https://learn.microsoft.com/en-ca/windows-hardware/drivers/usbcon/usb-driver-installation-based-on-compatible-ids) em aparelhos CDC, então a placa deve aparecer como porta COM sem instalar nada (confirmar com a placa real). O programa é o `computador/`, desde 28/12/2026.

**Saída pela USB (desde a 0.1.6):** o cabo ligado não diz se o programa continua aberto. Sem nenhum pedido pela USB por 30 s, a placa encerra a conversa: desliga a escuta da CCD, para os avisos e volta a gravar viagens. Quem quiser só ouvir manda STATUS a cada 10 s. Para voltar, HELLO. No Bluetooth nada muda, porque a própria ligação avisa quando cai.

**Cuidado com placa, carro e notebook ligados juntos:** usar o notebook na bateria, sem carregador. O terra do notebook e o do carro ficam unidos pelo cabo, e um carregador ou inversor pode fazer corrente passar por ele ([explicação da Moates](https://shop.moates.net/pages/ground-loops-or-why-power-inverters-can-fry-things)). Quem precisar do carregador deve usar um isolador USB.

## Quadro

Todos os números têm o byte menos significativo primeiro.

| Posição | Tamanho | Campo |
|---|---|---|
| 0 | 2 | Início: `AA 55` |
| 2 | 1 | Versão: `01` |
| 3 | 1 | Tipo |
| 4 | 2 | Sequência |
| 6 | 2 | Tamanho dos dados (0 a 512) |
| 8 | n | Dados |
| 8+n | 2 | CRC-16/CCITT-FALSE, da versão até o fim dos dados (polinômio 0x1021, início 0xFFFF; `123456789` dá `0x29B1`) |

- **Divisão em pacotes:** o quadro é um fluxo de bytes. Pode ser cortado em qualquer ponto, e um pacote pode levar vários quadros. Quem recebe junta tudo e procura `AA 55`.
- **Erro:** se o CRC ou o tamanho não servir, avance um byte e procure de novo. Quadro ruim não tem resposta; o app repete depois de 2 s. A exceção é o OBD_OPEN: o despertar da ISO 9141-2 passa de 2 s, então o app espera a resposta por 6 s e não repete antes.
- **Sequência:** a resposta repete a do pedido. Os avisos da placa têm contador próprio, e um salto nele indica perda.
- **Um pedido por vez** nas linhas SCI e OBD. Um segundo pedido recebe `5` (ocupada).

## Mensagens

A resposta tem o tipo do pedido somado a `0x80`, e o primeiro byte dos dados é o código de resultado.

| Tipo | Nome | Dados do pedido | Dados da resposta, depois do resultado |
|---|---|---|---|
| `01` | HELLO | versão máxima do app (1) | versão escolhida (1), modelo da placa (1), capacidades (4), programa e número da placa, ambos texto terminado em zero |
| `02` | STATUS | nenhum | os mesmos dados do HEARTBEAT |
| `10` | CCD_CONFIG | `00` desliga, `01` escuta | nenhum |
| `11` | CCD_FILTER | lista de IDs; vazia manda todos | nenhum |
| `12` | CCD_SEND | bytes sem a soma | Sempre `9` na versão 1. Quando existir, só com a chave GRAVAR ligada. |
| `20` | SCI_REQUEST | ver abaixo | hora em ms (4), bytes recebidos |
| `30` | OBD_OPEN | endereço, só `33`; outro recebe `9` | dois bytes-chave |
| `31` | OBD_REQUEST | prazo em ms (2) e os bytes do pedido: modo e, se houver, PID e quadro | por resposta: tamanho (1) e mensagem inteira, com cabeçalho e soma |
| `32` | OBD_CLOSE | nenhum | nenhum |
| `50` | VIAGENS | número da primeira viagem desejada (4) | época (4), agora (4), número da última viagem (4) e, por viagem, até 20: número, época, início, fim, primeira página, quantidade de páginas (4 cada) |
| `51` | VIAGEM_PAGINA | número da página (4) | a página inteira (256); `7` se ela não existe mais |
| `70` | ATUALIZA_INICIO | tamanho do programa (4) | nenhum |
| `71` | ATUALIZA_BLOCO | posição (4) e até 508 bytes | próximo byte esperado (4), também quando o resultado é `7` |
| `72` | ATUALIZA_FIM | nenhum | nenhum; a placa reinicia 1 s depois |
| `73` | ATUALIZA_CANCELA | nenhum | nenhum |
| `60` a `6F` | Gravação no carro | reservado | sempre `9` na versão 1 |

**Capacidades** (bits): 0 CCD, 1 SCI do motor, 2 SCI do câmbio, 3 OBD ISO 9141-2, 4 PCI, 5 tensão da bateria, 6 gravação, 7 viagens guardadas na placa (desde a 0.1.5), 8 troca do programa da placa (desde a 0.1.7). O bit 6 fica em zero enquanto a gravação não existir.

**SCI_REQUEST:** módulo (1: `1` motor, `2` câmbio), ligação (1: `0` configuração A, `1` configuração B), velocidade (1: `1` 7812,5; `2` 62500), opções (1: bit 0 espera o eco de cada byte antes do próximo), prazo total em ms (2), máximo de bytes (2), silêncio em ms que encerra a resposta (2), bytes a enviar. A resposta traz tudo o que chegou, inclusive o eco. Ligação, eco e prazos da XJ 98: **(confirmar)**.

**OBD_REQUEST:** a placa junta todas as mensagens que chegarem e responde logo depois de um silêncio curto, sem esperar o prazo inteiro. Na versão 1 aceita só os modos `01`, `02`, `03`, `07`, `09` e `0A`, e responde `9` aos demais. O modo `04` apaga códigos e o `08` aciona componentes. Os bytes do pedido variam: o modo `03` vai sozinho (1 byte) e o `02` leva modo, PID e número do quadro congelado (3 bytes). A placa envia ao carro exatamente os bytes recebidos e só acrescenta o cabeçalho e a soma.

**Se a placa reiniciar com o celular ligado:** ela volta com a CCD desligada. O app percebe pelo bit 0 do HEARTBEAT e manda CCD_FILTER e CCD_CONFIG de novo.

**O que transmite para o carro:** OBD_OPEN, OBD_REQUEST e SCI_REQUEST. O app usa SCI_REQUEST desde a 1.5.0, só para as quatro leituras do motor.

### Avisos da placa, sem pedido

| Tipo | Nome | Dados |
|---|---|---|
| `40` | HEARTBEAT, a cada 1 s | hora (4), bateria em mV (2), opções (1), estado da CCD (1), ms desde a última mensagem CCD válida (4), total de válidas (4), total com erro (4), total descartado por falta de espaço (4) |
| `41` | CCD_FRAME | hora (4), opções (1), mensagem inteira com ID e soma |
| `42` | FAULT | hora (4), linha (1: `0` a própria ligação, `1` CCD, `2` SCI, `3` OBD, `4` alimentação), código (1) |

- **Hora:** ms desde que a placa ligou. Volta a zero em cerca de 49 dias.
- **Opções do HEARTBEAT:** bit 0 CCD ligada, bit 1 OBD aberto, bit 2 chave física de gravação ligada.
- **Estado da CCD:** `0` desligada, `1` calada (mais de 2 s sem mensagem válida), `2` viva, `3` presa ou em curto.
- **Opções do CCD_FRAME:** bit 0 soma errada, bit 1 mensagem enviada pela própria placa.
- **Filtro:** muda só o que é enviado ao app. Os contadores e o estado consideram a rede toda.

## Códigos de resultado

| Código | Significado |
|---|---|
| `0` | Certo |
| `1` | Carro calado: nenhum byte chegou |
| `2` | Colisão ou ruído |
| `3` | Prazo esgotado: a resposta começou e não terminou |
| `4` | Comando desconhecido |
| `5` | Placa ocupada |
| `6` | Tensão baixa |
| `7` | Dados do pedido inválidos |
| `8` | Esta placa não faz isso |
| `9` | Não permitido |
| `10` | OBD não está aberto |
| `11` | Resposta com soma errada |
| `12` | Falha interna. Na troca do programa: arquivo estragado ou de outra placa |
| `13` | Motor ligado (desde a 0.1.7) |

## Regras de segurança

1. Ao ligar, a placa só escuta. Nada é enviado ao carro sem pedido do app.
2. **O app só pode mostrar a água como normal se o HEARTBEAT chegou há menos de 3 s, a CCD está viva e a própria leitura de temperatura é recente.** Fora disso, mostra "sem leitura". A CCD pode estar viva sem trazer a temperatura.
3. Tensão da bateria acima do alcance da medida (cerca de 34 V) aparece como o valor máximo.
4. Gravação: além do comando próprio, a placa tem uma chave física que corta as tensões de 12 V e 20 V. Com ela desligada, nenhum programa consegue mandar essas tensões ao carro.

## OBD e CCD ao mesmo tempo

O OBD padrão usa os pinos 7 e 15, e a CCD usa os pinos 3 e 11, com circuitos separados. A placa mantém os dois juntos. A linha SCI do motor também usa o pino 7, então SCI e OBD se revezam: o pedido SCI com OBD aberto recebe `5` até o OBD_CLOSE. Depois de 5 s sem pedido, a sessão OBD cai e a placa avisa com FAULT.

## Exemplos com CRC

Os bytes do carro nestes exemplos são inventados. Os mesmos quadros estão em `exemplos.json`.

| Mensagem | Quadro |
|---|---|
| HELLO pedido | `AA55010101000100014F81` |
| HELLO resposta | `AA550181010015000001013F000000302E312E3000584A2D30303031003B1D` |
| CCD_CONFIG liga a escuta | `AA5501100200010001B930` |
| CCD_CONFIG resposta OK | `AA5501900200010000B8F4` |
| CCD_FILTER só ID 0x24 e 0x8C | `AA55011103000200248C5940` |
| CCD_FRAME 24 00 + soma (dados inventados) | `AA5501416400080039300000002400247F41` |
| CCD_FRAME soma errada (dados inventados) | `AA5501416500090070300000018C809000BD0B` |
| HEARTBEAT rede viva, 13,82 V | `AA5501406600180060EA0000FC350102280000000014000003000000000000007EF8` |
| HEARTBEAT carro calado há 5 s, 12,10 V | `AA55014067001800E8FD0000442F01018813000000140000030000000000000048F9` |
| SCI_REQUEST motor, 7812,5, byte 0x10 | `AA55012004000B0001000101F40140003200108CB9` |
| SCI_REQUEST resposta: carro calado | `AA5501A0040005000170110100719B` |
| OBD_OPEN | `AA55013005000100337474` |
| OBD_OPEN resposta OK, bytes-chave 08 08 | `AA5501B005000300000808D8D7` |
| OBD_REQUEST 01 05 (temperatura) | `AA55013106000400E8030105DA2C` |
| OBD_REQUEST resposta 41 05 7B (83 °C) | `AA5501B1060009000007486B1041057B847A85` |
| PROG recusado | `AA5501E007000100095A03` |

## Complementos do programa 0.1.3

Nenhum quadro mudou. São pontos que o texto acima deixava em aberto, como o programa da placa os resolveu.

- **Capacidades:** `0xAB` desde a 0.1.5 (CCD, SCI do motor, OBD, bateria e viagens); antes, `0x2B`. Câmbio pela SCI e PCI ficam em zero; o câmbio responde `8`.
- **Antes do HELLO:** qualquer outro pedido recebe `5` e nenhum aviso é enviado. Trocar de ligação ou perder o Bluetooth desliga a CCD e limpa o filtro.
- **OBD_OPEN com sessão viva:** responde na hora com os mesmos bytes-chave, sem despertar de novo.
- **OBD calado:** a sessão também cai depois de 5 s sem resposta válida do carro, por exemplo com a ignição desligada. O pedido seguinte recebe `10`.
- **Resposta estragada:** se uma de várias mensagens vier com soma errada, o resultado é `11`, seguido das que vieram certas. Assim uma lista de falhas incompleta não passa por completa.
- **SCI_REQUEST:** só motor, 7812,5 bits/s e as leituras `10`, `11`, `2E` (1 byte) e `14` (2 bytes). O resto recebe `9`.
- **Códigos do FAULT:** `1` 5 s sem pedido, `2` 5 s sem resposta do carro, `3` linha presa ou em curto, `4` bateria abaixo de 9 V, `5` o outro lado assumiu a conversa (linha `0`), `6` carro parado, a placa vai dormir (linha `4`). Os códigos `5` e `6` são novos na 0.1.1; quem não os conhece pode ignorar.
- **Prazos:** OBD_REQUEST e SCI_REQUEST aceitam qualquer prazo, mas a placa usa no máximo 5 s.
- **Hora do CCD_FRAME:** é a do momento em que a mensagem foi ouvida, no mesmo relógio do HEARTBEAT.
- **Chave física de gravação:** é a única saída do modo de leitura. Desligada, todo pedido que não é de leitura recebe `9`, por Bluetooth ou USB. Ligada, recebe `8`, porque ainda não há comando de gravação; a placa continua só lendo. O bit 2 das opções mostra a posição (`1` = ligada), e nenhuma mensagem a muda.
- **Pareamento:** só por 2 minutos depois de um toque no BOOT, inclusive para o primeiro celular. Ligar a placa não abre o pareamento. O toque que acorda a placa também vale.
- **Senha por USB:** o texto `SENHA` e Enter, fora de um quadro, devolve nome, número e senha em texto.
- **Sono:** 15 minutos, ou 2 com a bateria abaixo de 12,0 V, sem conversa válida na CCD, sem resposta do carro ao diagnóstico, sem computador na USB e abaixo de 13,2 V. **O celular conectado não segura mais a placa acordada.** Antes de dormir ela manda o FAULT `6`. Dormindo, a placa não aparece no Bluetooth.


## Viagens guardadas na placa (programa 0.1.5)

Com o motor ligado e ninguém conversando, a placa grava o que ouve na CCD. Os pedidos `50` e `51` só leem a memória da própria placa, e nenhum pedido apaga viagens. O app guarda o número da última que trouxe.

- **Relógio:** décimos de segundo desde que a placa recebeu energia. Continua andando no sono. A **época** é um número sorteado que muda quando a placa fica sem energia: só se comparam horas da mesma época. O app acha a data por `hora do celular - agora + início`.
- **Página**, 256 bytes:

| Posição | Tamanho | Campo |
|---|---|---|
| 0 | 1 | `56` |
| 1 | 1 | bytes de registros (0 a 234) |
| 2 | 4 | número da página, que só cresce |
| 6 | 4 | número da viagem |
| 10 | 4 | hora do começo da página |
| 14 | 4 | época |
| 18 | 2 | bateria em mV |
| 20 | n | registros |
| 254 | 2 | CRC-16/CCITT-FALSE dos bytes 0 a 253 |

- **Registro:** décimos desde o começo da página (1), ID (1) e os dados da mensagem CCD, sem a soma. O tamanho vem da tabela de IDs do programa.
- Página com CRC errado é pulada: perde-se só ela.

## Troca do programa da placa (0.1.7)

Os pedidos `70` a `73` mudam só a memória da própria placa. Nada deles chega ao carro. Valem por Bluetooth e por USB.

- **Autorização:** um toque no BOOT há menos de 2 minutos. Sem ele, o `70` recebe `9`. Cada toque vale para uma troca.
- **Recusas do `70`:** `13` com a bateria a 13,2 V ou mais (motor ligado), `6` abaixo de 9 V, `5` com OBD aberto ou pedido em andamento, `7` se o tamanho não servir.
- **Durante a troca:** a CCD é desligada, e outros pedidos, menos STATUS, recebem `5`. Sem dados por 30 s, a placa desiste e apaga o que recebeu.
- **Blocos em ordem.** Um bloco repetido é aceito, porque a resposta anterior pode ter se perdido. Fora de ordem recebe `7` e a posição certa.
- **Conferência:** o primeiro bloco precisa ser de um programa para ESP32-S3 chamado `leitor-xj`. No fim, a placa confere a soma SHA-256 do arquivo inteiro.
- **Volta sozinha:** o programa anterior continua guardado. O novo só fica se alguém mandar HELLO em até 5 minutos; senão, ou se ele travar, a placa volta ao anterior.
- A soma prova que o arquivo chegou inteiro, e não quem o fez. Quem protege é o pareamento com senha e o toque no BOOT.
