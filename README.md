# PS1 Native Launcher (Android + C++ NDK Libretro Host)

Proyek starter Android Studio (Kotlin + Jetpack Compose + C++ NDK) untuk menjalankan *dump* game PS1 (`.chd`, `.iso`, `.cue`/`.bin`, `.pbp`) secara *standalone* di Android menggunakan *core* Libretro.

## Struktur Penting
- `MainActivity.kt`: UI Launcher (Jetpack Compose) untuk memindai folder game via Storage Access Framework (SAF) dan memilih file BIOS PS1.
- `Ps1DiscParser.kt`: Memindai file game dan membaca Serial ID (misal `SLUS-01234`) dari header `.iso`/`.bin`.
- `GameActivity.kt`: Menjalankan *emulation loop* di *background thread*, merender frame ke `SurfaceView`, memutar audio lewat `AudioTrack`, serta menyediakan *virtual touch pad* + dukungan *gamepad* fisik.
- `app/src/main/cpp/ps1_host.cpp`: Host C++ JNI yang memuat *core* `.so` via `dlopen` dan menghubungkan callback video, audio, dan input Libretro.

## Langkah Setup di Android Studio
1. Ekstrak folder ini lalu buka di **Android Studio** (pastikan **NDK** dan **CMake** sudah terpasang lewat *SDK Manager -> SDK Tools*).
2. Unduh *core* PS1 Libretro untuk Android (misalnya `pcsx_rearmed_libretro_android.so` dari buildbot resmi Libretro untuk arsitektur `arm64-v8a` / `armeabi-v7a`).
3. Letakkan file `.so` tersebut ke dalam folder:
   - `app/src/main/jniLibs/arm64-v8a/libpcsx_rearmed_libretro_android.so`
   - *(Opsional untuk 32-bit)* `app/src/main/jniLibs/armeabi-v7a/libpcsx_rearmed_libretro_android.so`
4. *Build & Run* ke HP Android kamu.
5. Di aplikasi, ketuk tombol **BIOS** untuk memilih file `scph5501.bin` milikmu (atau biarkan kosong untuk mencoba HLE BIOS bawaan core), lalu ketuk **Scan** untuk memilih folder berisi *dump* game PS1.
