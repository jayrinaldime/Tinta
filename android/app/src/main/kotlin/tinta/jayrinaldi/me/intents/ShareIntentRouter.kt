package tinta.jayrinaldi.me.intents

import android.content.Intent
import android.net.Uri

/**
 * Parsed result of an incoming Android Share (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`)
 * or "Open With" (`ACTION_VIEW`) image intent.
 */
data class IncomingShareRequest(
    val uris: List<Uri>,
    val isBatch: Boolean,
) {
    val isSingle: Boolean
        get() = uris.size == 1 && !isBatch
}

/**
 * Routes incoming image intents without requiring storage permissions (uses granted `content://`
 * URI read grants only).
 */
object ShareIntentRouter {
    fun parse(intent: Intent?): IncomingShareRequest? {
        if (intent == null) return null
        val action = intent.action ?: return null
        val mime = intent.type ?: ""
        if (mime.isNotEmpty() && !mime.startsWith("image/")) {
            return null
        }

        return when (action) {
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return null
                IncomingShareRequest(uris = listOf(uri), isBatch = false)
            }

            Intent.ACTION_SEND -> {
                val uri = extractSingleStream(intent) ?: return null
                IncomingShareRequest(uris = listOf(uri), isBatch = false)
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = extractMultipleStreams(intent).filterNotNull()
                if (uris.isEmpty()) return null
                IncomingShareRequest(uris = uris, isBatch = uris.size > 1)
            }

            else -> null
        }
    }

    private fun extractSingleStream(intent: Intent): Uri? =
        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            ?: intent.clipData
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.uri

    private fun extractMultipleStreams(intent: Intent): List<Uri?> {
        val extras = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        if (!extras.isNullOrEmpty()) return extras

        val clip = intent.clipData ?: return emptyList()
        return (0 until clip.itemCount).map { clip.getItemAt(it).uri }
    }
}
