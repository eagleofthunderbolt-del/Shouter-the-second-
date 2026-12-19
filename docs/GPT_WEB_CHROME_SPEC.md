# GPT Web in Chrome Integration Specification

## Target

ChatGPT opened in Google Chrome. This integration is a Chrome extension and is separate from the native ChatGPT Android integration.

## Responsibilities

1. Observe the ChatGPT Web conversation in the Chrome page.
2. Find command text in the conversation.
3. Extract the complete command line, including its ID.
4. Pass the command to the shared CommandParser and OccurrenceHandler.
5. Carry out ActionController requests using the ChatGPT Web composer.
6. Report whether the requested UI action was carried out.

## Command handling

The integration must preserve the command ID exactly. It must not create a replacement ID when the same command is observed again.

A separate command with a new ID must be passed through even if its command text and message match an earlier command.

## Sending the activation message

When requested by the ActionController:

1. Put the exact text `Wake up and read` into the ChatGPT Web composer.
2. Send it.

## Notifications and OFF behavior

The shared ActionController determines when a notification is required and when Shouter must turn OFF. The Chrome extension provides the browser-specific composer operation and communicates the action result to Shouter.

## Scope

- Target ChatGPT Web in Google Chrome.
- Do not add support for unrelated browsers or AI websites.
- Do not add response-completion detection as a prerequisite.

## Verification still required

The specification is not proof of working behavior. The extension must be exercised against ChatGPT Web in Chrome on the owner's tablet to establish that command text and IDs can be observed and that composer insertion and sending work.
