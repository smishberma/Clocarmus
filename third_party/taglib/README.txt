TagLib metadata reader dependencies

Versions are pinned in gradle/libs.versions.toml; CMake verifies the local
archive SHA-256 values. Native builds use these archives without downloading
source. The Android NDK and CMake must be installed separately.

TagLib 2.3.2, unmodified source:
https://github.com/taglib/taglib/tree/v2.3.2
https://codeload.github.com/taglib/taglib/tar.gz/refs/tags/v2.3.2
SHA256 cda2d6dac7f12a84e46fbb0907bb1a1ec0679e4722b5237576be5563e295244e
Selected license: LGPL 2.1. Upstream also offers MPL 1.1.
COPYING.LGPL, COPYING.MPL, copyright notices and full source are in the archive.

UTF8-CPP, TagLib's pinned submodule revision:
https://github.com/nemtrif/utfcpp/tree/2d8e20b22dcb3e9b3c4f52103182ebda949c6089
https://codeload.github.com/nemtrif/utfcpp/tar.gz/2d8e20b22dcb3e9b3c4f52103182ebda949c6089
SHA256 406eaa9369a9050027763a7a0e0683d8e5fa28105738ae4622f2e7387c2a2684
License: Boost Software License 1.0. Full license/source in the archive.

Clocarmus's own JNI wrapper is GPLv3. No Symphony/Metaphony wrapper code was
copied. Native dependencies and the wrapper are statically combined into
libclocarmus_tags.so, including the NDK's C++ runtime. Runtime notices are
bundled in app assets. Distributed releases include corresponding
application and library source plus build scripts so recipients can rebuild
with modified TagLib code. See docs/taglib-reader.md for build/test details.
