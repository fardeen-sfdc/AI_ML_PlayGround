# Dastaan Bench (Phase 0 test app)

A small Android test app that answers one question before the real app is built: **can your tablet read and voice your books well enough, fully offline?**

Everything runs on the device. Nothing is sent anywhere.

What it measures, on your own pages:

1. **OCR (reading the page):** on-device Gemma reads Urdu/Arabic Nastaliq page images. ML Kit reads Hindi. Accuracy is scored against a reference transcription where one exists (page 7 of the Hajj book is bundled), and the time per page is recorded.
2. **Director:** Gemma turns the page text into a performance script (who speaks, style, pauses, Arabic vs Urdu). A rule-based director runs as a baseline.
3. **Voices:** Android's offline voices (Urdu, Arabic, Hindi) perform the script with per-line speed, pitch, loudness and pauses. The result is mixed into one WAV. The **Emotion demo** speaks one sentence in all 10 styles.
4. **Report:** device, memory peak, times, accuracy, real-time factor and audio files, shared in one tap.

## Build

1. Open this folder in Android Studio (Ladybug or newer). Let Gradle sync; it downloads the dependencies once.
2. If sync complains about `com.google.mediapipe:tasks-genai` / `tasks-core` versions, change both to the newest version on Maven Central (keep them equal).
3. Connect the tablet with USB debugging on and press **Run**. Or use **Build > Build APK(s)** and copy the APK across.

Requires Android 11+ (API 30). Tested settings target the Lenovo Idea Tab Pro.

## One-time setup on the tablet

**Gemma model (needed for Urdu OCR and the Gemma director)**
- On Hugging Face, open `google/gemma-3n-E2B-it-litert-preview` (or `E4B` for better quality, larger), accept the Gemma licence, and download the `.task` file (int4). E2B is about 3 GB.
- Put it in the tablet's Downloads, then in the app tap **Import Gemma .task**. The app copies it into its own storage, so you can delete the download afterwards.
- Gemma 4 models in `.litertlm` format need the LiteRT-LM runtime, which this first version doesn't include yet.

**Offline voices**
- Tap **Install voice data**, or go to Settings > Accessibility > Text-to-speech > Google > Install voice data, and install **Urdu**, **Arabic** and **Hindi**.
- Back in the app, tap **Refresh voice list**. Each voice shows "offline" or "needs internet"; pick offline ones.

## Running the test

1. **Pick book PDF** (the Hajj book). Pages default to `7,14`; page 7 has a reference transcription for scoring.
2. **Load model** (GPU on). Then **Urdu OCR (Gemma)**. Try lines-per-band 3, 4 and 6 to see the accuracy/speed trade-off.
3. **Direct with Gemma**, then **Direct with rules** to compare.
4. Pick voices and an Arabic mode, then **Render performance** and **Play**. Try the **Emotion demo** too.
5. **Share results** and send me `report.json`, the `ocr_*.txt` files and the WAVs (or just the report and your impressions).

## Where things are

```
app/src/main/java/com/dastaan/bench/
  pdf/PageRenderer.kt        stage 1: page images (the PDF's text layer is ignored; InPage PDFs store junk)
  ocr/Layout.kt              crop to text, cut into line bands sized for the model
  ocr/OcrEngines.kt          OcrEngine interface, Gemma vision OCR, ML Kit Devanagari
  llm/GemmaEngine.kt         one on-device Gemma (MediaPipe LLM Inference), text or image + text
  director/Director.kt       stage 4: performance script (Gemma, with rule-based fallback)
  tts/Prosody.kt             emotion -> speed, pitch, pause, loudness
  tts/SystemTts.kt           Android offline TTS to WAV
  tts/PerformanceRenderer.kt stages 6-7: voice each line, add pauses, mix
  audio/Wav.kt               WAV read/write, resample, gain, fades
  text/UrduText.kt           scoring (CER), Arabic detection, honorific expansion
  bench/Metrics.kt           memory peak, device info
```

## Known limits of this first version

- It was written without access to an Android SDK, so expect a small compile fix or two on first build.
- Neural voices (sherpa-onnx) and the experimental emotional voice model are not in this version. They come next, once the basics are measured.
- Unvowelled Arabic isn't detected by the rule-based director; the Gemma director handles it.
