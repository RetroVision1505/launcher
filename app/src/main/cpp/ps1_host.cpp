#include <jni.h>
#include <dlfcn.h>
#include <android/log.h>
#include <string>
#include <vector>
#include <mutex>
#include <cstring>
#include "libretro.h"

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "PS1Host", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "PS1Host", __VA_ARGS__)

namespace {
    void* g_core_handle = nullptr;
    std::string g_system_dir;
    std::string g_save_dir;
    unsigned g_pixel_format = RETRO_PIXEL_FORMAT_RGB565;

    std::mutex g_video_mutex;
    std::vector<uint32_t> g_video_argb;
    unsigned g_video_w = 0;
    unsigned g_video_h = 0;

    std::mutex g_audio_mutex;
    std::vector<int16_t> g_audio_pcm;

    bool g_buttons[2][16] = {};

    // Core function pointers
    void (*core_init)(void) = nullptr;
    void (*core_deinit)(void) = nullptr;
    void (*core_set_environment)(retro_environment_t) = nullptr;
    void (*core_set_video_refresh)(retro_video_refresh_t) = nullptr;
    void (*core_set_audio_sample)(retro_audio_sample_t) = nullptr;
    void (*core_set_audio_sample_batch)(retro_audio_sample_batch_t) = nullptr;
    void (*core_set_input_poll)(retro_input_poll_t) = nullptr;
    void (*core_set_input_state)(retro_input_state_t) = nullptr;
    bool (*core_load_game)(const struct retro_game_info*) = nullptr;
    void (*core_unload_game)(void) = nullptr;
    void (*core_run)(void) = nullptr;

    bool env_callback(unsigned cmd, void* data) {
        switch (cmd) {
            case RETRO_ENVIRONMENT_GET_CAN_DUPE:
                *reinterpret_cast<bool*>(data) = true;
                return true;
            case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT:
                g_pixel_format = *reinterpret_cast<unsigned*>(data);
                return true;
            case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
                *reinterpret_cast<const char**>(data) = g_system_dir.c_str();
                return true;
            case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
                *reinterpret_cast<const char**>(data) = g_save_dir.c_str();
                return true;
            default:
                return false;
        }
    }

    void video_callback(const void* data, unsigned width, unsigned height, size_t pitch) {
        if (!data || width == 0 || height == 0) return;
        std::lock_guard<std::mutex> lock(g_video_mutex);
        g_video_w = width;
        g_video_h = height;
        g_video_argb.resize(width * height);

        const uint8_t* src = static_cast<const uint8_t*>(data);
        for (unsigned y = 0; y < height; ++y) {
            if (g_pixel_format == RETRO_PIXEL_FORMAT_XRGB8888) {
                const uint32_t* row = reinterpret_cast<const uint32_t*>(src + y * pitch);
                for (unsigned x = 0; x < width; ++x) {
                    g_video_argb[y * width + x] = 0xFF000000u | (row[x] & 0x00FFFFFFu);
                }
            } else {
                // RGB565 -> ARGB8888
                const uint16_t* row = reinterpret_cast<const uint16_t*>(src + y * pitch);
                for (unsigned x = 0; x < width; ++x) {
                    uint16_t p = row[x];
                    uint32_t r = ((p >> 11) & 0x1F) * 255 / 31;
                    uint32_t g = ((p >> 5) & 0x3F) * 255 / 63;
                    uint32_t b = (p & 0x1F) * 255 / 31;
                    g_video_argb[y * width + x] = 0xFF000000u | (r << 16) | (g << 8) | b;
                }
            }
        }
    }

    void audio_sample_callback(int16_t left, int16_t right) {
        std::lock_guard<std::mutex> lock(g_audio_mutex);
        g_audio_pcm.push_back(left);
        g_audio_pcm.push_back(right);
    }

    size_t audio_batch_callback(const int16_t* data, size_t frames) {
        if (!data || frames == 0) return 0;
        std::lock_guard<std::mutex> lock(g_audio_mutex);
        g_audio_pcm.insert(g_audio_pcm.end(), data, data + frames * 2);
        return frames;
    }

    void input_poll_callback() {}

