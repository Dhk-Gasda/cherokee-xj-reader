# Communication between the board and the phone (version 1, draft)

The same for Bluetooth LE and USB. The board takes care of timing, speeds and collisions. The app takes care of the meaning of the bytes. Nothing here was tested on a board or vehicle: items marked **(to confirm)** depend on that.

The Portuguese original is [protocolo-placa-celular.md](../../../codigo/programa-da-placa/protocolo/protocolo-placa-celular.md). If the two disagree, the Portuguese one and the code prevail.

## Connection

**Bluetooth LE** (the board uses an ESP32-S3, which has no classic Bluetooth)

| Item | Value |
|---|---|
| Service | `c81b0001-368e-454f-9400-b4b20e839ad1` |
| Write, phone to board | `c81b0002-368e-454f-9400-b4b20e839ad1` (write and write without response) |
| Notification, board to phone | `c81b0003-368e-454f-9400-b4b20e839ad1` |
| Advertised name | `XJ-Leitor-` and the last 4 digits of the board number, inside the advertisement itself, with the board generally visible (LE General Discoverable). This way pairing is done on Android's Bluetooth screen. |
| MTU | The app requests 247. Everything also works with 23. |
| Pairing | LE Secure Connections, with a 6-digit passkey unique to each board and a saved bond. The passkey comes out over USB and goes on a label. Without a bond, the board refuses reads and writes. |
| Connections | One phone at a time |

**USB-C:** ordinary serial port (CDC-ACM). The speed chosen in the app is ignored. If both are connected, only the one that sent the last HELLO may send commands; the other is told with FAULT (line `0`, code `5`) and gets `5` (busy).

