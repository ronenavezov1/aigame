# KWS model files and keyword format — research

Scope: the two sherpa-onnx keyword-spotting models under `/home/roni/aigame/models/` (git-ignored, `.gitignore:18 models/`),
the keyword-line format accepted by `KeywordSpotter`, and the host name `ג'ימיקלוד` for each model.
Everything marked **verified** was run against the project's own sherpa-onnx **v1.13.8** (JVM jar + linux-x64 JNI from
`~/.gradle/caches`) with a scratch Java probe. No project file and no git state was touched.

## 0. Bottom line

- Format of one keyword line: `TOKEN TOKEN ... [:boost] [#threshold] [@phrase]`. The prefixes are `:` = boost,
  `#` = threshold, `@` = phrase. The guess in the task (`@boost / :threshold / #score`) is wrong.
- zh-en model (phones): `JH IH1 M IY0 K L AO1 D @ג'ימיקלוד` (taken from `en.phone`: JIMMY + CLAUDE) plus the
  Hebrew-vowel variant `JH IH1 M IY0 K L OW1 D @ג'ימיקלוד`.
- gigaspeech model (BPE): `▁ J IM M Y ▁C LA U DE @ג'ימיקלוד`. This is the exact SentencePiece segmentation, computed
  from `bpe.model` without the sentencepiece library.
- The runtime needs 4 files plus a keywords file: about 5.2 MiB for zh-en, 5.0 MiB for gigaspeech. `en.phone` and
  `bpe.model` are only needed offline, to produce the token strings. Because the name is fixed (`HOST_NAME`), the lines
  can be hard-coded.
- Two pitfalls can **kill the process from native code**:
  - a token in the keywords file that is not in tokens.txt → `exit` (JVM exit code 255);
  - a line that starts with `#` (a "comment") → `std::stof` throws → abort (exit code 134).

  So validate every token in Kotlin before constructing the spotter, and never write comments in the file.

## 1. Local tooling (checked, nothing installed)

| check | result |
|---|---|
| `python3` | `/usr/bin/python3`, Python 3.14.4, stdlib only |
| `python3 -c 'import sentencepiece'` | `ModuleNotFoundError: No module named 'sentencepiece'` |
| `python3 -c 'import sherpa_onnx'` | `ModuleNotFoundError: No module named 'sherpa_onnx'` |
| `import google.protobuf` | `ModuleNotFoundError` |
| `pip list` | no pip at all: `python3 -m pip` → `No module named pip`; no `pip`/`pip3`/`uv`/`pipx` binaries |
| `sherpa-onnx-cli` (text2token) | not installed |
| TTS for a synthetic test (espeak, espeak-ng, pico2wave, festival, flite) | none installed |
| JDK | `/home/roni/.jdks/openjdk-26.0.1` (used for the probe) |

So `sherpa-onnx-cli text2token` cannot be used here. That tool needs sherpa_onnx, sentencepiece and pypinyin.

## 2. Model A — `models/sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20/`

Total size: **40,742,732 B** (39 MiB). No README, no `bpe.model`, no int8 decoder. The keyword files live in `test_wavs/`.

| file | bytes | note |
|---|---:|---|
| `encoder-epoch-13-avg-2-chunk-16-left-64.int8.onnx` | 4,599,656 | **runtime** (chunk-16) |
| `encoder-epoch-13-avg-2-chunk-16-left-64.onnx` | 11,976,272 | fp32 |
| `encoder-epoch-13-avg-2-chunk-8-left-64.int8.onnx` | 4,600,657 | **runtime** (chunk-8, lower latency) |
| `encoder-epoch-13-avg-2-chunk-8-left-64.onnx` | 11,976,951 | fp32 |
| `decoder-epoch-13-avg-2-chunk-16-left-64.onnx` | 759,829 | **runtime**, fp32 only (no int8 decoder shipped) |
| `decoder-epoch-13-avg-2-chunk-8-left-64.onnx` | 759,829 | byte-identical to the chunk-16 decoder (md5 `e03554cd2a58c923d4e3c5f38ec80925`) |
| `joiner-epoch-13-avg-2-chunk-16-left-64.int8.onnx` | 86,629 | **runtime**; identical to chunk-8 int8 joiner (md5 `f6ba5acd8ed292284459520a594c1ea3`) |
| `joiner-epoch-13-avg-2-chunk-16-left-64.onnx` | 338,154 | fp32; identical to chunk-8 fp32 joiner (md5 `40b6e051…`) |
| `joiner-epoch-13-avg-2-chunk-8-left-64.int8.onnx` | 86,629 | |
| `joiner-epoch-13-avg-2-chunk-8-left-64.onnx` | 338,154 | |
| `tokens.txt` | 1,928 | **runtime** |
| `en.phone` | 3,330,061 | lexicon, offline only |
| `test_wavs/en_0.wav` | 212,044 | byte-identical to gigaspeech `test_wavs/0.wav` |
| `test_wavs/en_1.wav` | 534,924 | byte-identical to gigaspeech `test_wavs/1.wav` |
| `test_wavs/zh_0.wav … zh_6.wav` | 179,646 / 164,976 / 144,856 / 257,006 / 147,216 / 132,938 / 113,518 | |
| `test_wavs/en_trans.txt` | 367 | |
| `test_wavs/keywords_raw.txt` | 208 | |
| `test_wavs/keywords.txt` | 284 | |

