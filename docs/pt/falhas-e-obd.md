# Falhas comuns da XJ 98 e como ver pelo OBD

Serve com qualquer leitor OBD2, não só com este projeto.

Pesquisa na internet para a XJ 1998 4.0, feita em 27/12/2026. O leitor aponta suspeitas. Troque a peça só depois do teste indicado.

"Direto" quer dizer que o dado mostra o problema. "Pista" quer dizer que outras causas dão o mesmo sinal.

| Falha | O que aparece no leitor | Tipo | Como confirmar |
|---|---|---|---|
| Superaquecimento | Água em 110 °C ou mais por mais de 1 minuto; 115 °C, parar | Direto | Nível com motor frio, vazamentos, tampa, correia |
| Ventoinha ou embreagem da hélice | Água sobe parado e baixa ao andar | Pista | Ver se a ventoinha liga perto de 106 °C e com o ar ligado; fusíveis |
| Radiador entupido ou nível baixo | Água sobe em subida ou estrada | Pista | Fluxo do radiador e teste de pressão |
| Termostática presa aberta | Água abaixo de 88 °C depois de 15 minutos; P0125 ou P1281 | Pista | Trocar a válvula |
| Sensor de temperatura | P0117 ou P0118; valor impossível | Direto no circuito | Com motor frio, água e ar devem marcar quase igual |
| Sensor de rotação (CKP) | P0320 ou P1391; rotação zero andando ou na partida | Direto, quando aparece | O normal na partida é 100 a 500 rpm. Pode falhar quente sem gravar código |
| Sensor de fase | P0340 ou P1391 | Direto no circuito | Conector e chicote antes da peça |
| Vela, cabo, tampa, rotor ou bobina | P0300 a P0306; P0351 | Pista | Trocar vela e cabo de cilindro e ver se o código acompanha |
| Bico injetor | P0201 a P0206 | Direto no circuito | Bico entupido não gera código próprio |
| Entrada falsa de ar | Correção alta na marcha lenta, que some a 2.500 rpm; P0171 ou P1294 | Pista | Mangueiras e coletor de admissão |
| Bomba, filtro ou pressão de combustível | Correção sobe com carga; P0171 | Pista | Manômetro: 49,2 psi, mais ou menos 5 |
| Coletor de escape trincado | Correção alta com ruído no motor frio | Pista | Fuligem e chiado |
| Sonda lambda | P0131 a P0135; tensão parada | Pista | Fusível do aquecedor e fiação |
| Catalisador | P0420 | Pista | Resolver antes falha de ignição e vazamento de escape |
| Sensor de borboleta (TPS) | P0121 a P0123; valor que pula | Direto no circuito | Tensão de 0,26 a 0,95 V solto e cerca de 4,5 V a fundo |
| Marcha lenta (IAC) | P0505 ou P1294; rotação oscila | Pista | Limpar corpo de borboleta e atuador |
| Pressão do coletor (MAP) | P0107, P0108, P1296 ou P1297 | Pista | Chave ligada e motor parado: deve marcar a pressão do ar local |
| Alternador ou bateria | Abaixo de 13 V ou acima de 15,2 V com motor ligado; P0622, P1594 ou P1682 | Direto no sintoma | Multímetro na bateria, correia, cabos e terras |
| Sensor de velocidade | P0500; velocidade zero andando | Direto | Conector e sensor na caixa de transferência |
| Câmbio automático | P0700 | Pista | O código do câmbio exige outro scanner. Conferir antes o TPS |

**O OBD não mostra** vazamentos, pressão do óleo, compressão, suspensão, freios e quase toda a parte elétrica do painel.

## Gasolina brasileira

A gasolina com etanol pede mais combustível para a mesma quantidade de ar. A correção pode ficar 10% a 15% positiva sem defeito, pela nossa conta. Grave o valor com o carro bom e suspeite quando subir 10 pontos acima dele.

## Roteiro de medição

1. Leia e anote os códigos gravados, os pendentes e os dados congelados. Não apague.
2. Motor frio, chave ligada: água e ar quase iguais.
3. Na partida, a rotação deve aparecer já com o motor girando.
4. Grave o aquecimento até a água estabilizar.
5. Motor quente: 2 minutos parado e 1 minuto a 2.500 rpm. Compare as correções.
6. Faça uma volta de 20 minutos, com trânsito e subida, gravando tudo.
7. Repita a cada mês e depois de cada conserto.

## Fontes

Manual de serviço: [termostática e ventoinha](https://www.jcherokee.com/description_and_operation-901.html), [autotestes](https://www.jcherokee.com/monitored_systems-2200.html), [pressão de combustível](https://www.jcherokee.com/diagnosis_and_testing-1584.html). Códigos: [lista do Cherokee Forum](https://cherokeeforum.com/f2/diagnostic-code-list-78108) e [lista de Wrangler e Grand Cherokee](https://www.oocities.org/dtmcbride/home_garden/auto/obd_dtc_jeep.html). Casos: [XJ 98 que morre quente sem código](https://www.cherokeeforum.com/f2/when-warm-4-0l-engine-stumbles-then-dies-then-wont-start-251036/), [TPS da XJ 98](https://www.cherokeeforum.com/f2/98-xj-multiple-issues-230162/), [câmbio e TPS](https://naxja.org/threads/98-xj-tps-p0122-and-p0700.1169272/post-246793105).

Os limites de 110 °C, 88 °C e as faixas de tensão são escolhas do projeto, não de fábrica. Relatos em fórum são opinião de donos.
