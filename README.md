# Shouter

## Purpose

Shouter is a simple Android app that watches the bottom of an AI app's response for one of three commands and performs the action defined below.

The goal is to make the AI continue when it signals that it is becoming inactive, or notify the owner when it needs attention.

## Commands and required behavior

The command must be recognized as written.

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

## Working rules

- Keep the app simple. Implement only what is needed for the behavior above.
- Do not add a workflow builder, HEI governance, unrelated features, or speculative mechanisms.
- Do not import complexity or old implementation choices from another project without first explaining why they are necessary and getting the owner's agreement.
- Do not silently make assumptions or change the requirements.
- If any requirement, observed behavior, or technical detail is unclear, stop and ask the owner a direct question before proceeding.
- Be transparent about what is known, what is uncertain, what has been tested, and what has actually been completed.
- Never describe an unverified mechanism as reliable. Never claim an action succeeded unless there is observable evidence for that claim.
- Before implementation, explain the proposed change and any important uncertainty. After implementation, report exactly what changed, what evidence supports it, what remains unverified, and the next step.
- Do not ask the owner to perform broad or unrelated testing. Test only the target app and behavior relevant to the requirement.

## Technical honesty

Android accessibility behavior depends on what the target app exposes. Shouter must not assume that it can identify a response, determine completion, enter text, or send a message reliably until those capabilities have been demonstrated in the actual target app on the owner's device.

If the required behavior cannot be achieved reliably with the available signals and permissions, state that plainly before building around it. Do not hide the limitation behind extra architecture or confident wording.

## Current status

This repository is a clean starting point. The requirements above describe the intended behavior; they do not mean that the Android app has been implemented or that any behavior has been verified yet.
