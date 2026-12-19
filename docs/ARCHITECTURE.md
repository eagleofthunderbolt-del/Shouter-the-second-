# Shouter Architecture

## Goal

One small command backbone serves two separate integrations:

- GPT Android: the native ChatGPT Android app.
- GPT Web: ChatGPT opened in Google Chrome, implemented as a Chrome extension.

Both integrations follow the same command format and action rules.

## Backbone

The backbone has three responsibilities.

### 1. CommandParser

- Finds a Shouter command.
- Reads its command type.
- Reads its unique ID.
- Reads the optional message.
- Rejects text that does not match the command format.

### 2. OccurrenceHandler

- Receives the parsed command and its ID.
- Checks whether that ID has already been handled.
- Ignores an ID already handled.
- Passes a new ID to the ActionController once.
- Keeps the handled IDs for the running Shouter session.

The command ID, not the comment's text or location, distinguishes separate commands.

### 3. ActionController

Applies the command rules:

| Command | Action |
| --- | --- |
| `//Shouter-ImDeactivating` | Ask the integration to insert and send `Wake up and read`. |
| `//Shouter-NotifyButContinue (message)` | Notify the owner with the message, then ask the integration to insert and send `Wake up and read`. Shouter stays ON. |
| `//Shouter-NotifyOwner (message)` | Notify the owner with the message, then turn Shouter OFF. |

The ActionController decides what should happen. The integration performs app-specific UI operations such as entering and sending text.

## Integrations

### GPT Android

Observes the native ChatGPT Android conversation and performs the required composer operation through Android capabilities.

### GPT Web

Observes ChatGPT Web in Chrome and performs the required composer operation through the Chrome extension.

The integrations translate their app-specific observations into the shared command format and carry out the actions requested by the backbone.

## Simple processing flow

```text
GPT Android adapter ─┐
                    ├─> CommandParser -> OccurrenceHandler -> ActionController
GPT Web adapter ────┘                                      |
                                                           v
                                             requested integration action
```

## Deliberate simplicity

- No workflow builder.
- No response-completion detection prerequisite.
- No cross-platform framework added just for appearance.
- No comment-identity algorithm.
- No large response history or command database.
- Handled IDs are kept in memory for the running session.

## Known trade-off

If Shouter's process is stopped and restarted while an old command is still visible, its in-memory handled-ID set is lost. That old command may be handled again. This first version favors a small implementation over persistent history.

## Implementation status

This document defines the intended design. It does not claim that either integration or the backbone has been implemented or tested.
