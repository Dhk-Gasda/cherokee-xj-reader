# The board

**It is an experimental design that nobody has built yet. You are welcome to build it and test it, at your own risk.** [Read this first](../../placa-0.2/READ-BEFORE-BUILDING.md): it has not been reviewed by an engineer, and a fault can damage the vehicle. A smaller version, 0.3, is designed and [under review](#board-03-under-review).

![Computer drawing of board 0.2 with its parts](../../placa-0.2/placa-3d.png)

*3D drawing made in KiCad, not a photo. D1 and F1 appear empty because those parts have no 3D model. The shape of the USB connector is approximate. There is also a [flat drawing of the board](../../placa-0.2/imagem-da-placa.png).*

## Why our own board

A common adapter reads standard OBD2. The board also listens to the CCD network, where oil pressure and fuel level should come from, and reads faults over the SCI line. It also saves trips by itself, without the phone.

## Summary

| Item | Value |
|---|---|
| Processor | ESP32-S3, with Bluetooth LE and USB-C |
| Size of 0.2 | 120 × 86 mm, 4 layers, 235 parts |
| Connection to the vehicle | Cable to the OBD2 port |
| Current while asleep | About 1 mA, by calculation |

## Board 0.3, under review

![Computer drawing of both sides of board 0.3](../../placa-0.3/imagens/placa-0.3-3d.png)

*3D drawing made in KiCad, not a photo. The OBD2 plug and the parts D1 and F1 are missing because they have no 3D model.*

It is smaller (45 × 65 mm for now, 6 layers, parts on both sides) and plugs straight into the port. It also fixes, in simulation, the known faults of 0.2. **Do not manufacture it yet:** its size still depends on measurements around the port. [Read this first](../../placa-0.3/READ-FIRST.md).

## The main caution: 12 V and 20 V

The board has parts that generate the voltages used to program Chrysler modules. They are for a future feature. On the vehicle, one of these voltages at the wrong time can burn the engine module.

That is why there are interlocks: a physical switch, a signal the firmware must keep alive and a power cutoff. **The interlocks have only been calculated and simulated.** The current firmware has no command that turns these voltages on. Programming is not part of this public test. The rules for when it exists are in the [reviewer's guide](technical/board-review-guide.md#before-programming-the-engine-module).

## For reviewers

- [Reviewer's guide](technical/board-review-guide.md): decisions, expected values, open points and bench tests.
- [Schematic in PDF](../../placa-0.2/esquema.pdf) and the KiCad project in `placa-0.2/projeto-kicad`. Notes inside these files are in Portuguese.
- [Reviewer's guide of board 0.3](technical/board-0.3-review-guide.md): what changed, what to review and bench tests.
- [What we changed from Chrysler Scanner V2.40](technical/v2.40-schematic-analysis.md).

The questions where we most want help:

1. Does the interlock on the programming voltages withstand a firmware crash?
2. Are the filter and threshold of the CCD receiver right?
3. Can the input protector handle the alternator surge of an XJ?
4. Does the board send any pulse to the vehicle network at power-up?
