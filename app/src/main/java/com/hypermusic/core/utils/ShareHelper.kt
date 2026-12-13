package com.hypermusic.core.utils

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import com.hypermusic.BuildConfig

enum class ShareType(val parameter: String) {
    TRACK("track"),
    PLAYLIST("playlist"),
    ARTIST("artist"),
    ALBUM("album"),
    PODCAST("podcast"),
    PODCAST_EPISODE("episode"),
    USER_PROFILE("user_profile");

    val isPlayable: Boolean
        get() = this == TRACK || this == PODCAST_EPISODE

    fun acceptsId(id: String): Boolean =
        catalogId.matches(id) && (!isPlayable || id.length == 11)

    private companion object {
        val catalogId = Regex("[A-Za-z0-9_-]{1,256}")
    }
}

object ShareHelper {
    fun shareContent(context: Context, type: ShareType, id: String, name: String) {
        val cleanId = id.trim()
        if (!type.acceptsId(cleanId)) return

        val url = BuildConfig.SHARE_SITE_URL.toUri().buildUpon()
            .appendPath("open")
            .appendQueryParameter("type", type.parameter)
            .appendQueryParameter("id", cleanId)
            .build()
        val displayName = name.trim()
        val message = if (displayName.isNotEmpty()) {
            "Open $displayName in HyperMusic: $url"
        } else {
            "Open in HyperMusic: $url"
        }

        val intent = Intent(Intent.ACTION_SEND).apply {
            this.type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
            if (displayName.isNotEmpty()) {
                putExtra(Intent.EXTRA_TITLE, displayName)
                putExtra(Intent.EXTRA_SUBJECT, displayName)
            }
        }

        val chooserTitle = if (displayName.isNotEmpty()) "Share $displayName" else "Share"
        val chooser = Intent.createChooser(intent, chooserTitle)
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }
}
