# PocketCode

Claude Code in your pocket. PocketCode is an Android chat app that runs the **real Claude Code CLI** inside a private Ubuntu Linux environment on the phone. No root. No Termux install. The terminal is never shown.

## Download

**Direct APK:** https://github.com/amirtaha13899/PocketCode/releases/latest/download/PocketCode.apk

- Architecture: arm64-v8a (64-bit ARM phones)
- Android 8.0+ (API 26+), no root
- Signed release build, produced by GitHub Actions

## How it works

1. **Runtime** - The APK ships `proot` (from Termux), its ELF loader and its two libraries as native libraries (`jniLibs/arm64-v8a/libproot.so`, `libproot-loader.so`, `libtalloc.so`, `libandroid-shmem.so`). Android 10+ blocks executing files from app-private storage, but allows execution from `nativeLibraryDir`, so proot runs from there and maps guest binaries itself. The Ubuntu 24.04 base rootfs (arm64) is downloaded on first launch with progress, HTTP range resume and SHA-256 verification, then unpacked with permissions, symlinks and hard links preserved.
2. **Claude Code** - Installed on the device with the official installer (`https://claude.ai/install.sh`) inside the Ubuntu guest. It is not bundled in the APK. Setup then verifies `claude --version`.
3. **Background** - A foreground service (`specialUse`) keeps the process and the Claude Code child process alive while a task runs.
4. **Bridge** - Claude Code is driven headlessly with `claude -p --input-format stream-json --output-format stream-json --verbose --include-partial-messages --permission-mode default --permission-prompt-tool stdio`. PocketCode parses the JSON events (no terminal scraping): streaming text deltas, assistant blocks with tool calls, tool results, `control_request` permission prompts (answered with `control_response`: Allow / Always allow / Deny), `result` events with usage and cost, and `--resume <session_id>` to continue a conversation.

## API settings

- Base URL, API key, model name, provider type and a **Test connection** button.
- Claude Code receives `ANTHROPIC_BASE_URL`, `ANTHROPIC_AUTH_TOKEN` and `ANTHROPIC_MODEL`.
- **Anthropic-compatible** endpoints are used directly.
- **OpenAI-compatible** endpoints (for example Groq at `https://api.groq.com/openai/v1`) go through a small built-in converter. It listens on `127.0.0.1` only and translates `/v1/messages` into `/chat/completions` with streaming text, streamed tool-call arguments, tool results, images, system prompts and usage. OpenRouter, NVIDIA and LiteLLM are not used.
- The API key is encrypted with AES-256-GCM using a key held in the Android Keystore. It is never logged and never committed.
- Background traffic, telemetry and auto-update are disabled to keep token use low. Usage (input/output tokens, cache tokens, cost, turns) is shown per session.

## UI

- Chat list drawer, new chat, delete chat, session resume.
- Streaming markdown: headings, lists, quotes, links, inline code, fenced code blocks with a copy button.
- Tool cards for Bash, Read, Edit, Write, Grep, Glob, WebFetch, Task and more. Edit shows a line diff. Cards expand to show input and output.
- Permission prompt card with Allow, Always allow and Deny.
- Stop button, typing indicator, error banner with a fix button.
- File attach (files are copied into the guest workspace and the path is given to Claude Code).
- Model picker with presets per provider type.
- Light / dark / system theme.
- English and Persian with full RTL layout. Code is always left-to-right.

## Project layout

```
app/src/main/java/com/pocketcode/app/
  core/      models, settings, Keystore encryption, strings (EN/FA)
  runtime/   proot invocation, rootfs download/verify/extract, setup steps
  bridge/    Claude Code stream-json process, session storage
  api/       connection tester, local Anthropic-to-OpenAI converter
  engine/    app state, turn handling, permissions, usage
  service/   foreground service
  ui/        Compose theme, markdown, chat, setup, settings
.github/workflows/android.yml     signed build + release
```

## Build

The proot binaries in `app/src/main/jniLibs/arm64-v8a/` are generated (not committed). The workflow pulls them from pinned Termux packages and patches them with `patchelf`; to build locally, run the same "Prepare proot runtime binaries" step or copy the four files there yourself.

```bash
./gradlew :app:assembleRelease
```

Signing uses `keystore.properties` or the environment variables `RELEASE_KEYSTORE_PATH`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`. Without them the build falls back to debug signing.

The GitHub Actions workflow builds a signed release APK on every push to `main`, uploads it as an artifact and publishes it to Releases as `PocketCode.apk`.

## Known limits

- arm64-v8a phones only.
- Some phone vendors restrict `ptrace`, which proot needs. If setup fails at the first command, the phone's kernel is the cause.
- First setup needs about 2 GB of free space, a stable connection, and access to `cdimage.ubuntu.com`, `archive.ubuntu.com`, `claude.ai` and `downloads.claude.ai`.
- Claude Code's stream-json control protocol is not a stable public API. PocketCode pins no CLI version; if a future CLI changes field names, the bridge may need an update.
- Claude Code is a trademark of Anthropic. PocketCode is not affiliated with Anthropic.

## License

MIT for PocketCode code. Bundled third-party binaries keep their own licenses; see [NOTICE.md](NOTICE.md).
