# Shouter

Shouter is an Android app that lets supported AI conversations trigger three commands. It has two separate automation paths:

- **External apps:** Android Accessibility Service reads supported app windows and uses each app's UI.
- **Internal browser:** Shouter owns its WebViews, reads website DOM through JavaScript evaluation, and exposes page content and controls as native Shouter UI. It does not use Android accessibility to inspect its own browser panels.

## External app targets

- **GPT Android:** native ChatGPT Android app (`com.openai.chatgpt`).
- **GPT Web:** ChatGPT opened in Chrome on Android (`com.android.chrome`).

External app support uses app-specific profiles through one Accessibility Service. The exact controls exposed by each app can change when that app updates. Do not treat internal-browser DOM automation and external-app accessibility automation as the same implementation.

## Commands

Every separate command must have a fresh UUID v4. The same command keeps the same ID when it is observed again.

```text
//Shouter-ImDeactivating id=550e8400-e29b-41d4-a716-446655440000
//Shouter-NotifyButContinue id=550e8400-e29b-41d4-a716-446655440001 (message)
//Shouter-NotifyOwner id=550e8400-e29b-41d4-a716-446655440002 (message)
```

- **ImDeactivating:** insert and send `Wake up and read` in the app where the command was found.
- **NotifyButContinue:** notify the owner, then insert and send `Wake up and read` in that same app. Shouter remains enabled.
- **NotifyOwner:** notify the owner, then turn Shouter off.

## Internal browser workspace

- Starts with zero browser profiles. The user adds profiles when needed.
- Each browser profile has an isolated AndroidX WebKit named profile, so different profiles can sign into the same site with different accounts.
- Profile labels and the last visited URL are stored by Shouter; cookies and supported website storage belong to the WebKit profile.
- The workspace can expand multiple browser panels and has no artificial profile or panel-count cap. Panels are currently arranged vertically. Android may still reclaim WebView renderer memory under system pressure.
- A panel can be collapsed to release its WebView while retaining its profile's website data and last URL.
- The **Manage** action collapses active panels before opening profile management, allowing profiles to be removed after their WebViews are released.
- If the installed Android System WebView does not support multi-profile mode, Shouter blocks the internal browser rather than silently sharing logins.

The internal browser interprets pages through their DOM using `WebView.evaluateJavascript`. It can read visible text and common controls, click controls, fill supported inputs, and scroll. It does not expose a JavaScript-to-native bridge to website code.

## Build

The Android project is in `android/`. Build a debug APK with:

```bash
gradle -p android :app:assembleDebug
```

GitHub Actions builds and uploads the debug APK. A permanently signed release APK is produced only when the repository's original release-signing secrets are configured. Preserve the same keystore, key alias, and passwords used for previously installed Shouter builds if the release must update those installations.

## Verification status

A successful CI build proves that the project compiles; it does not prove browser profile isolation, login persistence, website automation, or memory behavior on a physical tablet.

The internal browser still requires real-device testing on the target Galaxy Tab SM-T505N, including:

1. Create two profiles and sign into the same website with different accounts.
2. Close and reopen Shouter and verify both sessions remain separate.
3. Remove one profile and confirm the other profile remains signed in.
4. Open multiple panels, exercise commands, and observe memory use and renderer recovery.
5. Verify command insertion and Send behavior on supported AI websites.

Keep verified external-app behavior isolated from internal-browser changes.
