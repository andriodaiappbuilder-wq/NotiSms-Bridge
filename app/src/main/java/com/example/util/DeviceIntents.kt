package com.example.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

object DeviceIntents {
    fun copyToClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
    }

    fun shareText(context: Context, chooserTitle: String, text: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(sendIntent, chooserTitle)
        context.startActivity(chooser)
    }

    /**
     * Zero-permission SMS reply launcher: opens the user's default Messages app with the text
     * pre-filled so the user reviews and taps Send manually.
     */
    fun openSmsComposer(context: Context, messageBody: String) {
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:")
            putExtra("sms_body", messageBody)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            shareText(context, "Send message with", messageBody)
        }
    }
}
