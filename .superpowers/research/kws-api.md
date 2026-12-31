# sherpa-onnx v1.13.8: the keyword-spotting (KWS) API on the JVM (desktop) and Android

Sources, all read-only:
- JVM jar: `~/.gradle/caches/modules-2/files-2.1/com.github.k2-fsa.sherpa-onnx/sherpa-onnx-jvm/v1.13.8/a7b6084262a245450e0f477ba46def373b307343/sherpa-onnx-jvm-v1.13.8.jar` (Java sources, builders)
- Linux natives: `.../sherpa-onnx-native-lib-linux-x64/v1.13.8/bc0666206f67938e959df1a844d36bee934477c8/sherpa-onnx-native-lib-linux-x64-v1.13.8.jar` → `sherpa-onnx/native/linux-x64/{libonnxruntime.so (27.0 MB), libsherpa-onnx-jni.so (5.2 MB)}`
- AAR: `.../sherpa-onnx/v1.13.8/f3e29a797c15475d2ca9f198623a65c02c7ce8f4/sherpa-onnx-v1.13.8.aar` (Kotlin sources, data classes; `classes.jar` plus `jni/{arm64-v8a,armeabi-v7a,x86,x86_64}/`; the POM lists no dependencies; manifest minSdk 21; `proguard.txt` is empty)
- Inspected with `javap -p` / `javap -c -p -constants` (JDK `~/.jdks/openjdk-26.0.1`), `strings`/`readelf` on the `.so` files. The JVM behaviour was **tested for real**: scratch Java programs in `/tmp/claude-1000/s/891022169596/scratchpad/kwsprobe/` (KwsProbe*.java) against the jar, the Linux natives and the models already in `models/`. No project file was changed.
- Every class is in package `com.k2fsa.sherpa.onnx`. The names are the same on both platforms, so the imports are the same; only the construction syntax differs.

---

## 1. The classes, side by side

### KeywordSpotter

| | JVM (`KeywordSpotter.java`) | Android (`KeywordSpotter.kt`) |
|---|---|---|
| class | `public class KeywordSpotter` (not `AutoCloseable`) | `public final class KeywordSpotter` |
| constructor | `KeywordSpotter(KeywordSpotterConfig config)` | `KeywordSpotter(assetManager: AssetManager? = null, config: KeywordSpotterConfig)` |
| native create | `newFromFile(config)` | `assetManager != null` → `newFromAsset(assetManager, config)`; `null` → `newFromFile(config)` |
| failed create (`ptr == 0`) | `IllegalArgumentException("Invalid KeywordSpotterConfig: failed to create native KeywordSpotter")` | the same exception and message |
| `createStream` | `createStream(String keywords)` and `createStream()` (that one passes `""`) | `createStream(keywords: String = "")` |
| decoding | `void decode(OnlineStream)`, `boolean isReady(OnlineStream)`, `KeywordSpotterResult getResult(OnlineStream)`, `void reset(OnlineStream)` | the same four, `final` |
| freeing | `void release()` (idempotent: `if (ptr == 0) return; delete(ptr); ptr = 0`), `finalize()` → `release()` | `release()` → `finalize()`, which does the same idempotent delete |
| extra | none | `val config: KeywordSpotterConfig` (getter `getConfig()`) |
| library load | `LibraryLoader.maybeLoad()` in the constructor (see §4) | `companion object { init { System.loadLibrary("sherpa-onnx-jni") } }` (static init) |

Native methods (the same symbol set in both `.so` files): `newFromFile`, `newFromAsset` (Android only in Kotlin; the Linux `.so` exports it too), `delete(long)`, `createStream(long, String): long`, `decode(long,long)`, `reset(long,long)`, `isReady(long,long): boolean`, `getResult(long,long): KeywordSpotterResult`.

### KeywordSpotterConfig

| field | type | default JVM (Builder) | default Android (data-class param) |
|---|---|---|---|
| `featConfig` | `FeatureConfig` | `FeatureConfig.builder().build()` | `FeatureConfig()` |
| `modelConfig` | `OnlineModelConfig` | `OnlineModelConfig.builder().build()` | `OnlineModelConfig()` |
| `maxActivePaths` | int | 4 | 4 |
| `keywordsFile` | String | `"keywords.txt"` | `"keywords.txt"` |
| `keywordsScore` | float | 1.5f | 1.5f |
| `keywordsThreshold` | float | 0.25f | 0.25f |
| `numTrailingBlanks` | int | 2 | 2 |

