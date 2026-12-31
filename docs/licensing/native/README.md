# Native Android libraries

Doxa uses **libmobi** to read Mobipocket and Kindle books. The library is
distributed as a separate shared object, `libmobi.so`, under the
[GNU Lesser General Public License, version 3](LGPL-3.0.txt) or any later
version. See also the [GNU General Public License, version 3](GPL-3.0.txt).
Copyright (c) 2014–2022 Bartek Fabiszewski.

The [vendored libmobi 0.12 sources](../../../app/src/main/cpp/libmobi)
and [build configuration](../../../app/src/main/cpp/CMakeLists.txt) accompany
Doxa’s source. Use the source for the same release as your APK. You can modify
the library and rebuild Doxa with that version using the
[Android build instructions](../../BUILDING.md). The Android build uses
zlib and the internal XML writer with encryption disabled.

## Other native components

| Component | Use and notices |
| --- | --- |
| [MD4C 0.6.0](../../../app/src/main/cpp/md4c) | Markdown parser · [MIT](MD4C.txt) |
| [WOFF2 1.0.3](../../../app/src/main/cpp/woff2/UPSTREAM.md) and [Brotli 1.2.1](../../../app/src/main/cpp/woff2/brotli/UPSTREAM.md) | Embedded font decoding · [WOFF2 MIT](WOFF2.txt) · [Brotli MIT](Brotli.txt) |
| [PdfiumAndroidKt 2.0.3](https://github.com/johngray1965/PdfiumAndroidKt/tree/92e6e42e2b886eb238a03b3574507b3d926e5cb5) | PDF rendering · [Android bindings and PDFium notices](PDFiumAndroidKt.txt) · [Apache 2.0](../APACHE-2.0.txt) |
| [AndroidX Graphics Path 1.1.0](https://developer.android.com/jetpack/androidx/releases/graphics) | Android Open Source Project · [Apache 2.0](../APACHE-2.0.txt) |
| [Android NDK](https://developer.android.com/ndk) | Runtime and compression support · [LLVM including LLVM exceptions](LLVM.txt) · [zlib](zlib.txt) |

The Markdown and font licenses come from the vendored source directories.
The PDF notices reproduce the wrapper’s LICENSE, which includes the PDFium
Authors’ redistribution terms. The LLVM and zlib notices come from Android
NDK 30.0.16248370, in `NOTICE.toolchain` and the sysroot’s `zlib.h`.

## Archive support

[libarchive-android 1.1.7](https://github.com/zhanghai/libarchive-android/tree/7e26bae26b038eb074f64778feed40269cdc6c48)
provides the Android bindings under [Apache 2.0](../APACHE-2.0.txt). Copyright 2023 Google LLC.
Its [native build](https://github.com/zhanghai/libarchive-android/blob/7e26bae26b038eb074f64778feed40269cdc6c48/library/CMakeLists.txt)
incorporates the following libraries. Source links identify the submodule
revisions in that release.

| Component | Notices |
| --- | --- |
| [libarchive](https://github.com/libarchive/libarchive/tree/7219b0134d771dc4b51bf86b4d01761b87398b1b) | [COPYING and individual source notices](libarchive.txt), including the Regents of the University of California |
| [bzip2](https://gitlab.com/bzip2/bzip2/-/tree/6a8690fc8d26c815e798c588f796eabe9d684cf0) | [bzip2 license](bzip2.txt) |
| [XZ Utils · liblzma](https://github.com/tukaani-project/xz/tree/d3e650e63c110e830fd5391e7f8b45df0b91d3da) | [Zero-Clause BSD](liblzma.txt) |
| [LZ4](https://github.com/lz4/lz4/tree/ebb370ca83af193212df4dcbadcc5d87bc0de2f0) | [Library license](LZ4.txt) |
| [Zstandard](https://github.com/facebook/zstd/tree/f8745da6ff1ad1e7bab384bd1f9d742439278e99) | [BSD license](Zstandard.txt) |
| [Mbed TLS](https://github.com/Mbed-TLS/mbedtls/tree/068ff080b369adfac81509f9b57b2afabaf82dc5) | [Upstream license choices](MbedTLS.txt) · Doxa uses the Apache 2.0 option |
