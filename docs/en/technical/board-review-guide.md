# New reader for the 1998 Jeep Cherokee XJ, board 0.2: reviewer's guide

> **For engineers and technicians.** XJ owners without electronics experience: start with [The board](../4-the-board.md).

**Status: designed on the computer only. No board has been built or measured. Building it is at your own risk: [read this first](../../../placa-0.2/READ-BEFORE-BUILDING.md). Do not connect to a vehicle before the bench tests.**

## What the board does

| Function | OBD2 connector pins |
|---|---|
| Vehicle power (12 V) | 16; ground on 4 and 5 |
| CCD network, read and send | 3 (+) and 11 (-) |
| SCI lines, Chrysler standard | 6, 7, 9, 12, 14 and 15 |
| OBD-II ISO 9141-2 | 7 (K line) and 15 (L line) |
| PCI network (other Chryslers), not populated | 2 |
| 12.85 V and 20.6 V programming voltages | output on 6, 9, 12 or 14 |
| Phone | Bluetooth LE and USB-C |

There are 235 mounted parts, all on the top side, on a 120 × 86 mm, 4-layer board: signals, GND, 3.3 V and signals. The board has a cutout under the ESP32-S3 antenna. The OBD2 cable enters through a 12-way JST XH connector. The PCI network (14 parts) has room on the board but is not populated, because the 1998 XJ does not use it.

## What changed from 0.1 to 0.2

| Review finding | What was done |
|---|---|
| Copper under the antenna on layer 3 | 48 × 6.3 mm board cutout and a copper-free area on all four layers, with its own check |
| Unpowered board loads the CCD network | Diode on the transmitter (D10), termination removed, 100 kΩ inputs and a diode on the SCI lines (D14) |
| K line read only below 0.8 V | Dedicated comparator on pin 7 (U12), with a threshold that follows the battery |
| L line without a resistor to the battery | 500 Ω with its own switch (Q13), separate from the K line |
| Input protector too small | SM5S24CA, placed before the fuse; fuse replaced by a 60 V one |
| Short during programming without a current limit | Electronic switch U6, limited to 0.51 A with latched shutdown |
| Reading the GRAVAR (program) switch came close to triggering the interlock | Third contact of the switch, read by IO18 through high-value resistors |
| Capacitors far from U2 and U3 | Moved closer, with four more of 100 nF |
| Factory data | Three alignment marks, finish and copper defined, J1 and J2 positions given by their center |

The 12 V and 20 V programming circuit is populated from the start, by a decision of the project.

## Decisions the reviewer needs to know

1. **Programming interlock, with four barriers.**
   - The physical GRAVAR (program) switch opens the `ARM` signal. Without it, nothing below works.
   - The firmware must toggle `PROG_EN` (IO38) at 10 kHz or more. A capacitor (C26) and a dual diode (D9) turn that into `ARM`. With the pin stuck at any level, or the chip hung or restarting, `ARM` drops in about 20 ms.
   - Without `ARM`, U6 stays open and the 12.85 V and 20.6 V rails have no power. In 0.1 they sat at battery voltage.
   - The eight drivers share a return (`PROG_RTN`), which only reaches GND with `ARM`.
   - Limit: if the firmware hangs only partly and a routine or peripheral keeps toggling IO38, the interlock stays on. That is why the pulse must not come from an automatic generator (PWM) in the chip.
2. **Everything off at power-up.** Each control line has a resistor to GND. IO18, which may pulse at power-up, only reads the switch, behind 220 kΩ.
3. **CCD receiver with a shifted threshold.** It switches at +65 mV and returns at +33 mV (CCD+ minus CCD-), with a filter of about 4 µs (calculated: 200 kΩ and 22 pF). The idle network sits near -11 mV. Chrysler's original chip (CDP68HC68S1) uses a threshold of up to about 120 mV.
4. **No CCD termination.** The vehicle's network already has its own. On the bench, place 120 Ω between the wires.
5. **USB and vehicle connected together.** Diode D5 keeps the laptop's 5 V from flowing back to 12 V, and D34 keeps the vehicle's power from reaching the laptop. The ground is common, without isolation: with the vehicle connected, the laptop must run on battery, without a charger, or use an external USB isolator.
6. **Input:** SM5S24CA protector directly on pin 16, then a 0.75 A, 60 V PTC, a reverse-polarity diode and a main switch with a 60 V MOSFET. The protector sits before the PTC because the current of the worst surge would exceed the 10 A the PTC withstands. If it fails short, the vehicle's fuse is what opens.
7. **K and L lines** have separate switches (IO3 and IO6). Pin 15 may go to the transmission module on the 1998 XJ, so the L line starts off and must only be used after confirming this on the vehicle.

## Calculated and simulated values