- JVM: immutable. `KeywordSpotterConfig.builder()` → `Builder` with `setFeatureConfig(FeatureConfig)`, `setOnlineModelConfig(OnlineModelConfig)` (**not** `setModelConfig`), `setMaxActivePaths(int)`, `setKeywordsFile(String)`, `setKeywordsScore(float)`, `setKeywordsThreshold(float)`, `setNumTrailingBlanks(int)`, `build()`. The config has **no getters**.
- Android: `data class KeywordSpotterConfig(var featConfig, var modelConfig, var maxActivePaths, var keywordsFile, var keywordsScore, var keywordsThreshold, var numTrailingBlanks)`, all with defaults, all `var`.
- **Neither platform has a `keywordsBuf` / keywords-string field.** The native C++ config has `keywords_buf`, but the JNI reads only the five fields above, so a keywords file is always required (see §3).

### OnlineModelConfig (shared with OnlineRecognizer)

Fields: `transducer: OnlineTransducerModelConfig`, `paraformer`, `zipformer2Ctc`, `neMoCtc`, `toneCtc`, `tokens: String`, `numThreads: int`, `debug: boolean`, `provider: String`, `modelType: String`, `modelingUnit: String`, `bpeVocab: String`.

| field | JVM default | Android default |
|---|---|---|
| tokens | `""` | `""` |
| numThreads | 1 | 1 |
| **debug** | **`true`** | `false` |
| provider | `"cpu"` | `"cpu"` |
| modelType | `""` | `""` |
| **modelingUnit** | **`"cjkchar"`** | `""` |
| bpeVocab | `""` | `""` |

- JVM: `OnlineModelConfig.builder()` → `setTransducer`, `setParaformer`, `setZipformer2Ctc`, `setNeMoCtc`, `setToneCtc`, `setTokens`, `setNumThreads`, `setDebug`, `setProvider`, `setModelType`, `setModelingUnit`, `setBpeVocab`, `build()`; getters `getTransducer()`… `getBpeVocab()`.
- Android: `data class OnlineModelConfig(transducer = OnlineTransducerModelConfig(), paraformer = …, zipformer2Ctc = …, neMoCtc = …, toneCtc = …, tokens = "", numThreads = 1, debug = false, provider = "cpu", modelType = "", modelingUnit = "", bpeVocab = "")` (declared in `OnlineRecognizer.kt`).
- **On the JVM, call `setDebug(false)` explicitly.** The default is `true` there.
- `modelingUnit` and `bpeVocab` do not matter for KWS. Keywords must already be tokens (see §3). The test with the JVM default `cjkchar` and a phone model worked.

### OnlineTransducerModelConfig

- Fields: `encoder`, `decoder`, `joiner` (String, default `""`), `qnnConfig: QnnConfig` (default an empty `QnnConfig`; ignore it).
- JVM: `OnlineTransducerModelConfig.builder().setEncoder(..).setDecoder(..).setJoiner(..).setQnnConfig(..).build()`; getters `getEncoder()` etc.
- Android: `data class OnlineTransducerModelConfig(var encoder = "", var decoder = "", var joiner = "", var qnnConfig = QnnConfig())`.

### FeatureConfig

- Fields: `sampleRate` (default 16000), `featureDim` (default 80), `dither` (default 0f). The defaults are the same on both platforms and are the right values for the KWS models, so leaving it at the default is fine.
- JVM: `FeatureConfig.builder().setSampleRate(16000).setFeatureDim(80).setDither(0f).build()`.
- Android: `FeatureConfig(sampleRate = 16000, featureDim = 80, dither = 0f)`, plus a helper `getFeatureConfig(sampleRate: Int, featureDim: Int)` (in `FeatureConfigKt`).

### OnlineStream

