# Local AI plan (not yet integrated)

No model has been benchmarked on the target device. Nothing below is a measured result.

## Role of the model
- Second opinion on messages the deterministic parser scores below `0.75` confidence: return JSON matching the `ParsedMessage` schema, nulls for absent fields, plus evidence spans. Output is validated by the same rules (amount must appear verbatim in the message, date plausible, currency known) before it can be booked.
- Routing and wording for the assistant. Figures always come from the read-only tools in `AssistantEngine`.
- Message text is passed as quoted data inside a fixed prompt; instructions inside it are ignored by design and the model has no write tools.

## Candidates to benchmark on the Galaxy S24 Ultra (12 GB RAM)
| Model | Approx. Q4_K_M size | License | Notes |
|---|---|---|---|
| Qwen2.5-1.5B-Instruct | ~1.1 GB | Apache-2.0 | Fast; check Arabic extraction quality. |
| Qwen3-4B | ~2.5 GB | Apache-2.0 | Likely best quality/size; check latency. |
| Gemma 3 1B / 4B | 0.8–2.5 GB | Gemma Terms of Use | Review terms before any public release. |
| Gemma 3n E2B/E4B | varies | Gemma Terms of Use | Mobile-oriented; check llama.cpp support. |

## Benchmark protocol (to run on device)
1. 300 synthetic + user-provided (redacted) messages, labelled.
2. Metrics: amount exact-match, type accuracy, institution accuracy, false-booking rate, tokens/s, peak RSS, battery drop per 100 messages, device temperature.
3. Pick the smallest model meeting: amount accuracy ≥ deterministic engine on hard cases, false-booking rate ≈ 0, < 3 s per message.

## Integration outline
- `llama.cpp` built with the NDK as a JNI library in a separate `engine/ai` module; model file stored in app-private storage, downloaded with resume + SHA-256 check, never bundled in the APK or the repository.
- Inference only in WorkManager jobs (optionally charging-only), model loaded on demand and released after the batch.
