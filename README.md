# Video AI 11

## New in 11
- The same character or place is recognised across episodes (colour based, so check and merge duplicates).
- Many episodes at once: finished ones are skipped, a bad file does not stop the rest.
- Option "Keep episode videos" off saves only characters and places and needs far less storage.
- Library: CHAR_/LOC_ IDs, view face, scene and place pictures, merge, set pose and place of a photo.
- Shot list: character, place, pose and picture source for every second.
- Offline: a change of keyframe blends smoothly. This is a blend, not generated motion.
- Online, optional: `server/colab_server.py` makes real motion between two keyframes.

## New video without reference videos (online)
1. Start `server/colab_server.py` on a GPU machine and open a tunnel.
2. Menu > Render & Performance: put the https link ending in /generate and the API key, then turn on cloud video.
3. Library > New character: name, male/female, and looks in English, e.g. "Indian woman, 45, brown saree, hair in a bun". Save.
4. Attach audio and send. Try 10 seconds first. Lips do not match the words.

## Studying 185 episodes
Phone on charger. Start with 3 episodes, check the library, then add 10-20 at a time.
If the app is stopped, choose the same files again; studied ones are skipped.

New: Menu > AI Model Manager > Download (internet) fetches the vision, mmproj and speech models.

Makes an MP4 from your audio, on the phone, offline. The app UI is in English.

## Get the APK
GitHub > Actions > "Build APK" > newest green run > Artifacts > `app-debug.apk`.

## First use
1. Menu > AI Model Manager (optional): vision `.gguf`, its `mmproj`, and a whisper `ggml-small.bin`.
   Without a speech model or an `.srt` file the app cannot understand the words.
2. Menu > Reference Video Analyzer: add reference videos. Characters, faces, places and moving shots are saved.
3. Menu > Saved Videos & Library: rename characters, set male or female, teach each voice, check the saved clips.
4. Main screen: tap `+`, pick audio (or a video, even with a black screen), send.

## How the video is made
- With reference clips saved: real moving shots from your references are cut to 1-2 second pieces on top of your audio.
- Without clips: saved photos with camera movement, or a 2D cartoon.

## Fight moves
Punch, kick, sword, fall and throw clips are saved from reference videos. Automatic tagging is a guess:
open Saved Videos & Library, tap a clip, "Set fight move". The people and background are the ones in that clip.

## Chat edits
"use a different shot at second 5", "make the crying scene rainy", "replace Character_1 with Character_2", "undo", "export full hd".

## Limits
- It does not generate new photorealistic footage. It reuses the shots in your reference videos.
- Lips in real clips are the original ones, so they do not match the new words.
- Background or clothes cannot be replaced inside a real clip.
- Cutting and tagging are estimates; fix mistakes in the library.
- Audio up to 20 minutes per video.
- No drag-and-drop timeline, no text-to-speech.

## Offline-first maintenance update
Cloud video requests are disabled by default, even when a server URL is saved. Enable the explicit cloud option only if you want to send scene prompts and reference images to that server. Local native model calls are serialized within the app process. Speech transcripts are internal planning data only. No subtitle overlay is rendered. Existing rendered segment caches are invalidated on the next render. Reference footage may already contain embedded text, which is not removed. Generated images are validated before caching and released after rendering. Existing scene history and library schema are unchanged.

Model recommendations: Qwen2.5-VL-3B Q4_K_M with matching mmproj for planning; SD 1.5 GGUF for local image generation; Wan 2.1 T2V 1.3B GGUF is an experimental candidate only (no local video inference integration). Whisper uses GGML, not GGUF. Native engine compatibility and phone memory use require device testing. No new 3D rig, photorealistic lip sync, or local video diffusion implementation is included in this maintenance update.
