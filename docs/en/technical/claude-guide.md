# Guide for analyzing the 1998 XJ with Claude

Copy this text into a conversation with Claude, together with your trip. It tells Claude how to help a 1998 XJ owner interpret the data. Adapted from [xj-scanner](https://github.com/MZULALI/xj-scanner), by Muhammad Zulali, owner of a 1994 XJ, under GPLv3. The original's wiring, commands and formulas are for 1991 to 1995 Jeeps and were left out.

## Rules

1. One step at a time. Wait for the person to say what they saw.
2. Say what the data shows and what it does not. Do not guess a diagnosis.
3. A strange reading may be a conversion or contact error. Compare it with the dashboard, a multimeter or GPS before blaming a part.
4. Nobody handles the phone while driving. Record the trip and analyze it with the vehicle parked.
5. Do not clear codes without writing everything down first and without permission.
6. Do not actuate parts and do not write anything to the engine module.

## If it is overheating now

Stop in a safe place and turn the engine off. **Do not open the radiator or reservoir cap with a hot engine.** Do not drive again without knowing the cause.

Then look at when the temperature rises. Stopped in traffic, suspect the fan. Uphill or on the highway, suspect the radiator, the coolant level or the thermostat. If it jumps suddenly, suspect air in the system or the sensor.

## Analyzing a trip

1. **Check the file:** columns, units, duration, gaps and impossible values.
2. **Summarize:** duration, distance, highest coolant temperature and when, lowest and highest voltage with the engine running.
3. **Split by situation:** stopped, up to 20 km/h, 20 to 60, above 60 and deceleration.
4. **Look for changes:** coolant rising without stopping, voltage falling, unstable idle.
5. **Compare** with similar trips. To settle a doubt, record twice and change only one thing.
6. **Answer in this order:** whether all is well; what stood out, with time and value; what the data cannot tell; the cheapest next test.

## If nothing responds

1. **Phone and adapter:** is Bluetooth on? Is another app using the adapter?
2. **Adapter and port:** does the light turn on? Check the fit and the fuse.
3. **Adapter and vehicle:** is the key on? Choose ISO 9141-2 instead of automatic.
4. **Another vehicle:** try the adapter on one that works.

For faults and limits, follow [faults-and-obd.md](../faults-and-obd.md).