All the WAV files are `RIFF, Microsoft PCM, 16 bit, mono 16000 Hz`. That is the same format as the app's microphone pieces.
The text files have no BOM and no CR characters.

ONNX metadata, read from the protobuf:
- encoder: `model_type=zipformer2`, `comment=streaming zipformer2`, `encoder_dims=128×6`, `num_encoder_layers=1,1,1,1,1,1`,
  `left_context_len=64,32,16,8,16,32`, `cnn_module_kernels=15×6`.
- chunk-16: `decode_chunk_len=32`, `T=45`. That is 32 feature frames of 10 ms, so one encoder step per **320 ms** of audio.
- chunk-8: `decode_chunk_len=16`, `T=29`, so one encoder step per **160 ms**.
- With 50 ms pieces (800 samples), the encoder runs about every 6.4 pieces (chunk-16) or every 3.2 pieces (chunk-8).
- decoder: `context_size=2`, `vocab_size=263`. joiner: `joiner_dim=320`.

### tokens.txt (zh-en)

263 lines in the form `token id`, ids 0..262:
- `<blk> 0`, `<sos/eos> 1`, `<unk> 2`;
- ids 3..71: **69 CMU/ARPAbet phones with stress digits**:
  - 15 vowels × 3 stresses: `AA0 AA1 AA2 AE0 … UW2`;
  - 24 consonants: `B CH D DH F G HH JH K L M N NG P R S SH T TH V W Y Z ZH`;
- ids 72..262: **191 partial-pinyin units** ("ppinyin"):
  - initials: `b c ch d f g h j k l m n p q r s sh t w x y z zh`;
  - toned finals: `ā án iǎng uǒ ǚ ér …`;
  - toneless finals: `a ai an … ong ou`;
  - oddities: `hm ń ň ǹ ḿ`.

Every phone that appears in en.phone is present in tokens.txt (checked: 69/69, none missing). The token type is the one
text2token calls `phone+ppinyin`.

### en.phone (format)

- ASCII, **126,052 lines**, each `WORD PH1 PH2 …` separated by single spaces (no tabs).
- Words are UPPERCASE and include apostrophes (`'BOUT B AW1 T`, `JIMMY'S JH IH1 M IY0 Z`).
- **One pronunciation per word**: no duplicate words and no `(2)` variants. The shortest line has 1 phone.

Lookups relevant to the name:

| word | phones |
|---|---|
| JIMMY | `JH IH1 M IY0` (line 57964) |
| JIMMIE, JIMI | `JH IH1 M IY0` (same) |
| JIM | `JH IH1 M` |
| CLAUDE, CLAUD, CLAWED | `K L AO1 D` (line 20705) |
| CLOUD | `K L AW1 D` |
| CLAUDIA | `K L AO1 D IY0 AH0` |
| GEMINI | `JH EH1 M AH0 N AY2` |
| JAMIE | `JH EY1 M IY0` |
| LOAD, LODE | `L OW1 D` |
| CLOSE | `K L OW1 S` |
| not present | `JIMMYCLAUDE`, `CLOD`, `CLODE`, `KLOD` |

### Shipped keyword files (zh-en, `test_wavs/`)

