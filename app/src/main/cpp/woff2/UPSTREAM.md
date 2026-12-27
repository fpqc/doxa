# Android WOFF2 source

[google/woff2 v1.0.3](https://github.com/google/woff2/tree/4edca8e204ce91eb79a0d4064a3801c075bb971e) pins [Brotli 1.2.1](brotli/UPSTREAM.md). The SHA-256 of [the tag archive](https://codeload.github.com/google/woff2/tar.gz/v1.0.3) is `d57762026a77a83f85f6fac7b73fbf431e3258305cdfd8497447bad5b36f36c3`.

Copy the release tree except `.gitmodules` and bring in the Brotli sources separately. Preserve the MIT licenses. Check the five decoder and common source files in the parent CMake project against the upstream target lists on every update. Android does not configure the standalone WOFF2 project.

The Android test EPUB contains the Cormorant SC SemiBold font from Leviathan revision 7, converted losslessly to WOFF2 with fontTools 4.69.1 and Brotli 1.2.1. The EPUB includes its SIL Open Font License.