**Laptop over USB-C:** the same serial port and the same conversation. Windows loads the [Usbser.sys driver](https://learn.microsoft.com/en-ca/windows-hardware/drivers/usbcon/usb-driver-installation-based-on-compatible-ids) by itself for CDC devices, so the board should appear as a COM port without installing anything (to confirm with the real board). The program is in `codigo/computador`.

**Leaving over USB (since 0.1.6):** the connected cable does not say whether the program is still open. After 30 s without any USB request, the board ends the conversation: it turns CCD listening off, stops the notices and goes back to recording trips. A program that only wants to listen sends STATUS every 10 s. To come back, HELLO. Nothing changes on Bluetooth, because the link itself reports when it drops.

**Caution with board, vehicle and laptop connected together:** run the laptop on battery, without a charger. The cable joins the laptop's ground to the vehicle's, and a charger or inverter can push current through it ([Moates' explanation](https://shop.moates.net/pages/ground-loops-or-why-power-inverters-can-fry-things)). If you need the charger, use a USB isolator.

## Frame

All numbers have the least significant byte first.

| Position | Size | Field |
|---|---|---|
| 0 | 2 | Start: `AA 55` |
| 2 | 1 | Version: `01` |
| 3 | 1 | Type |
| 4 | 2 | Sequence |
| 6 | 2 | Data size (0 to 512) |
| 8 | n | Data |
| 8+n | 2 | CRC-16/CCITT-FALSE, from the version to the end of the data (polynomial 0x1021, initial value 0xFFFF; `123456789` gives `0x29B1`) |

- **Splitting into packets:** the frame is a stream of bytes. It can be cut at any point, and one packet can carry several frames. The receiver joins everything and looks for `AA 55`.
- **Error:** if the CRC or size does not fit, advance one byte and search again. A bad frame gets no answer; the app repeats after 2 s. The exception is OBD_OPEN: the ISO 9141-2 wake-up takes more than 2 s, so the app waits 6 s for the answer and does not repeat before that.
- **Sequence:** the answer repeats the request's. The board's notices have their own counter, and a jump in it indicates loss.
- **One request at a time** on the SCI and OBD lines. A second request gets `5` (busy).

## Messages

The answer has the request type plus `0x80`, and the first data byte is the result code.

| Type | Name | Request data | Answer data, after the result |
|---|---|---|---|
| `01` | HELLO | app's highest version (1) | chosen version (1), board model (1), capabilities (4), firmware and board number, both zero-terminated text |
| `02` | STATUS | none | the same data as HEARTBEAT |
| `10` | CCD_CONFIG | `00` off, `01` listen | none |
| `11` | CCD_FILTER | list of IDs; empty sends all | none |
| `12` | CCD_SEND | bytes without the checksum | Always `9` in version 1. When it exists, only with the GRAVAR (program) switch on. |
| `20` | SCI_REQUEST | see below | time in ms (4), bytes received |
| `30` | OBD_OPEN | address, only `33`; any other gets `9` | two key bytes |
| `31` | OBD_REQUEST | deadline in ms (2) and the request bytes: mode and, if any, PID and frame | per answer: size (1) and whole message, with header and checksum |
| `32` | OBD_CLOSE | none | none |
| `50` | VIAGENS (trips) | number of the first trip wanted (4) | epoch (4), now (4), number of the last trip (4) and, per trip, up to 20: number, epoch, start, end, first page, page count (4 each) |
| `51` | VIAGEM_PAGINA (trip page) | page number (4) | the whole page (256); `7` if it no longer exists |
| `70` | ATUALIZA_INICIO (update start) | firmware size (4) | none |
| `71` | ATUALIZA_BLOCO (update block) | position (4) and up to 508 bytes | next byte expected (4), also when the result is `7` |
| `72` | ATUALIZA_FIM (update end) | none | none; the board restarts 1 s later |
| `73` | ATUALIZA_CANCELA (update cancel) | none | none |
| `60` to `6F` | Programming the vehicle | reserved | always `9` in version 1 |

**Capabilities** (bits): 0 CCD, 1 engine SCI, 2 transmission SCI, 3 OBD ISO 9141-2, 4 PCI, 5 battery voltage, 6 programming, 7 trips stored on the board (since 0.1.5), 8 board firmware update (since 0.1.7). Bit 6 stays zero while programming does not exist.

**SCI_REQUEST:** module (1: `1` engine, `2` transmission), connection (1: `0` configuration A, `1` configuration B), speed (1: `1` 7812.5; `2` 62500), options (1: bit 0 waits for the echo of each byte before the next), total deadline in ms (2), maximum bytes (2), silence in ms that ends the answer (2), bytes to send. The answer carries everything that arrived, including the echo. Connection, echo and deadlines of the 1998 XJ: **(to confirm)**.

**OBD_REQUEST:** the board gathers all messages that arrive and answers right after a short silence, without waiting for the whole deadline. In version 1 it accepts only modes `01`, `02`, `03`, `07`, `09` and `0A`, and answers `9` to the others. Mode `04` clears codes and `08` actuates components. The request bytes vary: mode `03` goes alone (1 byte) and `02` takes mode, PID and freeze frame number (3 bytes). The board sends the vehicle exactly the bytes received and only adds the header and checksum.

**If the board restarts with the phone connected:** it comes back with CCD off. The app notices through bit 0 of the HEARTBEAT and sends CCD_FILTER and CCD_CONFIG again.

**What transmits to the vehicle:** OBD_OPEN, OBD_REQUEST and SCI_REQUEST. The app has used SCI_REQUEST since 1.5.0, only for the four engine reads.

### Notices from the board, without a request

| Type | Name | Data |
|---|---|---|
| `40` | HEARTBEAT, every 1 s | time (4), battery in mV (2), options (1), CCD state (1), ms since the last valid CCD message (4), total valid (4), total with errors (4), total dropped for lack of space (4) |
| `41` | CCD_FRAME | time (4), options (1), whole message with ID and checksum |
| `42` | FAULT | time (4), line (1: `0` the connection itself, `1` CCD, `2` SCI, `3` OBD, `4` power), code (1) |

- **Time:** ms since the board powered on. It returns to zero in about 49 days.
- **HEARTBEAT options:** bit 0 CCD on, bit 1 OBD open, bit 2 physical programming switch on.
- **CCD state:** `0` off, `1` silent (more than 2 s without a valid message), `2` alive, `3` stuck or shorted.
- **CCD_FRAME options:** bit 0 wrong checksum, bit 1 message sent by the board itself.
- **Filter:** changes only what is sent to the app. The counters and state consider the whole network.

## Result codes

| Code | Meaning |
|---|---|
| `0` | OK |
| `1` | Vehicle silent: no byte arrived |
| `2` | Collision or noise |
| `3` | Deadline reached: the answer started and did not finish |
| `4` | Unknown command |
| `5` | Board busy |
| `6` | Low voltage |
| `7` | Invalid request data |
| `8` | This board does not do that |
| `9` | Not allowed |
| `10` | OBD is not open |
| `11` | Answer with a wrong checksum |
| `12` | Internal failure. In a firmware update: damaged file or file for another board |
| `13` | Engine running (since 0.1.7) |

## Safety rules

1. At power-up, the board only listens. Nothing is sent to the vehicle without a request from the app.
2. **The app may only show the coolant as normal if the HEARTBEAT arrived less than 3 s ago, the CCD is alive and the temperature reading itself is recent.** Otherwise it shows "no reading". The CCD can be alive without carrying the temperature.
3. Battery voltage above the measuring range (about 34 V) appears as the maximum value.
4. Programming: besides its own command, the board has a physical switch that cuts the 12 V and 20 V voltages. With it off, no software can send these voltages to the vehicle.

## OBD and CCD at the same time

Standard OBD uses pins 7 and 15, and CCD uses pins 3 and 11, with separate circuits. The board keeps both together. The engine's SCI line also uses pin 7, so SCI and OBD take turns: an SCI request with OBD open gets `5` until OBD_CLOSE. After 5 s without a request, the OBD session drops and the board reports it with FAULT.

## Examples with CRC

The vehicle bytes in these examples are made up. The same frames are in `exemplos.json`.

| Message | Frame |
|---|---|
| HELLO request | `AA55010101000100014F81` |
| HELLO answer | `AA550181010015000001013F000000302E312E3000584A2D30303031003B1D` |
| CCD_CONFIG turns listening on | `AA5501100200010001B930` |
| CCD_CONFIG answer OK | `AA5501900200010000B8F4` |
| CCD_FILTER only IDs 0x24 and 0x8C | `AA55011103000200248C5940` |
| CCD_FRAME 24 00 + checksum (made-up data) | `AA5501416400080039300000002400247F41` |
| CCD_FRAME wrong checksum (made-up data) | `AA5501416500090070300000018C809000BD0B` |
| HEARTBEAT network alive, 13.82 V | `AA5501406600180060EA0000FC350102280000000014000003000000000000007EF8` |
| HEARTBEAT vehicle silent for 5 s, 12.10 V | `AA55014067001800E8FD0000442F01018813000000140000030000000000000048F9` |
| SCI_REQUEST engine, 7812.5, byte 0x10 | `AA55012004000B0001000101F40140003200108CB9` |
| SCI_REQUEST answer: vehicle silent | `AA5501A0040005000170110100719B` |
| OBD_OPEN | `AA55013005000100337474` |
| OBD_OPEN answer OK, key bytes 08 08 | `AA5501B005000300000808D8D7` |
| OBD_REQUEST 01 05 (temperature) | `AA55013106000400E8030105DA2C` |
| OBD_REQUEST answer 41 05 7B (83 °C) | `AA5501B1060009000007486B1041057B847A85` |
| PROG refused | `AA5501E007000100095A03` |

## Additions from firmware 0.1.3

No frame changed. These are points the text above left open, as the board firmware solved them.

- **Capabilities:** `0xAB` since 0.1.5 (CCD, engine SCI, OBD, battery and trips); before, `0x2B`. Transmission over SCI and PCI stay zero; the transmission answers `8`.
- **Before HELLO:** any other request gets `5` and no notice is sent. Changing the connection or losing Bluetooth turns CCD off and clears the filter.
- **OBD_OPEN with a live session:** answers at once with the same key bytes, without waking again.
- **OBD silent:** the session also drops after 5 s without a valid answer from the vehicle, for example with the ignition off. The next request gets `10`.
- **Damaged answer:** if one of several messages has a wrong checksum, the result is `11`, followed by those that arrived correctly. This way an incomplete fault list does not pass as complete.
- **SCI_REQUEST:** engine only, 7812.5 bits/s and the reads `10`, `11`, `2E` (1 byte) and `14` (2 bytes). The rest gets `9`.
- **FAULT codes:** `1` 5 s without a request, `2` 5 s without an answer from the vehicle, `3` line stuck or shorted, `4` battery below 9 V, `5` the other side took over the conversation (line `0`), `6` vehicle parked, the board is going to sleep (line `4`). Codes `5` and `6` are new in 0.1.1; whoever does not know them can ignore them.
- **Deadlines:** OBD_REQUEST and SCI_REQUEST accept any deadline, but the board uses at most 5 s.
- **CCD_FRAME time:** the moment the message was heard, on the same clock as the HEARTBEAT.
- **Physical programming switch:** it is the only way out of read-only mode. Off, every request that is not a read gets `9`, over Bluetooth or USB. On, it gets `8`, because there is no programming command yet; the board still only reads. Bit 2 of the options shows the position (`1` = on), and no message changes it.
- **Pairing:** only for 2 minutes after a tap on BOOT, including for the first phone. Powering the board on does not open pairing. The tap that wakes the board also counts.
- **Passkey over USB:** the text `SENHA` and Enter, outside a frame, returns name, number and passkey as text.
- **Sleep:** 15 minutes, or 2 with the battery below 12.0 V, without valid CCD traffic, without a diagnostic answer from the vehicle, without a computer on USB and below 13.2 V. **A connected phone no longer keeps the board awake.** Before sleeping it sends FAULT `6`. While asleep, the board does not show up in Bluetooth.

## Trips stored on the board (firmware 0.1.5)

With the engine running and nobody talking to it, the board records what it hears on the CCD. Requests `50` and `51` only read the board's own memory, and no request deletes trips. The app remembers the number of the last one it brought in.

- **Clock:** tenths of a second since the board received power. It keeps running during sleep. The **epoch** is a random number that changes when the board loses power: only times of the same epoch can be compared. The app finds the date with `phone time - now + start`.
- **Page**, 256 bytes:

| Position | Size | Field |
|---|---|---|
| 0 | 1 | `56` |
| 1 | 1 | bytes of records (0 to 234) |
| 2 | 4 | page number, which only grows |
| 6 | 4 | trip number |
| 10 | 4 | time of the page's start |
| 14 | 4 | epoch |
| 18 | 2 | battery in mV |
| 20 | n | records |
| 254 | 2 | CRC-16/CCITT-FALSE of bytes 0 to 253 |

- **Record:** tenths since the page's start (1), ID (1) and the data of the CCD message, without the checksum. The size comes from the firmware's ID table.
- A page with a wrong CRC is skipped: only that page is lost.

## Updating the board firmware (0.1.7)

Requests `70` to `73` change only the board's own memory. Nothing in them reaches the vehicle. They work over Bluetooth and USB.

- **Authorization:** a tap on BOOT less than 2 minutes ago. Without it, `70` gets `9`. Each tap is good for one update.
- **Refusals of `70`:** `13` with the battery at 13.2 V or more (engine running), `6` below 9 V, `5` with OBD open or a request in progress, `7` if the size does not fit.
- **During the update:** the CCD is turned off, and other requests, except STATUS, get `5`. After 30 s without data, the board gives up and erases what it received.
- **Blocks in order.** A repeated block is accepted, because the previous answer may have been lost. Out of order gets `7` and the right position.
- **Checking:** the first block must belong to an ESP32-S3 program named `leitor-xj`. At the end, the board checks the SHA-256 of the whole file.
- **Goes back by itself:** the previous firmware stays stored. The new one only stays if someone sends HELLO within 5 minutes; otherwise, or if it hangs, the board returns to the previous one.
- The checksum proves that the file arrived whole, not who made it. What protects the board is pairing with the passkey and the tap on BOOT.
