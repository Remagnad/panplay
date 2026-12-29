# Third-party notices

## libarchive

- Project: https://github.com/libarchive/libarchive
- Version: 3.8.11 (signed upstream tag; source commit `03036ffa409a2aa1c5bbad35be2202641a040fda`)
- License: New BSD (with file-specific third-party notices and exceptions; see `licenses/libarchive-COPYING.txt`)
- Used as PanPlay's archive engine for listing/extracting formats supported by the enabled build, and for creating ZIP and 7z archives.
- The native library is built for Android `arm64-v8a` from upstream source. PanPlay's Kotlin/Compose UI and ordinary file copy/move operations remain independent.

## XZ Utils (liblzma)

- Project: https://github.com/tukaani-project/xz
- Version: 5.8.4
- Source archive SHA-256: `4ce24038fd4221e0d13bc1a2de7a4db56e90b92b3bf75321f6c14be73f65de4b`
- License: liblzma core is 0BSD; the distribution contains other files under separate licenses. See `licenses/xz-COPYING.txt`.
- Used by libarchive for LZMA/LZMA2 decoding and 7z creation.

## Apache Commons Compress

- Project: https://commons.apache.org/proper/commons-compress/
- Version already used by PanPlay: 1.28.0
- License: Apache License 2.0
- Retained for PanPlay's existing component/content installation paths; the in-app file manager's archive operations use libarchive.
