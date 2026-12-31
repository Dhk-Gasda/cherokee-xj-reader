# Licenças e créditos

*[English version](LICENSES-AND-CREDITS.md)*

Projeto de **Maycon**, feito com ajuda de inteligência artificial (Claude, da Anthropic).

Todas as partes podem ser copiadas, mudadas e distribuídas, de graça ou não. Em troca:

- **GPLv3:** quem distribuir uma versão, mudada ou não, precisa manter o crédito e entregar os arquivos ou o código sob a mesma licença.
- **MIT:** basta manter o aviso do autor.

As licenças foram conferidas nas páginas de origem em 28/12/2026. Isto é um resumo, não um parecer jurídico.

## Agradecimentos

Este projeto se apoia no trabalho de quem compartilhou o seu:

- **Muhammad Zulali**, que usou IA para ler uma **Cherokee XJ 1994 4.0** e publicou o [xj-scanner](https://github.com/MZULALI/xj-scanner) e [o vídeo sobre isso](https://www.youtube.com/watch?v=WPj3aQ-xxpI). O nosso roteiro para analisar viagens com o Claude é adaptado desse projeto.
- **László Dániel**, autor do [Chrysler Scanner](https://github.com/laszlodaniel/ChryslerScanner), a referência da nossa placa e de boa parte do que se sabe sobre as redes da Chrysler.
- **Shreyam**, autor do [Agentic Car](https://github.com/Shreyamkmr/AgenticCar), a base do nosso app Android.
- **Stream Lab - Tech**, do [vídeo sobre uma XJ 1998](https://www.youtube.com/watch?v=PIX5y6LZQ6w) que inspirou este projeto.

## O que está neste pacote

| Parte | Licença | Origem e condição |
|---|---|---|
| `placa-0.2` | GPLv3 | Desenho novo, que usou como referência o esquema do Chrysler Scanner V2.40, de László Dániel |
| `placa-0.3` | GPLv3 | Evolução da 0.2, com a mesma referência. O arquivo pronto do teste de bancada inclui o ESP-IDF, da Espressif, de licença Apache 2.0 |
| `codigo/programa-da-placa` | GPLv3 | Código próprio. Os arquivos prontos incluem o ESP-IDF, da Espressif, de licença Apache 2.0 |
| `codigo/robos-de-teste` | GPLv3 | Robôs próprios, que testam o programa da placa e o circuito |
| `codigo/app` e o instalador do app | MIT | Versão modificada do [Agentic Car](https://github.com/Shreyamkmr/AgenticCar), de Shreyam. Manter `LICENSE` e `THIRD_PARTY_NOTICES.md`. O instalador também leva o programa da placa, em arquivo separado, sob GPLv3 |
| `codigo/computador` e o programa para Windows | MIT | Usa a base do app. As bibliotecas e o Java têm licenças próprias, listadas em [FONTES.txt](codigo/computador/FONTES.txt). O código do Java está em [adoptium.net](https://adoptium.net/) |
| `docs/pt/tecnico/roteiro-com-claude.md` e a versão em inglês | GPLv3 | Adaptado das instruções do [xj-scanner](https://github.com/MZULALI/xj-scanner), de Muhammad Zulali |
| Demais textos | GPLv3 | Textos próprios, com as fontes citadas |
| `referencias/chrysler-scanner` | GPLv3 | Cópias sem mudança do [Chrysler Scanner](https://github.com/laszlodaniel/ChryslerScanner), de László Dániel |

## Chrysler Scanner: o que é aberto

- **V1.44: aberta.** Esquema, lista de peças e código do programa estão no repositório, sob GPLv3. O código do programa declara "versão 3 ou posterior".
- **Desenho de fabricação da V1.44:** o autor publicou os Gerbers em 01/09/2020 e os retirou em 13/06/2021, sem dizer o motivo. Eles continuam no [histórico do repositório](https://github.com/laszlodaniel/ChryslerScanner/tree/8c0101fd631d245c8af237dc69ea631d8f6de7a0/PCB/V144). Por respeito à retirada, este pacote não os republica: traz só este link.
- **V1.40 no PCBWay:** os [Gerbers de lá](https://www.pcbway.com/project/shareproject/Chrysler_CCD_SCI_Scanner_V1_40.html) usam outra licença, CC BY-NC 4.0, que proíbe uso comercial. Não estão neste pacote.
- **V2.40:** o esquema é público, sob GPLv3. O desenho de fabricação não foi publicado, e o último código aberto do programa da V2 é de 2023. Os arquivos prontos mais novos não estão aqui, porque o código deles não foi publicado junto.

## O que só é citado com link

| Projeto | Licença | Uso |
|---|---|---|
| [CCDBusTransceiver](https://github.com/laszlodaniel/CCDBusTransceiver) e [CCDLibrary](https://github.com/laszlodaniel/CCDLibrary) | GPLv3 | Tensões e funcionamento da rede CCD |
| [tj-cluster](https://github.com/sgmiller/tj-cluster) | MIT | Comparação das mensagens |
| [sigrok-ccd-pd](https://github.com/majekw/sigrok-ccd-pd) | GPLv2 | Leitura da CCD em analisador lógico |
| [CAN-CCD_bus](https://github.com/xerootg/CAN-CCD_bus) | Nenhuma encontrada no repositório | Comparação das mensagens |
| [Bord](https://github.com/smiromania/obd) e [obd2-mcp](https://github.com/shoka-jp/obd2-mcp) | MIT | Alternativas com leitor comum |
| [Vídeo do Stream Lab - Tech](https://www.youtube.com/watch?v=PIX5y6LZQ6w) | Direitos do autor | Inspiração do projeto. Nenhuma imagem ou trecho foi copiado |
| Manual de serviço e norma ISO 9141-2 | Direitos dos titulares | Só citados. Não os inclua em cópias deste pacote |

O banco de dados do aparelho de diagnóstico da Chrysler (DRB III) não foi usado nem incluído.
