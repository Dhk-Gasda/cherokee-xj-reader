# CCD network of the 1998 Cherokee XJ

The formulas come from sources that cover several Chrysler vehicles. **None has been confirmed on a 1998 XJ by this project.**

## Electrical

| Item | Value |
|---|---|
| Wires | CCD+ on OBD2 pin 3, CCD- on pin 11 |
| Ground | Pins 4 and 5 |
| Permanent 12 V | Pin 16 |
| Speed | 7812.5 bits per second, 8 bits, no parity, 1 stop bit |
| Idle (bit 1) | Both wires near 2.5 V, with CCD- about 0.02 V above CCD+ |
| Bit 0 | CCD+ rises and CCD- falls |
| Termination | 120 Ω in two of the vehicle's modules. The reader must not have termination |
| End of message | 10 bits of silence, about 1.3 ms |

Format: ID, data, checksum. The checksum is the last byte of the sum of all previous bytes. Example: `E4 00 F4 D8`.

## Messages

d1 is the first byte after the ID.

| ID | Content | Formula | Confidence |
|---|---|---|---|
| E4 | Engine speed; manifold pressure | d1 × 32 rpm; d2 × 0.412 kPa | High |
| 24 | Vehicle speed | d1 in mph; d2 in km/h | High for the format |
| D4 | Battery; target charging voltage | d1 and d2 × 0.0625 V | High. May be missing on some vehicles |
| 8C | Coolant; second sensor | d1 − 128 °C; d2 − 128 °C | High for coolant. May be missing on some vehicles |
| 0C | Battery; oil; coolant; air | d1 × 0.125 V; d2 × 0.5 psi; d3 − 64 °C; d4 − 64 °C | To confirm. Sources disagree between intake and outside air |
| 42 | Throttle; cruise control | d1 × 0.0196 V; d2 × 0.5 mph | Medium |
| A4 | States | d1: bit 5 injection, bit 3 air conditioning, bit 2 brake, bit 1 throttle | Confirm each bit |
| 25 | Fuel | d1 × 100 / 255 %. The value 255 means the sender is disconnected | To confirm |
| EC | Limp mode | d1: bit 0 coolant, 1 throttle, 2 charging voltage, 3 load, 6 intake air, 7 ambient | Medium |
| 54 | Barometric pressure | d1 × 0.412 kPa | Medium |
| FE | Interior lighting | d1 × 100 / 255 % | To confirm |
| 84 | Injection time and distance | d2 × 0.000125 mile | To explore |
| CC | Module mileage and target idle speed | | To explore |
| CE | 4-byte odometer | | May not exist on the XJ |
| 6D | One VIN character per message | | **Personal data: do not publish** |

## Sources

- [CCD network table](https://chryslerccdsci.wordpress.com/ccd-bus/) and [Chrysler Scanner](https://github.com/laszlodaniel/ChryslerScanner), by László Dániel
- [CCDBusTransceiver](https://github.com/laszlodaniel/CCDBusTransceiver): voltages and termination
- [tj-cluster](https://github.com/sgmiller/tj-cluster) and [NAXJA discussion](https://naxja.org/threads/can-bus-to-ccd-bus-protocol-translator-chrysler-pcm-simulator.1131637/): messages used in XJ and TJ clusters
- [Overview of the network and the CDP68HC68S1 chip](https://www.cnblogs.com/shangdawei/p/3570499.html)
