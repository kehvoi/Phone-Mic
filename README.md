# PhoneMic: use your Android phone as your PC mic

The phone app streams its mic to the PC. The PC receiver plays the audio into
VB-Audio Virtual Cable, and Fortnite (or Discord, Zoom...) uses **CABLE Output** as the mic.
Your Bluetooth headset then only plays sound, so it stays in full stereo quality.

## One-time setup on the PC

1. Install **VB-Audio Virtual Cable** (free): https://vb-audio.com/Cable/
   Run the installer as administrator, then restart the PC.
2. Install **Python** from https://python.org (tick "Add python.exe to PATH").
3. Open Command Prompt and run:  `pip install sounddevice`
4. In Windows Sound settings, keep your **Captain 370** as the default *output*.
   Don't make "CABLE Input" your default speaker.

## Build and install the app

1. Open Android Studio → **File → Open** → choose the `PhoneMic` folder (the one with `settings.gradle`).
   Let Gradle sync. If Android Studio offers to upgrade the Android Gradle Plugin, accepting is fine.
2. On the phone: Settings → About phone → tap **Build number** 7 times → back to
   Developer options → turn on **USB debugging**.
3. Plug the phone in by USB, accept the prompt on the phone, then press **Run ▶** in Android Studio.
   (To get an APK file instead: Build → Build App Bundle(s) / APK(s) → Build APK(s).)

## Every time you play

**USB (best: least lag, no dropouts)**
1. Open PhoneMic on the phone → tap **Start**.
2. On the PC, double-click `PC\start_usb.bat`.

**Wi-Fi** (phone and PC on the same network)
1. Open PhoneMic → **Start** → note the IP it shows.
2. Double-click `PC\start_wifi.bat` and type that IP. If Windows Firewall asks, allow Python.

**In Fortnite:** Settings → Audio → Voice Chat
- Voice Chat Input Device: **CABLE Output (VB-Audio Virtual Cable)**
- Voice Chat Output Device: your **Captain 370**

## Tips
- **Boost** slider in the app: raise it if friends say you're quiet. If you sound
  distorted, lower it.
- **Voice chat mode** turns on the phone's noise and echo reduction. Leave it on for games.
- Keep the app open on screen while playing (it keeps the screen awake for you).
- Test it at https://mictests.com by choosing "CABLE Output" as the mic.
