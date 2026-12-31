# Wake-word experiments with sherpa-onnx KWS: recovered results

Recovered on 2026-12-19 from the journals and transcripts of three workflows that ran on 2026-12-17.
The eval set and scripts lived in `/tmp/claude-1000/s/891022169596/scratchpad/kws/` and were wiped by a reboot.
Only `kws/jvm/` and `kws/aar/` survived. Nothing below was re-run. Every number is copied from agent output.

Sources (under `/home/roni/.claude/projects/-home-roni-aigame/a3af0490-91dd-46f7-8219-45171ba798ce/`):

| workflow | dir | what survived |
|---|---|---|
| research | `subagents/workflows/wf_d6633506-131/` | 4 finished results (engines, our code, phones, skeptic) |
| sherpa bakeoff | `subagents/workflows/wf_a3efa2b9-642/` | finished: `data:build`, `research:options`, `exp:twostage`, `exp:tricks`. **`exp:settings` was killed (exit 137, about 20:50) before it reported**; its numbers come from its transcript `agent-a60cb06713d7d8a24.jsonl`. **The Verify phase never ran**, so no claim was re-checked independently. |
| gigaspeech | `subagents/workflows/wf_a19cef04-6a1/` | only `giga:alone` started, and it was killed during its 5th sweep (`s5`). No result in the journal. Numbers come from `agent-a05f028c1b74d1cf1.jsonl`. **The "Combined" (OR / AND / zh-en→giga) and "Verify" phases never ran.** |
| scripts | `workflows/scripts/wake-word-{research,sherpa-bakeoff,gigaspeech}-*.js` | the prompts (context, rules, schemas) |

---

## 1. Common setup (all runs)

- **sherpa-onnx 1.13.8**, JVM jars from the Gradle cache:
  `~/.gradle/caches/modules-2/files-2.1/com.github.k2-fsa.sherpa-onnx/sherpa-onnx-jvm/v1.13.8/a7b6084262a245450e0f477ba46def373b307343/sherpa-onnx-jvm-v1.13.8.jar`
  and `.../sherpa-onnx-native-lib-linux-x64/v1.13.8/bc0666206f67938e959df1a844d36bee934477c8/sherpa-onnx-native-lib-linux-x64-v1.13.8.jar`.
  Java `/home/roni/.jdks/openjdk-26.0.1/bin/java -Xmx8g --enable-native-access=ALL-UNNAMED`.
  The cached v1.13.8 AAR and the JVM jar both contain `KeywordSpotter`, `KeywordSpotterConfig`, `KeywordSpotterResult`, `OnlineRecognizer` and `Vad`, so **no new dependency is needed**. The AAR ships `libsherpa-onnx-jni.so` and `libonnxruntime.so` for arm64-v8a (plus armeabi-v7a, x86 and x86_64).
- **Java API used** (package `com.k2fsa.sherpa.onnx`):
  ```java
  var tr = OnlineTransducerModelConfig.builder().setEncoder(enc).setDecoder(dec).setJoiner(joi).build();
  var mc = OnlineModelConfig.builder().setTransducer(tr).setTokens(dir + "/tokens.txt")
          .setNumThreads(1).setProvider("cpu").setDebug(false).build();
  var cfg = KeywordSpotterConfig.builder().setOnlineModelConfig(mc).setKeywordsFile(kwFile)
          .setKeywordsScore(score).setKeywordsThreshold(threshold)
          .setMaxActivePaths(maxActivePaths).setNumTrailingBlanks(numTrailingBlanks).build();
  var kws = new KeywordSpotter(cfg);
  var st = kws.createStream();                 // or createStream(keywordsString), lines separated by '/'
  st.acceptWaveform(floatSamples, 16000);      // float in [-1,1]; PCM16 / 32768f
  while (kws.isReady(st)) { kws.decode(st); var r = kws.getResult(st);
      if (!r.getKeyword().isEmpty()) { /* hit: r.getKeyword() = @LABEL, r.getTokens(), r.getTimestamps() */ kws.reset(st); } }
  st.inputFinished(); st.release(); kws.release();
  ```
  `KeywordSpotterResult` exposes only keyword, tokens and timestamps. There is no confidence.
  Feature config was left at the default (logged: `sampling_rate=16000, feature_dim=80, dither=0, normalize_samples=True, snip_edges=False`).
- **How the runner fed audio** (`eval/tools/Runner.java`): pieces of `stepMs` = 100 ms, then 0.5 s of zeros (`endPadMs` 500), then `inputFinished`. A long stream was one `OnlineStream` that was reset only after a detection (`kws.reset(st)` right after every hit). Hit time t = samples fed / 16000, so it is quantized to the step. Every keyword phone was validated against `tokens.txt`, and every line needed `@LABEL`, because a bad line can abort the JVM.
- **Scorer** (`eval/tools/score.py`):
  - A positive clip is found if it has at least one hit anywhere, including the pad.
  - A negative clip is a false-alarm clip if it has at least one hit.
  - In `stream_pos`, a positive counts if a hit falls in [start, end + 1.0 s]. Extra hits inside a window are "dups", not false alarms. Any other hit is a false alarm.
  - FA/h on `stream_neg` = hits / 1.000 h.
  - "delay" = first-hit time minus speech end. It is negative because the name is mid-sentence.

### 1.1 The eval set (gone; rebuild script was `eval/tools/build.py --seed 20261217`, deterministic, about 17 s)

