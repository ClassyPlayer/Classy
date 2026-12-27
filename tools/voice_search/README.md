# Voice Search files

Voice Search (*Settings → Voice Search → Voice Search*) recognises speech on the player, with no network.

| File | Where | What |
|---|---|---|
| `libclassy_asr.so` | In the APK (`app/src/main/jniLibs/armeabi-v7a`) | The recogniser: `classy-asr.cc` on [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) and ONNX Runtime, a static ARMv7 program. It has the name of a library so that Android unpacks it ready to start. |
| `encoder_model.ort`, `decoder_model_merged.ort`, `tokens.txt` | In the app's own files (44 MB, not in the APK) | The model: Moonshine tiny, English, quantized. *Settings → Voice Search* downloads it from [voice-models](https://github.com/ClassyPlayer/voice-models). Classy also copies a model from a folder in `Voice` at the top of the internal storage or the SD card (`Voice/English`, or any other name), or from `Voice` itself. |
| `model.int8.onnx`, `tokens.txt` | In the app's own files (70 MB, not in the APK) | The other model, *ZIPA (Any Language)*: [ZIPA](https://github.com/lingjzhu/zipa) small, CR-CTC, int8 (CC BY 4.0), from the `asr-models` release of sherpa-onnx. It writes the sounds that it hears (IPA, no spaces), and `VoiceSounds.kt` compares them with the library. The same recogniser runs it, with `--zipformer-ctc-model`. |
| `ja.tsv`, `zh.tsv` | In the app's own files (12 MB and 0.3 MB, not in the APK) | The dictionaries of *Name Readings*: how names with Chinese characters are said, made by `build_readings.py`. The downloads are packed (3.3 MB and 0.15 MB). `ja.tsv` is from ENAMDICT, JMdict and KANJIDIC2 ([EDRDG](https://www.edrdg.org/edrdg/licence.html), CC BY-SA 4.0, and so is the file), `zh.tsv` is from pinyin-data and phrase-pinyin-data (MIT). For new data, make a new release of `voice-models`, then change `VoiceReadings.kt`. |

## Build

```sh
tools/voice_search/build.sh <NDK r27 folder> Voice
adb push Voice /storage/sdcard0/Voice
```

The script gets sherpa-onnx at a fixed commit, adds `classy-asr.cc`, builds it as a fully static program for
`armeabi-v7a` (API 29, so that it has its own C library and starts on Android 4.2 and 4.4), puts it into the app
and downloads the model into `Voice`.

## Protocol

Classy starts the program one time and keeps it loaded (the model load takes about 7 s on a Y2).
The program prints `READY`. Then, for each line on its input with the path of a WAV file (16 kHz, mono, 16 bit),
it prints `OK <text>` or `ERR <reason>`. `QUIT` or the end of the input stops it.

## Numbers (Y2, MT6582)

Load about 7 s, memory about 70 MB, about 1.5 s for a phrase of 2 to 3 s. Not tested on a Y1.

These are for the English model. ZIPA: load about 21 s, memory about 120 MB (peak 140 MB), about 2.1 s for a phrase of 2 s.
