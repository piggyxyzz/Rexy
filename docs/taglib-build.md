# Building TagLib for Rexy

Rexy builds the `:taglib` Android library from the source in `third_party/taglib`. The Kotlin API and JNI names remain those of Kyant0 1.0.6. The app uses the same file-descriptor API for reading and staging writes. CMake links official TagLib into `libtaglib.so` for each of `arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64`.

| Source | Exact revision | Terms in this build |
| --- | --- | --- |
| [Kyant0 Android wrapper 1.0.6](https://github.com/Kyant0/taglib/tree/957fd7c2794457a14c1484fa3e3b58382aca4202) | `957fd7c2794457a14c1484fa3e3b58382aca4202` | Apache-2.0 for the wrapper, with GPL-3.0-only for the two TagLib-derived files |
| [Official TagLib 2.2.1](https://github.com/taglib/taglib/tree/78298769de7485850613b0589d70503b8a8fc81c) | `78298769de7485850613b0589d70503b8a8fc81c` | GPL-3.0-only for Rexy's copy via LGPL 2.1 §3 |
| [UTF8-CPP](https://github.com/nemtrif/utfcpp/tree/df857efc5bbc2aa84012d865f7d7e9cccdc08562) | `df857efc5bbc2aa84012d865f7d7e9cccdc08562` | Boost Software License 1.0 |

The vendored tree contains the build inputs, including UTF8-CPP headers. The inactive upstream examples, tests, fixtures, and bindings are outside the build. The original Apache, LGPL, MPL, Boost, and author notices are retained. The vendoring script applies the GPLv3 election to the relevant source notices while preserving attribution, disclaimers, and alternate upstream grants. The separate `android-build.patch` selects the vendored UTF8-CPP and static TagLib. The module pins NDK r29 with the static C++ runtime and links Android's system zlib.

NDK r29 ships LLVM `r563880c` from [LLVM base revision `386af4a`](https://github.com/llvm/llvm-project/tree/386af4a5c64ab75eaee2448dc38f2e34a40bfed0) and [Android's pinned toolchain patch set](https://android.googlesource.com/toolchain/llvm_android/+/1dab3288f660d43a6cb2479107e2b54b3ab0a2a1/patches/). The SDK's `toolchains/llvm/prebuilt/<host>/clang_source_info.md` records the patch list. Rexy bundles the LLVM prebuilt directory's `NOTICE` as `llvm-runtime-notices.txt`.

## Reproduce the build

Install the tools with Android Studio's SDK Manager or `sdkmanager`. Gradle uses the repository's wrapper and its pinned daemon JVM configuration. Run these commands from the repository root with the Android SDK configured locally.

```sh
sdkmanager 'platforms;android-37' 'ndk;29.0.14206865' 'cmake;4.1.2'
./gradlew :app:assembleRelease :app:assembleInstrumented :app:assembleInstrumentedAndroidTest
```

The release APK is `app/build/outputs/apk/release/app-release-unsigned.apk`. Verify the four `lib/<abi>/libtaglib.so` entries in the APK with `unzip -Z1`. Run `zipalign -c -P 16 4` with that APK path to check native library placement. The checked-in tree is sufficient for native source inputs. If mirroring or auditing the upstream inputs, fetch all three revisions into a scratch Git repository and compare the vendored files.

```sh
git init /tmp/rexy-taglib-sources
git -C /tmp/rexy-taglib-sources fetch --depth=1 https://github.com/Kyant0/taglib.git 957fd7c2794457a14c1484fa3e3b58382aca4202
git -C /tmp/rexy-taglib-sources fetch --depth=1 https://github.com/taglib/taglib.git 78298769de7485850613b0589d70503b8a8fc81c
git -C /tmp/rexy-taglib-sources fetch --depth=1 https://github.com/nemtrif/utfcpp.git df857efc5bbc2aa84012d865f7d7e9cccdc08562
python3 tools/vendor_taglib.py /tmp/rexy-taglib-sources --check
```

## Verify metadata writes

Before running connected tests, follow the isolated package and backup checks in [AGENTS.md](../AGENTS.md). Then run:

```sh
./gradlew :app:connectedInstrumentedAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.rex.rexy.data.metadata.MetadataCorrectionTest,com.rex.rexy.data.metadata.TagEditTimingTest
adb logcat -d -s RexyTagTiming:I
```

`MetadataCorrectionTest` exercises the existing MP3, FLAC, and M4A fixtures. Its staging checks cover embedded artwork, unrelated tags, and the encoded audio digest. The timing test reports median and p95 for staged edits after five warm-up edits per format and excludes fixture copying and the initial digest. Compare repeated runs on the same device and build type.

## Distribute corresponding source

For an APK offered as a download, place a clearly labeled link to the exact release's Corresponding Source beside the APK and offer equivalent download access at no additional charge under GPLv3 §6(d). Archive the exact Rexy source used for that binary, including the vendored tree, license files, source notices, the Gradle wrapper and build configuration, the native build scripts and patches, and any release-specific build, install, or configuration inputs required to build and run the work. Keep the source accessible for as long as the license requires. Upstream source links in About identify provenance and accompany the release's matching source download. Document the exact SDK, NDK, and CMake versions used. Preserve applicable notices in both release artifacts and in the app. Include installation information if GPLv3 §6 requires it for the way the software is conveyed.
