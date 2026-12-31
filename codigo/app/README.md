# Cherokee XJ

Aplicativo Android para a Jeep Cherokee XJ 1998 4.0. Lê o carro por um leitor OBD2 Bluetooth e avisa, grava e explica.
É uma versão adaptada do [Agentic Car](https://github.com/Shreyamkmr/AgenticCar), de Shreyam (licença MIT).

> **Ainda não foi testado em um carro.** Todos os testes usaram uma Cherokee simulada. Não se sabe quais dados a XJ 98
> responde de verdade. O app não substitui os ponteiros do painel.

## O que faz

- **Carro:** conecta ao leitor, mostra os números principais e toca o alarme de superaquecimento e de bateria.
- **Painel:** mostradores para usar com o celular no suporte.
- **Check-up:** lê os códigos de falha, os dados congelados da falha, os autotestes do OBD-II e o comportamento do motor na viagem, e
  diz o que pode estar errado e o que conferir primeiro.
- **Diário:** manutenção por quilometragem e data, abastecimentos, consumo e custo por viagem.
- **Meu carro:** diz ao app o ano, o motor (original, turbo ou outra modificação) e quem o comanda (módulo original ou FuelTech). Cada viagem
  guarda como o motor estava, e o check-up compara o motor mudado com a viagem marcada do motor original.
- **Análise:** repete uma viagem gravada, com gráficos e mapa.

O app só lê. Não apaga códigos nem envia comandos de ajuste ao carro.

## Leitor

Precisa ser **Bluetooth clássico** (perfil serial, SPP), compatível com ELM327 e com o protocolo **ISO 9141-2**.
Leitores comuns só com Bluetooth LE ou Wi-Fi não funcionam.

A partir da 1.2.0, o app também tem a leitura da **placa própria** (`XJ-Leitor`), por Bluetooth LE. Ela junta o OBD2 comum com a
rede CCD do carro, que traz óleo e tanque e pode trazer hodômetro, marcha lenta pedida e piloto automático. **A placa ainda não existe:** só a placa simulada foi usada nos testes, e a parte do Bluetooth LE nunca
rodou com um aparelho de verdade. As contas da rede CCD precisam ser confirmadas na XJ, por isso óleo e tanque aparecem com "(?)" e
não geram alarme.

- Se a placa ou a rede do carro ficarem em silêncio, a temperatura sai da tela em vez de ficar parada no último valor.
- Do carro, o app só pede leituras à placa. Não há comando de transmitir na rede CCD nem de gravar.
- Um toque no botão BOOT da placa libera o pareamento de um celular novo por 2 minutos, com a luz azul piscando. Dormindo, ela não aparece no Bluetooth: ligue a
  ignição ou toque no BOOT.
- A chave GRAVAR é física e fica na placa. O app só mostra a posição dela, e só a partir do programa 0.1.2 da placa.
- **Registro da rede do carro** (aparece com o Modo de teste ligado): guarda em CSV todas as mensagens que a placa ouve, inclusive as desconhecidas e as de soma
  errada. Serve para confirmar, na XJ, as contas marcadas "a confirmar". Vale a partir da conexão seguinte.
- **Linha própria da Chrysler (SCI), a partir da 1.5.0:** ao ligar e a cada 10 minutos, o app pergunta ao módulo do motor as falhas guardadas e uns
  20 valores, só com leituras. O check-up mostra as falhas que os códigos comuns não contaram, inclusive as do câmbio AW4 que o módulo do motor
  anota. A lista de significados é a do módulo SBEC3 de outros Chrysler, e o da XJ 98 deve ser outro (JTEC). Por isso cada falha aparece como pista, e os
  valores só aparecem quando a água e a tensão lidas por ali batem com a leitura comum. O módulo do câmbio em si ainda não é lido.
- **Viagens sem o celular, a partir da 1.6.0 (placa com programa 0.1.5):** a placa grava sozinha quando o app não está conectado, e o app traz essas viagens na
  conexão seguinte, mesmo com o carro parado. Elas não têm códigos de falha, ajuste de combustível nem GPS. Se a placa ficou sem energia antes, a data aparece como incerta.
- **Na 1.6.1:** o check-up passou a mostrar a pressão do óleo ouvida pela placa, que antes ficava de fora, e explica por que as viagens gravadas pela placa não têm códigos.
- **Idiomas, a partir da 1.7.0:** português e inglês, no quadro "Idioma · Language" da aba Carro. Sem escolha, segue o celular: português se ele estiver em
  português, inglês nos outros casos. A troca vale na hora para telas, avisos, planilhas e para o que o Claude lê. O que você digitou não é traduzido. Para somar um idioma: uma tabela como `text/English.kt`, uma entrada em `Language` e uma pasta `values-xx`. Os testes acusam texto sem tradução.
- **Unidades, a partir da 1.8.0:** métrico ou imperial (milhas, °F, psi e galões americanos), no quadro "Unidades" da aba Carro. Sem escolha, segue o
  país do celular. Tudo continua gravado em métrico: a troca só muda o que aparece, inclusive nas planilhas e no check-up. A moeda e a mistura da gasolina usada
  na estimativa de consumo (12,8 no Brasil, 14,1 nos outros países) também seguem o país do celular. A troca de moeda não converte preços já anotados. A pressão do óleo aparece em psi nos dois sistemas.
- **Atualizar a placa pelo celular, a partir da 1.8.0 (placa com programa 0.1.7):** o app traz o programa da placa e o envia por Bluetooth, com o motor
  desligado, depois de um toque no botão BOOT. Se o novo não funcionar, a placa volta sozinha ao anterior. Só rodou em simulação.
- **Na 1.8.1:** uma resposta estragada do leitor não vira mais tensão de bateria absurda (como 97 V) nem aviso falso de carga alta no check-up.
- **Na 1.8.2:** as viagens, que guardam os lugares por onde o carro passou, não vão mais para o backup do Android na nuvem. O diário de manutenção e os ajustes continuam indo, o diário numa cópia só dele. Na passagem direta de um celular para outro vai tudo no Android 9 ou mais novo, quando a ferramenta usada segue as regras do Android; no Android 8 as viagens não passam. A planilha da viagem não traz mais uma coluna de números sem significado.
- **Na 1.9.0:** o check-up compara duas viagens, antes e depois de um conserto. A conta é por faixa de 250 rpm e só com o pé embaixo e o motor quente, porque a média da viagem inteira esconde defeito que só aparece com carga. Mostra o que sumiu, o que melhorou ou piorou, o próximo suspeito, um teste barato antes de trocar peça e o que ainda falta. O Claude recebe a mesma comparação (`get_comparison`). Duas simulações novas, "fraca com o pé embaixo" e "depois do conserto", mostram como fica. Os testes baratos são prática comum de oficina; nenhum foi feito ainda nesta XJ.
- Para ver sem a placa: na aba Carro, ligue "Modo de teste" e escolha "Placa própria simulada".

## Limites conhecidos

- Os níveis do alarme (110 e 115 °C; 13,0 e 15,2 V) são escolhas do projeto e podem ser mudados no app.
  Pelo manual, a ventoinha pode ligar só em 106 °C.
- A gasolina brasileira, com até 32 % de etanol, muda o ajuste de combustível. Marque uma viagem com o carro bom como normal.
- O consumo é estimado até haver dois tanques cheios anotados.
- Com turbo, o alarme de água passa a 108 e 112 °C, também por escolha do projeto. O sensor de pressão original para perto de 1 bar, e a
  sonda original só diz rico ou pobre: pressão do turbo, mistura exata e batida de pino precisam de instrumento próprio.
- O leitor só fala com o módulo original. Se a FuelTech ficar no lugar dele, os dados e os alarmes podem sumir. O app ainda não lê a FuelTech.
- Os limites do check-up são da 4.0 de 1998.
- Com leitor comum, pressão do óleo e nível do tanque não aparecem.
- Se a ligação com o leitor cair com o motor ligado, o app avisa, mesmo parado. Se o carro só calar com ele parado, o app entende que a chave foi
  desligada e não toca, a menos que o GPS mostre o carro andando por 1 minuto.
- A faixa no alto de todas as telas diz "Vigiando" ou "Sem vigilância". Confira antes de sair com o carro.
- Com a chave desligada, as tentativas de ligar ao carro vão se espaçando até uma por minuto, para poupar a bateria. Com a tela apagada, o
  celular pode demorar mais que isso.
- O app segura o celular acordado só enquanto lê o carro, com alarme ativo ou com o carro andando. O efeito no Galaxy S23 ainda não foi medido.
- Quem errar o código da Wi-Fi 10 vezes em 1 minuto espera 1 minuto. Os códigos não vão para a cópia de segurança: num celular novo, ligue o
  Claude de novo.
- Os intervalos de manutenção vêm em branco: use os do manual de serviço.

## Compilar

JDK 21 e Android SDK 37:

```
./gradlew testDebugUnitTest assembleRelease
```

O túnel para o Claude (`libcloudflared.so`) é compilado por `tools/cloudflared` e fica em `app/src/main/jniLibs/arm64-v8a/`.
Para assinar com a chave do app, crie `keystore.properties` com `storeFile`, `storePassword` e `keyAlias`. Uma atualização só
instala por cima se usar a mesma chave.

## Onde completar

- Códigos de falha: `app/src/main/java/com/example/agenticcar/checkup/DtcTable.kt`
- Sinais de falha nos dados: `checkup/Checkup.kt`
- Perfis de motor: `data/VehicleSettings.kt`
- Carro simulado: `service/SimulatedCherokeeLink.kt`
- Linha própria da Chrysler: `protocol/sci/`
- Placa própria: `protocol/board/` (quadros), `protocol/ccd/` (contas da rede) e `service/board/` (ligação e placa simulada)

Licença: [MIT](LICENSE). Componentes de terceiros: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
