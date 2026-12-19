# GPT Android Integration Specification

## Target

The native ChatGPT Android application.

This is a separate integration from GPT Web in Chrome.

## Responsibilities

1. Observe the visible ChatGPT conversation.
2. Find command text in the conversation.
3. Extract the complete command line, including its ID.
4. Pass the command to the shared CommandParser and OccurrenceHandler.
5. Carry out ActionController requests using the ChatGPT Android composer.
6. Report whether the requested UI action was carried out.

## Command handling

The integration must preserve the command ID exactly. It must not create a replacement ID when the same command is observed again.

A separate command with a new ID must be passed through even if its command text and message match an earlier command.

## Sending the activation message

When requested by the ActionController:

1. Put the exact text `Wake up and read` into the ChatGPT composer.
2. Send it.

## Notifications and OFF behavior

The shared ActionController determines when a notification is required and when Shouter must turn OFF. Android-specific code provides the Android notification and app-state operations.

## Scope

- Target only the native ChatGPT Android app.
- Do not add support for unrelated AI apps.
- Do not require split-screen.
- Do not add response-completion detection as a prerequisite.

## Verification still required

The specification is not proof of working behavior. The integration must be exercised in the native ChatGPT app on the owner's Samsung SM-T505N tablet to establish that command text and IDs can be observed and that composer insertion and sending work.
