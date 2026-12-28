# O que mudamos em relação ao esquema V2.40

Análise do esquema do Chrysler Scanner V2.40, de László Dániel, feita em 27/12/2026. É conta e leitura de folha de dados: nenhuma placa foi montada nem medida. A base é sólida, e não achamos ligação trocada. Os pontos abaixo guiaram a placa 0.2, que usa ESP32-S3 e programa próprio.

| Ponto | Por que importa | Correção proposta |
|---|---|---|
| Protetor SMBJ30CA na entrada de 12 V | Pode deixar passar até 48,4 V, e o conversor aguenta 45 V | Protetor de tensão menor |
| Entrada sem fusível | Um curto só é cortado pelo fusível do carro | Fusível na placa |
| Linhas SCI sem protetor | São as linhas do módulo do motor | Protetores de 24 V ou mais |
| Receptor da CCD sem filtro nem histerese | Em repouso há cerca de 11,5 mV entre os fios, e ruído vira dado falso | Filtro perto de 2 µs, comparador mais preciso e histerese |
| Transistores 2N7002DW com 3,3 V | A folha só garante o desempenho a partir de 5 V | Transistor garantido em 2,5 V |
| Energia volta do USB para o trilho de 12 V | O conversor de 20 V pode ligar sem ninguém pedir | Bloquear a volta |
| Capacitores da SCI sem tensão indicada | Podem receber 20 V | Especificar 50 V |
| Chip ESP32-PICO-V3-02 | Não recomendado para projeto novo | ESP32-S3 |

O que foi feito na 0.2 está em [roteiro de revisão](../../../placa-0.2/roteiro-revisao-e-bancada.md). Se o autor original ou outro engenheiro discordar de algum ponto, queremos corrigir.
