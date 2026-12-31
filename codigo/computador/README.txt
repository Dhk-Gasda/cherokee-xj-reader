CHEROKEE XJ ON THE COMPUTER, version 0.4.0

Instruções em português: LEIA-ME.txt

Reads the Cherokee through our own board, connected to the computer by USB, and lets Claude look at the readings.
Versions 0.1.0 and 0.2.0 have run on a real Windows computer. The program has not run yet with the real board or in the car.


INSTALL

1. Extract the whole .zip file to a folder of yours, for example Documents\Cherokee XJ.
2. Open "Cherokee XJ.exe". There is no need to install Java or a driver.
3. Windows may show a blue warning, because the program has no paid signature. Click "More info" and then "Run anyway".
   Only do this with the file downloaded from the project's official page.

Language: English or Portuguese, in the list at the top of the window. Until you choose, it follows Windows.
Units: metric (km, °C, kPa) or imperial (miles, °F, psi), in the list next to it. Until you choose, they follow the country set in Windows.

To explore without the board: under "More options", choose "Simulated reader board" and click "Connect to it".


USE IT WITH THE CAR

1. Plug the board into the OBD socket and turn on its LIGA (power) switch.
2. Connect the board's USB-C to the computer with a cable that carries data.
3. Turn the ignition on. The program finds the board by itself and copies the trips it recorded.

- Run the computer on battery, with the charger unplugged. With the charger, a current may flow through the cable between
  the car and the wall socket.
- The board talks to one device at a time. Opening it here takes the board from the phone, and opening it on the phone takes it from here.
- The temperature and battery alarms show on the screen and beep. The browser only plays the sound after a click on the page.
- When you finish, unplug the cable. While it is connected, the board does not sleep.
- Closing the window during a trip does not stop the recording: the program goes on until the trip ends. To close it
  for good, use "Close the program", under "More options".


COMPARE BEFORE AND AFTER A REPAIR

In the "Trips" tab, open a trip and pick the other one in "Before and after: compare with…". The older one counts as the one before.
The program compares by band of engine speed, only with the pedal down and the engine warm, and shows what is gone, what changed, the next
suspect, a cheap test before replacing a part and what is still missing. For this to work, in both trips make three pulls with the pedal to
the floor, about 10 seconds each, starting from the same speed, somewhere safe and within the speed limit.


CONNECT TO CLAUDE

You need the Claude app for Windows. With Cherokee XJ open, the "Claude" tab shows the steps and the path of the file:
in Settings, Extensions, install "claude\cherokee-xj.mcpb". Then just ask, for example "how did the Cherokee do on the last trip?".

- Cherokee XJ must be open when you ask.
- What Claude reads goes to its conversation on the internet, like any text you type there.


WHAT IT DOES NOT DO

It only reads. It does not clear codes, move parts or write to any module. That also applies to what Claude asks for.


WHERE THE DATA IS KEPT

In the CherokeeXJ folder of your user (C:\Users\your name\CherokeeXJ). Deleting that folder deletes the trips on this computer.
Trips recorded by the phone stay on the phone; the board's trips go to both. If something goes wrong, the registro.txt file
in that folder helps to find out why.
If the trips file is found damaged, the program keeps it in the same folder as viagens-com-defeito-(date).db, says so on the screen and starts another.

Needs board program 0.1.6 or newer. It works with 0.1.5, but if you close the program with the cable connected, the board does not
go back to recording alone.
