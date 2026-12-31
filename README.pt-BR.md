# Leitor para Jeep Cherokee XJ 98

Um jeito gratuito e aberto de ver, no celular ou no computador, o que a sua Cherokee sabe sobre ela mesma: temperatura, bateria, códigos de falha, viagens e consumo.

Sou o Maycon, dono de uma XJ 1998 4.0 em Blumenau, SC. Fiz este projeto com a ajuda de inteligência artificial (Claude, da Anthropic). Não vendo nada. Quero que outros donos testem, critiquem e melhorem.

*[English version](README.md)*

> **Atenção: nada aqui rodou ainda em um carro de verdade.** As versões anteriores do app (1.7.0) e do programa para Windows (0.2.0) já abriram em um celular e em um computador. As atuais só foram testadas em simulação. A leitura de dados só foi testada com uma Cherokee simulada. Não troque os ponteiros do painel pelo app.
>
> **Por que ainda não testei na minha XJ:** ela está na oficina, passando por uma etapa de restauração. Enquanto ela não volta, os testes de outros donos ajudam ainda mais.
>
> **A placa nunca foi montada nem testada.** Pode fabricar e testar, por sua conta e risco: ela tem circuitos de 12 V e 20 V que podem queimar o módulo do motor se algo estiver errado. [Leia antes de montar](placa-0.2/READ-BEFORE-BUILDING.md#leia-antes-de-montar-a-placa-02).

## Por onde começar

| Você é... | Leia |
|---|---|
| Dono de XJ e quer entender a ideia | [Entenda o projeto](docs/pt/1-entenda-o-projeto.md) |
| Dono de XJ e quer testar o app | [Como testar o app](docs/pt/2-como-testar-o-app.md) |
| Curioso, sem carro nem leitor por perto | [Programa para Windows](docs/pt/3-programa-para-windows.md), que tem um carro simulado |
| Alguém que entende de eletrônica | [A placa](docs/pt/4-a-placa.md) |
| Programador | [Como ajudar](docs/pt/5-como-ajudar.md) |
| Alguém com a XJ dando defeito | [Falhas comuns da XJ](docs/pt/falhas-e-obd.md) |

**Testou? [Conte como foi](https://github.com/Dhk-Gasda/cherokee-xj-reader/issues/new/choose)**, mesmo que não tenha funcionado.

## Como é

### App

![Três telas do app: painel, check-up com possíveis falhas e análise de viagem](docs/imagens/telas-do-app-simuladas.png)

*Telas reais do app 1.8.0, com dados simulados: painel, check-up e análise de viagem. Nenhum carro foi lido. Esta simulação usa a nossa placa; um leitor comum mostra menos, sem pressão do óleo nem nível do tanque. O "(?)" marca leituras ainda não confirmadas no carro.*

### Programa para Windows

![Programa para Windows mostrando rotação, velocidade, temperatura e bateria](docs/imagens/programa-windows-simulado.png)

*Tela real do programa, ligado na placa simulada. Os números são inventados.*

### Placa

![Desenho 3D da placa 0.2 com as peças](placa-0.2/placa-3d.png)

*Isto é um desenho 3D da versão 0.2 feito no KiCad, não uma foto. A placa nunca foi montada. Os dois espaços vazios, D1 e F1, são de peças sem modelo 3D. O formato do conector USB é aproximado.*

A versão 0.3 é menor e encaixa direto na tomada. Ela está **aberta para revisão e ainda não é para fabricar**: [veja a placa 0.3](placa-0.3/READ-FIRST.md#leia-antes-placa-03).

## Como tudo se liga

![Desenho: o carro se liga ao app por um leitor comum, ou ao app e ao programa para Windows pela nossa placa](docs/imagens/como-se-liga.png)

## As quatro partes

| Parte | O que é | Versão | Situação |
|---|---|---|---|
| App Android | Mostra os dados, avisa se esquentar, lê falhas, guarda viagens e compara antes e depois de um conserto | 1.9.0 | Pode testar com um leitor OBD2 comum |
| Placa | Leitor próprio, que ouve também a rede interna da Cherokee | 0.2 | Projeto experimental, nunca montado. **Procuramos quem monte**, [por conta e risco](placa-0.2/READ-BEFORE-BUILDING.md#leia-antes-de-montar-a-placa-02) |
| Próxima placa | Menor, com 45 × 65 mm por enquanto, sem cabo | 0.3 | Projeto em revisão. **Ainda não é para fabricar**: [por quê](placa-0.3/READ-FIRST.md#leia-antes-placa-03) |
| Programa da placa | O que roda dentro da placa | 0.1.7 | Depende da placa |
| Programa para Windows | Lê a placa pela USB e pode ser ligado ao Claude | 0.4.0 | Dá para conhecer com a placa simulada |

O app e a placa, com os programas atuais, **só leem**. Eles não apagam códigos e não gravam nada no carro.

O app e o programa para Windows têm português e inglês. Os dois têm sistema métrico e imperial.

## Pastas

- `instalar`: o app e o programa para Windows prontos para usar.
- `docs/pt` e `docs/en`: explicações em linguagem simples, em português e em inglês. As subpastas `tecnico` e `technical` são para quem quer os detalhes.
- `placa-0.2`: esquema, projeto do KiCad e arquivos da placa.
- `placa-0.3`: a próxima placa, em revisão, e o programa de teste de bancada.
- `codigo`: o código dos três programas e os robôs que procuram erros neles.
- `referencias`: o material do Chrysler Scanner, projeto aberto que serviu de base.

## Agradecimentos

Este projeto se apoia no trabalho de quem compartilhou o seu:

- **Muhammad Zulali**, que usou IA para ler uma **Cherokee XJ 1994 4.0** e publicou o [xj-scanner](https://github.com/MZULALI/xj-scanner) e [o vídeo sobre isso](https://www.youtube.com/watch?v=WPj3aQ-xxpI). O nosso roteiro para analisar viagens com o Claude é adaptado desse projeto.
- **László Dániel**, autor do [Chrysler Scanner](https://github.com/laszlodaniel/ChryslerScanner), a referência da nossa placa e de boa parte do que se sabe sobre as redes da Chrysler.
- **Shreyam**, autor do [Agentic Car](https://github.com/Shreyamkmr/AgenticCar), a base do nosso app Android.
- **Stream Lab - Tech**, do [vídeo sobre uma XJ 1998](https://www.youtube.com/watch?v=PIX5y6LZQ6w) que inspirou este projeto.

## Avisos

- Tudo aqui é experimental e fornecido como está, sem garantia. Você usa e monta por sua conta e risco. Até onde a lei permitir, o autor não responde por danos a carros, equipamentos ou pessoas.
- Não mexa no app dirigindo.
- Este projeto não é da Jeep nem da Stellantis e não tem ligação com elas. Os nomes só dizem em que carro ele serve.
- Pode copiar, mudar e distribuir, seguindo a licença de cada parte. Veja [Licenças e créditos](LICENCAS-E-CREDITOS.md).
