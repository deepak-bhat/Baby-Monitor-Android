# Baby Monitor

A simple, private baby monitor for two Android phones. One phone watches the baby, the other shows you live video and sound. It works over your home Wi-Fi: no account, no cloud, no subscription, and nothing leaves your network.

- **Baby phone**: streams its camera and microphone. It keeps running with the screen off.
- **Parent phone**: finds the baby phone automatically, shows live video with sound, and reconnects by itself if the connection drops.
- Protected by a 6-digit PIN.

## What you need

- Two Android phones (Android 8.0 or newer)
- Both connected to the **same Wi-Fi network**
- A charger and a stand or mount for the baby phone

## Install

1. On each phone, download the latest `app-debug.apk` from the Releases of this repository.
2. Open the downloaded file.
3. If Android asks, allow installs from that source (your browser or Files app). Then tap **Install**.
4. If Play Protect shows a warning about an unknown developer, choose **Install anyway**. The app isn't on the Play Store.

Install the same APK on both phones.

## Set up the baby phone

1. Open the app and tap **This is the BABY phone**.
2. Tap **Start monitoring** and allow camera, microphone and notification access.
3. Note the 6-digit **PIN** on screen.
4. Prop the phone up facing the baby and plug it into a charger. Streaming uses a lot of battery.
5. You can turn the screen off. Monitoring continues in the background, and a notification shows it is on.

Tip: if monitoring stops after a while, open the app's battery settings (there is a button on the baby screen) and set the app to **Unrestricted**.

## Watch from the parent phone

1. Open the app and tap **This is the PARENT phone**.
2. Enter the PIN shown on the baby phone.
3. Tap the baby phone when it appears in the list.
4. You'll see live video and hear the baby through the speaker. Turn the volume up.

The next time you open the parent screen, it reconnects to the same baby phone automatically. Tap **Disconnect** to stop watching.

To stop the baby phone, open the app on it and tap **Stop monitoring**, or use the **Stop** button in its notification.

## If the baby phone doesn't show up

- Check that both phones are on the same Wi-Fi network.
- Make sure monitoring is started on the baby phone.
- On the parent screen, type the address shown on the baby phone (for example `192.168.1.23`) under **Connect by address**.

## Privacy and security

- Video and audio go directly from one phone to the other over your Wi-Fi and are encrypted.
- The PIN is never sent over the network. The phones prove they know it with a challenge-response check.
- Only one parent phone can watch at a time.
- This version is meant for home Wi-Fi only. Don't use it on public networks.

## Known limitations

- The parent phone stops playing sound when its screen is off or the app is in the background.
- No cry or noise alerts yet.
- Works only on the same Wi-Fi, not over mobile data.

## Built with

Kotlin, Jetpack Compose, WebRTC and WebSockets.
