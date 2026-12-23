# artseek (vendored)

This directory vendors the Android runtime inspection engine from
[std-microblock/artseek](https://github.com/std-microblock/artseek) (MIT License,
see `LICENSE`), used by Eta Flat's optional `runtime_inspect` agent tool.

- `native/src`: upstream C++ sources.
- `sentinel`: Java calibration sentinel (compiled to `assets/sentinel.dex`).
- `build-android.sh`: reproducible Android arm64-v8a build using the NDK clang++;
  outputs `app/src/main/jniLibs/arm64-v8a/libartseek.so` (packaged as an
  executable native library, mirroring Eta's other bundled CLI binaries).

## Eta-L integration

The packaged runtime component is artseek v0.1.2 (`04e5b62b3f5c6ffaf999c40b89c02f33f98dd3db`). The official Android arm64 release is stored as `app/src/main/jniLibs/arm64-v8a/libartseek.so` and verified against the release SHA-256 `f74f2de9b7c7c5098e4f69a2902e6a631f6892de277a9cc70d2ce16203574aef`. The upstream sources and build script remain here for NDK rebuilds. `RuntimeInspectController` provides default (View tree/calibration) and advanced (read-only ART heap) modes; neither invokes target methods or writes fields.
