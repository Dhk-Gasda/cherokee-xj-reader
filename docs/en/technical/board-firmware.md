# Firmware notes (version 0.1.7, read only)

This is the software inside the board's ESP32-S3, in `codigo/programa-da-placa`. It listens to the vehicle and sends the data to the phone (Bluetooth) or the computer (USB-C), using [protocol version 1](board-protocol.md).

**Status: built and tested on the computer only. It has never run on a board or a vehicle.**

## What it does

| Part | What it does |
|---|---|
| CCD network | Listens, splits messages (up to 8 that arrive together, by the known length of each ID), checks the checksum, counts errors and notices a silent or shorted network |
| OBD-II (ISO 9141-2) | Wakes the engine module, asks and returns the answers |
| Engine SCI | Four reads at 7812.5 bits/s: stored codes (`10`), pending codes (`11`), one-trip codes (`2E`) and one data item (`14` and its number) |
| Battery | Measures the voltage and warns below 9 V |
| Trips | With the engine running and no phone or computer talking to it, records what it hears on the CCD in the board's memory. When full, the oldest trips give way to new ones |
| Bluetooth LE | One phone at a time, paired with the board's passkey |
| USB-C | The same conversation, over a serial port. If the computer program closes with the cable connected, the board notices within 30 s and goes back to recording by itself |

## What it does not do, on purpose

- It does not clear codes (mode 04), actuate parts (mode 08) or talk on the CCD network. When sending exists, it will only work with the board's switch on. The CCD transmit pin stays idle.
- It does not write anything to the vehicle. The pins for the 12 V and 20 V voltages stay off and no command reaches them.
- It does not read the PCI network, or the transmission over SCI. The 1998 XJ does not use PCI. The transmission awaits a documented code table, which we have not found yet.
- It does not record trips while the app is connected: in that case the app records.

## Trips in memory

- **What is stored:** only known CCD messages. Engine and vehicle speed at most once per second; the others every 5 s; anything unchanged every 10 s. Fault codes are not included, because they require asking the vehicle.
- **Capacity:** 4.9 MB, about 70 hours by calculation. It depends on how much the XJ talks.
- **Start and end:** starts with the engine above 400 rpm or the battery at 13.5 V; ends 30 s after the engine stops, when the app connects or when the board goes to sleep.
- **Power loss:** each 256-byte page has its own checksum. At most the current page is lost, about 25 s.
- **Date:** the board has no calendar. The app sets the date from the difference between the clocks. If the board loses power before the phone has connected, the date becomes uncertain and the app says so. After sleeping for many days, the board's clock may drift.

## Use

- **Bluetooth passkey:** generated the first time the board powers on. To see it, connect USB-C to the computer, open a serial terminal, type `SENHA` and Enter. Write it on the label.
- **Pairing:** tap the BOOT button and pair within 2 minutes. This applies to every phone, even the first; powering the board on does not open pairing. After 5 wrong passkeys it stops accepting until another tap. An already paired phone connects by itself.
- **Forgetting all phones:** hold BOOT for 5 seconds. On the phone, also remove the board from the Bluetooth list.
- **Lights:** steady blue, phone connected; blinking blue, accepting a new phone; yellow, vehicle talking on the CCD network; red, battery below 9 V.
- **Falling asleep:** the vehicle's pin 16 has 12 V all the time. After 15 minutes with the vehicle parked, the board sleeps, even with the phone connected. Parked means: no valid traffic on the CCD, no diagnostic answer from the vehicle and battery below 13.2 V. If the battery falls below 12.0 V, the wait drops to 2 minutes. With a computer connected to USB-C it does not sleep, so unplug the cable when you finish. Before sleeping with the phone connected, it tells the app.
- **Waking up:** it wakes when the vehicle talks on the CCD again, with a tap on BOOT or, within 1 minute, when the alternator is charging. While asleep it does not show up in Bluetooth.
- **Current while asleep:** by calculation, the whole 0.2 board draws about 1 mA, less than 1 Ah per month; it still has to be measured. If the vehicle will be parked for weeks, turn the LIGA (power) switch off.

## Updating from the phone

Since 0.1.7, app 1.8.0 or newer carries the board firmware and sends it over Bluetooth. Turn the engine off, tap BOOT and, within 2 minutes, tap "Update the board" in the Car tab. The passkey, the paired phones and the trips stay. If the new firmware does not work, the board goes back to the previous one by itself.

Boards with 0.1.6 or older must go to 0.1.7 once over USB-C, below: what restores the previous firmware is the bootloader, which also changed.

## Flashing the board