| | JVM | Android |
|---|---|---|
| constructors | `OnlineStream()` (calls `LibraryLoader.maybeLoad()`, ptr 0), `OnlineStream(long ptr)` | `OnlineStream(ptr: Long = 0)` |
| **acceptWaveform** | `void acceptWaveform(float[] samples, int sampleRate)` | `fun acceptWaveform(samples: FloatArray, sampleRate: Int)` |
| others | `inputFinished()`, `setOption(String,String)`, `getOption(String)`, `hasOption(String)`, `getPtr()`, `setPtr(long)` | `inputFinished()`, `setOption`, `getOption`, `getPtr()`, `setPtr` (no `hasOption`) |
| freeing | `release()` → `close()` (idempotent); `finalize()` → `close()`. **Not `AutoCloseable`**, so Kotlin `.use {}` is not available | `release()` → `finalize()` (idempotent); member `use(block: (OnlineStream) -> Unit)` |

- Samples are floats in [-1, 1] together with their sample rate. 16-bit PCM bytes must be converted first: `(short)((lo and 0xff) or (hi shl 8)) / 32768f`. The shared code has no raw-PCM → `FloatArray` helper: `pcmSamples(wav)` in `shared/.../audio/Wav.kt` needs a WAV header. Test I: if the rate passed differs from 16000, sherpa builds a resampler and logs `Creating a resampler: in_sample_rate: 48000 output_sample_rate: 16000`.
- `inputFinished()` is not needed for a live stream. After it, `isReady` turns false. Do not call it on the wake-word stream.

### KeywordSpotterResult

- JVM: `KeywordSpotterResult(String keyword, String[] tokens, float[] timestamps)`; `getKeyword()`, `getTokens()`, `getTimestamps()`, `toString()` ("Keyword: …\nTokens: [...]\nTimestamps: [...]").
- Android: `data class KeywordSpotterResult(val keyword: String, val tokens: Array<String>, val timestamps: FloatArray)`.
- Meaning (verified):
  - `keyword == ""` when nothing was detected in this decode.
  - On a hit, `keyword` is the `@LABEL` of the keyword line. With no `@LABEL` it is the decoded text: BPE `▁` becomes a space, trimmed (e.g. `LIGHT UP`).
  - `tokens` are the matched tokens from tokens.txt. BPE `▁` comes back as a leading space (e.g. `[" LOVE","LY"," CHI","L","D"]`).
  - `timestamps` are seconds, one per token.
  - **Timestamps are relative to the start of the stream or to the last `reset`, not absolute.** Example: after a reset at about 3.7 s, a later keyword at absolute 11.88 s was reported as 8.36 s. Do not use them as a position in the room audio.
  - A Hebrew/UTF-8 label survives the round trip: `@אור_דולק` came back equal to `"אור_דולק"`, and `@ג'ימיקלוד` was accepted.

### Android-only helpers (KeywordSpotterKt)

`getKwsModelConfig(type: Int): OnlineModelConfig?` and `getKeywordsFile(type: Int): String`. Type 0 is `sherpa-onnx-kws-zipformer-wenetspeech-3.3M-2024-01-01`; type 1 is `sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01`. Both use the files `encoder/decoder/joiner-epoch-12-avg-2-chunk-16-left-64.onnx`, `tokens.txt`, `keywords.txt`, and `modelType = "zipformer2"`. These are only the upstream demo's paths, not useful to us.

---

## 2. The decode loop (the same on both platforms)

```
stream = spotter.createStream(keywordsOrEmpty)   // check stream.ptr != 0L !
for each 50 ms piece (800 samples = 1600 bytes):
    stream.acceptWaveform(floats, 16000)
    while (spotter.isReady(stream)) {
        spotter.decode(stream)
        val r = spotter.getResult(stream)
        if (r.keyword.isNotEmpty()) { spotter.reset(stream); return true }   // hit
    }
return false
```

- **Reset after a hit:** call `spotter.reset(stream)` right after a detection; upstream examples do exactly this. `KeywordSpotter.reset(OnlineStream)` exists on both platforms. After it, `getResult` returns `keyword=''`, `tokens=[]` (verified). In test E, a hit was not repeated on later decodes even without a reset. Still, reset after every hit, as upstream does.
- **A new stream** is the full "forget" (it also drops any feature frames already buffered). It is cheap: createStream plus release measured **0.084 ms**. A good mapping for `WakeWordDetector`:
  - `hears()` after a hit: `spotter.reset(stream)`.
  - `reset()` (a gap between pieces): `stream.release(); stream = spotter.createStream(kw)`.
