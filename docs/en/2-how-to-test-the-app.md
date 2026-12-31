# How to test the app

The app is in English and Portuguese. It opens in Portuguese on phones set to Portuguese and in English on all others. To change it, use **Idioma · Language** in the **Car** tab. For metric or imperial, use **Units** in the same tab; until you choose, they follow the phone's country. The app calls the adapter "reader".

![Three app screens: dashboard, check-up with possible faults, and trip analysis](../imagens/app-screens-simulated.png)

*Real screens of app 1.8.0, with simulated data: dashboard, check-up and trip analysis. No vehicle was read. This simulation uses our board; a common adapter shows less, without oil pressure or fuel level. The "(?)" marks readings not yet confirmed on a vehicle.*

## What you need

- A phone with **Android 8** or newer.
- A Cherokee XJ with an OBD2 port. The app's limits were chosen for the 1998 4.0. If yours is another year, tell us how it went.
- An **ELM327** compatible adapter with **classic Bluetooth** that supports **ISO 9141-2**.

**Be careful when buying the adapter:** Wi-Fi adapters and those that are Bluetooth LE only (also called BLE or 4.0, often sold for iPhone) do not work with this app. Ask the seller whether it shows up in Android's Bluetooth list for pairing.

## 1. Explore without the vehicle

1. On the phone, open `instalar/cherokee-xj-1.9.0.apk`. Android will ask for permission to install an app from outside the store.
2. In the **Car** tab, turn on **Test mode**, near the bottom of the screen.
3. In the adapter list, choose **Simulated Cherokee** and tap **Connect**.
4. Look through the tabs. The numbers are made up.
5. Turn **Test mode** off before going to the vehicle.

This alone already helps: tell us whether the app opened, your phone model and what was confusing.

## 2. Connect to the vehicle, parked

1. With the key off, plug the adapter into the OBD2 port.
2. Turn the key on without starting the engine.
3. Pair the adapter in Android's Bluetooth settings. The PIN is usually 1234 or 0000.
4. In the app, choose the adapter and tap **Connect**.
5. With a cold engine, check that the coolant temperature is close to the outside temperature.
6. Start the engine. Compare engine speed and temperature with the gauges until the engine warms up.

Start the engine in an open area. Do not use another diagnostic tool at the same time.

## 3. Drive a little

1. Check that the strip at the top of the app says **Watching**.
2. Leave the phone on its mount and do not handle it while driving.
3. Afterwards, with the vehicle parked, compare the recorded speed with a GPS.

**If the app and the dashboard disagree, trust the dashboard.**

### Did you repair something? Compare before and after

Since 1.9.0, the app compares two trips. Record one before the repair and another after it. In the **Check-up** tab, open the newer trip and tap **Before and after: compare with…**. It shows what is gone, what got better or worse, the next suspect, a cheap test before replacing a part and what is still missing.

- **What to record:** in both trips, with the engine warm, make three pulls with the pedal to the floor, about 10 seconds each, starting from the same speed. Do it only somewhere safe, within the speed limit, with no one touching the phone. Skip it if the vehicle is overheating or has any brake, steering or tire problem.
- **To try it without the vehicle:** with **Test mode** on, record one trip with **Own board, simulated, weak with the pedal down** and another with **Own board, simulated, after the repair**.
- **What it is worth:** it has only been tested with simulated trips. The result is a clue, not a diagnosis.

![Two comparison screens: one trip that got worse and one that got better](../imagens/comparison-simulated.png)

*Real screens of app 1.9.0, with simulated trips. No vehicle was read.*

## 4. Remove the adapter

When you finish, unplug the adapter. The port is always powered, and the adapter can drain the battery of a parked vehicle.

## If it does not connect

| What happens | Try |
|---|---|
| The adapter does not show up in Bluetooth | See whether its light turns on. If not, check the fit and the port's fuse |
| It shows up, but the app does not connect | Close other apps that use the adapter |
| It connects, but brings no data | Check that the key is on. Try the adapter on another vehicle |

Write down what happened, even if you did not solve it. An adapter that does not work is a result too.

## What to report

Send it through the [report form](https://github.com/Dhk-Gasda/cherokee-xj-reader/issues/new/choose). It needs a free GitHub account, and what you send is public. If you came from a group or forum, you can also answer there.

Copy and fill in:

```
XJ year and engine:
Transmission:
Phone and Android version:
App version, language and units:
Adapter brand and model:
Did it connect? Which protocol was shown?
Data that appeared:
Data that did not appear:
What differed from the dashboard:
What was confusing, or what you would change:
```

## Before sending a file or a photo

- Trips store **where you have been**. Since 1.8.2 they stay out of Android's cloud backup. If you used an older version, update.
- The app can show the **VIN**, and the network log may contain it.
- Do not post these in a group or forum. A screenshot without the VIN is usually enough.
- Keep **Internet access** off during the tests.
