# Rexy 1.0 third-party inventory

The release configuration reviewed on 2026-12-30 corresponds to `78d0e6c` in this history, version code 1. The scope is the Android release runtime, its native code and the additional documents shipped in the vendored source. Build plugins, the Gradle wrapper, KSP processors, debug tooling and test dependencies are outside the runtime inventory.

The vendored tree and all revisions in this history exclude the [APE specification](#taglib-specifications-and-build-scripts).

| Record | Contents |
| --- | --- |
| [Resolved release components](licensing/release-1.0.csv) | All 133 external Maven coordinates, including selected versions, direct or transitive scope, artifact type, license declarations, publisher links and SHA-256 digests |
| [Native checksums](licensing/native-1.0.sha256) | The eight uncompressed shared objects in the APK |
| [Bundled notices](../app/src/main/assets/licenses/third-party-notices.txt) | AndroidX, Kotlin, JetBrains annotations, Guava, JSpecify and Android startup code |
| [Native library notices](../app/src/main/assets/licenses/audio-tag-editor-notices.txt) | Kyant0, TagLib, UTF8-CPP and the NDK runtime |
| [Asset provenance](asset-provenance.md) | Fonts, icons, artwork, documentation images and test fixtures |

## Reading the Maven inventory

Gradle's `:app:releaseRuntimeClasspath` includes the local `:taglib` project and **14 direct and 119 transitive external components**. Direct means a root in the Android Gradle Plugin report. This includes the Kotlin standard library supplied by the build tooling. The CSV separates 78 AARs, 17 JARs and 38 metadata entries. Metadata entries include platforms and multiplatform coordinates that select a different artifact. A resolved dependency may be removed in whole or in part by R8.

All 95 binary digests matched the artifacts downloaded from the repositories recorded by Gradle. The CSV links to the exact published POMs and 94 source JARs. The [empty ListenableFuture artifact](https://repo.maven.apache.org/maven2/com/google/guava/listenablefuture/9999.0-empty-to-avoid-conflict-with-guava/listenablefuture-9999.0-empty-to-avoid-conflict-with-guava.pom) has no classes. There is no source JAR recorded for that placeholder. For a binary URL replace the final `.pom` with `.aar` or `.jar` as indicated by `artifact_type`.

**What the license column means.** 130 POMs declare Apache-2.0 directly. Guava inherits it from [guava-parent 33.3.1-android](https://repo.maven.apache.org/maven2/com/google/guava/guava-parent/33.3.1-android/guava-parent-33.3.1-android.pom). FailureAccess and the empty ListenableFuture JAR inherit it from [guava-parent 26.0-android](https://repo.maven.apache.org/maven2/com/google/guava/guava-parent/26.0-android/guava-parent-26.0-android.pom). The CSV records the parent coordinates and digests. File-specific terms below still apply.

The review covered license and notice files in the published archives, including nested JARs, source headers, upstream project notices and the native inputs below. No standalone NOTICE file was found in the Maven archives. Two relevant NOTICE files were found in the upstream Kotlin library repositories. Archive inspection cannot establish the origin of every line of code.

## Attribution and redistribution

Rexy uses [GPL-3.0-only](../LICENSE). The Apache Software Foundation [explains compatibility with GPLv3](https://www.apache.org/foundation/license-faq.html#GPLCompat). Keep the [Apache-2.0 text](../app/src/main/assets/licenses/apache-2.0.txt), retain applicable source attributions, identify modified files and carry forward relevant NOTICE attributions under [Apache §4](https://www.apache.org/licenses/LICENSE-2.0#redistribution). Preserve the specific BSD and Boost terms identified below when redistributing those portions.

| Component | Evidence and handling |
| --- | --- |
| AndroidX including Compose, Room, SQLite and support libraries | [Android Open Source Project](https://android.googlesource.com/platform/frameworks/support/), with individual POMs and sources in the CSV. The embedded AndroidX license texts inspected match the [AndroidX license](https://android.googlesource.com/platform/frameworks/support/+/8a05a22af450d589ef911d772a001a49dcb05b71/LICENSE.txt). |
| Media3 1.11.1 | [Release license](https://github.com/androidx/media/blob/1.11.1/LICENSE). [Sonic.java](https://github.com/androidx/media/blob/1.11.1/libraries/common/src/main/java/androidx/media3/common/audio/Sonic.java) credits Bill Cox and the Android Open Source Project under Apache-2.0. |
| Kotlin stdlib 2.2.10 | [JetBrains license](https://github.com/JetBrains/kotlin/blob/v2.2.10/license/LICENSE.txt) and [third-party list](https://github.com/JetBrains/kotlin/blob/v2.2.10/license/README.md). The JVM library includes GWT and Guava derivatives under Apache-2.0, [ThreeTenBP time code under BSD-3-Clause](https://github.com/JetBrains/kotlin/blob/v2.2.10/license/third_party/threetenbp_license.txt) and [Boost math code under BSL-1.0](https://github.com/JetBrains/kotlin/blob/v2.2.10/license/third_party/boost_LICENSE.txt). The BSD conditions and disclaimer ship with the APK. The [Boost text](../app/src/main/assets/licenses/utfcpp-boost-1.0.txt) also covers the math code. Kotlin's [compiler NOTICE](https://github.com/JetBrains/kotlin/blob/v2.2.10/license/NOTICE.txt) identifies the compiler distribution. |
| kotlinx.coroutines 1.9.0 and kotlinx.serialization 1.7.3 | The [coroutines NOTICE](https://github.com/Kotlin/kotlinx.coroutines/blob/1.9.0/license/NOTICE.txt) and [serialization NOTICE](https://github.com/Kotlin/kotlinx.serialization/blob/v1.7.3/license/NOTICE.txt) are reproduced in the bundled notices, including the original spelling. |
| JetBrains annotations 23.0.0 and JSpecify 1.0.0 | [JetBrains license](https://github.com/JetBrains/java-annotations/blob/23.0.0/LICENSE.txt), [JSpecify license](https://github.com/jspecify/jspecify/blob/v1.0.0/LICENSE) and [JSpecify authors](https://github.com/jspecify/jspecify/blob/v1.0.0/AUTHORS). |
| Guava 33.3.1-android and FailureAccess 1.0.2 | [Guava license](https://github.com/google/guava/blob/v33.3.1/LICENSE) and [FailureAccess license](https://github.com/google/guava/blob/failureaccess-v1.0.2/LICENSE). The source archives credit Austin Appleby, Doug Lea and the JSR-166 Expert Group for public-domain contributions. Preserve those acknowledgements in source. |

The additional notices are in the APK under `assets/licenses/` and in the source distribution. Read `third-party-notices.txt` in **Settings → Open-source licenses → Third-party notices**.

## Native components

Both libraries ship for `arm64-v8a`, `armeabi-v7a`, `x86` and `x86_64`. The [native checksum list](licensing/native-1.0.sha256) covers each ABI. For TagLib, the linker's extraction report and link map identify static inputs. For both libraries, `readelf -d` identifies dynamic dependencies.

### AndroidX Graphics Path

`androidx.compose.ui:ui-graphics-android:1.10.4` selects [graphics-path 1.0.1](https://developer.android.com/jetpack/androidx/releases/graphics#graphics-path-1.0.1). All four `libandroidx.graphics.path.so` files match the [Google Maven AAR](https://dl.google.com/dl/android/maven2/androidx/graphics/graphics-path/1.0.1/graphics-path-1.0.1.aar) byte-for-byte. The [module metadata](https://dl.google.com/dl/android/maven2/androidx/graphics/graphics-path/1.0.1/graphics-path-1.0.1.module) confirms the AAR and source JAR hashes.

The [release source tree](https://android.googlesource.com/platform/frameworks/support/+/8a05a22af450d589ef911d772a001a49dcb05b71/graphics/graphics-path/src/main/cpp/) supplies the C++ sources missing from the Maven source JAR. CMake builds `Conic.cpp`, `PathIterator.cpp` and `pathway.cpp`. Their headers and the included math headers carry AOSP Apache-2.0 notices. ELF notes identify NDK r25c (9519653) and Clang r450784d1. The shared objects require Android's `libm`, `libdl` and `libc`. The upstream build's complete static link map and independent source-to-binary reproducibility remain unverified.

### TagLib and Android runtimes

| Component | Version and evidence |
| --- | --- |
| Kyant0 Android wrapper | [1.0.6](https://github.com/Kyant0/taglib/tree/957fd7c2794457a14c1484fa3e3b58382aca4202), Apache-2.0, Copyright 2025 Kyant. Rexy's GPL election also covers the TagLib-derived `fileref_ext.cpp` and `fileref_ext.h`. The [CMake patch](../third_party/taglib/android-build.patch) marks Rexy's changes. |
| TagLib | [2.2.1](https://github.com/taglib/taglib/tree/78298769de7485850613b0589d70503b8a8fc81c), upstream LGPL 2.1 or MPL 1.1. Rexy elects GPL-3.0-only for its copy of the library via [LGPL 2.1 §3](https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html#section3). Retain the [authors](../third_party/taglib/src/main/cpp/taglib/AUTHORS) and revised source notices. Upstream's README and `toolkit/taglib.h` documentation still describe the original choices. |
| UTF8-CPP | [df857ef](https://github.com/nemtrif/utfcpp/tree/df857efc5bbc2aa84012d865f7d7e9cccdc08562), TagLib's pinned submodule. Nemanja Trifunovic, [BSL-1.0](../third_party/taglib/src/main/cpp/taglib/3rdparty/utfcpp/LICENSE). Keep the copyright and grant in source. |
| LLVM runtimes | NDK r29 (29.0.14206865), Clang r563880c. The map for each `libtaglib.so` includes [libc++](https://github.com/llvm/llvm-project/blob/386af4a5c64ab75eaee2448dc38f2e34a40bfed0/libcxx/LICENSE.TXT), [libc++abi](https://github.com/llvm/llvm-project/blob/386af4a5c64ab75eaee2448dc38f2e34a40bfed0/libcxxabi/LICENSE.TXT), [libunwind](https://github.com/llvm/llvm-project/blob/386af4a5c64ab75eaee2448dc38f2e34a40bfed0/libunwind/LICENSE.TXT) and [compiler-rt builtins](https://github.com/llvm/llvm-project/blob/386af4a5c64ab75eaee2448dc38f2e34a40bfed0/compiler-rt/LICENSE.TXT). Apache-2.0 WITH LLVM-exception. |
| Android Bionic startup objects | The TagLib maps show `crtbegin_so.o`. [r29](https://android.googlesource.com/platform/bionic/+/refs/tags/ndk-r29/libc/arch-common/bionic/) and [r25c](https://android.googlesource.com/platform/bionic/+/refs/tags/ndk-r25c/libc/arch-common/bionic/) contain AOSP BSD-2-Clause startup sources and an Apache-2.0 `pthread_atfork.h`. The [arm64 assembly header](https://android.googlesource.com/platform/bionic/+/refs/tags/ndk-r29/libc/private/bionic_asm_arm64.h) has a separate Regents BSD-3-Clause notice. Both BSD notices, conditions and disclaimers are bundled. |

The [LLVM notice bundle](../app/src/main/assets/licenses/llvm-runtime-notices.txt) matches Google's [r29](https://android.googlesource.com/platform/prebuilts/clang/host/linux-x86/+/refs/tags/ndk-r29/clang-r563880c/NOTICE) and [r25c](https://android.googlesource.com/platform/prebuilts/clang/host/linux-x86/+/refs/tags/ndk-r25c/clang-r450784d1/NOTICE) files byte-for-byte. The LLVM exception and Apache text cover libunwind as well. The NDK bundle does not separately name libunwind in the legacy license section.

The four TagLib re-links matched the packaged bytes. Their dynamic dependencies are the platform's `libandroid.so`, `libz.so`, `libm.so`, `libdl.so` and `libc.so`. These platform libraries are supplied by Android. No separate zlib or shared C++ runtime is distributed in the APK.

## TagLib specifications and build scripts

The [vendoring check](taglib-build.md#reproduce-the-build) passed against all three fetched commits. It compared `src/`, `LICENSE` and `consumer-rules.pro` after the license edits and patch. Rexy's own Gradle configuration is outside that comparison. The four ID3 specifications below are byte-identical to upstream. They accompany source distributions. The APE document is excluded from the vendored tree. None of these five documents is in the APK.

| Upstream document at TagLib 2.2.1 | Credit and applicable section |
| --- | --- |
| [ID3v2.2.0](https://github.com/taglib/taglib/blob/78298769de7485850613b0589d70503b8a8fc81c/taglib/mpeg/id3v2/id3v2.2.0.txt#L1355) | Martin Nilsson, 1998, §6 |
| [ID3v2.3.0](https://github.com/taglib/taglib/blob/78298769de7485850613b0589d70503b8a8fc81c/taglib/mpeg/id3v2/id3v2.3.0.txt#L1761) | Martin Nilsson, 1998, §6 |
| [ID3v2.4.0 structure](https://github.com/taglib/taglib/blob/78298769de7485850613b0589d70503b8a8fc81c/taglib/mpeg/id3v2/id3v2.4.0-structure.txt#L628) | Martin Nilsson, 2000, §7 |
| [ID3v2.4.0 frames](https://github.com/taglib/taglib/blob/78298769de7485850613b0589d70503b8a8fc81c/taglib/mpeg/id3v2/id3v2.4.0-frames.txt#L1537) | Martin Nilsson, 2000, §5 |
| [APE Tag Specification 2.000](https://github.com/taglib/taglib/blob/78298769de7485850613b0589d70503b8a8fc81c/taglib/ape/ape-tag-format.txt) | Frank Klemm, original content, and Scott Wheeler, formatting and editing, 2004. Excluded because redistribution terms are unresolved. |

**ID3 documents.** Their own terms permit copies, translations and specified explanatory or implementation aids with a reference to the original. Keep these references, copyright notices and disclaimers. A modified document may not be reissued as the original.

**APE document.** Neither the file nor the [original addition](https://github.com/taglib/taglib/commit/df700f96f6495756a47f004feba8afe46f8e9829) identifies redistribution permission. The [native build](../third_party/taglib/src/main/cpp/taglib/taglib/CMakeLists.txt) compiles the APE implementation independently. Before the separate Settings change, a clean build without the text file kept `WITH_APE=ON` and produced identical `libtaglib.so` files for all four ABIs. The entire unsigned APK matched byte-for-byte.

The [vendoring script](../tools/vendor_taglib.py) excludes just `taglib/ape/ape-tag-format.txt` from the upstream `taglib/` directory. Its `--check` comparison still covers the whole exported tree, so restoring the file would fail verification. Use the current tree for release archives.

**CMake helper.** [MacroEnsureVersion.cmake](../third_party/taglib/src/main/cpp/taglib/cmake/modules/MacroEnsureVersion.cmake) credits David Faure (2006) and Pino Toscano (2007). The file references a BSD license file missing from the TagLib tree. Its bytes match [KDE kdelibs v3.96](https://github.com/KDE/kdelibs/blob/v3.96/cmake/modules/MacroEnsureVersion.cmake). Keep the original attribution and the [accompanying BSD terms](licensing/COPYING-CMAKE-SCRIPTS) from [that release](https://github.com/KDE/kdelibs/blob/v3.96/cmake/modules/COPYING-CMAKE-SCRIPTS) in source distributions. The helper serves CppUnit detection with upstream testing enabled. Rexy disables those tests.

Commit `7c6b1c1` introduced the helper and [COPYING-CMAKE-SCRIPTS](licensing/COPYING-CMAKE-SCRIPTS) together. Every revision containing the helper includes the same license file. Commit `6e1b0d1` added this inventory and the bundled third-party notices.

## Recheck before shipping

Use Python 3.9 or later, the [build prerequisites](../README.md#prerequisites) and a clean checkout. From the project root, run the following commands.

```sh
./gradlew :app:dependencies --configuration releaseRuntimeClasspath
./gradlew :app:sdkReleaseDependencyData :app:assembleRelease
python3 tools/verify_release_inventory.py
python3 tools/verify_release_inventory.py --upstream
```

The [verifier](../tools/verify_release_inventory.py) compares the CSV to `app/build/outputs/sdk-dependencies/release/sdkDependencies.txt`, checks the unsigned release APK's native entries and compares the packaged license files to their source copies. This checks packaging against the current source files. Review any notice edits or removals separately. Pass `--build-dir` to point to another `app/build` directory. The optional online check downloads POMs, binaries and listed source archives from Google Maven and Maven Central. It checks hashes and the reviewed POM license URLs. Rerun the separate [TagLib source check](taglib-build.md#reproduce-the-build) as well.

For a new version, review changed coordinates, source archives, upstream NOTICE files and file headers before replacing the snapshot. For native changes, compare the AAR's `jni/` files to APK `lib/` entries, inspect `readelf -d -n -p .comment`, and repeat the TagLib link in scratch space with LLD `--why-extract` and `--Map`. Compare the post-processed objects to the APK. A different toolchain or build environment may change a digest and needs investigation.

Before offering binaries, follow the [corresponding source procedure](taglib-build.md#distribute-corresponding-source). Provide the matching release source, notices, changes and build inputs with equivalent access. Retain the applicable dependency sources, including native sources absent from Maven source archives. Public source availability, the final distribution package and any distribution-specific installation requirements remain release checks.
