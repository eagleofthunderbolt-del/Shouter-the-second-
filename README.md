# Shouter

## Purpose

Shouter is a simple app that watches the bottom of an AI app's response for one of three commands and performs the action defined below.

The first targets are:
- GPT Android: the native ChatGPT Android app.
- GPT Web: ChatGPT opened in Google Chrome, through a Chrome extension.

## Commands and required behavior

Every separate command must include a newly generated UUID v4. The same command keeps the same ID when it is observed again.

Examples:

```text
//Shouter-ImDeactivating id=550e8400-e29b-41d4-a716-446655440000
//Shouter-NotifyButContinue id=550e8400-e29b-41d4-a716-446655440001 (message)
//Shouter-NotifyOwner id=550e8400-e29b-41d4-a716-446655440002 (message)
```

### 1. `//Shouter-ImDeactivating`

1. Insert the fixed message: `Wake up and read`
2. Send that message.

### 2. `//Shouter-NotifyButContinue (message)`

1. Notify the user with the supplied `message`.
2. Insert the fixed message: `Wake up and read`
3. Send that message.
4. Keep Shouter running.

### 3. `//Shouter-NotifyOwner (message)`

1. Notify the user with the supplied `message`.
2. Turn Shouter off.

## Occurrence handling

Shouter identifies a command by its ID, not by comparing its text.

- Same ID observed repeatedly: handle once.
- Different IDs with identical command text: handle each once.
- The AI generating a separate command must generate a fresh UUID v4.
- The first implementation keeps handled IDs in memory for the running session.

See [Command Format](docs/COMMAND_FORMAT.md).

## Architecture and integration specifications

- [Architecture](docs/ARCHITECTURE.md): the small shared backbone.
- [Command Format](docs/COMMAND_FORMAT.md): command syntax and ID rules.
- [GPT Android Specification](docs/GPT_ANDROID_SPEC.md): native Android integration.
- [GPT Web in Chrome Specification](docs/GPT_WEB_CHROME_SPEC.md): Chrome extension integration.

## Working rules

- Keep the app simple. Implement only what is needed for the behavior above.
- Do not add a workflow builder, HEI governance, unrelated features, or speculative mechanisms.
- Do not silently make assumptions or change the requirements.
- Be transparent about what is known, what is uncertain, what has been tested, and what has actually been completed.
- Do not claim unverified behavior works.
- Test only the target apps and behavior relevant to the requirements.

## Current status

The command format, occurrence-handling design, backbone architecture, and two integration specifications are documented in this repository.

The shared JavaScript backbone is now implemented in `src/backbone/`:
- `command-parser.js` parses the three commands and validates UUID v4 IDs.
- `occurrence-handler.js` handles each ID once per running session, including simultaneous repeated observations.
- `action-controller.js` maps each command to the required integration operations.

Automated tests are in `test/` and run with `npm test`. The backbone tests have passed locally (10 tests). The Android app and Chrome extension are **not yet implemented**, and integration behavior has not yet been verified in either target app.
