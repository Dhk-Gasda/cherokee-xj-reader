# Board 0.3: reviewer's guide

> **For technicians.** Experimental board, designed and checked only on a computer. **None has been manufactured, assembled or measured.** Building it is at the builder's own risk.
>
> **The outline is provisional.** The space around the vehicle's OBD2 port still has to be measured, so the manufacturing files are not on this page yet. **Do not manufacture it yet.**

Translation of [the Portuguese guide](../../../placa-0.3/roteiro-revisao-e-bancada-0.3.md). The labels on the board and the commands of the test program are in Portuguese: LIGA is the power switch and GRAVAR is the program switch.

## What changed from 0.2 to 0.3

Parts keep the names they had in 0.2. A missing number is a removed part; new parts have high numbers.

| Subject | In 0.2 | In 0.3 | How it was checked |
|---|---|---|---|
| Programming voltage on the other SCI pins | With 20 V on one pin, the neighbors rose to about 14 V through R49, R52, R55 and R58 | One diode per resistor (D35 and D36, BAT54A) isolates each pin. Zener D37 (5.6 V) holds the PU5 net if a diode fails short. D14 was removed | Simulation: neighbors at 4.4 V; with one shorted diode, up to 4.9 V |
| CCD pulse at power-up | The 5 V rises before the 3.3 V and the board sent a pulse of about 0.6 V | U8 (74AHCT1G32) and U9 (74AHCT1G02) only transmit with CCD_OFF low. CCD_OFF only falls with the GRAVAR switch on **and** the 3.3 V stable for 0.2 s (Q26 and U15, TLV803S) | Simulation of power-up and power-down, with the switch in both positions: no pulse |
| CCD filter | C28 of 22 pF | C28 of 47 pF | Same thresholds as 0.2 (+65 and +33 mV) in simulation |
| Battery measurement | After fuse F1, 1% divider | Directly at pin 16, through two 0.1% dividers (IO4 and IO15), with a 1.225 V reference on IO16 (U16, LM4041) | Calculation: estimated error of ±0.13 V at 14 V, against ±0.7 V in 0.2 |
| Connection to the vehicle | Cable and JST connector | Male OBD2 plug soldered to the board (J1) | Dimensions from two independent drawings; check against the purchased part |
| Size | 120 × 86 mm, 4 layers, one side | 45 × 65 mm, 6 layers, two sides. The antenna extends 6.3 mm past the edge | 245 parts (108 on top, 137 on the bottom). All connections routed and zero errors in the KiCad 7 DRC, with the libraries installed |
| PCI network (pin 2) | 14 parts with a place, not populated | Removed: the 1998 XJ does not use it | |
| Input capacitor C2 | 100 µF, 10.5 mm tall | 33 µF 50 V hybrid, 7.7 mm (EEH-ZC1H330XP) | Check on the bench |
| Small resistors and capacitors | 0603 | 0402 | |
| Serial J2, buttons | Pin header, TL3342 | TX and RX test points, B3U-1000P buttons | |

**Board firmware:** the pins used by 0.1.7 did not change, so by the schematic it should work on 0.3, for reading only. It does not use the second measurement or the reference yet.

## What the new battery measurement allows

The project's rule is to program only with a stable supply and with the voltage measured by the board, with no option to skip. The board now measures pin 16 by two paths, in two of the chip's converters, and reads a known reference. The programming software, which does not exist yet, must:

1. read IO15 and IO16 with the same converter and calculate battery = 11 × 1.225 V × (IO15 ÷ IO16);
2. compare it with IO4 and refuse if the two disagree;
3. refuse below the limit, **which will still be set on the bench**.

This is the voltage at the OBD connector, not the voltage inside the engine module.

## What to review on paper

1. **Pinout of the new parts.** Read from the manufacturers' sheets: U8, U9, U15 and U16. **D35 and D36 (BAT54A) follow the standard pinout, 1 and 2 cathodes and 3 common anode: check the sheet.**
2. **J1.** The footprint uses pins at 4.00 mm and rows at 3.00 mm, with the body 2.25 mm from the first row. Similar versions with other dimensions are on sale. Buy the part before manufacturing the board.
3. **U4 (LGS6302):** the sheet uses 4.7 µH and 10 µF, and the circuit has 10 µH. We could not open the sheet to check again. Check stability and peak current.
4. **Layout made by software.** Automatic placement and traces routed by Freerouting. Power traces are 0.4 mm or wider, with 1 mm in total below that. From pin 16 to D1 there is wide copper on four layers. Check the loops of the three converters, the capacitor returns and whether 0.4 mm is enough on +12V, +5V, +6V, VPP and VBB, mainly on the inner layers, which have thinner copper.
5. **Heating.** The area is less than a third of 0.2, with almost the same parts. No temperature was simulated. Watch D1, U1, U2, U3 and resistors R66, R67, R77 and R78.
6. **Smaller C2:** check start-up, noise and the dip when programming turns on.
7. **24 V on the battery with a shorted line:** R66, R67, R77 and R78 exceed 0.5 W and are rated for 0.25 W. It was already so in 0.2. It does not happen in normal use.
8. **Alternator surge:** D1 is the same as in 0.2. It was neither tested nor simulated.
9. **Antenna:** the case cannot have metal around the end that sticks out of the board.
10. **Current while asleep:** by calculation, about 0.2 mA more than 0.2, because of the new measurements. Measure it.

## Bench test

It needs the test program, in the folder `placa-0.3/programa-de-teste-0.1`. The commands below, `LIKE THIS`, are typed into it, in a serial terminal over USB-C. **It has never run on a board either:** if a result looks strange, suspect both.