| Point | Expected | Origin |
|---|---|---|
| +6V | 6.37 V | calculation |
| +5V | 5.0 V (4.5 to 4.8 V on USB only) | calculation |
| +3V3 | 3.3 V | fixed regulator |
| +7V5 | no voltage (not populated) | |
| VPP | 20.6 V with ARM on; falls to zero in a few seconds with ARM off | calculation |
| VBB | 12.85 V with VPP at 20.6 V | calculation |
| Battery, VBB and VPP measurements | voltage divided by 11 | calculation |
| CCD while sending, with 60 Ω | 320 mV | simulation |
| CCD with the board plugged in and the LIGA (power) switch off | each wire near 2.3 V (2.5 V without the board) | simulation |
| K line at idle | near battery voltage | simulation |
| K line reading | zero up to 30% and one from 70% of battery voltage, from 8 to 16 V | simulation |
| ARM with IO38 toggling at 10 kHz | 2.7 V | simulation |
| ARM with a single pulse on IO38 | at most 0.29 V | simulation |
| ARM after IO38 stops | below 0.8 V in about 12 ms and below 0.4 V in about 18 ms | simulation |
| SCI line with 20 V on and a 1 kΩ load | 19.8 V | simulation |
| The same line with ARM off | 0.9 V (only the 5 V resistor) | simulation |

The simulations use simplified transistor models. They check logic and thresholds, not heating or noise.

## What to review on paper

1. **Parts new in 0.2:** U6 (TPS1H200A), U12 (TLV1701 on the K line), D1 (SM5S24CA, footprint drawn by hand from Vishay sheet 98458) and D9 (BAT54S, 1 anode, 2 cathode, 3 middle). U6's pinout and D1's dimensions were read from the manufacturers' sheets; the BAT54S follows the standard. The pins of the other parts were already checked in the 0.1 review.
2. **LGS6302 boost converter (U4):** 10 µH inductor and ceramic output. The datasheet uses 4.7 µH and 10 µF. Check stability and peak current (limit of 1.5 to 2.1 A). It is the only important part with a single manufacturer.
3. Layout of the three converters: switching node area, capacitor return and feedback trace.
4. Heating of U2, U3 and the resistors of the K (R66 and R67) and L (R77 and R78) lines.
5. Ceramic capacitors lose value under applied voltage. Choose the 10 µF and 22 µF parts with that in mind.
6. Width of the 12 V and return traces, for the boost converter's peak.
   The board has 912 mm of power traces, of which 275 mm are narrower than 0.5 mm, in short or low-current sections. Check each one. The 20 V changes sides through 0.4 mm vias, in some places a single one.
7. Copper-free area around the antenna, and the case: no metal above it.
8. Fit of the parts: USB-C, switches and JST connector at the edges.
9. 0.2 mm vias under U2, U3, U6 and U13 (heat). They are the smallest on the board; check whether the manufacturer makes them without extra cost. The thinnest traces are 0.2 mm and the smallest clearance is 0.15 mm, at U6's package.
10. USB pair without controlled impedance. The distance is short and the speed is 12 Mbit/s, but it is worth checking.
11. **Current with the board asleep.** Pin 16 has 12 V all the time. By calculation, about 1 mA with the LIGA (power) switch on (0.1 drew about 7 mA), or less than 1 Ah per month. Measure on the bench.
12. **Limit and timing of U6.** 0.51 A by calculation (R18 of 3.9 kΩ) and about 30 ms until shutdown (C24 of 100 nF). Check that charging the boost converter's capacitors at power-up does not trip the protection. After a trip, it only returns when `ARM` falls and rises.
13. **Alternator surge.** The protector is the one Vishay recommends for this type of surge, but the calculation depends on this XJ's alternator. **This was neither tested nor simulated.**
14. **Pulse on the CCD at power-up.** The 5 V rises before the 3.3 V, and for an instant the board may send an active level. Measure with an oscilloscope.
15. **Programming voltage on the other SCI pins.** In simulation, with 12 V or 20 V on one SCI pin, R49, R52, R55 and R58 raise the PU5 net and carry about 12 to 14 V to the other SCI pins. It needs GRAVAR on and programming software, which does not exist yet. Board 0.3 fixes it, in simulation, with one diode per pin and a 5.6 V zener. When step 9 becomes possible, also measure the pins that were not chosen.

## Automatic checks already done

- KiCad 7.0.11: no missing connection, no short and no clearance below the limit. 207 warnings remain: 199 about a library not installed on the computer that ran the check, 6 about connector silkscreen crossing the edge and 2 about a label over a pad.
- Schematic, board and netlist match each other on all 680 pads.
- The Gerbers open in another program (gerbv), and the top-side image matches the board.
- The names of 51 small parts did not fit on the board. They are in the assembly drawing and the position file.
- No copper in the antenna area, on all four layers.
- Checked by dedicated rules: the programming interlock, the protection of each line and the absence of a path from the vehicle to the board through the transistors.
- Assembly positions are measured from the lower left corner of the board. The Gerbers use another origin; align by the edge or by marks FD1 to FD3. Check part rotation in the factory's preview.