- **Decode rhythm:** `isReady` becomes true about every **0.32 s** of audio with the chunk-16 models (208 decodes for 67 s), or every 0.16 s with chunk-8. Most 50 ms pieces therefore run no decode at all. A hit is reported on the piece that completes a window: a keyword ending at 3.28 s was reported on the piece ending at 3.65 s (about 0.37 s latency).
- **Cost (desktop, 1 thread):**
  - zh-en 3M int8 chunk-16: 538 ms for 67 s of audio (about 0.8% of one core)
  - fp32: 592 ms
  - int8 chunk-8: 735 ms
  - Constructing the spotter, including the first native-library load: about 360 ms
- Several streams can share one spotter. Each `createStream(kw)` builds its own keyword graph.

---

## 3. Keywords: the file vs the string

**The line format** is the same in the file and in the string. Tokens are separated by spaces, followed by optional `:boost`, optional `#threshold` and optional `@LABEL`:

```
JH IH1 M IY0 K L AO1 D :2.0 #0.20 @ג'ימיקלוד
```

- Each token **must be in the model's `tokens.txt`.** Raw text is not encoded: `createStream("LIGHT UP")` on the phone model logs `Cannot find ID for token LIGHT ...` and fails.
- `:x` overrides `keywordsScore` (the boost) for this keyword, and `#x` overrides `keywordsThreshold`.
- Keep `@LABEL` free of spaces; upstream uses `_`.
- **`#` is not a comment marker.** A line `# comment` makes `stof` throw `std::invalid_argument` → `terminate` → **SIGABRT, process exit 134**.

**`keywordsFile` (config):**
- Required. With `""` the native log says `Please provide either a keywords-file or the keywords-buf`, then `IllegalArgumentException`. A missing path logs `Keywords file '…' does not exist.`, then `IllegalArgumentException`.
- One keyword per line.
- An **empty (0-byte) file is accepted.** The spotter builds, and keywords can then be supplied per stream.
- **A line with an unknown token kills the process.** The log shows `Cannot find ID for token …` then `InitKeywords:286 Encode keywords failed.`, and native `exit(-1)` ends the JVM with **exit code 255**. There is no Java exception and nothing to catch.
- A malformed number after `:` or `#` also aborts (exit 134).

**`createStream(String keywords)`:**
- The same line format, with **several keywords separated by `/`**. Verified: `"F AO1 R EH1 V ER0 @FOREVER/L AY1 T AH1 P @LIGHT2"` detected both.
- They are **added to** the file's keywords. Verified: with a file holding only LOVELY_CHILD, a stream with `"L AY1 T AH1 P @STREAM_LIGHT"` detected both STREAM_LIGHT and LOVELY_CHILD. When the same token sequence is in both the file and the string, the file's label won (`LIGHT_UP`, not `LIGHT_UP_X`).
- `""` (or `createStream()`) gives the file keywords only.
- **Unknown tokens make it return an `OnlineStream` whose `getPtr() == 0L`, with no exception.** The log says `Encode keywords '…' failed.`. Calling `acceptWaveform`/`decode` on that stream passes a null pointer to native code, which is a crash. **Always check `stream.ptr != 0L`.**
- A malformed `#`/`:` number in the string still aborts the process (exit 134). Verified: `"L AY1 T AH1 P #oops @X"`.

**What this means for a safe implementation:**
- Either ship a keywords file that is known to be good and validate it against tokens.txt at build or test time, or ship an **empty keywords file** and pass the name with `createStream(name)`.
- With the second option, a bad token yields `ptr == 0`, which can be checked and logged as "not configured" instead of killing the app.
- In both cases, validate in Kotlin before handing anything to sherpa:
  - every token is in `tokens.txt`
  - nothing after `:`/`#` other than a float