    int16_t input_state_callback(unsigned port, unsigned device, unsigned index, unsigned id) {
        if (port < 2 && device == RETRO_DEVICE_JOYPAD && id < 16) {
            return g_buttons[port][id] ? 1 : 0;
        }
        return 0;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_ps1launcher_nativebridge_LibretroBridge_nativeInitCore(
        JNIEnv* env, jobject, jstring jCorePath, jstring jSystemDir, jstring jSaveDir) {
    const char* core_path = env->GetStringUTFChars(jCorePath, nullptr);
    const char* sys_dir = env->GetStringUTFChars(jSystemDir, nullptr);
    const char* save_dir = env->GetStringUTFChars(jSaveDir, nullptr);

    g_system_dir = sys_dir;
    g_save_dir = save_dir;

    if (g_core_handle) {
        dlclose(g_core_handle);
        g_core_handle = nullptr;
    }

    g_core_handle = dlopen(core_path, RTLD_LAZY);
    env->ReleaseStringUTFChars(jCorePath, core_path);
    env->ReleaseStringUTFChars(jSystemDir, sys_dir);
    env->ReleaseStringUTFChars(jSaveDir, save_dir);

    if (!g_core_handle) {
        LOGE("dlopen failed: %s", dlerror());
        return JNI_FALSE;
    }

    core_init = reinterpret_cast<void(*)()>(dlsym(g_core_handle, "retro_init"));
    core_deinit = reinterpret_cast<void(*)()>(dlsym(g_core_handle, "retro_deinit"));
    core_set_environment = reinterpret_cast<void(*)(retro_environment_t)>(dlsym(g_core_handle, "retro_set_environment"));
    core_set_video_refresh = reinterpret_cast<void(*)(retro_video_refresh_t)>(dlsym(g_core_handle, "retro_set_video_refresh"));
    core_set_audio_sample = reinterpret_cast<void(*)(retro_audio_sample_t)>(dlsym(g_core_handle, "retro_set_audio_sample"));
    core_set_audio_sample_batch = reinterpret_cast<void(*)(retro_audio_sample_batch_t)>(dlsym(g_core_handle, "retro_set_audio_sample_batch"));
    core_set_input_poll = reinterpret_cast<void(*)(retro_input_poll_t)>(dlsym(g_core_handle, "retro_set_input_poll"));
    core_set_input_state = reinterpret_cast<void(*)(retro_input_state_t)>(dlsym(g_core_handle, "retro_set_input_state"));
    core_load_game = reinterpret_cast<bool(*)(const struct retro_game_info*)>(dlsym(g_core_handle, "retro_load_game"));
    core_unload_game = reinterpret_cast<void(*)()>(dlsym(g_core_handle, "retro_unload_game"));
    core_run = reinterpret_cast<void(*)()>(dlsym(g_core_handle, "retro_run"));

    if (!core_init || !core_load_game || !core_run) {
        LOGE("Missing required libretro symbols");
        return JNI_FALSE;
    }

    core_set_environment(env_callback);
    core_set_video_refresh(video_callback);
    core_set_audio_sample(audio_sample_callback);
    core_set_audio_sample_batch(audio_batch_callback);
    core_set_input_poll(input_poll_callback);
    core_set_input_state(input_state_callback);
    core_init();

    LOGI("Libretro core initialized");
    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_ps1launcher_nativebridge_LibretroBridge_nativeLoadGame(
        JNIEnv* env, jobject, jstring jRomPath) {
    const char* rom_path = env->GetStringUTFChars(jRomPath, nullptr);
    retro_game_info info{};
    info.path = rom_path;
    bool ok = core_load_game ? core_load_game(&info) : false;
    env->ReleaseStringUTFChars(jRomPath, rom_path);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_ps1launcher_nativebridge_LibretroBridge_nativeRunFrame(JNIEnv*, jobject) {
    if (core_run) core_run();
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_ps1launcher_nativebridge_LibretroBridge_nativeSetButton(
        JNIEnv*, jobject, jint port, jint buttonId, jboolean pressed) {
    if (port >= 0 && port < 2 && buttonId >= 0 && buttonId < 16) {
        g_buttons[port][buttonId] = (pressed == JNI_TRUE);
    }
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_example_ps1launcher_nativebridge_LibretroBridge_nativeCopyVideoFrame(
        JNIEnv* env, jobject, jintArray outArgbPixels) {
    std::lock_guard<std::mutex> lock(g_video_mutex);
    jint dims[2] = { static_cast<jint>(g_video_w), static_cast<jint>(g_video_h) };
    if (g_video_w > 0 && g_video_h > 0 && !g_video_argb.empty()) {
        jsize max_len = env->GetArrayLength(outArgbPixels);
        jsize count = static_cast<jsize>(g_video_argb.size());
        if (count <= max_len) {
            env->SetIntArrayRegion(outArgbPixels, 0, count, reinterpret_cast<const jint*>(g_video_argb.data()));
        }
    }
    jintArray result = env->NewIntArray(2);
    env->SetIntArrayRegion(result, 0, 2, dims);
    return result;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_ps1launcher_nativebridge_LibretroBridge_nativePopAudioSamples(
        JNIEnv* env, jobject, jshortArray outPcm16) {
    std::lock_guard<std::mutex> lock(g_audio_mutex);
    if (g_audio_pcm.empty()) return 0;
    jsize max_len = env->GetArrayLength(outPcm16);
    jsize count = static_cast<jsize>(g_audio_pcm.size());
    if (count > max_len) count = max_len;
    env->SetShortArrayRegion(outPcm16, 0, count, g_audio_pcm.data());
    g_audio_pcm.erase(g_audio_pcm.begin(), g_audio_pcm.begin() + count);
    return count;
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_ps1launcher_nativebridge_LibretroBridge_nativeUnloadGame(JNIEnv*, jobject) {
    if (core_unload_game) core_unload_game();
    if (core_deinit) core_deinit();
    if (g_core_handle) {
        dlclose(g_core_handle);
        g_core_handle = nullptr;
    }
}
