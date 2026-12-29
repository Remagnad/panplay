<p align="center"><img src="docs/panplay-logo-512.png" width="128" alt="PanPlay logo"></p>

# PanPlay

Windows game launcher for Android: Wine (Proton arm64ec) + FEX + DXVK + a built-in X server, with the
[PanVK Kbase driver](https://github.com/zenithblue-oss/panvk-kbase-android) bundled so Mali CSF GPUs
(tested: Mali-G615) can run Direct3D 9/10/11 games through Vulkan.

Package `dev.zenithblue.panvklauncher`, minSdk 28.

## Install

Download the APK from [Releases](https://github.com/Remagnad/panplay/releases). Sibling tool:
[PanProbe](https://github.com/zenithblue-oss/panprobe) (Vulkan info and driver tests).

## Build

The complete APK build is provided by the **Android APK** GitHub Actions workflow. It validates the
component manifest, downloads and builds the pinned Wine-side components, fetches the pinned D3D12
test data, runs unit tests, and verifies the assets inside the resulting APK.

A local Gradle build also needs the Android SDK (NDK 29.0.14206865 and CMake 3.22.1), the component
archives from `app/bundled-components.json`, the D3D12 test data, and a PanVK driver binary matching
`app/src/main/assets/bundled-driver.json`. Use `-PpanvkSo=/path/to/libvulkan_panfrost.so` when the
driver is not available from a published release. The helper scripts under `scripts/` build the
pinned FEX, DXVK/VKD3D, Box64, audio, Mesa-Zink and MangoHud components; their versions are recorded
in `scripts/components.env` and checked against `app/bundled-components.json`.

The current bundled driver metadata has `published=false`; for CI, provide the matching binary URL
through the `PANVK_SO_URL` Actions secret or the `panvk_so_url` manual workflow input. Its SHA-256
must match the value pinned in `bundled-driver.json`.

## History

Split from `apps/panvk-launcher` of
[zenithblue-oss/panvk-kbase-android](https://github.com/zenithblue-oss/panvk-kbase-android) with full
history (releases up to 1.2.2). Old release links in that repo point here.

## License

MIT for this project's own code (`LICENSE`). The built-in X server under
`app/src/main/java/com/winlator/` and `app/src/main/cpp/winlator/` is derived from Winlator and stays
LGPL-2.1 (`third_party/winlator/LICENSE`). See `NOTICE.md` and
`app/src/main/assets/components-NOTICE.txt`.
