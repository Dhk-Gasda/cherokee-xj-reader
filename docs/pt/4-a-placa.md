# A placa

**É um projeto experimental que ninguém montou ainda. Pode fabricar e testar, por sua conta e risco.** [Leia isto antes](../../placa-0.2/READ-BEFORE-BUILDING.md#leia-antes-de-montar-a-placa-02): ela não passou por revisão de um técnico, e um defeito pode danificar o carro. Uma versão menor, a 0.3, está desenhada e [em revisão](#placa-03-em-revisão).

![Desenho 3D da placa 0.2 com as peças](../../placa-0.2/placa-3d.png)

*Desenho 3D feito no KiCad, não é foto. D1 e F1 aparecem vazios porque essas peças não têm modelo 3D. O formato do conector USB é aproximado. Há também um [desenho plano da placa](../../placa-0.2/imagem-da-placa.png).*

## Por que uma placa própria

Um leitor comum lê o OBD2 padrão. A placa também ouve a rede CCD, de onde devem vir óleo e tanque, e lê falhas pela linha SCI. Ela ainda guarda viagens sozinha, sem o celular.

## Resumo

| Item | Valor |
|---|---|
| Processador | ESP32-S3, com Bluetooth LE e USB-C |
| Tamanho da 0.2 | 120 × 86 mm, 4 camadas, 235 peças |
| Ligação com o carro | Cabo para a tomada OBD2 |
| Consumo dormindo | Cerca de 1 mA, pela conta |

## Placa 0.3, em revisão

![Desenho 3D dos dois lados da placa 0.3](../../placa-0.3/imagens/placa-0.3-3d.png)

*Desenho 3D feito no KiCad, não é foto. Faltam a tomada OBD2 e as peças D1 e F1, que não têm modelo 3D.*

Ela é menor (45 × 65 mm por enquanto, 6 camadas, peças dos dois lados) e encaixa direto na tomada. Também corrige, na simulação, os defeitos conhecidos da 0.2. **Ainda não é para fabricar:** o tamanho depende das medidas em volta da tomada. [Leia isto antes](../../placa-0.3/READ-FIRST.md#leia-antes-placa-03).

## O cuidado principal: 12 V e 20 V

A placa tem peças que geram as tensões usadas para gravar módulos da Chrysler. É para uma função futura. No carro, uma tensão dessas na hora errada pode queimar o módulo do motor.

Por isso há travas: uma chave física, um sinal que o programa precisa manter vivo e um corte de energia. **As travas foram só calculadas e simuladas.** O programa atual não tem nenhum comando que ligue essas tensões. A gravação não faz parte deste teste público. As regras para quando ela existir estão no [roteiro](../../placa-0.2/roteiro-revisao-e-bancada.md#antes-de-gravar-no-módulo-do-motor).

## Para revisar

- [Roteiro para o revisor](../../placa-0.2/roteiro-revisao-e-bancada.md): decisões, valores esperados, dúvidas e testes de bancada.
- [Esquema em PDF](../../placa-0.2/esquema.pdf) e projeto do KiCad em `placa-0.2/projeto-kicad`.
- [Roteiro da placa 0.3](../../placa-0.3/roteiro-revisao-e-bancada-0.3.md): o que mudou, o que revisar e testes de bancada.
- [O que mudamos em relação ao Chrysler Scanner V2.40](tecnico/analise-do-esquema-v2.40.md).

As dúvidas em que mais queremos ajuda:

1. A trava das tensões de gravação resiste a um programa travado?
2. O receptor da CCD está com o filtro e o limiar certos?
3. O protetor de entrada aguenta o pico do alternador de uma XJ?
4. A placa solta algum pulso na rede do carro ao ligar?
