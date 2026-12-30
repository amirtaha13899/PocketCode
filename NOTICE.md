# Third-party notices

PocketCode's own code is MIT licensed. The files in `app/src/main/jniLibs/arm64-v8a/` come from the Termux project and keep their original licenses. The GitHub Actions workflow generates them on every build from the pinned Termux packages below; they are not committed to the repository.

| File in APK | Source | License |
| --- | --- | --- |
| `libproot.so` | `termux/proot` 5.1.107.106 (from the Termux `proot` aarch64 package, `DT_NEEDED` renamed and `RUNPATH` set to `$ORIGIN` with patchelf) | GPL-2.0 |
| `libproot-loader.so` | `termux/proot` 5.1.107.106, `/usr/libexec/proot/loader` | GPL-2.0 |
| `libtalloc.so` | `libtalloc` 2.6.0 aarch64 package from Termux | LGPL-3.0-or-later |
| `libandroid-shmem.so` | `libandroid-shmem` 0.7 aarch64 package from Termux | Apache-2.0 / BSD |

Pinned source packages (SHA-256 verified by the workflow):

```
0ac16044ed235e085e9f18ad834ae96220ef46d60a81449b60a65aa18de7c5fa  proot_5.1.107.106_aarch64.deb
9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d  libtalloc_2.6.0_aarch64.deb
0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6  libandroid-shmem_0.7_aarch64.deb
```

Sources:
- https://github.com/termux/proot
- https://github.com/termux/libandroid-shmem
- https://download.samba.org/pub/talloc/
- https://packages-cf.termux.dev/apt/termux-main/pool/main/
