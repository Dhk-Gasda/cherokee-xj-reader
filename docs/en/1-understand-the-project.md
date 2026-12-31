# Understand the project

## The problem

The 1998 Cherokee XJ has electronic modules that talk to each other, but it shows the owner very little of that. The dashboard has gauges and lights. When the check engine light comes on, you need a tool to find out why.

## The idea

Connect a reader to the vehicle's diagnostic port and send the data to a screen that explains what it means.

```
                    ┌─ common OBD2 adapter ─ Bluetooth ─┐
Cherokee ─ OBD2  ───┤                                   ├─ phone app
           port     └─ project board ─────── Bluetooth ─┘
                              └──────────── USB ────────── Windows program ─ Claude (optional)
```

You use **one** of the two: the common adapter, which you can already buy, or the project board, which has not been manufactured yet.

## What each path shows

| Data | Common adapter | Project board |
|---|---|---|
| Engine speed, vehicle speed, coolant temperature | Yes | Yes |
| Battery and alternator | Yes | Yes |
| Standard engine fault codes | Yes | Yes |
| Faults stored on Chrysler's own line | No | Yes, as a clue |
| Oil pressure and fuel level | No | Yes, to be confirmed |
| Recording trips without the phone nearby | No | Yes, about 70 hours by calculation |
| Transmission module | No | Not yet |

The table says what the software was made to show. What each Cherokee really delivers will only be known by testing on the vehicle.

## What the app does

- **Car:** connects to the adapter, shows the main numbers and sounds temperature and battery alarms.
- **Dashboard:** gauges for a phone on a mount.
- **Check-up:** reads the codes, explains what they may mean and says what to check first. Since 1.9.0, it also compares two trips, before and after a repair.
- **Logbook:** maintenance, refueling, fuel use and cost.
- **Analysis:** replays a recorded trip, with charts and a map.

## Do I need artificial intelligence to use it?

No. The app, the board and the Windows program work without it. If you use Claude, you can choose to let it read your trips to answer questions. In the app, this is off by default.

## Words used in the documents

| Word | What it is |
|---|---|
| OBD2 | The vehicle's diagnostic port and the standard way to read the engine through it |
| ELM327 | The most common type of cheap OBD2 adapter |
| ISO 9141-2 | The OBD2 "language" expected on the 1998 XJ |
| CCD | Chrysler's internal network, where the modules and the dashboard exchange data |
| SCI | Chrysler's own line for talking to the engine module |
| PCM | The engine module, which controls injection and ignition |
| JTEC and SBEC3 | Two engine module families. The 1998 XJ should have the JTEC |
| Fault code | A letter and numbers the module stores when it notices a problem, such as P0320 |
| APK | The file that installs an app on Android |
| Firmware | The software inside the board |
| GPLv3 and MIT | Licenses. Both allow copying and changing; GPLv3 requires distributed versions to stay open |

## What is missing

1. Test the app on more phones and on real vehicles.
2. Measure the space around the OBD2 port and finish [board 0.3](4-the-board.md#board-03-under-review), which is smaller and sits directly on the port.
3. Review by an engineer, manufacture of one unit and bench testing.
4. First test of the board on the vehicle, listening only.
