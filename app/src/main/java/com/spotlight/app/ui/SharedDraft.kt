package com.spotlight.app.ui

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import com.spotlight.app.content.LibraryDb

data class SharedDraft(
    val title: String,
    val body: String,
    val external: Boolean = false,
    val image: SharedImage? = null,
    val truncated: Boolean = false,
)

data class SharedImage(val uri: Uri?, val reading: Boolean = false, val error: String? = null)

/** 此处只提取元数据。收到分享时不打开图片，也不申请持久权限。 */
internal fun sharedDraft(intent: Intent): SharedDraft = runCatching {
    val title = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()?.trim().orEmpty()
    val body = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
    val image = if (intent.type?.startsWith("image/", ignoreCase = true) == true) {
        val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        val granted = intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
        if (granted && uri?.scheme == "content" && !uri.authority.isNullOrBlank()) SharedImage(uri)
        else SharedImage(null, error = "分享中没有可读取的图片，请从相册重新分享。")
    } else null
    SharedDraft(
        title.take(100), body.take(LibraryDb.MAX_SAVED_LENGTH), external = true, image = image,
        truncated = body.length > LibraryDb.MAX_SAVED_LENGTH,
    )
}.getOrElse { SharedDraft("", "", external = true) }
