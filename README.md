# Root Index

Community Android root compatibility checker (persistent vs temp root).

## Setup
1. Private GitHub repo, push everything on `main`.
2. Repo Settings -> Secrets and variables -> Actions -> New secret: `TURSO_TOKEN` (the Turso auth token).
   `TURSO_URL` defaults to `libsql://root-index-jahid.aws-ap-south-1.turso.io`; override with a secret/env of the same name if needed.
3. Actions tab -> "Build APK" -> download the `RootIndex-debug` artifact.

Local build: `TURSO_TOKEN=... gradle assembleDebug` (Gradle 8.10+, JDK 17).

The schema is created by the app itself on first launch (`DatabaseInitializer`, Turso `/v2/pipeline`).
`app/debug.keystore` is committed on purpose: a fixed signing key keeps ANDROID_ID, and so device dedup, stable across builds.
