# Windows program

It reads the project board over USB. **It does not work with a common OBD2 adapter.** Since the board does not exist yet, today the program is a way to explore the project with the simulated board.

![Program screen with simulated numbers](../imagens/windows-program-simulated.png)

*Real screen of the program, with the simulated board. The numbers are made up.*

## Explore without the board

1. Extract all of `instalar/cherokee-xj-windows-0.4.0.zip` into a folder of yours.
2. Open **Cherokee XJ.exe**. Nothing else needs to be installed.
3. Windows may show a blue warning, because the program does not have a paid signature. If you downloaded it from the project's official page, click **More info** and then **Run anyway**. If in doubt, do not open it.
4. Under **More options**, choose **Simulated reader board** and click **Connect to it**.

The program is in English and Portuguese, in the list at the top of the window. Next to it, choose metric or imperial units. Until you choose, both follow Windows.

To close it completely, use **Close the program**, also under **More options**.

## Compare before and after a repair

Since 0.4.0, open a trip in the **Trips** tab and pick the other one in **Before and after: compare with…**. The older trip counts as the one before. What to record is in [How to test the app](2-how-to-test-the-app.md#did-you-repair-something-compare-before-and-after). It has only been tested with simulated trips.

## Connect to Claude (optional)

The **Claude** tab shows the steps. You need the Claude app for Windows. In its settings, under extensions, install `claude\cherokee-xj.mcpb` from the program folder. Keep Cherokee XJ open while you ask questions. If you update the program, install the extension again too.

What Claude reads goes into the online conversation, like any text you type there. It can only look things up: it does not clear codes or write anything to the vehicle.

## With the board, in the future

The full instructions are in the `README.txt` that comes with the program. In short:

1. Plug the board into the OBD2 port and turn on its **LIGA** (power) switch.
2. Connect the board's USB-C to the computer with a cable that carries data.
3. Turn the key on. The program finds the board by itself and brings in the trips it recorded.

- **Run the laptop on battery, without the charger**, because the USB cable joins the vehicle's ground to the computer's.
- The board talks to one device at a time.
- Unplug the cable when you finish. While it is connected, the board does not sleep.
- Trips are stored in the `CherokeeXJ` folder of your Windows user. Deleting that folder deletes them from that computer. If the trips file is found damaged, the program keeps it there under another name, tells you and starts a new one.
