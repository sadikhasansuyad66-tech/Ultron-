# ULTRON AI — Android companion

This Android Studio project wraps the existing hosted ULTRON AI web app and adds a microphone foreground service.

## Open and build
1. Open the `android` folder in Android Studio (Giraffe or newer).
2. Use JDK 17 and allow Gradle sync.
3. Build > Build APK(s), then install the debug APK on the phone.
4. Open ULTRON AI, grant microphone permission, and allow notifications.
5. In the web app Settings > Voice Assistant, tap **Start Siri Wake Word**. The ongoing notification indicates the microphone service is active. Tap **Stop** to end it.

## Current implementation notes
- MainActivity loads the existing GitHub Pages app: https://sadikhasansuyad66-tech.github.io/Ultron-/
- A native foreground microphone service uses Android SpeechRecognizer, detects “Hi Siri” and “Hey Siri”, and forwards a recognized command into the existing page.
- This is an initial bridge/prototype, not a dedicated offline hotword engine. Android SpeechRecognizer may depend on network/device speech services and may stop or be throttled on some devices, especially with screen off, battery saver, force-stop, or vendor background restrictions.
- The service must be started by the user while the app is visible. Android displays a persistent microphone notification. It cannot guarantee wake-up after force-stop or reboot.
- For reliable offline, low-power hotword detection, replace SpeechRecognizer with a dedicated on-device wake-word engine/model and complete its licensing/configuration. Do not add an API secret to the web page or repository.

## Permissions
Microphone, foreground service, foreground-service microphone type, and notifications are requested/declared. Android may require the user to grant microphone permission and notification permission explicitly.


## Native phone commands
When ULTRON is installed as the Android APK, say **“Hi Siri”** or **“Hey Siri”** followed by:
- “Flashlight on” / “টর্চ জ্বালাও” — requests Camera permission once, then toggles the torch.
- “Flashlight off” / “টর্চ বন্ধ” — turns the torch off.
- “Volume up” / “ভলিউম বাড়াও” and “Volume down” / “ভলিউম কমাও” — adjusts media volume with Android's volume UI.
- “Wi-Fi settings” / “Bluetooth settings” — opens the corresponding Android settings page; Android still requires the user to make the final change.

These native controls are not available in ordinary Chrome/GitHub Pages. They run only inside the installed Android companion app.