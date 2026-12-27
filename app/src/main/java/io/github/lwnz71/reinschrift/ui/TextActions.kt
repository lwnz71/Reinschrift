package io.github.lwnz71.reinschrift.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent

fun Context.copyText(text: String) =
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Reinschrift", text))

fun Context.shareText(text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, null))
}
