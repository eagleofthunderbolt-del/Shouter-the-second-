# Shouter Architecture

Keep it small: one Android Accessibility Service, two app profiles, and shared command logic.

```text
ChatGPT Android ─┐
                 ├─> One Accessibility Service
ChatGPT in Chrome┘             |
                               v
                       App profile selected
                               |
                               v
                      Shared command logic
                               |
                               v
                    Action through same profile
                               |
                               v
                      Same app that sent command
```

## What each part does

- **Accessibility Service:** observes the active app and reads its accessible UI tree.
- **App profile:** recognizes the target app, finds commands in its UI, and knows how to enter and send text in that app.
- **Shared command logic:** parses commands, checks UUIDs, sends notifications, and chooses the required action.

The profile that finds a command is also the profile used to perform the action. A command found in ChatGPT Web must be answered in ChatGPT Web, not in the native ChatGPT app. The originating window ID is retained for the action and its retry.

## Targets

- GPT Android: `com.openai.chatgpt`
- GPT Web in Android Chrome: `com.android.chrome`

Both targets use the same Android Accessibility Service. No Chrome extension is used in this Android design. The service inspects all available accessibility windows rather than relying only on the focused window, so it can observe both apps during split-screen when Android exposes both windows.

## Command behavior

| Command | Behavior |
| --- | --- |
| `//Shouter-ImDeactivating` | Insert and send `Wake up and read` in the originating app. |
| `//Shouter-NotifyButContinue (message)` | Notify the user, then insert and send `Wake up and read` in the originating app. Keep Shouter enabled. |
| `//Shouter-NotifyOwner (message)` | Notify the user, then disable Shouter. |

Each separate command has a fresh UUID v4. Repeated observations of the same ID are ignored. Different IDs are handled separately, even if the command text is otherwise identical.

## Current limits

This is an initial implementation. The generic accessibility reader and composer/sender routine have not yet been verified against either ChatGPT interface. Chrome may expose webpage content differently from the native app. The first device test should be the native ChatGPT Android app; Chrome should be tested afterward.

### Context-full recovery

If the target app exposes a Context window full message, its profile clicks New chat, waits briefly for the new conversation, then repeats the same pending `Wake up and read` injection in the originating app. A send is checked after a short delay so a context-full dialog that appears after the Send tap can still trigger recovery. Each command gets at most one automatic recovery attempt in this first version.

Handled IDs are kept in memory for the service session. No persistent command database is included.
