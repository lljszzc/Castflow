# Subtitle and on-device recognition

Publisher subtitles are resolved from Podcasting 2.0 `podcast:transcript`
references in the public RSS feed. They are downloaded only when needed and
cached as timed cues.

On-device recognition uses the official Moonshine Voice Android binding. Models
are not bundled in the APK and are never downloaded in the background. The
selected language and model variant determine one cache directory under the
app's no-backup storage.

## Model matrix

| Language | Code | Tiny streaming | Small streaming |
| --- | --- | --- | --- |
| English | `en` | Default | Optional |
| German | `de` | Default | Optional |
| Spanish | `es` | Default | Optional |
| Japanese | `ja` | Default | Optional |
| Mandarin | `zh` | Default | Not published |
| Arabic | `ar` | Default | Not published |
| Tagalog | `tl` | Default | Not published |
| Vietnamese | `vi` | Default | Not published |

Tiny is the default to minimize download size, memory pressure and inference
cost. Small can be selected for the four languages that publish both variants.
Each language has its own model assets; this is not one multilingual model
loaded on every request. Only the currently selected language/variant is loaded
during recognition, and its native transcriber is released when the task ends.

## Runtime strategy

- Audio is decoded with bounded MediaCodec buffers, mixed to mono, and linearly
  resampled to 16 kHz while retaining interpolation history between buffers.
- PCM is regrouped into two-second chunks before entering native inference.
- Recognition updates are gated by `Transcriber.setUpdateInterval(2.0)` rather
  than running a model pass for every decoded codec buffer.
- Audio return, speaker diarization, word-level timestamps and native transcript
  logging are disabled because the subtitle UI only needs sentence text and
  timestamps.
- ONNX Runtime is forced to one recognition thread before the first Moonshine
  JNI call. This avoids fan-out across every CPU core and lowers peak native
  memory at the cost of some inference latency on high-core-count phones.
- Native streams rotate after five minutes when no sentence is in progress, or
  at six minutes as an upper bound. This avoids splitting an active sentence
  while still bounding internal VAD and decoder state for long podcasts.
- Completed cue text is cached. The native model is released when the task ends
  or is cancelled.
- Mixed episode-list responses are enriched from the episode detail endpoint
  before recognition, so a missing list-level audio URL does not reject a
  playable episode.
- A first-time recognition task starts eight seconds before the player's
  current position and seeks the compressed extractor to the nearest published
  seek point. Cue times are offset by the actual decoded start, so recognition
  progress begins near the user's progress rather than at episode zero.
- SeekMap discovery is bounded to eight probes or roughly 512 KB. If the
  extractor does not publish a seek map promptly, recognition stops probing and
  sequentially decodes only to skip PCM before the target, without feeding the
  skipped audio to Moonshine or scanning the complete episode first.
- Partial on-device results record `coverageStartMs` and `complete=false`.
  They are reused only when playback is inside their covered range; earlier
  playback starts a new recognition task. A complete zero-start transcript is
  never overwritten by a later partial range.
- Remote audio is read through Media3 `DataSource`/Extractor with HTTP byte
  ranges and sent directly to `MediaCodec`. The complete episode is never
  retained in application storage.
- Media reads use OkHttp over forced HTTP/1.1, retry interrupted extractor reads
  from the current byte offset, and validate `Content-Range`, total length,
  ETag/Last-Modified where available.
- For known Megaphone redirect chains, a timed-out tracker hop falls back to the
  public `traffic.megaphone.fm` media URL while retaining the same media path.
- ARM builds use an independently built ONNX Runtime 1.23.2 without
  KleidiAI/SME optimizations for compatibility with Android 17 devices.

## Current limits

Language selection is manual. Model download, English Tiny range-streaming
recognition and cached subtitle reload have been device-tested. Every
language/variant combination and long-form battery measurement still require
per-device validation.