`keywords_raw.txt` (the input to text2token):
```
LIGHT UP @LIGHT_UP
LOVELY CHILD @LOVELY_CHILD
文森特卡索 @文森特卡索
周望军 @周望军
朱丽楠 @朱丽楠
蒋友伯 @蒋友伯
女儿 @女儿
法国 @法国
见面会 @见面会
落实 @落实
```
`keywords.txt` (the tokenized form that KeywordSpotter reads):
```
L AY1 T AH1 P @LIGHT_UP
L AH1 V L IY0 CH AY1 L D @LOVELY_CHILD
w én s ēn t è k ǎ s uǒ @文森特卡索
zh ōu w àng j ūn @周望军
zh ū l ì n án @朱丽楠
j iǎng y ǒu b ó @蒋友伯
n ǚ ér @女儿
f ǎ g uó @法国
j iàn m iàn h uì @见面会
l uò sh í @落实
```
For English, each word is replaced by its en.phone entry and the phones are concatenated. For Chinese, each character
becomes initial + toned final.

## 3. Model B — `models/dl-gigaspeech/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01/`

Total size: **20,126,636 B** (20 MiB). There is only a chunk-16 variant, and no en.phone.

| file | bytes | note |
|---|---:|---|
| `encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx` | 4,807,159 | **runtime** |
| `encoder-epoch-12-avg-2-chunk-16-left-64.onnx` | 12,174,219 | fp32 |
| `decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx` | 277,985 | **runtime** (int8 decoder exists here) |
| `decoder-epoch-12-avg-2-chunk-16-left-64.onnx` | 1,063,189 | fp32 |
| `joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx` | 163,380 | **runtime** |
| `joiner-epoch-12-avg-2-chunk-16-left-64.onnx` | 642,462 | fp32 |
| `tokens.txt` | 5,006 | **runtime** |
| `bpe.model` | 244,837 | SentencePiece model, offline only |
| `keywords.txt` | 184 | |
| `keywords_raw.txt` | 102 | |
| `README.md` | 726 | |
| `test_wavs/0.wav`, `1.wav` | 212,044 / 534,924 | same bytes as zh-en `en_0` / `en_1` |
| `test_wavs/trans.txt` | 367 | |
| `test_wavs/test_keywords.txt` | 52 | |

ONNX metadata:
- encoder: zipformer2 streaming, `decode_chunk_len=32` (320 ms), `T=45`, `encoder_dims=128×6`, `num_encoder_layers=1×6`,
  `cnn_module_kernels=31,31,15,15,15,31`;
- decoder: `context_size=2`, `vocab_size=500`.

README, summarized (written in Chinese):
- a custom-wake-word model for sherpa, trained with icefall on GigaSpeech XL (10,000 h);
- about 3.3 M parameters, BPE modeling units, a zipformer exported to ONNX for sherpa-onnx;
- it is essentially a very small ASR model with a constrained decoder;
- it supports any number of custom keywords, and each keyword needs its own parameter tuning;
- clone URL: `https://www.modelscope.cn/pkufool/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.git`.

### tokens.txt (gigaspeech)

- 500 lines `piece id`: `<blk> 0`, `<sos/eos> 1`, `<unk> 2`, then uppercase SentencePiece pieces.
- Word-initial pieces carry U+2581 `▁` (UTF-8 `e2 96 81`), e.g. `S 3`, `T 4`, `▁THE 5`, `▁A 6`, `▁ 20` (a standalone
  word-start marker), …, `▁EVERYTHING 498`, `Q 499`.
- Name-relevant pieces that exist: `▁C 40`, `▁K 164`, `▁JO 276`, `▁JA 424`, `▁JE 445`, `▁JU 448`, `LO 120`, `▁LO 218`,
  `DE 169`, `D 11`, `O 22`, `K 54`.
- There is **no `▁J` and no `▁JI`**.

### bpe.model

- A SentencePiece `ModelProto`. Parsed with stdlib Python:
  - `trainer_spec.model_type = 1` (**UNIGRAM**, not BPE merges), `vocab_size = 500`;
  - normalizer `nmt_nfkc` (237,561-byte charsmap);
  - piece types: 497 NORMAL, 2 USER_DEFINED (`<blk>`, `<sos/eos>`), 1 UNKNOWN (`<unk>`).
- The piece order matches tokens.txt exactly: **0 mismatches** over 500 ids.

### Shipped keyword files (gigaspeech)

`keywords_raw.txt`: `HELLO WORLD`, `HI GOOGLE`, `HEY SIRI`, `ALEXA`, `LOVE AND PEACE`, `PLAY MUSIC`, `GO HOME`,
`HAPPY NEW YEAR`, `MERRY CHRISTMAS` (no `@`).