Over USB-C, holding BOOT, tapping RESET and releasing BOOT. With [esptool](https://github.com/espressif/esptool):

- First time: `python -m esptool --chip esp32s3 write-flash 0x0 leitor-xj-completo.bin`
- Update, keeping the passkey and phones: `python -m esptool --chip esp32s3 write-flash 0x0 bootloader.bin 0xf000 ota_data_initial.bin 0x20000 leitor-xj.bin`. All three files are needed: after an update from the phone, the board may be using the second slot in memory, and flashing only `leitor-xj.bin` would change nothing

The files are in `codigo/programa-da-placa/gravar`. The complete file erases the passkey and the paired phones.

## For the reviewer

- Made for board 0.2. Pins: `main/pinos.h`, copied from [circuito.py](../../../placa-0.2/fonte/circuito.py).
- Debug messages come out on the "Serial" header, at 115200.
- Test first without a vehicle. Check with an oscilloscope, at power-up and restart, that pins 3, 6, 7, 9, 11, 12, 14 and 15 receive no pulse.
- Check sleep: at 12.5 V, without a vehicle and with the app connected, the board must sleep in 15 minutes. While it sleeps, check that noise on the CCD does not keep waking it: any low level on the pin wakes it, and it stays on for another 15 minutes.
- Check the K line: address 33 in 200 ms bits and requests at 10400 bits/s.
- With a 7812.5 bits/s signal on the CCD, compare the HEARTBEAT counters with what was sent.
- A computer program that changes the port's DTR and RTS signals can restart the board. That is how the ESP32-S3's USB works.
- GRAVAR (program) switch: with it off, every request that is not a read gets `9`, from phone or computer. No message changes this: the position comes only from IO18. With the switch on, the answer becomes `8`, because this version has no programming command; the board still only reads. The refusal is checked twice, in the conversation and next to the vehicle lines. On the bench, check bit 2 of the HEARTBEAT options in both positions.
- L line (pin 15): stays off, because on the 1998 XJ this pin may go to the transmission module. The OBD wake-up uses only the K line. If the engine module does not respond and pin 15 is confirmed on the vehicle, enable `LEITOR_LINHA_L` in `idf.py menuconfig` and build again.

## Building and testing

You need ESP-IDF 5.5.7 (with `export.sh` loaded). In `codigo/programa-da-placa/programa`:

- `./compila.sh` creates `build/leitor-xj-completo.bin`.
- `testes/roda.sh` (inside the project folder, or with the path to `exemplos.json`) tests the logic on the computer with a simulated vehicle that enforces the standard's timing.
- `./compila.sh bancada` and `bancada/roda_qemu.py` run the built firmware on a simulated ESP32-S3 ([Espressif's QEMU](https://github.com/espressif/qemu)), with a fake vehicle on the serial ports.

**Covered:** frames, filter, counters, OBD session, refusals, SCI, timing, lost or damaged bytes, firmware update and trip recording, including with memory full, damaged and power lost midway.
**Not covered:** real Bluetooth and USB, battery measurement, sleep, the trip clock across sleep, electrical levels and the behavior of the 1998 XJ.

## Where each fact came from

New program. The Chrysler Scanner source code was not opened, copied or translated. From its author we used the public documentation page and the pin table of the V2.40 schematic.

| Fact | Source |
|---|---|
| CCD: 7812.5 bits/s, 8 bits, 10 bits of silence at the end, next message starts 2 bits later | [Overview of the CCD network and the CDP68HC68S1 chip](https://www.cnblogs.com/shangdawei/p/3570499.html) |
| CCD: checksum in the last byte, a lone `FF` wakes the network | [CCD network table](https://chryslerccdsci.wordpress.com/ccd-bus/) and [CCD network](ccd-network.md) |
| ISO 9141-2: address 33 at 5 bits/s on K and L, timings W1 to W5 and P1 to P4, headers, checksum, key bytes 08 and 94, 5 s without a request ends the session | [ISO 9141-2:1994](https://law.resource.org/pub/us/cfr/ibr/inc/iso/iso.9142-2.1994.pdf), read through an automatic summary. **Check the timing table in the original** |
| SCI: pins 6 and 7 (configuration A), 12 and 7 (B) on the engine module | Pin table in the V2.40 schematic (SAE J2610) |
| SCI: commands `10`, `11`, `14` and `2E` only read | [SCI-bus page](https://chryslerccdsci.wordpress.com/sci-bus/), written for the **SBEC3** module |
| Chip pins | [circuito.py](../../../placa-0.2/fonte/circuito.py) |
| ESP32-S3 functions | ESP-IDF 5.5.7, code and documentation |

## What remains to be found out

1. **SCI on the 1998 XJ.** The 4.0 uses another module, the JTEC. We searched again on 2026-12-30:
   - A published log of a Cherokee XJ with a JTEC ([Chrysler Scanner discussion 11](https://github.com/laszlodaniel/ChryslerScanner/discussions/11)) shows the module answering in configuration A, at 7812.5 bits/s, repeating the request and adding the value, with no checksum (`28 00 00` gets `28 00 00 67`). This firmware uses the same form. We read the surrounding numbers (`3D 00 ...`) as coming from their device; that is our interpretation.
   - An [analysis of the software of a 1997 JTEC](https://jtec-manual.viperecu.com/) (Dodge Viper V10, made with AI, with no independent check) says it handles the SCI line and request `2A`. We have not read section 8-7, which lists the commands.
   - **Still unconfirmed:** whether `10`, `11`, `14` and `2E` mean the same on the JTEC, the formula of each value and the timing between bytes. The firmware has not changed. The app only shows the values if coolant temperature and battery match the standard reading. To be confirmed on the vehicle.
2. **SCI at 62500 bits/s.** It requires a command that changes the module's mode (`12`). It stays refused until there is a test on the vehicle.
3. **Key bytes of the 1998 XJ.** The firmware accepts 08 08 and 94 94, those of ISO 9141-2.
4. **CCD silence on the ESP32-S3.** The chip closes a message after about 11 bits of silence. Between two messages there are at least 12. If they still merge, the firmware separates them by checksum.

## What changed in 0.1.7

The change is updating from the phone.

- **Bluetooth update:** app 1.8.0 or newer sends the board firmware. The engine must be off, and BOOT must have been tapped within the last 2 minutes. The board checks the whole file before using it.
- **Goes back by itself:** if the new firmware does not talk to the phone, the board returns to the previous one.
- **Boards with 0.1.6 or older** are flashed with 0.1.7 once over USB, with three files, to keep the passkey and the phones. The command is above.
- **Vehicle:** nothing changed in what the board transmits. It still only reads.

**Tested:** 5,166,502 checks on the computer, 0 failures. On the simulated chip (QEMU), 23 checks, 0 failures: it refused a damaged firmware, switched to the new one, went back to the previous one and kept the new one when it worked.
**Not tested:** real board, phone and vehicle. No real Bluetooth transfer has happened yet.