Three test points have no printed name, for lack of space: TP1 (12V), TP10 (VPP) and TP12 (TRAVA, the interlock). Find them by number in the [bottom assembly drawing](../../../placa-0.3/montagem/montagem-face-de-baixo.pdf).

Use a supply with a current limit and a laptop without its charger. Stop if any value leaves its range. Steps 1 to 11 come before any vehicle.

1. **No power:** check for shorts between GND and each test point (12V, 6V, 5V, 3V3, VPP, VBB).
2. **USB, without 12 V:** check 5V (4.5 to 4.8 V) and 3V3. The 12V point must stay near zero. Flash the test program and run `LUZES` (lights) and `MEDE` (measure). Then, with 12 V and nothing on USB, VBUS must stay near zero.
3. **12 V limited to 100 mA, LIGA switch off:** current below 1 mA. Reverse the polarity: the board must not draw current or heat up.
4. **LIGA switch on, 500 mA limit:** check 6V (6.37 V), 5V and 3V3 with 9, 12.6, 14.4 and 16 V. VPP and VBB at zero.
5. **Battery measurement.** With a multimeter on pin 16, write down what `MEDE` shows from 9 to 16 V. The corrected voltage must be within 0.15 V of the multimeter, and the reference near 1225 mV.
6. **CCD pulse.** Oscilloscope between pins 3 and 11, with 120 Ω between them and 2.5 V on each through 6.5 kΩ. Turn the board on and off 20 times, with GRAVAR off and then on. **No pulse above 20 mV.** The TRAVA point must stay at 5 V with GRAVAR off, and only fall about 0.2 s after power-up with it on. Then `SEM CARRO` (no vehicle) and `CCD ENVIA` (send): with GRAVAR off, nothing may appear on the oscilloscope; with it on, the 20 messages must come back, at about 0.32 V if the total is 60 Ω.
7. **CCD reading:** inject 7812.5 bits/s, at 150 mV, with noise and with a loose wire. `CCD OUVE 30` counts good and bad messages.
8. **Port lines.** With nothing connected to the pins, `SEM CARRO`, `LINHAS`, `LINHA K` and `LINHA L`. Then `PINO 6`, `PINO 7`, `PINO 9`, `PINO 12`, `PINO 14` and `PINO 15`, with the multimeter: the requested pin near zero and the others between 4.4 and 5 V. The OBD conversation with a simulator is done with the normal firmware, at the end.
9. **Programming interlock, no vehicle, with a 1 kΩ, 1 W resistor from pin to GND on 6, 9, 12 and 14.** Supply limit at 1 A. Type `SEM CARRO` first.
   - `TRAVA CHAVE`, with GRAVAR off: all commands on. No pin exceeds 5.5 V, and VPP and VBB stay at zero.
   - `TRAVA ALTO` and `TRAVA BAIXO`, with GRAVAR on and IO38 stopped: same result. **If any of these three fails, do not continue.**
   - `GRAVA 12 6`, `GRAVA 20 6` and the same for 9, 12 and 14: one pin at a time, near 12 V and 19.8 V. The other three may not exceed 5.5 V.
   - Replace the resistors of the three pins that were not chosen with 47 kΩ and repeat, for each pin. **None of the others may exceed 5.5 V.** This is the main fix of 0.3.
10. **Failures with the voltage on.** Oscilloscope on the pin. The voltage must disappear in every case.
    - `GRAVA 20 6 REINICIA` (restart).
    - `GRAVA 20 6 CONGELA` (freeze): it must disappear within 0.1 s, and the board must restart by itself in about 3 s.
    - `GRAVA 20 6 30` and, during the test, turn off the GRAVAR switch. Repeat by cutting the power, unplugging the USB cable and lowering the supply below 11 V.
    - `GRAVA 20 6 CURTO` (short), with the pin shorted to GND. Only after everything above has passed.
11. **Current and heat.** `DORME 60` (sleep), unplug USB and measure the supply current: by calculation, a little over 1 mA. Then flash the normal firmware and leave the board on for one hour at 14.4 V, inside the case. Measure the temperature of U1, U2, U3, L1 and D1.
12. **Return to the normal firmware** (`leitor-xj-completo.bin`), if you have not yet, and check the OBD conversation with a simulator. The test program does not go to the vehicle.
13. **First time on the vehicle:** only listen to the CCD, with GRAVAR off.

**There is no software today to program any module: do not try.** The project's rules for when it exists are in the [0.2 guide](board-review-guide.md#before-programming-the-engine-module) and remain in force.

## The test program, in short

It is separate from the normal firmware, has no Bluetooth and stores nothing. Any key stops a running test and turns everything off, and so does unplugging the USB cable.

- **Flash it:** connect USB-C holding BOOT, tap RESET, release BOOT and run `python -m esptool --chip esp32s3 write-flash 0x0 teste-de-bancada-completo.bin`. Tap RESET, open the serial port and press Enter. `AJUDA` lists the commands.
- **Protection:** the 12 V and 20 V tests require `SEM CARRO`, a CCD network silent for 10 seconds, GRAVAR on, the supply between 11 and 15 V, both battery measurements in agreement and the reference in place. Board 0.2 does not have that reference, so the test refuses to run on it. One pin at a time, for 30 seconds at most.
- **What it cannot see:** the voltage at the pins of the OBD plug. That is the job of the multimeter or the oscilloscope.
- **Checked on a computer only:** 23 thousand checks against a simulated board, with no failure, and 11 of 11 on a simulated ESP32-S3. USB, the voltage meter, sleep and the automatic restart of a frozen board were not checked.

## What the simulations do not cover

They use simplified models. They do not prove heating, noise, fast surges, radio, assembly or the vehicle's response. Review by a technician and bench testing are still mandatory.

## License

GPLv3, like 0.2. The project used Chrysler Scanner V2.40, by László Dániel, as a reference.