`keywords.txt`:
```
▁HE LL O ▁WORLD
▁HI ▁GO O G LE
▁HE Y ▁S I RI
▁A LE X A
▁LOVE ▁AND ▁P E A CE
▁PLAY ▁MU S IC
▁GO ▁HOME
▁HA PP Y ▁NEW ▁YEAR
▁ME R RY ▁ CH R IST MA S
```
`test_wavs/test_keywords.txt`:
```
▁ L IGHT ▁UP
▁LOVE LY ▁CHI L D
▁FOR E VER
```
`▁FOR E VER` is the single word FOREVER, even though `trans.txt` writes "FOR EVER".

## 4. The keyword-line format (verified on v1.13.8)

Grammar of one line:

```
<token> <token> ... [:<boost float>] [#<threshold float>] [@<phrase>]
```

- Words are separated by whitespace. Each word that **is** an entry of tokens.txt becomes a token. Any other word is
  read as a special field by its first character:
  - `:` → the boost (context) score for this keyword. It overrides `keywordsScore`, whose default is 1.5.
  - `#` → the trigger threshold for this keyword. It overrides `keywordsThreshold`, whose default is 0.25. Verified:
    `L AY1 T AH1 P #0.99 @…` no longer fires on en_0.wav.
  - `@` → the text that `KeywordSpotterResult.keyword` returns.
  - anything else → error `Cannot find ID for token X at line: … (Hint: Check the tokens.txt see if X in it)`.
- **Order of the suffixes is free.** Verified: `L AY1 T AH1 P @LIGHT_UP #0.99` applied the threshold, and
  `… :1.5 @LIGHT_UP #0.20` works.
- `@phrase` is one word, so it cannot contain spaces: a space would turn the rest into tokens and cause an error.
  - In 1.13.8 **underscores are not converted**: `@LIGHT_UP` comes back as `LIGHT_UP`.
  - **UTF-8 Hebrew works**: `@ג'ימיקלוד` came back through the JNI as `ג'ימיקלוד`.
- Without `@`, the returned keyword is the decoded text: for BPE `LIGHT UP` and `FOREVER`.
  `getTokens()` shows a BPE `▁` as a leading space (`" UP"`).
- Blank lines are fine.
- **A line that starts with `#` (a comment) is not allowed.** `#host` is parsed as a threshold, `std::stof` throws, and
  the process prints `terminate called after throwing an instance of 'std::invalid_argument'` and aborts (exit 134).
- **An unknown token in the keywords file is fatal**: `InitKeywords:286 Encode keywords failed.`, then the native code
  exits and the JVM ends with code 255. Validate every token against tokens.txt in Kotlin before calling the
  `KeywordSpotter` constructor.
- An unknown token in `createStream(keywords)` only logs `CreateStream:128 Encode keywords '…' failed.`. It returns a
  stream with a null/0 pointer, without a crash.
- `createStream(String)`:
  - lines in the string are separated by `/`;
  - these keywords are **added** to the ones in the file. Verified: the file had LIGHT_UP, the string had
    `L AH1 V L IY0 CH AY1 L D :1.5 #0.25 @LOVELY_CHILD/HH EH1 L OW0 @HELLO`, and both fired.
- **The same token sequence on two lines collapses into one, and the last `@phrase` wins.** Verified: two
  `L AY1 T AH1 P` lines returned `LIGHT_UP_2`. So every variant must differ in its tokens. Many variant lines may share
  one `@ג'ימיקלוד`.
- **A keyword that is a prefix of another one fires first.** Verified: `L AY1 T @LIGHT` fired at 3.30 s and swallowed
  `LIGHT_UP`. So do not also register "JIMMY" alone.
- **Raw text is not accepted by KWS.** Verified: even with `OnlineModelConfig.modelingUnit="bpe"` and
  `bpeVocab=<bpe.vocab generated from bpe.model>`, the line `LOVELY CHILD @LOVELY_CHILD` fails. In 1.13.8,
  `modelingUnit`/`bpeVocab` serve hotwords in the recognizer, not KWS keywords. KWS keywords must be pre-tokenized.