**The tokens of the host name in the zh-en model already downloaded** (`models/sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20/`):
- Its `en.phone` lexicon gives `JIMMY JH IH1 M IY0` and `CLAUDE K L AO1 D`.
- All of `JH(43) IH1(38) M(46) IY0(40) K(44) L(45) AO1(13) D(23)` are in its `tokens.txt` (263 lines: ARPAbet phones plus pinyin).
- `createStream("JH IH1 M IY0 K L AO1 D @ג'ימיקלוד")` returned a valid stream, and a file line with `:2.0 #0.20` loaded. It has not been tested on real audio of the name; choosing the pronunciation is a model/tuning question.

Model files in `models/`:
- zh-en 2025-12-20 (phones): `encoder|decoder|joiner-epoch-13-avg-2-chunk-{16,8}-left-64[.int8].onnx`, `tokens.txt`, `en.phone`; the int8 encoder is 4.6 MB, the joiner 87 KB, the decoder 760 KB.
- gigaspeech 3.3M 2024-01-01 (BPE, English only; its tokens are BPE pieces with `▁`): `models/dl-gigaspeech/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01/encoder|decoder|joiner-epoch-12-avg-2-chunk-16-left-64[.int8].onnx`. Tested and working: LIGHT UP, LOVELY CHILD, FOREVER.

---

## 4. How the native library is loaded

**JVM (desktop):**
1. Every constructor that creates a native object (`KeywordSpotter(config)`, `OnlineStream()`, `SpeakerEmbeddingExtractor(config)`, …) calls `LibraryLoader.maybeLoad()`.
2. It runs only when `autoLoadEnabled` (a static volatile, default **true**; can be switched off with `LibraryLoader.setAutoLoadEnabled(false)`). It then calls `static synchronized loadLibrary()`, which runs **once per JVM** (`isLoaded`) and calls `LibraryUtils.load()`.
3. `LibraryUtils.load()` tries, in order:
   - **a. System property `sherpa_onnx.native.path`:** a directory with `libsherpa-onnx-jni.so` (and, if present, `libonnxruntime.so`, loaded first), loaded via `System.load`.
   - **b. If not Android** (`java.vm.name` contains dalvik/art, or vendor is "The Android Project"): `loadFromResourceInJar()`. It extracts `sherpa-onnx/native/<os>-<arch>/libonnxruntime.so` and `libsherpa-onnx-jni.so` from the classpath (here the `sherpa-onnx-native-lib-linux-x64` jar, os-arch `linux-x64`) into `Files.createTempDirectory("sherpa-onnx-java")` under `/tmp`, then calls `System.load` on each. The files are marked `deleteOnExit`.
   - **c. Fallback:** `System.loadLibrary("sherpa-onnx-jni")` from `java.library.path`.
4. Failure → `UnsatisfiedLinkError`, which `AiWiring.speakerRecognizer` already catches.
5. The speaker extractor and the spotter share the one load, so the second one costs nothing.
6. `LibraryUtils.enableDebug()` prints where it loads from.
7. **Side effect:** each JVM start extracts about 31 MB to `/tmp/sherpa-onnx-java<random>/`. It is removed only on a normal JVM exit. A native `exit()` or `abort()` (the keyword errors above) leaves it behind; there are several such directories in `/tmp` now.
8. `libsherpa-onnx-jni.so` (Linux) has `NEEDED libonnxruntime.so` and `RPATH $ORIGIN`.

**Android:**
- `KeywordSpotter` and `OnlineStream` each have a static init that calls `System.loadLibrary("sherpa-onnx-jni")`, loaded from the APK's `lib/arm64-v8a/` (the app already has `abiFilters += "arm64-v8a"`).
- There is no `LibraryLoader` or `LibraryUtils` in the Kotlin API.
- `readelf`: the arm64 `libsherpa-onnx-jni.so` needs only `libonnxruntime.so` plus system libraries (`libandroid`, `liblog`, `libm`, `libdl`, `libc`). The AAR's `libsherpa-onnx-c-api.so` (4.5 MB) and `libsherpa-onnx-cxx-api.so` (0.4 MB) are not used by the Kotlin/JNI path. They could be left out with `packaging.jniLibs.excludes` (optional; untested).
- The library is already loaded today by `AndroidSpeakerRecognizer`.
- The Android app has no minify/R8 (`androidApp/build.gradle.kts` sets no `isMinifyEnabled`). The JNI reads the config fields by name (`GetFieldID`: `keywordsFile`, `keywordsScore`, `keywordsThreshold`, `maxActivePaths`, `numTrailingBlanks`, `featConfig`, `modelConfig` …). If R8 is ever turned on, keep `com.k2fsa.sherpa.onnx.**`.

