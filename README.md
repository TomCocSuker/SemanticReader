# SemanticReader

Semantic file search engine for Android. The app combines a local document library, PDF/text viewing, on-device embeddings, vector search and cross-encoder reranking.

## Architecture

- Kotlin Android application with XML layouts and View Binding
- ONNX Runtime for local inference; ObjectBox vector indexing; Room and WorkManager
- PDF processing and viewing; document grouping, search results and English/Russian UI

## Build

- Android SDK 35, JDK 17, Gradle wrapper (8.9)
- Minimum Android 12 (API 31); the APK configuration targets `arm64-v8a`.

Open the project root in Android Studio or use `./gradlew assembleDebug` (`gradlew.bat assembleDebug` on Windows). The Android SDK must be configured locally; dependencies are resolved by Gradle. Restore the model assets first if you intend to run semantic search.

### Local model assets

Model weights and tokenizer files are intentionally excluded: the two ONNX models exceed GitHub's regular per-file limit, and the original model provenance and redistribution terms have not been independently established. The exact model/tokenizer pairs are required for inference; do not substitute unrelated weights or tokenizers.

If you have the original `SemanticReader.zip`, restore the assets locally with Python 3 (standard library only):

```sh
python3 scripts/restore_model_assets.py /path/to/SemanticReader.zip
```

The script checks SHA-256 for each asset, extracts only explicitly listed paths (including original model bytes packaged in the previous build's compressed-assets JARs when necessary), and refuses to overwrite different files. Alternatively, place matching, lawfully obtained files at these paths:

```text
app/src/main/assets/model.onnx
app/src/main/assets/tokenizer.json
app/src/main/assets/tokenizer_config.json
app/src/main/assets/special_tokens_map.json
app/src/main/assets/reranker/model.onnx
app/src/main/assets/reranker/tokenizer.json
app/src/main/assets/reranker/tokenizer_config.json
app/src/main/assets/reranker/vocab.txt
```

A source-only checkout is not sufficient for working inference. The exact upstream model revisions are not recorded in the source archive; the checksums in the restoration script identify the archived files. Do not redistribute model assets without confirming their licenses.

## Repository contents

The project includes application source, resources, Gradle wrapper, build configuration, ObjectBox schema and diagnostic scripts. Generated build outputs, IDE caches, local paths and crash/build logs are excluded.

See the repository's `LICENSE` for source-code licensing; third-party dependencies and privately supplied model assets may have separate terms.
