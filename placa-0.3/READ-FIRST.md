# Read first: board 0.3

*[Em português, mais abaixo](#leia-antes-placa-03)*

> **Do not manufacture this version yet.** Its outline, 45 × 65 mm, is an estimate. It depends on measurements around the vehicle's OBD2 port, which have not been taken. That is why the manufacturing files are not here.
>
> It was only checked on a computer. **Nothing was built, assembled or measured.** It has 12 V and 20 V circuits that can burn an engine module. It is provided as is, with no warranty, under the [GPLv3](LICENCA-GPLv3.txt).

If you want to build a board today, see [version 0.2](../placa-0.2/READ-BEFORE-BUILDING.md), at your own risk.

## How you can help now

- **Review the design.** Start with the [reviewer's guide](../docs/en/technical/board-0.3-review-guide.md).
- **Measure your XJ.** How much free space is there around the OBD2 port: to the left, to the right, above, below and in front? Tell us the year and the measurements.

Send both [here](https://github.com/Dhk-Gasda/cherokee-xj-reader/issues/new/choose).

## What changed from 0.2

- It plugs straight into the port, with no cable.
- Programming voltage no longer reaches the other SCI pins, in simulation.
- It no longer sends a pulse on the CCD network at power-up, in simulation.
- It measures the battery voltage by two paths, with a reference.

## What is in this folder

| Item | What it is |
|---|---|
| `esquema-0.3.pdf` | Complete schematic, with notes in Portuguese |
| `kicad` | Project for KiCad 7 |
| `imagens` | Both sides of the board |
| `montagem` | Parts list and assembly drawings |
| `programa-de-teste-0.1` | Bench test program. **Never use it on a vehicle** |
| `simulacoes` and `fonte` | Simulations, and the scripts that generate the board |
| `relatorio-DRC.txt` and `relatorio-regras.txt` | Results of the automatic checks, with no errors |

---

# Leia antes: placa 0.3

> **Ainda não fabrique esta versão.** O contorno, de 45 × 65 mm, é uma estimativa. Ele depende das medidas em volta da tomada OBD2 do carro, que ainda não foram tiradas. Por isso os arquivos de fabricação não estão aqui.
>
> Ela só foi conferida no computador. **Nada foi fabricado, montado ou medido.** Ela tem circuitos de 12 V e 20 V que podem queimar um módulo do motor. É fornecida como está, sem garantia, sob a [GPLv3](LICENCA-GPLv3.txt).

Se você quer montar uma placa hoje, veja a [versão 0.2](../placa-0.2/READ-BEFORE-BUILDING.md#leia-antes-de-montar-a-placa-02), por sua conta e risco.

## Como ajudar agora

- **Revise o projeto.** Comece pelo [roteiro do revisor](roteiro-revisao-e-bancada-0.3.md).
- **Meça a sua XJ.** Quanto espaço livre há em volta da tomada OBD2: à esquerda, à direita, acima, abaixo e na frente? Conte o ano e as medidas.

Mande os dois [por aqui](https://github.com/Dhk-Gasda/cherokee-xj-reader/issues/new/choose).

## O que mudou da 0.2

- Encaixa direto na tomada, sem cabo.
- A tensão de gravação não chega mais aos outros pinos SCI, na simulação.
- Não solta mais um pulso na rede CCD ao ligar, na simulação.
- Mede a tensão da bateria por dois caminhos, com uma referência.

## O que há nesta pasta

| Item | O que é |
|---|---|
| `esquema-0.3.pdf` | Esquema completo |
| `kicad` | Projeto para o KiCad 7 |
| `imagens` | Os dois lados da placa |
| `montagem` | Lista de peças e desenhos de montagem |
| `programa-de-teste-0.1` | Programa de teste de bancada. **Nunca use no carro** |
| `simulacoes` e `fonte` | Simulações e os programas que geram a placa |
| `relatorio-DRC.txt` e `relatorio-regras.txt` | Resultado das verificações automáticas, sem erros |