- **A keywords file is mandatory.** The native lib has the message `Please provide either a keywords-file or the keywords-buf`.
  - The JVM `KeywordSpotterConfig.Builder` and the Android Kotlin `KeywordSpotterConfig` expose only `keywordsFile`;
    neither has a `keywordsBuf`.
  - Defaults (the same in both): `maxActivePaths=4`, `keywordsFile="keywords.txt"`, `keywordsScore=1.5f`,
    `keywordsThreshold=0.25f`, `numTrailingBlanks=2`.
  - The Android class has the constructor `KeywordSpotter(assetManager: AssetManager?, config)` (it uses
    `newFromAsset`), and `createStream(keywords: String = "")`.
  - The JVM class has `KeywordSpotter(KeywordSpotterConfig)`, `createStream()` and `createStream(String)`.

## 5. The host name — ready lines

### zh-en (phones) — recommended for a Hebrew-spoken name

Use these as a keywords file, or for `createStream`:
```
JH IH1 M IY0 K L AO1 D @ג'ימיקלוד
JH IH1 M IY0 K L OW1 D @ג'ימיקלוד
```
- Line 1 is the en.phone entries for JIMMY + CLAUDE, concatenated.
- Line 2 is hand-made. Hebrew קלוד has a plain /o/, which in ARPAbet is closest to `OW` (as in LOAD/LODE = `L OW1 D`).
  The American CLAUDE vowel `AO` is /ɔ/.
- Optional third line, if field tests show Israelis saying /dʒi/: `JH IY1 M IY0 K L OW1 D @ג'ימיקלוד`.
- Not recommended: the Chinese transliteration 吉米克劳德 as pinyin, `j í m ǐ k è l áo d é`. Its tokens all exist, but it
  inserts a vowel between K and L.
- Tune per line later with suffixes, e.g. `… :2.0 #0.30 @ג'ימיקלוד`. A higher `#` means fewer false wakes; a higher `:`
  makes the keyword easier to reach.
- Verified: the line `JH IH1 M IY0 K L AO1 D :2.0 #0.30 @ג'ימיקלוד` loads without error.

### gigaspeech (BPE)

```
▁ J IM M Y ▁C LA U DE @ג'ימיקלוד
```
- This is the exact SentencePiece (unigram Viterbi) segmentation of `JIMMY CLAUDE`, with score -50.88.
- The word starts with the standalone `▁` token (id 20), because there is no `▁J`/`▁JI` piece.
- Spelling variants, if wanted. They must be distinct sequences:
  - `JIMMYCLAUDE` (one word) → `▁ J IM M Y C LA U DE`
  - `JIMMY CLODE` → `▁ J IM M Y ▁C LO DE`
  - `JIMMY KLOD` → `▁ J IM M Y ▁K LO D`
  - `JIMMY CLAUD` → `▁ J IM M Y ▁C LA U D`
  - `JIMI CLAUDE` → `▁ J IM I ▁C LA U DE`
  - `JIMMY CLOUD` → `▁ J IM M Y ▁C LO U D`
- Caveat: BPE units are English spellings. The model must "spell" a foreign sound like /klod/ as C-LA-U-DE, which is a
  weaker fit than phones.
- Verified: the line `▁ J IM M Y ▁C LA U DE :2.0 #0.30 @ג'ימיקלוד` loads without error.

**Not tested:** detection of the actually spoken name. There is no recording and no TTS on this machine. The two
models' own test sentences do work (section 7).

## 6. Producing the token strings without Python's text2token

- **zh-en, from en.phone directly (pure and trivial):**
  - Split the text into words, uppercase them, and look each one up in en.phone. In Kotlin:
    `line.split(' ', limit = 2)` gives word → phones. Then join the phones with spaces.
  - Shell equivalent: `grep -E '^(JIMMY|CLAUDE) ' en.phone`.
  - A word missing from en.phone has no automatic path, and text2token would fail on it too. Such words need
    hand-written ARPAbet.
  - Because `HOST_NAME` is fixed, the simplest choice is to **hard-code the 1–3 lines** in a keywords resource. Then
    en.phone (3.3 MB, 845,554 B gzipped) does not ship at all.
- **gigaspeech, from bpe.model directly (pure, about 60 lines):**
  - tokens.txt has no scores, so the exact SentencePiece segmentation needs the scores inside bpe.model.
  - Parse the protobuf by hand:
    - `ModelProto` field 1 = repeated `SentencePiece { 1: piece (string), 2: score (float32 LE), 3: type (enum) }`;
    - field 2 = `TrainerSpec` (field 3 = model_type, field 4 = vocab_size);
    - field 3 = `NormalizerSpec`.
  - Then run a unigram Viterbi: maximize the sum of piece scores over `"▁" + words.joinToString("▁")`. `nmt_nfkc` is a
    no-op for A–Z and space.
  - My stdlib implementation (`/tmp/claude-1000/s/891022169596/scratchpad/scripts/spm.py`) reproduces **all 12 shipped
    lines exactly**: the 9 lines of keywords.txt and the 3 of test_keywords.txt. It can be ported to Kotlin, but again
    hard-coding the one fixed line is simpler.
  - Usage: `python3 -I spm.py <bpe.model> "JIMMY CLAUDE"`.