All speech is **Gemini TTS**, 16 kHz mono 16-bit:
- Sources (`tts2/`): 11 positive clips (3 Hebrew sentences containing ג'ימיקלוד, in voices Puck, Kore, Charon and Aoede) and 9 negative clips (3 sentences, including the confusers "ג'ימי, תעביר לי את הבקבוק בבקשה." and "קלוד מונה צייר תמונות יפות מאוד.").
- Each clip has 0.25 s of silence padding.

| set | content |
|---|---|
| `clean` | 132 pos + 108 neg (full factorial: every clip × speed {0.9, 1.0, 1.1} (asetrate, so pitch moves too) × level {0 dB = peak 0.9, −15 dB} × room {dry, reverb}). Reverb uses 4 synthetic IRs, RT60 0.31/0.39/0.48/0.53 s, DRR +3/0/−3/−6 dB. |
| `noisy` | 264 pos + 180 neg = 66 pos + 45 neg per SNR {20, 10, 5, 0} dB. Babble of 3–5 talkers built only from the neg clips, plus a pink/brown floor 15–25 dB below. 1.0 s of babble before the clip and 0.5 s after. SNR is measured over the speech span. |
| `stream_neg` | 3 × 20 min = **1.000 h** of babble, no name (8–45 s segments of 2–5 talkers; 10 % lulls) |
| `stream_pos` | 20 min with **88 positives** (44 at SNR 10, 44 at SNR 5), at least 8 s apart. Non-target time **0.255 h** |
| name guard | no "קלוד…" sentence starts within −0.5..+1.5 s of a "ג'ימי…" start (avoids building the name across talkers) |

FA/h resolution: 1/h on `stream_neg`, 3.92/h on `stream_pos` (1 alarm in 0.255 h). Babble median is about −34 dBFS RMS.

### 1.2 Numbers from before the eval set (the Kws.java spike, `tts2` / `noisy2`, 11 pos each)
- default (thr .25, score 1.5, `…K L AO1 D` and `…K L OW1 D`): 7/11 clean, 3/11 noisy, 0 false alarms.
- boost 3.5 + thr .10 + 5 variants: 7/11 and 3/11, 0–1 false alarms. chunk-8: 6/11.
- Gemini transcription with a name hint: the name was found in 10/11 clean and 9/11 noisy clips, with 0/10 false.

---

## 2. Models and files

### 2.1 zh-en (phones + pinyin), the model used in most runs
Dir: `/home/roni/aigame/models/sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20` (still on disk).

| file | bytes | used |
|---|---|---|
| `encoder-epoch-13-avg-2-chunk-16-left-64.int8.onnx` | 4,599,656 | **yes (default everywhere)** |
| `encoder-epoch-13-avg-2-chunk-16-left-64.onnx` | 11,976,272 | fp32 tests |
| `decoder-epoch-13-avg-2-chunk-16-left-64.onnx` | 759,829 | **yes, always fp32 (there is no int8 decoder)** |
| `joiner-epoch-13-avg-2-chunk-16-left-64.int8.onnx` | 86,629 | **yes** |
| `joiner-epoch-13-avg-2-chunk-16-left-64.onnx` | 338,154 | fp32 tests |
| `*-chunk-8-left-64*` (same sizes) | | chunk-8 tests only |
| `tokens.txt` | 1,928 (263 tokens) | yes |
| `en.phone` | 3,330,061 | lexicon only (for writing keywords; not loaded at runtime) |

- Runtime set (chunk-16, int8 encoder and joiner, fp32 decoder, tokens): about 5.4 MB.
- Chunk-16 is a 320 ms chunk (chunk-8 = 160 ms).
- Lexicon entries: JIMMY / JIMMIE = `JH IH1 M IY0`, CLAUDE / CLAUD / CLAWED = `K L AO1 D`, CLOUD = `K L AW1 D`, GIMME = `G IH1 M IY0`, HEY = `HH EY1`.
- Tokens include all ARPAbet phones with stress (AA0…ZH) plus pinyin initials and finals (`j`, `zh`, `ī`, `í`, `ǐ`, `ūn`, `ēn`, `ì`, …).

### 2.2 GigaSpeech (English BPE)
Dir: `/home/roni/aigame/models/dl-gigaspeech/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01`. It is still on disk, downloaded from `https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2` (17,626,723 B). Do **not** use the `-mobile` tarball: it fails with a Reshape error (#4443).

| file | bytes | used |
|---|---|---|
| `encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx` | 4,807,159 | **yes** |
| `decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx` | 277,985 | **yes** (this model has an int8 decoder; the runner key `decoderPrecision = same` → int8) |
| `joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx` | 163,380 | **yes** |
| fp32 encoder / decoder / joiner | 12,174,219 / 1,063,189 / 642,462 | sanity only: int8/int8, int8/fp32 and fp32/fp32 gave identical hits on `test_wavs` |
| `tokens.txt` | 5,006 (500 BPE pieces) | yes |
| `bpe.model` | 244,837 | to tokenize keywords offline (a sentencepiece **unigram** model, `model_type 1`) |

- Only chunk-16 exists.
- Sanity check passed on its own `test_wavs` with `test_keywords.txt`: 0.wav "LIGHT UP" at 3.70 s; 1.wav "LOVELY CHILD" at 6.60 s and "FOREVER" at 11.40 s.

---

## 3. Keyword-file format and the exact keyword lines

Syntax (both models): tokens separated by single spaces, then optional `:<boost>` and `#<threshold>` (no space after `:` or `#`), then a **mandatory** `@LABEL` with no spaces. Every token must be in `tokens.txt`.
- Several lines may share a label.
- `:0` or `#0` silently fall back to the global default, so write `#0.01`.
- `createStream(String)` accepts lines separated by `/`.
- The runner's config format also allowed inline lines separated by `|`.

### 3.1 zh-en keyword lists

**default** (`eval/kw/default.txt`, the baseline):
```
JH IH1 M IY0 K L AO1 D @A
JH IH1 M IY0 K L OW1 D @B
```
K L OW1 D (label B) gave 52 of the 63 clean baseline hits.

**eval variants5** (`eval/kw/variants5.txt`):
```
JH IH1 M IY0 K L AO1 D @V1
JH IH1 M IY0 K L OW1 D @V2
JH IH1 M IY1 K L AO1 D @V3
JH IY1 M IY0 K L OW1 D @V4
JH IH1 M IH0 K L AO1 D @V5
```

**BOOST (tricks agent)**: thr 0.10, score 3.5, with these 5 lines: `JH IH1 M IY0 K L AO1 D`, `JH IH1 M IY0 K L OW1 D`, `JH IH1 M IY0 K L AW1 D`, `JH IY1 M IY0 K L OW1 D`, `JH IH1 M IY1 K L OW1 D`.

**wide (96 lines), the best list** (twostage agent, `exp-twostage/kw/wide.txt`). It is built as `itertools.product(J, V)`, numbered head-major:
```python
J = ["JH IH1 M IY0","JH IY1 M IY0","JH IH1 M IY1","JH IY1 M IY1","JH M IY1","JH M IY0","JH ER0 M IY1","JH UW1 M IY1",
     "JH AY1 M AH0","JH IH1 M AH0","JH EH1 M AH0","JH IH1 M IH0","JH IY1 M IH0","j ī m ǐ","j í m í","j ūn m í"]
V = ["AO1","OW1","AW1","AH1","UW1","AA1"]
lines = [f"{h} K L {v} D @W{n}" for n,(h,v) in enumerate(itertools.product(J, V), 1)]
```
I regenerated it from that exact code and validated it against `tokens.txt` (0 missing tokens):
```
JH IH1 M IY0 K L AO1 D @W1
JH IH1 M IY0 K L OW1 D @W2
JH IH1 M IY0 K L AW1 D @W3
JH IH1 M IY0 K L AH1 D @W4
JH IH1 M IY0 K L UW1 D @W5
JH IH1 M IY0 K L AA1 D @W6
JH IY1 M IY0 K L AO1 D @W7
JH IY1 M IY0 K L OW1 D @W8
JH IY1 M IY0 K L AW1 D @W9
JH IY1 M IY0 K L AH1 D @W10
JH IY1 M IY0 K L UW1 D @W11
JH IY1 M IY0 K L AA1 D @W12
JH IH1 M IY1 K L AO1 D @W13
JH IH1 M IY1 K L OW1 D @W14
JH IH1 M IY1 K L AW1 D @W15
JH IH1 M IY1 K L AH1 D @W16
JH IH1 M IY1 K L UW1 D @W17
JH IH1 M IY1 K L AA1 D @W18
JH IY1 M IY1 K L AO1 D @W19
JH IY1 M IY1 K L OW1 D @W20
JH IY1 M IY1 K L AW1 D @W21
JH IY1 M IY1 K L AH1 D @W22
JH IY1 M IY1 K L UW1 D @W23
JH IY1 M IY1 K L AA1 D @W24
JH M IY1 K L AO1 D @W25
JH M IY1 K L OW1 D @W26
JH M IY1 K L AW1 D @W27
JH M IY1 K L AH1 D @W28
JH M IY1 K L UW1 D @W29
JH M IY1 K L AA1 D @W30
JH M IY0 K L AO1 D @W31
JH M IY0 K L OW1 D @W32
JH M IY0 K L AW1 D @W33
JH M IY0 K L AH1 D @W34
JH M IY0 K L UW1 D @W35
JH M IY0 K L AA1 D @W36
JH ER0 M IY1 K L AO1 D @W37
JH ER0 M IY1 K L OW1 D @W38
JH ER0 M IY1 K L AW1 D @W39
JH ER0 M IY1 K L AH1 D @W40
JH ER0 M IY1 K L UW1 D @W41
JH ER0 M IY1 K L AA1 D @W42
JH UW1 M IY1 K L AO1 D @W43
JH UW1 M IY1 K L OW1 D @W44
JH UW1 M IY1 K L AW1 D @W45
JH UW1 M IY1 K L AH1 D @W46
JH UW1 M IY1 K L UW1 D @W47
JH UW1 M IY1 K L AA1 D @W48
JH AY1 M AH0 K L AO1 D @W49
JH AY1 M AH0 K L OW1 D @W50
JH AY1 M AH0 K L AW1 D @W51
JH AY1 M AH0 K L AH1 D @W52
JH AY1 M AH0 K L UW1 D @W53
JH AY1 M AH0 K L AA1 D @W54
JH IH1 M AH0 K L AO1 D @W55
JH IH1 M AH0 K L OW1 D @W56
JH IH1 M AH0 K L AW1 D @W57
JH IH1 M AH0 K L AH1 D @W58
JH IH1 M AH0 K L UW1 D @W59
JH IH1 M AH0 K L AA1 D @W60
JH EH1 M AH0 K L AO1 D @W61
JH EH1 M AH0 K L OW1 D @W62
JH EH1 M AH0 K L AW1 D @W63
JH EH1 M AH0 K L AH1 D @W64
JH EH1 M AH0 K L UW1 D @W65
JH EH1 M AH0 K L AA1 D @W66
JH IH1 M IH0 K L AO1 D @W67
JH IH1 M IH0 K L OW1 D @W68
JH IH1 M IH0 K L AW1 D @W69
JH IH1 M IH0 K L AH1 D @W70
JH IH1 M IH0 K L UW1 D @W71
JH IH1 M IH0 K L AA1 D @W72
JH IY1 M IH0 K L AO1 D @W73
JH IY1 M IH0 K L OW1 D @W74
JH IY1 M IH0 K L AW1 D @W75
JH IY1 M IH0 K L AH1 D @W76
JH IY1 M IH0 K L UW1 D @W77
JH IY1 M IH0 K L AA1 D @W78
j ī m ǐ K L AO1 D @W79
j ī m ǐ K L OW1 D @W80
j ī m ǐ K L AW1 D @W81
j ī m ǐ K L AH1 D @W82
j ī m ǐ K L UW1 D @W83
j ī m ǐ K L AA1 D @W84
j í m í K L AO1 D @W85
j í m í K L OW1 D @W86
j í m í K L AW1 D @W87
j í m í K L AH1 D @W88
j í m í K L UW1 D @W89
j í m í K L AA1 D @W90
j ūn m í K L AO1 D @W91
j ūn m í K L OW1 D @W92
j ūn m í K L AW1 D @W93
j ūn m í K L AH1 D @W94
j ūn m í K L UW1 D @W95
j ūn m í K L AA1 D @W96
```

The pinyin heads exist because the model emits pinyin for reverberant or accented speech. The twostage agent says reverb was the main loss before this list.

Other lists by the same agent:
- **wide4** (20 lines): `J[:4] + ["JH M IY1"]` × `["AO1","OW1","AW1","AH1"]`, same `@W<n>` numbering.
- **short** (36): heads `["M IY0","M IY1","M AH0","M IH0","m í","m ǐ"]` × V.
- **wideshort** = wide + short (132).
- **mid** (36): `{IY0,IY1,AH0,IH0,í,ǐ} K L V D @Q<i>`.
- **kld** (6): `K L {V} D @K<i>`. CLAUDE alone, which fires on far too much.

**ph_b_jc (12 lines), the tricks agent's "fusion" list** (`exp-tricks/kw/ph_b_jc.txt`):
```
JH IH1 M IY0 K L AO1 D @V1
JH IH1 M IY0 K L OW1 D @V2
JH IH1 M IY0 K L AW1 D @V3
JH IY1 M IY0 K L OW1 D @V4
JH IH1 M IY1 K L OW1 D @V5
JH IH1 M IY0 @J1
JH IY1 M IY0 @J2
JH IH1 M IY1 @J3
JH IY1 M IY1 @J4
K L AO1 D @C1
K L OW1 D @C2
K L AW1 D @C3
```

**Settings agent lists** (`exp-settings/kw/`; the generators are in its transcript and are deterministic):
```python
# gen_variants.py -> prior{2,5,10,20,40}.txt (first N of `order`), product80.txt (all J x K)
J = {"j1":"JH IH1 M IY0","j2":"JH IY1 M IY0","j3":"JH IH0 M IY1","j4":"JH IY0 M IY1","j5":"CH IH1 M IY0",
     "j6":"JH IH1 M IY1","j7":"JH IY1 M IY1","j8":"JH IH0 M IY0","j9":"JH IH1 M IH0","j10":"CH IY1 M IY0"}
K = {"k1":"K L OW1 D","k2":"K L AO1 D","k3":"K L AW1 D","k4":"K L AA1 D","k5":"G L OW1 D","k6":"K L OW1 T",
     "k7":"K L AH1 D","k8":"K L AO1 T"}
order = ["j1k1","j1k2","j2k1","j3k1","j1k3","j2k2","j3k2","j5k1","j1k4","j1k5","j4k1","j6k1","j7k1","j8k1","j2k3",
         "j3k3","j1k6","j1k7","j9k1","j5k2","j2k4","j2k5","j2k6","j2k7","j3k4","j3k5","j3k7","j6k2","j6k3","j7k2",
         "j7k3","j7k7","j8k2","j8k3","j9k2","j10k1","j4k2","j6k7","j1k8","j5k3"]
line = lambda v: f"{J[j]} {K[k]} @{v.upper()}"          # e.g. "JH IH1 M IY0 K L OW1 D @J1K1"
# gen_wide.py -> wide60 / wide252 / mixed12
V1all = ["IH1","IY1","IH0","IY0","","EH1","UW1","AH0","ER0"]; V2all = ["IY0","IY1","IH0","AH0"]
V3all = ["OW1","AO1","AW1","AH1","UW1","OW2","AA1"]
# line: "JH [V1] M V2 K L V3 D @JH{V1 or 'x'}_M{V2}_KL{V3}D", e.g. "JH IH1 M IY0 K L OW1 D @JHIH1_MIY0_KLOW1D"
# wide60  = product(["IH1","IY1","IH0","IY0",""], ["IY0","IY1","IH0"], ["OW1","AO1","AW1","AH1"])
# wide252 = product(V1all, V2all, V3all)
# mixed12 = f"{h} K L {v3} D @ZH{i}_{v3}" for i,h in enumerate(["j ī m ǐ","j í m ǐ","j ūn m í","zh ēn m ì"]) for v3 in OW1,AO1,AW1
# prior40mix = prior40 + mixed12 (52 lines)
# tier files on wide252: core = {JHIH1_MIY0_KLOW1D, JHIH1_MIY0_KLAO1D, JHIH1_MIY0_KLAW1D, JHIY1_MIY1_KLOW1D,
#   JHIY1_MIY0_KLOW1D, JHIY1_MIY1_KLAO1D}; tierB: core lines get ":1.5"; tierT: non-core get "#0.25";
#   tierBT: core ":1.5", others ":1.0 #0.20"
# pk_default2_a: "JH IH1 M IY0 K L AO1 D :1.0 @A" / "JH IH1 M IY0 K L OW1 D :1.5 @B"
# pk_default2_b: ":1.5 @A" / ":1.0 @B";  pk_default2_c: ":1.5 #0.05 @A" / ":1.5 #0.30 @B"
```

### 3.2 What the zh-en model actually hears (greedy decode of the 11 `tts2` positives)
The decode used `OnlineRecognizer` on the same transducer files: greedy_search, `setModelType("zipformer2")`, blank penalty 0.

| clip | name region |
|---|---|
| pos-Aoede-0 | JH IY1 M IY0 K L AW1 D |
| pos-Aoede-1 | JH IY1 M IY0 K L AH1 D |
| pos-Aoede-2 | JH AY1 M AH0 K L UW1 D |
| pos-Charon-0 | JH EH1 M AH0 N AY1 K L OW1 D |
| pos-Charon-1 | JH ER0 M IY1 K L AO1 D |
| pos-Charon-2 | JH UW1 M IY1 K L AO1 D |
| pos-Kore-1 | JH M IY1 K L OW1 D |
| pos-Kore-2 | j ūn m í K L OW1 D |
| pos-Puck-0 | JH IH1 M IY0 K L AW1 D |
| pos-Puck-1 | j ī m ǐ K L AO1 D |
| pos-Puck-2 | JH IY1 M IH0 NG K L AH1 D |

The most common name regions in the clean and noisy positives were:
- `JH IH1 M IY0 K L AW1 D` 22
- `JH EH1 M AH0 N AY1 K L OW1 D` 13
- `JH M IY1 K L AH1 D` 9
- `JH IY1 M IY1 K L OW2 D` 7
- `j ūn m í K L OW1 D` 6
- `JH UW1 M IY1 K L OW1 D` 6
- …
- 245 of 407 positives had no recognizable name region.

**Overfitting warning:** part of `wide` (`JH ER0 M IY1`, `JH AY1 M AH0`, `j ūn m í`, …) was taken from these decodes of the same 11 clips that every eval positive is built from.

### 3.3 GigaSpeech keyword lines (BPE)
- `▁` (U+2581) marks a word start. `tokens.txt` has **no `▁J` piece**, so "JIMMY" becomes a standalone `▁` token followed by `J IM M Y`.
- The agent tokenized with its own stdlib reader of `bpe.model` (`exp-giga/tools/bpe.py`, lost; the model is unigram, so Viterbi). Equivalent tools: `sentencepiece` `encode(..., out_type=str)`, or `sherpa-onnx-cli text2token --tokens tokens.txt --tokens-type bpe --bpe-model bpe.model`.
- Its output for the model's own `keywords_raw.txt` matched the shipped `keywords.txt` exactly (e.g. `▁HE LL O ▁WORLD`, `▁ L IGHT ▁UP`, `▁LOVE LY ▁CHI L D`).
- Tokenizations of spelling variants:

```
JIMMY CLOUD   ▁ J IM M Y ▁C LO U D        JIMMY CLAUDE  ▁ J IM M Y ▁C LA U DE
JIMMIKLOAD    ▁ J IM M I K LO AD          JIMMYCLAUDE   ▁ J IM M Y C LA U DE
GIMME CLOUD   ▁G IM ME ▁C LO U D          JIMMY GLOOD   ▁ J IM M Y ▁G LO O D
GEMINI CLOUD  ▁G E M IN I ▁C LO U D       JIM MCCLOUD   ▁ J IM ▁ M C C LO U D
```

The full ranked list `exp-giga/kw/ranked.txt` (46 variants; origin: D = seen in greedy decodes of the positives, H = by hand, W = JIMMY + a real word). Each line is written as `<pieces> @Vnn`:
```
V01 ▁ J IM M Y ▁C LO U D        D JIMMY CLOUD (most frequent decode)
V02 ▁ J IM M Y ▁C LA U DE       H JIMMY CLAUDE (true spelling)
V03 ▁ J IM M Y ▁C LA U D        D    V04 ▁ J IM M Y ▁C LO D          D
V05 ▁ J IM M Y ▁G LO O D        D    V06 ▁ J IM M I K LO AD          D (one word)
V07 ▁ J IM ▁C LO U D            D    V08 ▁ J IM M Y C LO U D         H (one word)
V09 ▁ J IM M Y ▁C LO AD         H    V10 ▁ J IM M Y ▁K LO D          H
V11 ▁ J IM M Y ▁C LO DE         H    V12 ▁ J IM M Y ▁K LO U D        H
V13 ▁ J IM M Y ▁G LA U D        H    V14 ▁ J IM I ▁C LO U D          H
V15 ▁ J IM M I E ▁C LA U DE     H    V16 ▁G IM ME ▁C LO U D          H
V17 ▁ J IM M Y ▁C LO W D        H    V18 ▁ J IM IC LO U D            H (one word)
V19 ▁JE M M Y ▁C LO U D         H    V20 ▁ J IM M Y ▁G LO ND         D
V21 ▁ J IM M Y ▁G LO B          D    V22 ▁ J IM M Y ▁C LO TH         D
V23 ▁ J IM M Y ▁C LU B          D    V24 ▁ J V ▁C LO U D             D
V25 ▁G E M IN I ▁C LO U D       H    V26 ▁ J IM M LO AD              D
V27 ▁ J IM M Y ▁C LA D          D    V28 ▁ J IM M Y ▁C LO A K        D
V29 ▁ J I B B Y ▁C LO U D       D    V30 ▁JA M I E ▁C LO U D         H
V31 ▁ J IM M Y ▁ M C C LO U D   H    V32 ▁ J IM M Y ▁LO U D          W
V33 ▁ J IM M Y ▁C LO U T        W    V34 ▁ J IM M Y ▁C LO W N        W
V35 ▁G E M IN E ▁I ▁C LO U D    D    V36 ▁G ER M IC ▁LO AD           D
V37 ▁G ME E K ▁LO AD            D    V38 ▁P AGE ▁ M C LO AD          D
V39 ▁G IG MA ▁G LO W ED         D    V40 ▁ J IM ▁ M C LO U D         H
V41 ▁ D J IM M Y ▁C LO U D      H    V42 ▁G IM A ▁C LO TH            D
V43 ▁JE N N ▁C LU T             D    V44 ▁ J IM M Y ▁C LA U          H
V45 ▁G I M M Y ▁C LO U D        H    V46 ▁ J E M M Y ▁C LO U D       H
```

I re-validated V01, V02, V03, V05, V07, V13, V16, V21, V22, V23, V27, V33, V40, V43 and V44 against the on-disk `tokens.txt`: all OK.

**The GigaSpeech keyword**, `kw/c1.txt` (one line):
```
▁ J IM M Y ▁C LO U D @V01
```

Subsets:
- `c2` = V01, V02
- `hand5` = V01, V02, V11, V10, V12
- `dec5` = V01, V03, V04, V05, V06
- `top5` / `top10` / `top20` / `top40` = the first N of the list
- `all46`
- `oneword3` = V06, V08, V18
- `words6` = V01, V32, V33, V34, V22, V02
- `suffix` = `J IM M Y ▁C LO U D @S1` / `IM M Y ▁C LO U D @S2` (dropping the leading `▁`). This gave **0 hits**.

Defined but **never measured** (the agent was killed): `g4` = V01, V05, V16, V40; `g6` = +V43, V22; `g9` = +V07, V13, V30; `g10` = +V21; `t16` = +V35, V42, V36, V25, V26, V38.

Greedy int8 decodes of the 11 positives as text:
- Aoede-0 "JIMMY CLOUD TENLY MESSYMA"
- Aoede-1 "HAY JIMMY CLOUD ATAIR"
- Aoede-2 "THE GIGMA GLOWED MICHAEL DAKSHI"
- Charon-0 "GEMINE I CLOUD DENY MISSIMA"
- Charon-1 "HE JIMMY CLOUD A THYO"
- Charon-2 "TAKED GMEEK LOAD MISHAV"
- Kore-1 "PAY JIMMY CLOUD UTTAIL"
- Kore-2 "THE GAY JIMMY CLOUD MICHAEL TAXHAV"
- Puck-0 "JIMMY CLOUD TENLY MISSIMA"
- Puck-1 "HEY JIMMY CLOD AT TIME"
- Puck-2 "…TAKE JIMMY GLOOD MISHAV"

The negatives were decoded as "JIMMY DAVIDLY…" and "CLOUD MONETTE…" / "CLUB WOMAN…" (the confusers). Exact "JIMMY CLOUD" appeared in 34/132 clean decodes and in 18 / 9 / 5 / 1 of 66 noisy decodes at SNR 20 / 10 / 5 / 0. Reverb breaks it ("HAGENCLAIM", "PAGE RECORD", "JV CLOUD").

---

## 4. Parameters

| cfg key | Java setter | values tried | note |
|---|---|---|---|
| threshold | `setKeywordsThreshold` | 0.02–0.65 | Java default 0.25. **Barely matters at maxActivePaths 4.** It matters more at 16–64. |
| score (boost) | `setKeywordsScore` | 1.0–8.0 | Java default 1.5, C++ default 1.0 |
| maxActivePaths | `setMaxActivePaths` | 4, 8, 16, 32, 48, 64, 128, 256 | Java default 4. **The biggest lever by far.** |
| numTrailingBlanks | `setNumTrailingBlanks` | 0, 1, 2, 3 | **The Java builder default is 2** (C++/Python 1). All runs set 1 explicitly. 0–3 gave identical recall; they only shift delay (−0.53 / −0.53 / −0.51 / −0.47 s) |
| chunk | encoder file | 16 / 8 | chunk-8 is worse and slower |
| precision | encoder+joiner file | int8 / fp32 | no meaningful difference (within chunk-phase noise) |
| numThreads | `setNumThreads` | 1 (2 once) | 2 threads gave identical hits |
| provider | `setProvider` | `"cpu"` always | |
| stepMs | feeding piece | 20, 100, 320 | **identical detections** (0 flips); only latency moves: 20 ms −0.050 s, 320 ms +0.110 s vs 100 ms. 50 ms pieces from our mic are fine. |

---

## 5. Results: zh-en

Recall columns: clean | noisy SNR 20 / 10 / 5 / 0 | stream_pos. Then FA/h on `stream_neg` (1.000 h) and on the stream_pos non-target time (0.255 h).
Unless a row says otherwise, the settings are chunk-16, int8, numThreads 1, stepMs 100, numTrailingBlanks 1.

### 5.1 Baseline (default list, thr 0.25, score 1.5, maxActivePaths 4)
- clean 63/132 = **47.7 %**; noisy 43.9 / 30.3 / 16.7 / 1.5 % (61/264 = 23.1 %); stream_pos 23/88 = **26.1 %** (19/44 at SNR 10, 4/44 at SNR 5)
- 0/108 clean negatives and 0/180 noisy negatives fired
- **1.00 FA/h** on stream_neg (one hit, at stream_neg3 177.2 s, label B, tokens spanning 2.6 s); 0.00/h on stream_pos
- dry 42/66 vs reverb 21/66; noisy dry 53/148 vs reverb 8/116
- pos-Aoede-2 and pos-Puck-1 were 0/12; pos-Charon-2 12/12
- Idle RTF: 0.0076–0.0078 on one thread

### 5.2 Settings sweeps (exp:settings, from its transcript; it never finished)
Columns: clean / n20 / n10 / n5 / n0 / strm | FA/h neg | min per-voice recall (minV). In this agent's table, "1.2" for the score means 1.25.

maxActivePaths 4, default list, threshold × score (p1). The threshold has no effect (t0.02 = t0.05 = t0.25 at equal score):

| thr / score | clean | n20 | n10 | n5 | n0 | strm | FA/h |
|---|---|---|---|---|---|---|---|
| 0.02 / 1.0 | 45.5 | 40.9 | 30.3 | 13.6 | 1.5 | 25.0 | 0 |
| 0.02 / 1.5 | 47.7 | 43.9 | 30.3 | 16.7 | 1.5 | 26.1 | 1 |
| 0.02 / 2.0 | 48.5 | 45.5 | 30.3 | 16.7 | 1.5 | 26.1 | 2 |
| 0.02 / 3.0 | 52.3 | 47.0 | 34.8 | 16.7 | 4.5 | 31.8 | 6 |
| 0.02 / 4.0 | 53.8 | 48.5 | 39.4 | 18.2 | 4.5 | 34.1 | 9 |
| 0.02 / 6.0 | 57.6 | 48.5 | 40.9 | 18.2 | 4.5 | 34.1 | 22 |

More variants at maxActivePaths 4 (p2):
- prior10 t0.05 s2.0: 52.3 / 51.5 / 34.8 / 18.2 / 1.5 / 27.3, 2/h
- prior40 t0.05 s2.0: 59.9 / 57.6 / 37.9 / 19.7 / 4.5 / 33.0, 2/h
- prior40 s4.0: 64.4 / 57.6 / 45.5 / 24.2 / 9.1 / 38.6, 17/h

Search width, trailing blanks, chunk and precision (p3; thr 0.05; FA/h on stream_neg; cFA/nFA = negative clips with a hit, out of 108 / 180):

| list / score | map4 | map8 | map16 | map32 | chunk-8 | fp32 |
|---|---|---|---|---|---|---|
| default2 s2.0 | 48.5/45.5/30.3/16.7/1.5/26.1, 2/h | 67.4/66.7/50.0/31.8/9.1/46.6, 8/h | 81.8/77.3/60.6/42.4/13.6/53.4, 17/h | 90.9/86.4/72.7/59.1/19.7/63.6, 33/h (cFA 5, nFA 15) | 49.2/37.9/30.3/10.6/3.0/21.6, 0/h | 49.2/47.0/31.8/16.7/3.0/28.4, 3/h |
| default2 s4.0 | 53.8/…/34.1, 9/h | 81.1/…/55.7, 94/h | 84.9/…/70.5, 168/h | 90.9/…/65.9, 311/h | 51.5/…/25.0, 5/h | 54.5/…/31.8, 10/h |
| prior40 s2.0 | 59.9/57.6/37.9/19.7/4.5/33.0, 2/h | 76.5/69.7/57.6/34.8/9.1/47.7, 10/h | 86.4/77.3/68.2/48.5/16.7/54.5, 18/h | 90.9/84.9/72.7/63.6/27.3/63.6, 55/h | 57.6/…/30.7, 0/h | 59.1/…/36.4, 3/h |
| prior40 s4.0 | 64.4/…/38.6, 17/h | 84.1/…/56.8, 106/h | 93.2/…/67.0, 219/h | 91.7/…/72.7, 423/h | 65.1/…/35.2, 11/h | 61.4/…/38.6, 16/h |

numTrailingBlanks 0, 2 and 3 matched 1 exactly in every row (only the delay moved).

Best low-FA settings (p4 / p5 / p7, chunk-16 int8). The "+span1.0" columns drop hits whose token span `ts[-1]-ts[0]` is over 1.0 s:

| config | clean | n20 | n10 | n5 | n0 | strm | FA/h | FA/h +span1.0 |
|---|---|---|---|---|---|---|---|---|
| default2 t0.20 s1.5 map16 | 75.8 | 69.7 | 56.1 | 37.9 | 10.6 | 47.7 | 1 | 0 |
| default2 t0.10 s1.25 map32 | 84.9 | 77.3 | 62.1 | 43.9 | 13.6 | 48.9 | 0 | 0 |
| prior40 t0.10 s1.0 map32 | 81.8 | 74.2 | 59.1 | 42.4 | 9.1 | 48.9 | 0 | 0 |
| prior40 t0.10 s1.25 map32 | 85.6 | 77.3 | 62.1 | 48.5 | 15.2 | 54.5 | 1 | 0 |
| prior40 t0.10 s1.5 map32 | 87.1 | 78.8 | 66.7 | 53.0 | 19.7 | 59.1 | 7 | 4 |
| prior40 t0.10 s1.0 map64 | 84.9 | 75.8 | 60.6 | 45.5 | 13.6 | 51.1 | 1 | 1 |
| prior40 t0.10 s1.25 map64 | 89.4 | 81.8 | 68.2 | 53.0 | 21.2 | 59.1 | 5 | 3 |
| prior20 t0.10 s1.25 map32 | 84.1 | 77.3 | 62.1 | 48.5 | 16.7 | 54.5 | 1 | 0 |
| product80 t0.10 s1.25 map32 | 86.4 | 77.3 | 62.1 | 50.0 | 15.2 | 54.5 | 1 | 0 |
| wide60 t0.10 s1.25 map32 | 86.4 | 78.8 | 62.1 | 50.0 | 16.7 | 54.5 | 1 | 0 |
| wide252 t0.10 s1.25 map32 | 84.9 | 81.8 | 66.7 | 53.0 | 21.2 | 56.8 | 4 | 1 |
| tierB_wide252 t0.10 s1.0 map32 | 84.9 | 80.3 | 69.7 | 51.5 | 18.2 | 59.1 | 9 | 5 |
| pk_default2_b t0.10 s1.25 map32 | 87.1 | 80.3 | 65.1 | 47.0 | 16.7 | 53.4 | 4 | 2 |

Other observations:
- Per-voice recall of the winners (clean + noisy + stream), e.g. prior40 t0.10 s1.25 map32: Aoede 46.6 / Charon 62.6 / Kore 66.3 / Puck 69.9 %. **Aoede is always the weakest voice.**
- In the one default2 config whose stream_neg false alarms were listed one by one (a p3 config), every alarm was label B `JH IH1 M IY0 K L OW1 D`. Spans were 0.48–2.28 s, and babble sentences had started 1–3 s before each one.

### 5.3 Stage-1 sweep of the twostage agent (all 70 configs are in its journal)
Name = `<list>_p<maxActivePaths>_s<score>`. The threshold is 0.03 unless written. cFA% / nFA% = negative clips with a hit.

| config | clean | n20 | n10 | n5 | n0 | strm | cFA% | nFA% | FA/h neg | FA/h pos |
|---|---|---|---|---|---|---|---|---|---|---|
| default (baseline) | 47.7 | 43.9 | 30.3 | 16.7 | 1.5 | 26.1 | 0 | 0 | 1 | 0 |
| wide_t0.03_s2.0 (p4) | 68.2 | 60.6 | 42.4 | 18.2 | 3.0 | 37.5 | 0 | 0 | 1 | 0 |
| wide_t0.03_s4.0 (p4) | 68.9 | 65.1 | 42.4 | 21.2 | 3.0 | 42.0 | 0 | 1.1 | 6 | 0 |
| wide_p16_s2.0 | 84.9 | 77.3 | 60.6 | 47.0 | 22.7 | 61.4 | 3.7 | 5.6 | 19 | 7.84 |
| wide_p32_s1.5 | 85.6 | 80.3 | 63.6 | 50.0 | 22.7 | 63.6 | 0 | 3.3 | 9 | 7.84 |
| wide_p32_s2.0 | 90.9 | 86.4 | 71.2 | 57.6 | 31.8 | 64.8 | 6.5 | 9.4 | 52 | 31.38 |
| wide_p32_s2.5 | 93.9 | 86.4 | 80.3 | 62.1 | 37.9 | 69.3 | 16.7 | 22.8 | 116 | 86.29 |
| wide4_p32_s2.0 | 90.9 | 84.9 | 75.8 | 63.6 | 21.2 | 62.5 | 3.7 | 8.9 | 36 | 15.69 |
| **wide_p64_s1.0** (best single stage) | **85.6** | **78.8** | **63.6** | **50.0** | **16.7** | **55.7** | 0 | 0 | **2.00** | 3.92 |
| wide_p64_s1.0_t0.25 | 81.8 | 77.3 | 59.1 | 47.0 | 13.6 | 54.5 | 0 | 0 | 2 | 3.92 |
| wide_p64_s1.25 | 88.6 | 83.3 | 69.7 | 56.1 | 27.3 | 63.6 | 0.9 | 5.0 | 10 | 23.53 |
| wide_p64_s1.5 | 91.7 | 84.9 | 71.2 | 63.6 | 33.3 | 67.0 | 8.3 | 10.6 | 36 | 39.22 |
| wide_p64_s2.0 | 94.7 | 90.9 | 80.3 | 71.2 | 39.4 | 76.1 | 25.0 | 26.1 | 139 | 121.59 |
| wide_p64_s3.0 | 97.7 | 90.9 | 92.4 | 86.4 | 74.2 | 81.8 | 48.1 | 61.1 | 552 | 588.33 |
| wide_p128_s1.0 | 86.4 | 78.8 | 68.2 | 54.5 | 21.2 | 58.0 | 0 | 0 | 6 | 3.92 |
| wide_p128_s1.25 | 90.9 | 86.4 | 74.2 | 60.6 | 31.8 | 68.2 | 4.6 | 8.9 | 23 | 27.45 |
| wide_p128_s1.5 | 97.0 | 89.4 | 83.3 | 69.7 | 45.5 | 76.1 | 19.4 | 23.9 | 135 | 113.74 |
| wide_p128_s2.0 | 97.7 | 92.4 | 89.4 | 83.3 | 68.2 | 85.2 | 47.2 | 58.3 | 493 | 478.51 |
| wide_p128_s2.5 | 98.5 | 97.0 | 97.0 | 95.5 | 90.9 | 89.8 | 64.8 | 82.2 | 968 | 980.55 |
| wide_p256_s1.0 | 87.1 | 80.3 | 68.2 | 54.5 | 21.2 | 58.0 | 0 | 0 | 8 | 7.84 |
| wide_p256_s1.5 | 97.0 | 90.9 | 86.4 | 78.8 | 53.0 | 81.8 | 38.0 | 39.4 | 258 | 223.57 |
| kld_p4_s2.0 (CLAUDE only) | 81.8 | 71.2 | 59.1 | 40.9 | 15.2 | 53.4 | 19.4 | 7.8 | 25 | 19.61 |

The best single stage, as a Java config:
```java
keywordsFile = wide.txt (96 lines); setKeywordsThreshold(0.03f); setKeywordsScore(1.0f); setMaxActivePaths(64); setNumTrailingBlanks(1);
// encoder/joiner ...-chunk-16-left-64.int8.onnx, decoder ...-chunk-16-left-64.onnx, numThreads 1, provider "cpu"
```
- stream_pos: 32/44 at SNR 10 and 17/44 at SNR 5.
- The hit comes about 0.6 s before the sentence ends.
- CPU is about 1.2× the default.

### 5.4 Tricks around the detector (exp:tricks)
DEFAULT = the baseline above. BOOST = thr .10, score 3.5, maxActivePaths 4, 5 variants: 62/132, 30/24/14/2 of 66, 25/88; noisy negatives 3/180; 8.00/h and 3.92/h.

**Chunk-phase chaos (the main finding):**
- The model works in 320 ms chunks. Shifting the input by 40–300 ms flips 13–51 of the 484 positives, and −80 dBFS dither flips 12.
- A shift of exactly 320 or 640 ms flips 0 stream positives.
- So **single-config differences of about ±10–15 positives are noise**. Use paired gained/lost counts.

1. **Input conditioning** (live AGC, high-pass at 100 Hz, peak normalization, causal dynaudnorm): no real gain.
   - Look-ahead dynaudnorm looked like a gain, but it added 300 ms. Against a pure 300 ms delay it was +13/−12, so the effect was the phase shift.
   - Fixed gain hurts both ways: +6 dB gave +5/−19, −6 dB gave +3/−11.
   - Research adds: do not put a denoiser or NoiseSuppressor in front of KWS (in #3809 GTCRN dropped recall from 10/10 to 4–6/10).
2. **Word fusion** (JIMMY and CLAUDE as separate keywords): it works **only if the stream is NOT reset after a JIMMY hit**. With the normal reset, a fused hit never happened (0/132).
   - Without the reset, CLAUDE follows JIMMY by 0.3–0.4 s (max 0.7 s).
   - No negative produced JIMMY then CLAUDE within 1.5 s. JIMMY alone fired on 33/36 "ג'ימי" negatives, CLAUDE alone on 26/36 "קלוד מונה" negatives.
   - `fsnp_b` uses one spotter with `ph_b_jc.txt` at the BOOST settings (maxActivePaths 4) and wakes on a V* hit, or on C* 0–0.8 s after J*. Result: 69/132, 33/27/11/2 of 66, 28/88, **zero false alarms anywhere**, at 1× CPU. Paired: +32/−9 vs DEFAULT (p = .0004).
   - CLAUDE alone with a strict threshold cannot separate "קלוד מונה": at #.45 it got 39/132 with 11/108 clean negatives firing.
3. **Span post-filter**: reject a hit whose token span `ts[-1]-ts[0]` is over 1.2 s.
   - Positive spans: p50 0.52–0.56 s, p90 0.64–0.80 s. False-alarm spans: 1.24–3.08 s.
   - On BOOST: stream_neg 8.00 → 0.00/h, noisy negatives 3 → 1, at a cost of 70 → 68 noisy positives and 25 → 23 stream positives.
   - It does **not** separate GigaSpeech false alarms at maxActivePaths 16 (spans 0.4–2.48 s).
4. **Long streams / resets**:
   - No stream-age effect. A fresh stream vs 1080 s of babble pre-roll at the same phase gave DEFAULT 19 vs 20 of 88.
   - Periodic resets do not help: every 10 s 19/88, 30 s 23/88, 60 s 25/88. Energy-VAD resets give 21–26/88.
   - Two staggered streams (2× CPU) help: DEFAULT 28/88 and 31/88 (resets every 20 s / 60 s) at 1.00/h. The gain comes from the different chunk phases.
   - The general form is N streams with phase offsets, hits ORed. DEFAULT ×2 (0, 160 ms) gives 65/132, 76/264, 28/88 at 1.00/h (+22/−0). ×4 (0, 80, 160, 240 ms) gives 65/132, 85/264, 34/88 at 1.00/h (+37/−0).
   - **Failure:** with no reset after a JIMMY hit and maxActivePaths 8, the decoder went **silent for minutes**. Nothing fired on stream_neg3 after a JIMMY hit at 23.9 s (19.6 min), and stream_pos fell to 19/88 while clips were at 97/132. **Fix: reset 1.5 s after a JIMMY hit that no other hit followed** (40/88). This may be related to the 1.13.8 threshold bug; not established.
5. **maxActivePaths 8 control** (DEFAULT + map8): 84/132, 88/264, 37/88, zero false alarms. BOOST + map8 gives 52/h.
6. **Best tricks results**:
   - `fsnp_b_map8_hold15_span12`: `ph_b_jc.txt`, thr 0.10, score 3.5, maxActivePaths 8, no reset after J* (deferred reset 1.5 s), wake = V* with span ≤ 1.2 s, or C* 0–0.8 s after J*, 2 s refractory.
     - Result: 97/132 = **73.5 %**; 42/34/19/6 of 66 (38.3 %); stream **40/88 = 45.5 %**; **0 false alarms** (0/108, 0/180, 0.00/h, 0.00/h).
     - 1 stream, RTF the same as DEFAULT.
   - Same rule on 2 streams offset by 160 ms (`_x2`, 2× CPU): 102/132 = **77.3 %**; 47/42/25/10 of 66 (47.0 %); stream **47/88 = 53.4 %**; **1.00/h**. Paired +127/−1 vs DEFAULT.

### 5.5 The two-stage method (exp:twostage) and its results
How stage 2 worked:
- Stage 1 runs continuously. On each stage-1 hit at time t (samples fed, quantized to 100 ms), cut **[t − 3.0 s, t + 0.7 s]** (3.7 s) from the audio.
- Feed the cut into a **fresh stream** of a second `KeywordSpotter`: the cut, then 0.5 s of zeros, then `inputFinished`. Wake only if it hits.
- In the app: keep a 3.7 s ring buffer, wait 0.7 s after the stage-1 hit, decode the buffer, wake if the second spotter hits.
- Hits came about 0.5 s before the sentence end, and the sentence fit inside the cut in all 30 sampled stream positives.

**Best free two-stage:** stage 1 `wide_p128_s1.5` (wide.txt, thr 0.03, score 1.5, maxActivePaths 128), then stage 2 `st_wide_p64_s1.0` (wide.txt, thr 0.03, score 1.0, maxActivePaths 64, chunk-16 int8):
- clean 112/132 = **84.8 %**; noisy 77.3 / 60.6 / 51.5 / 16.7 %; stream **56/88 = 63.6 %** (34/44 at SNR 10 = 77.3 %, 22/44 at SNR 5 = 50.0 %)
- false alarms 0/108, 0/180, **1.0/h** on stream_neg, 0/h on stream_pos
- 135 stage-2 runs per hour = 500 s of extra decoding per hour (about 14 % of real time) at maxActivePaths 64
- stage 1 at maxActivePaths 128 costs about 1.6–2× the default CPU
- added latency: 0.7 s post-roll plus decoding 4.2 s of audio (about 0.1–0.2 s on the loaded desktop)

Stage-2 alternatives:

| stage1 → stage2 | clean | n20 | n10 | n5 | n0 | sp10 | sp5 | strm | FA/h neg | calls/h |
|---|---|---|---|---|---|---|---|---|---|---|
| wide_p64_s1.0 → kws st_wide_p64_s1.0 | 84.8 | 75.8 | 59.1 | 48.5 | 15.2 | 72.7 | 36.4 | 54.5 | 0.0 | 2 |
| wide_p64_s1.25 → st_wide_p64_s1.0 | 84.8 | 75.8 | 60.6 | 50.0 | 16.7 | 72.7 | 45.5 | 59.1 | 1.0 | 10 |
| wide_p64_s1.5 → st_wide_p64_s1.0 | 84.8 | 75.8 | 60.6 | 51.5 | 16.7 | 75.0 | 47.7 | 61.4 | 1.0 | 36 |
| wide_p64_s2.0 → st_wide_p64_s1.0 | 84.8 | 77.3 | 60.6 | 51.5 | 19.7 | 77.3 | 47.7 | 62.5 | 2.0 | 139 |
| **wide_p128_s1.5 → st_wide_p64_s1.0** | 84.8 | 77.3 | 60.6 | 51.5 | 16.7 | 77.3 | 50.0 | **63.6** | **1.0** | 135 |
| wide_p128_s2.0 → st_wide_p64_s1.0 | 84.8 | 81.8 | 65.2 | 51.5 | 19.7 | 77.3 | 50.0 | 63.6 | 2.0 (11.8 on pos) | 493 |
| wide_p128_s1.5 → st_wide_p64_s1.25 | 87.1 | 81.8 | 66.7 | 56.1 | 24.2 | 77.3 | 50.0 | 63.6 | 14.0 | 135 |
| wide_p128_s1.5 → st_default (p4) | 47.0 | 43.9 | 31.8 | 12.1 | 1.5 | 34.1 | 13.6 | 23.9 | 0 | 135 |
| wide_p128_s1.5 → st_wide_p8_s2.0 | 78.0 | 68.2 | 54.5 | 31.8 | 15.2 | 70.5 | 38.6 | 54.5 | 8.0 | 135 |
| wide_p128_s1.5 → pm2 (greedy phone decode, edit distance to "JIMIKLOD" ≤ 2) | 69.7 | 53.0 | 39.4 | 15.2 | 4.5 | 50.0 | 11.4 | 30.7 | 0.0 | 135 |
| wide_p128_s1.5 → span ≤ 1.0 s | 96.2 | 87.9 | 83.3 | 69.7 | 42.4 | 86.4 | 65.9 | 76.1 | 110 | 135 |

- A stricter re-check (maxActivePaths 4 or 8, fp32, chunk-8) or phone-string matching lost more recall.
- Observation, not tested further: re-decoding the cut in a fresh stream finds more stream positives (63.6 %) than the same config running continuously (55.7 %).

**Gemini 3.8 flash as stage 2** (`gemini-3.8-flash:generateContent`, `thinkingLevel` low):
- 145 calls (100 transcription + 45 yes/no), all on cuts from `wide_p64_s2.0`. No HTTP 429.
- **Transcription** with the game's instruction "תמלל במדויק את מה שנאמר בהקלטה, בעברית. החזר רק את הטקסט, בלי שום הסבר. אם לא נאמר כלום, או שאי אפשר להבין — החזר שורה ריקה. שמות שעשויים להופיע: ג'ימיקלוד.", then the name regex `ג'?ימי\s?-?\s?קל(או|ו)?ד | jimmy\s?-?\s?cl(au|ou|o)de? | ג'?מיני\s?-?\s?קל(או|ו)?ד`.
  - Name found: stream SNR 10 13/15, SNR 5 9/15, noisy clips 15/20, clean reverb 5/5.
  - False accepts: **1/45** (two talkers lining up as "ג'ימי קלוד").
- **Yes/no question**: 9/25 negative cuts accepted, about 143 thinking tokens per call, slower. Do not use it.
- Latency: median 2.29 s, p90 2.98 s, max 5.35 s, on top of the 0.7 s post-roll.
- Tokens: 93 audio tokens per 3.7 s cut (25.1/s), plus 74 instruction and about 13.6 output tokens.
- **Hybrid** (estimate, not run end to end): stage 1 `wide_p64_s1.5`, wake if the sherpa re-check accepts OR Gemini finds the name.
  - Stream about **65.7 %**, clean about 90.9 %, about **1.8 FA/h**.
  - 36 calls/h = 133 s of audio, about 3.3k audio tokens per hour (the one-minute room chunks send about 90k per hour).
- Gemini-only after `wide_p64_s2.0`: about 57.5 % stream, about 3.1 FA/h, 139 calls/h. No better than the free cascade.

**gemma4:12b on Ollama as stage 2: not usable.**
- With the name hint it invents "Jimmy Claude" (919/3440 negative cuts).
- Yes/no almost always answers No (12/429 positives accepted).
- The Hebrew instruction returns empty text (4/429).

### 5.6 CPU (RTF, single thread, x86 desktop)
- Idle: default 0.0076–0.0078; chunk-8 0.0105–0.0107; fp32 0.0085–0.0088; numThreads 2 0.0071. Model load about 0.25 s.
- Loaded machine (load average 26–50, absolute values inflated 2–4×):
  - default 0.0184; maxActivePaths 64 about 1.2×; 128 about 1.6–2.0×; 256 about 1.7–2.2×.
  - One stream about 0.0135 and two streams about 0.027 (tricks agent).
- The LT800 tablet was **never measured**. Research found one data point: #1592 reports about 30 % CPU for always-on sherpa KWS on an unnamed Android device.

---

## 6. Results: GigaSpeech alone (giga:alone, unfinished)
Runner: a copy of the eval Runner with modelDir = GigaSpeech, epoch-12, all-int8 files, chunk 16, stepMs 100, endPadMs 500, numThreads 1. Same scorer and data. nAll = all noisy.

| config (keyword file) | clean | n20 | n10 | n5 | n0 | nAll | strm | nFA | FA/h neg | FA/h pos |
|---|---|---|---|---|---|---|---|---|---|---|
| c1 p4 t0.25 b1.5 | 72.7 | 56.1 | 56.1 | 40.9 | 10.6 | 40.9 | 48.9 | 1 | **0.00** | 0.00 |
| c2 p4 t0.25 b1.5 | 72.0 | 54.5 | 54.5 | 40.9 | 10.6 | – | 45.5 | 1 | 2 | 0 |
| top10 t0.25 | 79.5 | 56.1 | 51.5 | 40.9 | 13.6 | 40.5 | 50.0 | 0 | 5 | 7.84 |
| all46 t0.15 | 76.5 | 74.2 | 59.1 | 50.0 | 22.7 | 51.5 | 53.4 | 1 | 10 | 11.77 |
| oneword3 | 28.0 | 22.7 | 15.2 | 6.1 | 0.0 | – | 17.1 | 0 | 0 | 0 |
| c1 p4 t0.25 b2.0 | 78.0 | 62.1 | 60.6 | 42.4 | 13.6 | 44.7 | 50.0 | 0 | 1 | 3.92 |
| **c1 p4 t0.25 b2.25** | **78.0** | **65.1** | **62.1** | **43.9** | **16.7** | **47.0** | **52.3** | 0 | **1.00** | 3.92 |
| c1 p4 t0.30 b2.25 | 78.0 | 65.1 | 62.1 | 40.9 | 16.7 | 46.2 | 52.3 | 0 | 1.00 | 0.00 |
| c1 p4 t0.25 b2.5 | 78.0 | 65.1 | 62.1 | 45.5 | 19.7 | 48.1 | 55.7 | 0 | 4 | 3.92 |
| **c1 p4 t0.35 b2.0** | **77.3** | **62.1** | **57.6** | **42.4** | **13.6** | **43.9** | **50.0** | 0 | **0.00** | 0.00 |
| c1 p4 t0.35 b2.25 | 75.8 | 62.1 | 59.1 | 40.9 | 13.6 | 43.9 | 51.1 | 0 | 0.00 | 0.00 |
| c1 p8 t0.25 b1.0 | 75.0 | 69.7 | 62.1 | 48.5 | 18.2 | 49.6 | 56.8 | 0 | 3 | 3.92 |
| c1 p8 t0.25 b1.5 | 84.1 | 77.3 | 74.2 | 60.6 | 22.7 | 58.7 | 68.2 | 0 | 13 | 19.61 |
| c1 p8 t0.40 b1.0 | 72.7 | 68.2 | 60.6 | 47.0 | 15.2 | 47.7 | 48.9 | 0 | 1 | 3.92 |
| c1 p8 t0.45 b1.0 | 68.2 | 68.2 | 60.6 | 43.9 | 13.6 | 46.6 | 46.6 | 0 | 1 | 3.92 |
| c1 p16 t0.45 b0.75 | 75.0 | 68.2 | 62.1 | 47.0 | 15.2 | 48.1 | 47.7 | 0 | 0.00 | 0.00 |
| c1 p16 t0.35 b1.0 | 84.1 | 78.8 | 72.7 | 59.1 | 18.2 | 57.2 | 65.9 | 1 | 3 | 15.69 |
| c1 p32 t0.35 b1.0 | 84.9 | 84.9 | 72.7 | 63.6 | 25.8 | 61.7 | 70.5 | 2 | 6 | 19.61 |
| c1 p16 (t0.25 b1.5) | 86.4 | 86.4 | 83.3 | 69.7 | 34.8 | 68.6 | 77.3 | 5 | 34 | 31.38 |
| c1 p32 (t0.25 b1.5), max recall | 90.1 | 89.4 | 83.3 | 77.3 | 39.4 | 72.4 | 76.1 | 13 | 56 | 50.99 |
| c1 t0.05 b4.5 (p4) | 85.6 | 81.8 | 63.6 | 51.5 | 24.2 | 55.3 | 69.3 | 3 | 22 | 31.38 |

- 0/108 clean negatives fired in every row.
- numTrailingBlanks 0 and 2 matched 1.
- With score 1.0 the threshold (0.05–0.35) changed nothing.
- High thresholds (≥ 0.45) with high boost collapse recall.
- **Adding variants did not help:** one line (V01) beat 2, 5, 10, 20, 40 and 46 lines at equal FA. As single lines, the next best were V22 (≈ V01) and then V03, V44, V02 and V23 (all lower). The union of all single lines found 261 of 396 clip positives, V01 alone 204.
- Per-voice recall (clean + noisy) for c1 p4 t0.25 b2.25: Aoede 40 / Charon 56 / Kore 62 / Puck 73 %.
- Clean breakdown for c1 t0.25: dry 60/66 vs reverb 36/66. pos-Aoede-2 ("GIGMA GLOWED") was 0/12.
- RTF for c1 t0.25: 0.0149 on a single thread (30 s of stream_pos, load average about 40–50), model load 0.64 s. Not directly comparable to the idle zh-en 0.0078.

**Against zh-en:**
- One GigaSpeech line at 1 FA/h (78.0 / 65.1 / 62.1 / 43.9 / 16.7 / strm 52.3) is close to the zh-en 96-line `wide_p64_s1.0` at 2 FA/h (85.6 / 78.8 / 63.6 / 50.0 / 16.7 / strm 55.7).
- It beats the zh-en default by a wide margin (47.7 % clean, 26.1 % stream).
- V01's piece string is the natural English spelling "JIMMY CLOUD", but it was also chosen as the most frequent decode of the same positives.

**Not measured (the agent was killed):**
- the variant subsets `g4`, `g6`, `g9`, `g10`, `t16`
- OR / AND of the two models
- zh-en → GigaSpeech and GigaSpeech → zh-en two-stage
- verification

---

## 7. Caveats and known issues

- **No independent verification.** The bakeoff and GigaSpeech Verify phases never ran. The settings and GigaSpeech agents were killed mid-run.
- **TTS-only data.** 3 positive sentences in 4 voices (11 source clips) and 3 negative sentences.
  - Recall clusters by source clip: some sources are 0/12, others 12/12.
  - The babble is built only from the negative clips, so it is dense with the confusers "ג'ימי" and "קלוד". FA/h is a confuser stress test, not a party estimate. Music, laughter, other words, real rooms and tablet mics were never tested.
  - Research: in another project, custom TTS phrases were caught only 1/14 by the GigaSpeech KWS model, so TTS is a weak stand-in. Real Israeli recordings and hours of real negative audio are needed.
- **Tuned on the test set.** The lists, thresholds and maxActivePaths were all chosen on this eval set, with no held-out speaker or wording, and part of `wide` came from decodes of the same clips. Real recall will be lower.
  - The generic 20-line `wide4` still gave stream recall of 62.5–68.2 % at maxActivePaths 32–64, so the search-width effect is not only from the list.
- **FA/h resolution:** 0 alarms in 1 h is consistent with up to about 3/h (95 %).
- **Chunk-phase sensitivity:** see 5.4. Differences of ±10–15 positives between single configs are noise. Phase-offset streams are a real, if costly, gain.
- **#3998, the threshold-window bug, fixed in v2.0.2** (latest is v2.0.4, 2026-12-09):
  - v1.13.8 averaged the *first* `level` entries of ys_probs; the fix averages the *last* ones.
  - It only matters when the matcher falls back to a partial match without returning to the start: stutters, or variants that share prefixes or suffixes. Our 96-line list has many shared prefixes.
  - The PR saw identical output on the model's test WAVs.
  - Never tested here: upgrading needs a download (JitPack `com.github.k2-fsa.sherpa-onnx:sherpa-onnx[-jvm|-native-lib-linux-x64]:v2.0.4`; AAR 58,117,176 B; jvm jar 202,123 B; native linux-x64 jar 11,421,286 B). The Java KWS API is unchanged.
- **#3990, the automatic reset after silence, still open in v2.0.4** (fix PR #3994 not merged):
  - After more than 1.5 s of blanks, the automatic reset added in PR #1689 restores the initial encoder state, so a keyword that starts just before the reset is lost.
  - The reporter (GigaSpeech, v1.13.8) detected the keyword at 59 of 65 lead-in lengths, roughly 1 in 10 missed after a pause.
  - Suggested workaround: two streams started 1 s apart and replaced every 2 s, at double CPU.
  - Our streams showed no age effect. The gain from staggered streams was explained by chunk phase.
- **#1219: with maxActivePaths > 1, one keyword can be reported twice.** Debounce hits (2 s refractory) and call `kws.reset(stream)` after every hit.
- **Prefix keywords:** do not add a JIMMY-only line to a normal spotter. It fires first and the reset kills the full-name match. Fusion works only with no reset after J and a **deferred reset** (1.5 s), and without that deferred reset the decoder can go silent for minutes (5.4).
- **Token timestamps** do not start at the stream start (sometimes not even in short clips). Use only the span within one hit (`ts[-1]-ts[0]`).
- **Java builder defaults:** maxActivePaths 4, score 1.5, threshold 0.25, **numTrailingBlanks 2**. Always set them explicitly. A boost or threshold of 0 means the default.
- **Model notes:**
  - zh-en is reported as weak on English keywords: #3230 HELLO_GOOGLE about 1/10; #4150 "Hey Jack" 1/5 on zh-en vs 5/5 on GigaSpeech.
  - In #3809, boost and threshold sweeps did not help when the model does not output the keyword phones. That matches the maxActivePaths-4 rows here.
  - After any sherpa upgrade, re-run the bundled test_wavs on the tablet: #3845 and #3791 report device-specific ONNX Runtime breakage of streaming zipformer.
- **Mic input (research, untested here):**
  - Use `VOICE_RECOGNITION` (CDD requires NS and AGC off by default for it). Try `UNPROCESSED` as an A/B.
  - No NoiseSuppressor or denoiser.
  - Ignore hits while the host's TTS plays (plus about 300 ms).
  - sherpa takes `float[]`, so convert PCM16 with /32768.
- **RTF** was measured on a loaded x86 desktop. The tablet was not tested, nor was the memory or CPU of maxActivePaths 64–128 on ARM.

---

## 8. What the numbers point to for the next stage (derived, not measured as such)

| goal | config | eval result |
|---|---|---|
| Single stage, ≤ 2 FA/h, 1 stream | zh-en, `wide.txt` (96), thr 0.03, score 1.0, maxActivePaths 64, numTrailingBlanks 1, chunk-16 int8 encoder/joiner + fp32 decoder | clean 85.6 %, stream 55.7 %, 2.0/h |
| Single stage, 0 FA on the set, 1 stream | zh-en, `prior40` (or `default`), thr 0.10, score 1.0–1.25, maxActivePaths 32, plus span ≤ 1.0 s | 81.8–85.6 % / 48.9–54.5 %, 0/h |
| Single stage on the English model | GigaSpeech, `▁ J IM M Y ▁C LO U D @V01`, thr 0.25–0.30, score 2.25, maxActivePaths 4 | 78.0 % / 52.3 %, 1.0/h |
| Free two-stage | zh-en stage 1 `wide` thr 0.03 / score 1.5 / map 128 → on each hit, re-decode [t−3.0, t+0.7] in a fresh stream with `wide` thr 0.03 / score 1.0 / map 64 | 84.8 % / 63.6 %, 1.0/h; 135 re-checks/h |

In every case: reset after a hit, 2 s refractory, int8 chunk-16, numThreads 1, 50 ms pieces are fine.
Thresholds must be re-calibrated on real recordings in a real room, as the design doc already says.
