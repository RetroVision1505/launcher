package com.example.ps1launcher.nativebridge

object LibretroBridge {
    init {
        System.loadLibrary("ps1host")
    }

    const val RETRO_DEVICE_ID_JOYPAD_B = 0       // PS1 Cross (X)
    const val RETRO_DEVICE_ID_JOYPAD_Y = 1       // PS1 Square
    const val RETRO_DEVICE_ID_JOYPAD_SELECT = 2
    const val RETRO_DEVICE_ID_JOYPAD_START = 3
    const val RETRO_DEVICE_ID_JOYPAD_UP = 4
    const val RETRO_DEVICE_ID_JOYPAD_DOWN = 5
    const val RETRO_DEVICE_ID_JOYPAD_LEFT = 6
    const val RETRO_DEVICE_ID_JOYPAD_RIGHT = 7
    const val RETRO_DEVICE_ID_JOYPAD_A = 8       // PS1 Circle (O)
    const val RETRO_DEVICE_ID_JOYPAD_X = 9       // PS1 Triangle
    const val RETRO_DEVICE_ID_JOYPAD_L = 10      // PS1 L1
    const val RETRO_DEVICE_ID_JOYPAD_R = 11      // PS1 R1
    const val RETRO_DEVICE_ID_JOYPAD_L2 = 12
    const val RETRO_DEVICE_ID_JOYPAD_R2 = 13

    external fun nativeInitCore(corePath: String, systemDir: String, saveDir: String): Boolean
    external fun nativeLoadGame(romPath: String): Boolean
    external fun nativeRunFrame()
    external fun nativeSetButton(port: Int, buttonId: Int, pressed: Boolean)
    external fun nativeCopyVideoFrame(outArgbPixels: IntArray): IntArray // returns [width, height]
    external fun nativePopAudioSamples(outPcm16: ShortArray): Int
    external fun nativeUnloadGame()
}