- **sherpa-onnx itself cannot do it at runtime for KWS in 1.13.8** (see §4: `modelingUnit`/`bpeVocab` do not help).

## 7. Probe results (JVM, linux-x64, 1 thread, 50 ms pieces)

Probe settings: `maxActivePaths=4`, `keywordsScore=1.0`, `keywordsThreshold=0.25`, `numTrailingBlanks=1`.
The time is the offset of the 50 ms piece at which the result appeared.

| model / files | wav | detected |
|---|---|---|
| zh-en chunk-16 (int8 enc, fp32 dec, int8 joiner) + shipped keywords.txt | en_0 | LIGHT_UP 3.65 s |
| | en_1 | LOVELY_CHILD 6.20 s |
| | zh_3 | 文森特卡索 2.35 s, 法国 5.25 s |
| | zh_4 | 蒋友伯 1.70 s, 女儿 3.65 s |
| | zh_5 | 周望军 1.40 s, 落实 2.70 s |
| | zh_6 | 朱丽楠 1.40 s, 见面会 3.00 s |
| | zh_0 / zh_1 / zh_2 | nothing |
| zh-en chunk-8 (int8) + same keywords | en_0 / en_1 / zh_3 | same hits; 文森特卡索 at **2.20 s** (150 ms earlier) |
| gigaspeech, all three int8 + test_keywords.txt | 0.wav | LIGHT UP 3.65 s |
| | 1.wav | LOVELY CHILD 6.50 s, FOREVER 11.30 s |

Model load time was about 350–385 ms in every case. The JNI prints the whole `KeywordSpotterConfig(...)` to stderr on
construction, even with `debug=false`.

## 8. What the runtime needs, and the size budget

The runtime needs encoder + decoder + joiner + tokens.txt + a keywords file of under 1 KB.

| set | files | raw bytes | gzip -9 bytes |
|---|---|---:|---:|
| zh-en chunk-16 | `encoder-epoch-13-avg-2-chunk-16-left-64.int8.onnx` + `decoder-epoch-13-avg-2-chunk-16-left-64.onnx` (fp32) + `joiner-epoch-13-avg-2-chunk-16-left-64.int8.onnx` + `tokens.txt` | **5,448,042** (5.20 MiB) | 4,120,721 |
| zh-en chunk-8 | the `chunk-8` names of the same four files | **5,449,043** | 4,120,797 |
| gigaspeech | `encoder-…-chunk-16-left-64.int8.onnx` + `decoder-…int8.onnx` + `joiner-…int8.onnx` + `tokens.txt` | **5,253,530** (5.01 MiB) | 4,009,195 |
| gigaspeech with fp32 decoder | | 6,038,734 | 4,779,888 |

- Not needed at runtime: `en.phone`, `bpe.model`, every fp32 encoder/joiner, `test_wavs/`, `README.md`, `keywords_raw.txt`.
- For zh-en, the chunk-8 and chunk-16 decoders are the same file, and so are the joiners. Only the encoder differs, so
  shipping both chunk sizes costs just one more encoder, about 4.6 MB.

## 9. Scratch artifacts (outside the project)

- `/tmp/claude-1000/s/891022169596/scratchpad/scripts/spm.py`: stdlib SentencePiece reader + unigram Viterbi.
- `/tmp/claude-1000/s/891022169596/scratchpad/scripts/onnxmeta.py`: reads ONNX metadata_props.
- `/tmp/claude-1000/s/891022169596/scratchpad/kws/KwsProbe.java` and `KwsProbe2.java`: the JVM KWS probe. Run it with
  the sherpa-onnx-jvm and native-lib-linux-x64 v1.13.8 jars on the classpath.
- `/tmp/claude-1000/s/891022169596/scratchpad/kws/kw-*.txt`: the keyword files used in the tests.
- `/tmp/claude-1000/s/891022169596/scratchpad/kws/bpe.vocab`: generated from bpe.model.
