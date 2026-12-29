# Android Brotli source

Use [google/brotli v1.2.1](https://github.com/google/brotli/tree/db24a98aed38a16de78cc05ca15cdd8dc2a0d92d), the submodule revision pinned by WOFF2 v1.0.3. The SHA-256 of [the tag archive](https://codeload.github.com/google/brotli/tar.gz/v1.2.1) is `98d35d11a78dc453aebb7d10c3748f3f73ff78c8267c0dc697b8631f67bf7e8f`.

Copy `c/`, `scripts/*.pc.in`, `CMakeLists.txt`, `LICENSE`, `SECURITY.md` and `CHANGELOG.md` unchanged. Remove obsolete source files on update because upstream CMake enumerates sources by directory. The app links only the static decoder and common code.

Keep the upstream README with three link adjustments. Point the Python and contribution guides at the pinned GitHub tag because Doxa omits those files. Use https://bazel.build/ for Bazel and wrap each status badge in a link.
