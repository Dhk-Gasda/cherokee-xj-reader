# App notes (version 1.9.0)

Android app for the 1998 Jeep Cherokee XJ 4.0, in `codigo/app`. It is an adapted version of [Agentic Car](https://github.com/Shreyamkmr/AgenticCar), by Shreyam (MIT license).

> **Not tested on a vehicle yet.** Version 1.7.0 has been opened on one phone; data reading has only been tested with a simulated Cherokee. We do not know which data the 1998 XJ really answers. The app does not replace the dashboard gauges.

## What it does

- **Car:** connects to the adapter, shows the main numbers and sounds the overheating and battery alarms.
- **Dashboard:** gauges for a phone on a mount.
- **Check-up:** reads fault codes, freeze frame data, OBD-II self-tests and the engine's behavior during the trip, and says what may be wrong and what to check first.
- **Logbook:** maintenance by mileage and date, refueling, fuel use and cost per trip.
- **My car:** tells the app the year, the engine (original, turbo or other modification) and what controls it (original module or FuelTech, a Brazilian aftermarket ECU). Each trip stores how the engine was, and the check-up compares a modified engine with the trip marked for the original one.
- **Analysis:** replays a recorded trip, with charts and a map.

The app only reads. It does not clear codes or send adjustment commands to the vehicle.

## Adapter

It must be **classic Bluetooth** (serial profile, SPP), compatible with ELM327 and with **ISO 9141-2**. Common adapters that are Bluetooth LE only or Wi-Fi do not work.

The app can also read the **project board** (`XJ-Leitor`) over Bluetooth LE. The board combines standard OBD2 with the vehicle's CCD network, which carries oil pressure and fuel level and may carry the odometer, target idle speed and cruise control. **The board does not exist yet:** only the simulated board was used in the tests, and the Bluetooth LE part has never run with a real device. The CCD formulas must be confirmed on the XJ, so oil and fuel appear with "(?)" and do not raise alarms.

- If the board or the vehicle network goes silent, the temperature leaves the screen instead of freezing at the last value.
- From the vehicle, the app only asks the board for readings. There is no command to transmit on the CCD network or to program modules.
- A tap on the board's BOOT button allows a new phone to pair for 2 minutes, with the blue light blinking. While asleep, the board does not show up in Bluetooth: turn the ignition on or tap BOOT.
- The GRAVAR (program) switch is physical and sits on the board. The app only shows its position.
- **Vehicle network log** (shown with Test mode on): saves as CSV every message the board hears, including unknown ones and those with a wrong checksum. It serves to confirm on the XJ the formulas marked "to confirm". It takes effect on the next connection.
- **Chrysler's own line (SCI):** on connecting and every 10 minutes, the app asks the engine module for stored faults and about 20 values, with reads only. The check-up shows the faults that standard codes did not report, including those of the AW4 transmission noted by the engine module. The list of meanings is for the SBEC3 module of other Chryslers, and the 1998 XJ should have another one (JTEC). So each fault appears as a clue, and the values only appear when the coolant temperature and voltage read there match the standard reading. The transmission module itself is not read yet.
- **Trips without the phone:** the board records by itself when the app is not connected, and the app brings those trips in on the next connection, even with the vehicle parked. They have no fault codes, fuel trim or GPS. If the board lost power before that, the date appears as uncertain.
- **Languages, since 1.7.0:** Portuguese and English, under "Idioma · Language" in the Car tab. Until you choose, it follows the phone: Portuguese if the phone is in Portuguese, English otherwise. The change applies at once to screens, notices, spreadsheets and what Claude reads. What you typed is not translated. To add a language: a table like `text/English.kt`, an entry in `Language` and a `values-xx` folder. The tests flag text without a translation.
- **Units, since 1.8.0:** metric or imperial (miles, °F, psi and US gallons), under "Units" in the Car tab. Until you choose, they follow the phone's country. Everything is still recorded in metric: the choice only changes what is shown, including in spreadsheets and the check-up. The currency and the gasoline mixture used in the fuel estimate (12.8 in Brazil, 14.1 elsewhere) also follow the phone's country. Changing currency does not convert prices already entered. Oil pressure appears in psi in both systems.
- **Updating the board from the phone, since 1.8.0 (board with firmware 0.1.7):** the app carries the board firmware and sends it over Bluetooth, with the engine off, after a tap on the BOOT button. If the new one does not work, the board goes back to the previous one by itself. It has only run in simulation.
- **In 1.8.1:** a corrupted reply from the adapter no longer becomes an absurd battery voltage (such as 97 V) or a false overcharging warning in the check-up.
- **In 1.8.2:** trips, which store the places the vehicle has been, no longer go to Android's cloud backup. Neither does the vehicle network log. The maintenance diary and the settings still go, the diary in a copy of its own. A direct transfer between phones takes everything on Android 9 or newer, if the tool used follows Android's rules; on Android 8, trips are not transferred. The access codes for Claude never leave the phone. The trip spreadsheet no longer has a column of meaningless numbers.
- **In 1.9.0:** the check-up compares two trips, before and after a repair. It works by bands of 250 rpm, only with the pedal down and the engine warm, because the average of a whole trip hides faults that only appear under load. It shows what is gone, what got better or worse, the next suspect, a cheap test before replacing a part and what is still missing. Claude gets the same comparison (`get_comparison`). Two new simulations, "weak with the pedal down" and "after the repair", show how it looks. The cheap tests are common workshop practice; none has been done on this XJ yet.
- To see it without the board: in the Car tab, turn on "Test mode" and choose "Simulated reader board".

## Known limits

- The alarm levels (110 and 115 °C; 13.0 and 15.2 V) are choices of this project and can be changed in the app. According to the manual, the fan may turn on only at 106 °C.
- Brazilian gasoline, with up to 32% ethanol, changes the fuel trim. Mark a trip with a healthy vehicle as normal.
- Fuel use is an estimate until two full tanks have been recorded.
- With a turbo, the coolant alarm moves to 108 and 112 °C, also a choice of this project. The original pressure sensor stops near 1 bar, and the original oxygen sensor only says rich or lean: boost, exact mixture and knock need their own instruments.
- The adapter only talks to the original module. If a FuelTech replaces it, data and alarms may disappear. The app does not read FuelTech yet.
- The check-up limits are for the 1998 4.0.
- With a common adapter, oil pressure and fuel level do not appear.
- If the link to the adapter drops with the engine running, the app warns you, even when stopped. If the vehicle just goes silent while stopped, the app assumes the key was turned off and does not sound, unless GPS shows it moving for 1 minute.
- The strip at the top of every screen says "Watching" or "Not watching". Check it before driving off.
- With the key off, attempts to reach the vehicle space out to one per minute, to save battery. With the screen off, the phone may take longer than that.
- The app keeps the phone awake only while it reads the vehicle, with an active alarm or with the vehicle moving. The effect on battery life has not been measured.
- After 10 wrong Wi-Fi codes in 1 minute, there is a 1-minute wait. The codes are not included in backups: on a new phone, connect Claude again.
- Maintenance intervals come blank: use the ones in the service manual.

## Building

JDK 21 and Android SDK 37:

```
./gradlew testDebugUnitTest assembleRelease
```

The tunnel to Claude (`libcloudflared.so`) is built by `tools/cloudflared` and stays in `app/src/main/jniLibs/arm64-v8a/`.

To sign with your own key, create `keystore.properties` with `storeFile`, `storePassword` and `keyAlias`. An update only installs over the app if it uses the same key, so your build will not install over the official one.

## Where to add things

- Fault codes: `app/src/main/java/com/example/agenticcar/checkup/DtcTable.kt`
- Fault signs in the data: `checkup/Checkup.kt`
- Engine profiles: `data/VehicleSettings.kt`
- Simulated vehicle: `service/SimulatedCherokeeLink.kt`
- Chrysler's own line: `protocol/sci/`
- Project board: `protocol/board/` (frames), `protocol/ccd/` (network formulas) and `service/board/` (connection and simulated board)

License: [MIT](../../../codigo/app/LICENSE). Third-party components: [THIRD_PARTY_NOTICES.md](../../../codigo/app/THIRD_PARTY_NOTICES.md).
