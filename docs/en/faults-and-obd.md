# Common faults of the 1998 XJ and how to see them over OBD

Useful with any OBD2 reader, not only with this project.

Web research for the 1998 XJ 4.0, done on December 27, 2026. The reader points to suspects. Replace a part only after the test shown here.

"Direct" means the data shows the problem. "Clue" means other causes give the same sign.

| Fault | What the reader shows | Type | How to confirm |
|---|---|---|---|
| Overheating | Coolant at 110 °C (230 °F) or more for over 1 minute; at 115 °C (239 °F), stop | Direct | Level with a cold engine, leaks, cap, belt |
| Electric fan or fan clutch | Coolant rises when stopped and drops when moving | Clue | See whether the fan turns on near 106 °C (223 °F) and with the A/C on; fuses |
| Clogged radiator or low level | Coolant rises uphill or on the highway | Clue | Radiator flow and pressure test |
| Thermostat stuck open | Coolant below 88 °C (190 °F) after 15 minutes; P0125 or P1281 | Clue | Replace the thermostat |
| Temperature sensor | P0117 or P0118; impossible value | Direct for the circuit | With a cold engine, coolant and air should read almost the same |
| Crankshaft position sensor (CKP) | P0320 or P1391; zero rpm while moving or cranking | Direct, when it appears | Normal while cranking is 100 to 500 rpm. It can fail hot without storing a code |
| Camshaft position sensor | P0340 or P1391 | Direct for the circuit | Connector and harness before the part |
| Spark plug, wire, cap, rotor or coil | P0300 to P0306; P0351 | Clue | Swap plug and wire to another cylinder and see whether the code follows |
| Fuel injector | P0201 to P0206 | Direct for the circuit | A clogged injector does not set its own code |
| Vacuum leak | High fuel trim at idle that disappears at 2,500 rpm; P0171 or P1294 | Clue | Hoses and intake manifold |
| Fuel pump, filter or pressure | Fuel trim rises under load; P0171 | Clue | Pressure gauge: 49.2 psi, plus or minus 5 |
| Cracked exhaust manifold | High fuel trim with noise when the engine is cold | Clue | Soot and ticking or hissing |
| Oxygen sensor | P0131 to P0135; voltage not moving | Clue | Heater fuse and wiring |
| Catalytic converter | P0420 | Clue | Fix misfires and exhaust leaks first |
| Throttle position sensor (TPS) | P0121 to P0123; value that jumps | Direct for the circuit | 0.26 to 0.95 V released and about 4.5 V at full throttle |
| Idle control (IAC) | P0505 or P1294; unstable rpm | Clue | Clean the throttle body and the valve |
| Manifold pressure (MAP) | P0107, P0108, P1296 or P1297 | Clue | Key on, engine off: it should read the local air pressure |
| Alternator or battery | Below 13 V or above 15.2 V with the engine running; P0622, P1594 or P1682 | Direct for the symptom | Multimeter at the battery, belt, cables and grounds |
| Speed sensor | P0500; zero speed while moving | Direct | Connector and sensor at the transfer case |
| Automatic transmission | P0700 | Clue | The transmission code needs another scan tool. Check the TPS first |

**OBD does not show** leaks, oil pressure, compression, suspension, brakes or most of the dashboard's electrical system.

## Brazilian gasoline

Gasoline blended with ethanol needs more fuel for the same amount of air. By our calculation, fuel trim can sit 10% to 15% positive in Brazil without a fault. Record the value while the vehicle is healthy and be suspicious when it rises 10 points above that. The same method works with any fuel.

## Measurement routine

1. Read and write down stored codes, pending codes and freeze frame data. Do not clear them.
2. Cold engine, key on: coolant and air almost equal.
3. While cranking, rpm should show as soon as the engine turns.
4. Record the warm-up until the coolant temperature settles.
5. Warm engine: 2 minutes at idle and 1 minute at 2,500 rpm. Compare the fuel trims.
6. Drive for 20 minutes, with traffic and a climb, recording everything.
7. Repeat every month and after each repair.

## Sources

Service manual: [thermostat and fan](https://www.jcherokee.com/description_and_operation-901.html), [self-tests](https://www.jcherokee.com/monitored_systems-2200.html), [fuel pressure](https://www.jcherokee.com/diagnosis_and_testing-1584.html). Codes: [Cherokee Forum list](https://cherokeeforum.com/f2/diagnostic-code-list-78108) and [Wrangler and Grand Cherokee list](https://www.oocities.org/dtmcbride/home_garden/auto/obd_dtc_jeep.html). Cases: [1998 XJ that dies hot without a code](https://www.cherokeeforum.com/f2/when-warm-4-0l-engine-stumbles-then-dies-then-wont-start-251036/), [1998 XJ TPS](https://www.cherokeeforum.com/f2/98-xj-multiple-issues-230162/), [transmission and TPS](https://naxja.org/threads/98-xj-tps-p0122-and-p0700.1169272/post-246793105).

The 110 °C and 88 °C limits and the voltage ranges are choices of this project, not factory values. Forum reports are owners' opinions.
