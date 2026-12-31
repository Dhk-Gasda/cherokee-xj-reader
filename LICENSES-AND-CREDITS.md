# Licenses and credits

*[Versão em português](LICENCAS-E-CREDITOS.md)*

A project by **Maycon**, made with the help of artificial intelligence (Claude, by Anthropic).

Every part may be copied, changed and distributed, for free or not. In return:

- **GPLv3:** whoever distributes a version, changed or not, must keep the credit and provide the files or the code under the same license.
- **MIT:** just keep the author's notice.

The licenses were checked on the source pages on December 28, 2026. This is a summary, not legal advice.

## Thanks

This project stands on the work of people who shared theirs:

- **Muhammad Zulali**, who used AI to read a **1994 Cherokee XJ 4.0** and published [xj-scanner](https://github.com/MZULALI/xj-scanner) and [the video about it](https://www.youtube.com/watch?v=WPj3aQ-xxpI). Our guide for analyzing trips with Claude is adapted from that project.
- **László Dániel**, author of [Chrysler Scanner](https://github.com/laszlodaniel/ChryslerScanner), the reference for our board and for much of what is known about Chrysler's networks.
- **Shreyam**, author of [Agentic Car](https://github.com/Shreyamkmr/AgenticCar), the base of our Android app.
- **Stream Lab - Tech**, whose [video about a 1998 XJ](https://www.youtube.com/watch?v=PIX5y6LZQ6w) inspired this project.

## What is in this package

| Part | License | Origin and conditions |
|---|---|---|
| `placa-0.2` | GPLv3 | New design that used the schematic of Chrysler Scanner V2.40, by László Dániel, as a reference |
| `placa-0.3` | GPLv3 | Evolution of 0.2, with the same reference. The ready-made bench test file includes ESP-IDF, by Espressif, under the Apache 2.0 license |
| `codigo/programa-da-placa` | GPLv3 | Our own code. The ready-made binaries include ESP-IDF, by Espressif, under the Apache 2.0 license |
| `codigo/robos-de-teste` | GPLv3 | Our own test robots for the firmware and the circuit |
| `codigo/app` and the app installer | MIT | Modified version of [Agentic Car](https://github.com/Shreyamkmr/AgenticCar), by Shreyam. Keep `LICENSE` and `THIRD_PARTY_NOTICES.md`. The installer also carries the board firmware as a separate file, under GPLv3 |
| `codigo/computador` and the Windows program | MIT | Built on the app's code. Its libraries and Java have their own licenses, listed in [FONTES.txt](codigo/computador/FONTES.txt). The Java source code is at [adoptium.net](https://adoptium.net/) |
| `docs/en/technical/claude-guide.md` and its Portuguese version | GPLv3 | Adapted from the instructions of [xj-scanner](https://github.com/MZULALI/xj-scanner), by Muhammad Zulali |
| Other texts | GPLv3 | Our own texts, with sources cited |
| `referencias/chrysler-scanner` | GPLv3 | Unchanged copies from [Chrysler Scanner](https://github.com/laszlodaniel/ChryslerScanner), by László Dániel |

## Chrysler Scanner: what is open

- **V1.44: open.** The schematic, parts list and firmware source are in the repository, under GPLv3. The source code says "version 3 or later".
- **V1.44 manufacturing files:** the author published the Gerbers on September 1, 2020 and removed them on June 13, 2021, without giving a reason. They remain in the [repository history](https://github.com/laszlodaniel/ChryslerScanner/tree/8c0101fd631d245c8af237dc69ea631d8f6de7a0/PCB/V144). Out of respect for the removal, this package does not republish them: it only carries this link.
- **V1.40 on PCBWay:** the [Gerbers there](https://www.pcbway.com/project/shareproject/Chrysler_CCD_SCI_Scanner_V1_40.html) use another license, CC BY-NC 4.0, which forbids commercial use. They are not in this package.
- **V2.40:** the schematic is public, under GPLv3. The manufacturing files were not published, and the last open source code of the V2 firmware is from 2023. The newer binaries are not here, because their source was not published with them.

## Only cited, with a link

| Project | License | Use |
|---|---|---|
| [CCDBusTransceiver](https://github.com/laszlodaniel/CCDBusTransceiver) and [CCDLibrary](https://github.com/laszlodaniel/CCDLibrary) | GPLv3 | Voltages and operation of the CCD network |
| [tj-cluster](https://github.com/sgmiller/tj-cluster) | MIT | Message comparison |
| [sigrok-ccd-pd](https://github.com/majekw/sigrok-ccd-pd) | GPLv2 | Reading CCD with a logic analyzer |
| [CAN-CCD_bus](https://github.com/xerootg/CAN-CCD_bus) | None found in the repository | Message comparison |
| [Bord](https://github.com/smiromania/obd) and [obd2-mcp](https://github.com/shoka-jp/obd2-mcp) | MIT | Alternatives that use a common adapter |
| [Stream Lab - Tech video](https://www.youtube.com/watch?v=PIX5y6LZQ6w) | Author's rights | Inspiration for the project. No image or excerpt was copied |
| Service manual and ISO 9141-2 standard | Owners' rights | Cited only. Do not include them in copies of this package |

The database of Chrysler's diagnostic tool (DRB III) was neither used nor included.
