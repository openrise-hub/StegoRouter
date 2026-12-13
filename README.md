# StegoRouter

> **Archived:** This repository was a fun project experiment and is now archived and read-only.

StegoRouter is a Kotlin/JVM and GraalVM Native Image steganography CLI and interactive terminal UI (TUI) that compresses, encrypts, and embeds secret payloads across eight binary and document carrier formats while preserving valid file structure.

## Supported Carriers

| Format | Technique | Format Verification |
| --- | --- | --- |
| PNG | Scanline unfiltering/refiltering (all 5 PNG filter types), 1-bit or 2-bit LSB replacement/matching, length-framed payload, `CRC32` | `ImageIO` |
| BMP | 24-bit / 32-bit (`BI_RGB` and `BI_BITFIELDS`, bottom-up and top-down) LSB with length framing | `ImageIO` |
| WAV | 16-bit PCM LSB with dynamic RIFF chunk parsing, odd-chunk padding, and length framing | `AudioSystem` |
| ZIP | Extra-field and/or EOCD comment embedding with Central Directory and EOCD offset rewriting and Data Descriptor support | `ZipFile` |
| PDF | Spec-compliant PDF Incremental Updates preserving original bytes, `/Root`, `/Info`, `/ID`, and xref streams | Incremental trailer/xref structure |
| SVG | Framed multi-channel embedding across XML comments, tag whitespace, and numeric attributes while preserving XML declarations and `<svg/>` | XML DOM parser |
| EXE (PE) | Validated PE (`MZ` + `e_lfanew` -> `PE\0\0`) overlay with length trailer and header-overlap guard | PE header checks |
| ELF | Validated 32-bit/64-bit ELF overlay with length trailer and header-overlap guard | ELF header checks |

## Security Design

- **Key Derivation:** Argon2id (`19456` KiB memory, `2` iterations, parallelism `1` by default) via BouncyCastle, with per-payload random 128-bit salts and bounded KDF parameter validation on decode.
- **Authenticated Encryption:** AES-256-GCM with a versioned binary payload envelope (`SR` magic, version, KDF identifier, KDF parameters, salt) bound as Additional Authenticated Data (AAD) and a strict 28-byte minimum ciphertext length (`12B IV + 16B tag`).
- **Secret Hygiene:** Passwords and derived keys use zeroed `CharArray` and `ByteArray` buffers wiped in `finally` blocks. Plaintext passwords are never saved to `~/.stegorouter.json`, and configuration files enforce `0600` owner-only permissions on POSIX filesystems.
- **Defensive Parsing:** Bounded decompression caps in `GzipCompressor` and PNG `Inflater` (always closing native zlib handles), `Long` bounds checks across binary headers and chunks, prefix-only SVG magic detection, path-traversal rejection, regular-file checks, overwrite protection (`--force`), and atomic temp-file writes.

## Requirements

- JDK 25 (GraalVM Community 25 recommended for native compilation)
- Visual Studio C++ Build Tools (Windows), `gcc`/`clang` (Linux), or Xcode Command Line Tools (macOS) for `nativeCompile`

## Building and Running

Run full checks (ktlint, Detekt, Kotlin `-Werror` compilation, and JUnit test suite):

```bash
./gradlew check
```

Build a standalone GraalVM native binary:

```bash
./gradlew nativeCompile
```

The native executable is written to `build/native/nativeCompile/stegorouter` (`stegorouter.exe` on Windows).

Run via Gradle:

```bash
./gradlew run --args="--help"
```

Launch the interactive terminal UI (no CLI flags):

```bash
./build/native/nativeCompile/stegorouter
```

## CLI Usage

Inspect usable carrier capacity:

```bash
stegorouter --capacity -f cover.png
```

Embed literal text using a password from standard input:

```bash
printf 'my-secret-passphrase\n' | stegorouter --embed \
  -f cover.png \
  --payload-text "classified message" \
  --password-stdin \
  -o cover_stego.png
```

Embed a binary file using a password file:

```bash
stegorouter --embed \
  -f archive.zip \
  --payload-file secret.bin \
  --password-file /path/to/pass.txt \
  -o archive_stego.zip
```

Extract to a specific output file (omit password flags to be prompted securely on an interactive terminal):

```bash
stegorouter --extract -f cover_stego.png -o recovered.txt
```

Batch inspect, embed, or extract across multiple carriers:

```bash
stegorouter --capacity --batch a.png b.wav c.pdf

printf 'batch-pass\n' | stegorouter --embed \
  --batch a.png b.wav \
  --payload-text "shared secret" \
  --password-stdin \
  --output-dir ./stego_out

printf 'batch-pass\n' | stegorouter --extract \
  --batch ./stego_out/a_stego.png ./stego_out/b_stego.wav \
  --password-stdin \
  --output-dir ./extracted_out
```

Overwrite an existing output file explicitly:

```bash
stegorouter --extract -f cover_stego.png -o recovered.txt --force
```

## Interactive Terminal UI

Launching `stegorouter` with no arguments opens the TamboUI terminal interface, which works identically across SSH, headless Linux, macOS, Windows, and native binaries without AWT or X11 dependencies:

- **Single File Embed / Extract:** Browse directories in the built-in terminal file browser (or press `t` / `Tab` to type a path), enter text or choose a payload file, enter a masked password, choose an output filename, and watch live background progress.
- **Batch Queue:** Add multiple carrier files via the terminal file browser, toggle `EMBED` / `EXTRACT` mode (`m`), remove (`d`) or clear (`c`) items, and execute the queue on the background worker.
- **Settings:** Configure the default output directory in `~/.stegorouter.json` (`0600` permissions on POSIX; passwords are never persisted).

## License

See repository license metadata for details.
