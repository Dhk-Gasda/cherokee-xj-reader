# How to help

You do not need to know how to program. Reports in English or Portuguese are welcome.

| If you have | You can help by |
|---|---|
| Only an Android phone | Opening the app with the simulated car and telling us what was confusing |
| An XJ and an OBD2 adapter | Following [How to test the app](2-how-to-test-the-app.md) |
| An XJ and access to a shop scan tool | Telling us which data and modules it reads, with the vehicle's year |
| Experience with XJ mechanics | Correcting [Common XJ faults](faults-and-obd.md) |
| Experience with electronics | Reviewing [the board](4-the-board.md), or building and bench testing one, [at your own risk](../../placa-0.2/READ-BEFORE-BUILDING.md) |
| Experience with programming | Looking at the code, below |

Send reports, questions and corrections [here](https://github.com/Dhk-Gasda/cherokee-xj-reader/issues/new/choose). It needs a free GitHub account.

## What we most need to know

1. Which data the XJ delivers over OBD2, for each year.
2. Whether the 1998 4.0 uses the JTEC module, and which SBEC3 faults apply to it. The current list is from the SBEC3.
3. Whether the last value of CCD message `0C` is intake air or outside temperature.
4. Whether oil pressure and fuel level from the CCD network match the gauges.

## Code

| Folder | What it is | How to build |
|---|---|---|
| `codigo/app` | Android app, in Kotlin | [App notes](technical/app.md) |
| `codigo/computador` | Windows program. It uses parts of the app, so keep the two folders side by side | `empacota.sh` |
| `codigo/programa-da-placa` | ESP32-S3 firmware, in C++ | [Firmware notes](technical/board-firmware.md) |

Comments in the code are mostly in Portuguese.

Technical documents: [CCD network](technical/ccd-network.md), [protocol between board and app](technical/board-protocol.md) and [guide for analyzing trips with Claude](technical/claude-guide.md).

Three ground rules:

- **Read only.** Any change that transmits, clears or writes something on the vehicle must be discussed first.
- **Say what was tested and where:** simulation, bench or vehicle, and which year.
- **State the source** of every table or excerpt you copy, with its license.
