# Third-party notices

## pFiles file operation logic

- Project: https://github.com/vladgba/pFiles
- Source files consulted/adapted: `FileOps.kt`, `ZipOps.kt`, and `TarOps.kt`
- Copyright: Copyright (c) 2026 vladgba
- License: MIT (see `licenses/pFiles-MIT.txt`)

PanPlay's `ContainerFileOps.kt` is an adapted local-filesystem implementation based on the
file transfer, collision handling, safe archive extraction, and ZIP/TAR handling patterns
from pFiles. It is not a copy of the pFiles user interface. PanPlay keeps its own Compose UI.

## Apache Commons Compress

- Project: https://commons.apache.org/proper/commons-compress/
- Version already used by PanPlay: 1.28.0
- License: Apache License 2.0
- Used for TAR, 7z, and compressed stream extraction.