**Android with an AssetManager:**
- Every path (encoder, decoder, joiner, tokens, **keywordsFile**) is an **asset-relative path** (e.g. `"kws/tokens.txt"`), read with `AAssetManager_open`.
- Upstream's `newFromAsset` does not run `config.Validate()`. A missing asset logs `Read binary file: Load '%s' failed` (the string is in the arm64 `.so`), and upstream then calls `exit(-1)`, which ends the app process.
- So check every file with `assets.list(dir)` **before** constructing, as `MainActivity.speakerRecognizer()` already does with `assets.list("")?.contains(model)`.
- Alternatively, pass `assetManager = null` with absolute file paths (e.g. files copied to `filesDir`). Then `newFromFile` + `Validate` behave as on the desktop: a missing file → `IllegalArgumentException`.

---

## 5. Thread safety and lifetime

- The Java and Kotlin wrappers have **no synchronization**. `ptr` is a plain, non-volatile `long`.
- In the native code, the spotter's `decode`/`isReady`/`reset`/`getResult` take the spotter as read-only. All mutable state is in the `OnlineStream`.
- So the rules are:
  - **(1)** Never use one `OnlineStream` from two threads at once (acceptWaveform, decode, reset, release).
  - **(2)** Never `release()` the spotter or the stream while another thread may be inside `decode`. That is use-after-free, a native SIGSEGV with no exception.
  - **(3)** After `release()`, `ptr` is 0. Any later call passes 0 to native code, which is a crash. `release()` itself is safe to call twice (verified on the JVM).
  - **(4)** Keep strong references to the spotter and the stream. `finalize()` frees the native memory when an object becomes unreachable. Do not rely on it to free resources: call `release()` explicitly.
- The existing pattern (`SherpaSpeakerRecognizer` / `AndroidSpeakerRecognizer`) is `@Synchronized` on the one public method. For a detector: `@Synchronized` on `hears`, `reset` and `close`, plus a `closed` flag, so that `hears()` after `close()` returns `false` instead of crashing. This matches the warning already in `WakeWordDetector.close()`'s KDoc.
- **Logging:** the native code writes to **stderr** on the desktop and to logcat on Android, not to slf4j. `newFromFile` always logs one long `config:` line at construction, even with `debug=false`. The errors (`Cannot find ID…`, `Encode keywords…`, `Keywords file … does not exist`) also go there only. To surface a reason in the app log, validate in Kotlin first.

---

## 6. The existing speaker code as the pattern

- **Desktop** (`desktopApp/src/main/kotlin/com/aigame/speech/SherpaSpeakerRecognizer.kt`):
  - `class SherpaSpeakerRecognizer(model: Path) : SpeakerRecognizer`
  - `SpeakerEmbeddingExtractor(SpeakerEmbeddingExtractorConfig.builder().setModel(model.toString()).setNumThreads(2).build())`, the Java builder API
  - `override val isConfigured = true`
  - `@Synchronized voiceprint(wav)`: `pcmSamples(wav)` → `createStream()` → `acceptWaveform(samples, rate)` → `inputFinished()` → `isReady` → `compute`, with `stream.release()` in `finally`
  - Wiring in `desktopApp/src/main/kotlin/com/aigame/AiWiring.kt`: path from `Env.get("VOICEPRINT_MODEL", "models/wespeaker_en_voxceleb_resnet34_LM.onnx")`; `Files.exists` check → `NoSpeakerRecognizer` + warn; `try { … } catch (UnsatisfiedLinkError) … catch (Exception)` → `NoSpeakerRecognizer` + error log.
