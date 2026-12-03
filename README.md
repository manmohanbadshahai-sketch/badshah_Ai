# BADSHAH AI v1.5 (Android, Kotlin + Jetpack Compose)

The whole app (UI, spoken replies, Gemini replies) is in English. You can still SPEAK to it in Hindi, English or Hinglish.

## How to build the APK
**A) Android Studio (PC):** File > Open > select this folder > let it sync > Build > Build APK(s).
APK: app/build/outputs/apk/debug/app-debug.apk -> copy to the phone and install.

**B) No PC?** Upload this folder to a GitHub repo. Actions tab > "Build APK" > Run workflow.
When it finishes, download the "BadshahAI-debug-apk" artifact.

## First run on the phone
1. Open the app and allow everything in the Setup card.
2. Log in with your name and Gemini API key.
3. Turn the Assistant service ON (a mic notification will appear).
4. OPPO: remove battery optimisation, turn Auto-start ON, and allow "Display pop-ups while running in background".

## Gemini
- Login verifies the key with a normal Google request (`models.list`), exactly like the PC Badshah.
- Chat uses the Gemini Live model `gemini-2.5-flash-native-audio-preview-12-2025`. If Live fails, a normal text request (`gemini-2.5-flash`) is used so you still get an answer.

## What it can do (speak in Hindi / English / Hinglish)
- Open apps ("open WhatsApp"), call contacts ("Papa ko call karo", "SIM 2 se call karo").
- WhatsApp calls, video calls and messages ("Papa ko message bhejo ki main aa raha hoon"); reads incoming messages and lets you reply by voice.
- Announces incoming and missed calls. Badshah NEVER answers or rejects a call.
- Music: "gaana bajao" uses the phone's default music app first; "YouTube pe <song> bajao" plays on YouTube; "Spotify pe <song> bajao" plays on Spotify.
- Flashlight, alarm, timer, reminder, battery, volume, notes, "yaad rakho" memory, busy mode, phone lock.
- Battery alerts at 20 / 10 / 5 % and when full.

## Changes in v1.5
- Fixed: Gemini Live replies arrive in WebSocket binary frames, which v1.4 ignored, so the key was never accepted. Both frame types are handled now.
- Fixed: key verification now uses the same check as the PC version.
- Fixed: "play music on YouTube" was caught by the generic "resume music" command; it now goes to YouTube.
- Fixed: errors no longer show a bare "null"; they show the exception name.
- The entire project (UI text, spoken replies, Gemini prompt, comments) is now English.