## Bench test

Use a supply with a current limit. Stop if any value leaves its range.

1. **Unpowered:** check for shorts between GND and each test point (+12V, +6V, +5V, +3V3, VPP, VBB).
2. **USB, without 12 V:** check +5V and +3V3. The +12V point must stay near zero.
   Then, with 12 V on and USB empty, measure the connector's VBUS pin: it must stay near zero. Repeat with both connected and check that no current flows to the laptop.
3. **12 V limited to 100 mA, main switch off:** current below 1 mA. With the simulated CCD network (2.5 V per wire, 6.5 kΩ), the voltage on CCD+ and CCD- must not fall by more than 0.4 V.
4. **Main switch on:** check the voltages in the table, except VPP and VBB. Repeat at 9 V, 14.4 V and 16 V.
5. **Reverse the supply polarity, limited to 100 mA:** the board must not draw current or heat up.
6. **Flash the board firmware**, which only reads (folder `codigo/programa-da-placa/gravar`, instructions in [Firmware notes](board-firmware.md)), and check Bluetooth and USB.
7. **CCD:** inject 7812.5 bits/s from another CCD interface or a generator, with 120 Ω between the wires. Check the reading at 150 mV, with noise and with a loose wire.
8. **OBD and SCI:** connect to a simulator or another board. Check levels and waveforms. On the K line, check the reading with the zero at 30% of battery voltage.
9. **Programming interlock, with a 1 kΩ resistor on each pin and no vehicle.** The current firmware never turns these voltages on, so this step needs test firmware, which does not exist yet.
   - GRAVAR switch off, all drivers on: no pin exceeds 5.5 V, and VPP and VBB stay at zero.
   - Switch on and IO38 held high, then held low: the same result.
   - Switch on and IO38 toggling: check one pin at a time.
10. **Failures during step 9:** restart the board, hang the firmware on purpose, cut the power and short a pin to GND. The voltage on the pin must disappear in every case, with no part burned.
11. **One hour on at 14.4 V:** measure the temperature of U1, U2, U3 and L1. With programming on, also U4, U5, U6, L2 and L3.
12. **First time on the vehicle:** only listen to the CCD, with the GRAVAR switch off and the line compared on an oscilloscope before and after connecting the board. In the OBD test, the firmware (0.1.2 onward) uses only the K line. If the engine module does not respond, first confirm where pin 15 is connected on this vehicle; only then build with the `LEITOR_LINHA_L` option, which also uses the L line.

## Before programming the engine module

**There is no software for this today: do not try to program any module.** These are the project's rules for when programming exists. They add to the earlier ones: GRAVAR (program) switch on, engine off, a copy of the original saved and, the first time, a spare module.

1. **Matching spare module:** compare both the part number and the version of the software stored in it with the vehicle's module. The same part may hold different or already modified software.
2. **Voltage:** use a stable power supply, connected during the whole process. The board's own measurement does the check, before and during programming, not an answer from the person. Outside the limit, the board does not start, and no screen offers to skip this check. The limit will still be set on the bench; the current 9 V warning is not suitable for this.
3. **Copy:** make two full reads and continue only if they are identical. Save the original before erasing anything.
4. **Verification:** check each block after writing it and, at the end, read everything back and compare it with the file that was sent.
5. **Simulated failures on the spare module, before the first real programming:** lost reply, slow reply and interrupted communication. Record the result.

## What the reviewer should return

- A list of errors and changes, with the reason.
- Approval, or not, to manufacture the first unit.
- Bench measurements, step by step, with the board number.
- Price and lead time to build 1 and 5 units.

## Files

All in `placa-0.2`, with notes in Portuguese:

- `esquema.pdf`: full schematic.
- `fabricacao/`: Gerbers, drills, parts list, positions and assembly drawing. The factory data is translated in [Board files](board-files.md).
- `projeto-kicad/`: editable schematic and board, made in KiCad 7.
- `simulacoes/`: ngspice circuits.
- `relatorio-de-verificacao.txt`: full output of the automatic checks.
- `fonte/`: Python programs that generate everything. See [Board files](board-files.md).
- [Protocol](board-protocol.md): how the board talks to the app.

## License

The design is new, but it used as a reference the schematic of Chrysler Scanner V2.40, by László Dániel, published under GPLv3. To be safe, this project gives the credit and follows the same license. Whoever sells or distributes the board must also provide these files.
