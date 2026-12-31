# Reader for the 1998 Jeep Cherokee XJ

*[Leia em português](README.pt-BR.md)*

A free and open way to see, on your phone or computer, what your Cherokee knows about itself: temperature, battery, fault codes, trips and fuel use.

I'm Maycon, owner of a 1998 XJ 4.0 in Blumenau, Brazil. I made this project with the help of artificial intelligence (Claude, by Anthropic). I'm not selling anything. I want other owners to test it, criticize it and improve it.

> **Warning: nothing here has run on a real vehicle yet.** The previous versions of the app (1.7.0) and of the Windows program (0.2.0) have been opened on one phone and one computer. The current ones have only been tested in simulation. Data reading has only been tested with a simulated Cherokee. Do not replace your gauges with the app.
>
> **Why I have not tested it on my own XJ yet:** it is in the shop, going through a stage of its restoration. Until it is back, tests from other owners help even more.
>
> **The board has never been built or tested.** You are welcome to build it, at your own risk: it has 12 V and 20 V circuits that can burn the engine module if something is wrong. [Read this before building](placa-0.2/READ-BEFORE-BUILDING.md).

## Where to start

| You are... | Read |
|---|---|
| An XJ owner who wants to understand the idea | [Understand the project](docs/en/1-understand-the-project.md) |
| An XJ owner who wants to test the app | [How to test the app](docs/en/2-how-to-test-the-app.md) |
| Curious, with no car or adapter nearby | [Windows program](docs/en/3-windows-program.md), which includes a simulated car |
| Someone who knows electronics | [The board](docs/en/4-the-board.md) |
| A programmer | [How to help](docs/en/5-how-to-help.md) |
| Someone whose XJ is acting up | [Common XJ faults](docs/en/faults-and-obd.md) |

**Tested it? [Tell us how it went](https://github.com/Dhk-Gasda/cherokee-xj-reader/issues/new/choose)**, even if it did not work.

## What it looks like

### App

![Three app screens: dashboard, check-up with possible faults, and trip analysis](docs/imagens/app-screens-simulated.png)

*Real screens of app 1.8.0, with simulated data: dashboard, check-up and trip analysis. No vehicle was read. This simulation uses our board; a common adapter shows less, without oil pressure or fuel level. The "(?)" marks readings not yet confirmed on a vehicle.*

### Windows program

![Windows program showing engine speed, speed, coolant temperature and battery](docs/imagens/windows-program-simulated.png)

*Real screen of the program, connected to the simulated board. The numbers are made up.*

### Board

![Computer drawing of board 0.2 with its parts](placa-0.2/placa-3d.png)

*This is a 3D drawing of version 0.2 made in KiCad, not a photo. The board has never been built. The two bare spots, D1 and F1, take parts that have no 3D model. The shape of the USB connector is approximate.*

Version 0.3 is smaller and plugs straight into the port. It is **open for review and not ready to be manufactured**: [see board 0.3](placa-0.3/READ-FIRST.md).

## How it connects

![Diagram: the vehicle connects to the app through a common adapter, or to the app and the Windows program through our board](docs/imagens/how-it-connects.png)

## The four parts

| Part | What it is | Version | Status |
|---|---|---|---|
| Android app | Shows the data, warns about overheating, reads fault codes, saves trips and compares them before and after a repair | 1.9.0 | Can be tested with a common OBD2 adapter |
| Board | Our own reader, which also listens to the Cherokee's internal network | 0.2 | Experimental design, never built. **Builders wanted**, [at their own risk](placa-0.2/READ-BEFORE-BUILDING.md) |
| Next board | Smaller, 45 × 65 mm for now, with no cable | 0.3 | Design under review. **Do not manufacture yet**: [why](placa-0.3/READ-FIRST.md) |
| Board firmware | What runs inside the board | 0.1.7 | Needs the board |
| Windows program | Reads the board over USB and can be connected to Claude | 0.4.0 | Can be explored with the simulated board |

The app and the board, with the current software, **only read**. They do not clear codes and do not write anything to the vehicle.

The app and the Windows program are available in English and Portuguese. Both have metric and imperial units.

## Folders

Folder names are in Portuguese.

- `instalar` (install): the app and the Windows program, ready to use.
- `docs/en` and `docs/pt`: plain-language guides in English and Portuguese. The `technical` subfolder is for those who want the details.
- `placa-0.2` (board): schematic, KiCad project and board files.
- `placa-0.3` (next board): design under review, and the bench test program.
- `codigo` (code): the source code of the three programs, and the robots that look for bugs in them.
- `referencias` (references): material from Chrysler Scanner, the open project used as a reference.

## Thanks

This project stands on the work of people who shared theirs:

- **Muhammad Zulali**, who used AI to read a **1994 Cherokee XJ 4.0** and published [xj-scanner](https://github.com/MZULALI/xj-scanner) and [the video about it](https://www.youtube.com/watch?v=WPj3aQ-xxpI). Our guide for analyzing trips with Claude is adapted from that project.
- **László Dániel**, author of [Chrysler Scanner](https://github.com/laszlodaniel/ChryslerScanner), the reference for our board and for much of what is known about Chrysler's networks.
- **Shreyam**, author of [Agentic Car](https://github.com/Shreyamkmr/AgenticCar), the base of our Android app.
- **Stream Lab - Tech**, whose [video about a 1998 XJ](https://www.youtube.com/watch?v=PIX5y6LZQ6w) inspired this project.

## Notices

- Everything here is experimental and provided as is, with no warranty. You use it, and build it, at your own risk. To the extent the law allows, the author is not liable for damage to vehicles, equipment or people.
- Do not handle the app while driving.
- This project is not made by, or connected to, Jeep or Stellantis. The names only say which vehicle it is for.
- You may copy, change and distribute it, following the license of each part. See [Licenses and credits](LICENSES-AND-CREDITS.md).
