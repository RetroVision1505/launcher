package com.example.ps1launcher.model

import android.net.Uri

data class Ps1Game(
    val title: String,
    val fileName: String,
    val extension: String,
    val serialId: String?,
    val uri: Uri,
    val sizeBytes: Long
)