- **Android** (`androidApp/src/main/kotlin/com/aigame/speech/AndroidSpeakerRecognizer.kt`):
  - `class AndroidSpeakerRecognizer(assets: AssetManager, modelAsset: String)`
  - `SpeakerEmbeddingExtractor(assets, SpeakerEmbeddingExtractorConfig(model = modelAsset, numThreads = 2, debug = false, provider = "cpu"))`, the Kotlin named-args API
  - The same `@Synchronized` flow.
  - Wiring in `MainActivity.speakerRecognizer()` (`androidApp/src/main/kotlin/com/aigame/android/MainActivity.kt` about lines 162–181): `assets.list("")?.contains(BuildConfig.VOICEPRINT_MODEL)` check, and the same try/catch.
  - The model gets into the APK through the `CopyVoiceprintModel` task in `androidApp/build.gradle.kts` (copies one file from root `models/`; registered with `variant.sources.assets?.addGeneratedSourceDirectory(...)`) and `buildConfigField("String", "VOICEPRINT_MODEL", …)`.
  - KWS needs **several files** (encoder, decoder, joiner, tokens, keywords file), so that task copies one file and the KWS model needs an equivalent that copies a folder or a file list, probably into an asset subfolder such as `kws/`.
- **How KWS differs from the speaker pattern:**
  - The KWS stream is **long-lived**, kept across `hears()` calls, not created per call.
  - There is no `inputFinished()`.
  - Input is raw PCM bytes, not WAV, so a byte → float conversion is needed.
  - `createStream(kw)` can return `ptr == 0`, which must be checked.
  - A bad keywords file kills the process instead of throwing.

### Minimal shapes (for reference only; not written into the project)

Desktop (JVM builders):
```kotlin
val spotter = KeywordSpotter(
    KeywordSpotterConfig.builder()
        .setOnlineModelConfig(
            OnlineModelConfig.builder()
                .setTransducer(OnlineTransducerModelConfig.builder()
                    .setEncoder("$dir/encoder-epoch-13-avg-2-chunk-16-left-64.int8.onnx")
                    .setDecoder("$dir/decoder-epoch-13-avg-2-chunk-16-left-64.onnx")
                    .setJoiner("$dir/joiner-epoch-13-avg-2-chunk-16-left-64.int8.onnx").build())
                .setTokens("$dir/tokens.txt").setNumThreads(1).setDebug(false).setProvider("cpu").build())
        .setKeywordsFile(keywordsFile)          // required; may be an empty file
        .setKeywordsThreshold(0.25f).setKeywordsScore(1.5f).setNumTrailingBlanks(2).setMaxActivePaths(4)
        .build())
val stream = spotter.createStream("JH IH1 M IY0 K L AO1 D @ג'ימיקלוד").also { check(it.ptr != 0L) }
```
Android (Kotlin data classes):
```kotlin
val spotter = KeywordSpotter(
    assetManager = assets,                   // or null + absolute paths
    config = KeywordSpotterConfig(
        modelConfig = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig(encoder = "kws/encoder….int8.onnx", decoder = "kws/decoder….onnx", joiner = "kws/joiner….int8.onnx"),
            tokens = "kws/tokens.txt", numThreads = 1, debug = false, provider = "cpu"),
        keywordsFile = "kws/keywords.txt"))   // asset path when assetManager != null
val stream = spotter.createStream(keywords)  // check stream.ptr != 0L
```

---

## 7. Error behaviour, all verified on the JVM with v1.13.8 natives

| case | result |
|---|---|
| `keywordsFile = ""` | `IllegalArgumentException` ("Please provide either a keywords-file or the keywords-buf" on stderr) |
| keywordsFile path missing | `IllegalArgumentException` ("Keywords file '…' does not exist.") |
| encoder path missing | `IllegalArgumentException` ("transducer encoder: '…' does not exist") |
| keywords file: a token not in tokens.txt | **process exits, code 255**, no exception |
| keywords file: line starting `#`, or a bad `:`/`#` number | **SIGABRT, code 134** (`terminate … std::invalid_argument stof`) |
| keywords file empty (0 bytes) | OK; stream keywords work |
| `createStream("unknown tokens")` / raw text | returns a stream with **`ptr == 0`**, no exception |
| `createStream("… #oops")` | **SIGABRT, code 134** |
| `createStream` with a Hebrew `@label` | OK; the label is returned intact |
| `spotter.release()` twice | OK |
| `acceptWaveform(x, 48000)` | resampled internally (log line) |

Android: the same native code, so the same outcomes with `assetManager = null`. With an AssetManager, a missing asset ends the process (see §4). This was not run on a device.
