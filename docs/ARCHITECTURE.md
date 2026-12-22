# Architecture direction

## Principles
1. Local-first: core interaction must remain usable without internet.
2. Private by default: conversation and memory data stay on-device.
3. Explicit permissions: camera and microphone are off until the user enables them.
4. Honest capability boundaries: no claim of human identity or always-on awareness.
5. Stable visual identity: Lina's supplied portrait is the fixed face reference.

## Planned modules
- `app`: Android UI and lifecycle.
- `conversation`: local conversation orchestration.
- `memory`: inspectable, editable, deletable local memory.
- `speech`: on-device speech-to-text and text-to-speech adapters.
- `avatar`: 3D model rendering, facial expressions, gaze, blink, and lip-sync.
- `updates`: optional user-triggered model/knowledge updates.

## Device constraints
Target a balanced real-time 3D experience and profile thermal load, RAM, battery, and frame rate on the actual phone before enabling heavier models.
