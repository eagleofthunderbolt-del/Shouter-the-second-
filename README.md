# Shouter

Shouter is a small Android app that watches supported AI apps for three commands and performs the requested action.

## First targets

- **GPT Android:** native ChatGPT Android app (com.openai.chatgpt).
- **GPT Web:** ChatGPT opened in Chrome on Android (com.android.chrome).

Both are handled by one Android Accessibility Service. There is no Chrome extension in this Android design.

## Commands

Every separate command must have a fresh UUID v4. The same command keeps the same ID when it is observed again.

```text
//Shouter-ImDeactivating id=550e8400-e29b-41d4-a716-446655440000
//Shouter-NotifyButContinue id=550e8400-e29b-41d4-a716-446655440001 (message)
//Shouter-NotifyOwner id=550e8400-e29b-41d4-a716-446655440002 (message)
```

- **ImDeactivating:** insert and send `Wake up and read` in the app where the command was found.
- **NotifyButContinue:** notify the user, then insert and send `Wake up and read` in that same app. Shouter remains enabled.
- **NotifyOwner:** notify the user, then disable Shouter.

## Simple design

- One Android Accessibility Service inspects all available app windows, including both windows during split-screen when Android exposes them.
- Two small app profiles identify the supported app and handle its UI.
- Shared Kotlin code parses commands, checks UUIDs and applies the command rules.
- The action is sent back through the same app profile and originating window that found the command.
- If a Context window full dialog appears, Shouter clicks New chat and retries the same pending activation message once in that app.

## Build

The Android project is in `android/`. Build a debug APK with:

```bash
gradle -p android :app:assembleDebug
```

GitHub Actions builds the debug APK on changes to the Android project and uploads it as an artifact.

## Current implementation limits

This is an initial Android implementation, not a verified working integration yet.

- GPT Android and GPT Web profiles currently share a generic accessibility-tree reader and composer/sender routine.
- The app-specific selectors have not yet been validated against the actual ChatGPT Android UI or ChatGPT in Chrome on the user's tablet.
- Chrome's accessibility tree may expose the page differently from the native app.
- Split-screen window visibility and context-full recovery have not yet been verified on the target tablet.
- Notification permission behavior and real-device interaction still need testing.
- Handled UUIDs are held in memory while the service process is running.

Do not treat a successful build as proof that either target integration works. Test the actual ChatGPT Android app first, then ChatGPT in Chrome on the target tablet.
