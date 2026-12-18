package com.makrydensystems.news.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.makrydensystems.news.data.CadeShieldDetector
import com.makrydensystems.news.ui.theme.StarBrookColors
import com.makrydensystems.news.ui.theme.StarBrookType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * CADE Shield overlay for story photos (preview; see APP_WIRING.md).
 *
 * Label-only by default — a news photo is never blocked or removed.
 * Blur happens only when the reader picked it in Settings, and a
 * blurred photo is always one tap from revealed. Checks run on-device:
 * the image bytes Coil already fetched are re-read from the same URL,
 * scanned in memory, discarded. Nothing is uploaded.
 */

/** Reader's mode, provided once in MainActivity from SettingsStore. */
val LocalCadeShieldMode = staticCompositionLocalOf { CadeShieldDetector.Mode.LABEL }

private val shieldHttp by lazy {
    OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
}

// Per-process verdict cache by URL (edition photos repeat across cards).
// Deliberately NOT persisted: verdicts are recomputed per app run, so a
// detector fix can never leave stale badges behind (cached-data standard).
private val verdictCache = object : LinkedHashMap<String, CadeShieldDetector.Verdict>(64, 0.75f, true) {
    override fun removeEldestEntry(
        eldest: MutableMap.MutableEntry<String, CadeShieldDetector.Verdict>?,
    ) = size > 256
}

private suspend fun checkImage(
    url: String,
    alt: String,
    caption: String,
): CadeShieldDetector.Verdict {
    synchronized(verdictCache) { verdictCache[url] }?.let { return it }
    val contextSignals = CadeShieldDetector.scanContext(alt = alt, caption = caption, url = url)
    val byteSignals = withContext(Dispatchers.IO) {
        runCatching {
            shieldHttp.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body ?: return@use emptyList()
                // Cap the read: provenance markers live in headers/XMP,
                // and a guard must never eat a reader's data plan.
                val bytes = body.byteStream().readNBytes(4 * 1024 * 1024)
                CadeShieldDetector.scanBytes(bytes)
            }
        }.getOrDefault(emptyList()) // fetch failed: context signals still apply
    }
    val verdict = CadeShieldDetector.verdict(contextSignals + byteSignals)
    synchronized(verdictCache) { verdictCache[url] = verdict }
    return verdict
}

/**
 * Wrap a story image. [content] receives the blur modifier to apply to
 * the image itself (blur is reader-chosen only). Badge + tap-to-reveal /
 * tap-for-reasons are handled here so Cards and ReadScreen share them.
 */
@Composable
fun CadeShieldedImage(
    imageUrl: String?,
    contentDescription: String?,
    caption: String = "",
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    val mode = LocalCadeShieldMode.current
    var verdict by remember(imageUrl) { mutableStateOf<CadeShieldDetector.Verdict?>(null) }
    var revealed by remember(imageUrl) { mutableStateOf(false) }
    var showReasons by remember(imageUrl) { mutableStateOf(false) }

    LaunchedEffect(imageUrl, mode) {
        verdict = null
        if (mode == CadeShieldDetector.Mode.OFF || imageUrl.isNullOrBlank() ||
            CadeShieldDetector.isOwnMark(imageUrl)
        ) {
            return@LaunchedEffect
        }
        verdict = checkImage(imageUrl, contentDescription.orEmpty(), caption)
    }

    val v = verdict
    val badged = mode != CadeShieldDetector.Mode.OFF && v != null && v.badges
    val blurred = badged && mode == CadeShieldDetector.Mode.BLUR && !revealed

    Box(modifier = modifier) {
        // Modifier.blur needs API 31+; below that, dim instead of pretending.
        val imageModifier = when {
            !blurred -> Modifier
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> Modifier.blur(16.dp)
            else -> Modifier
        }
        content(imageModifier)
        if (blurred && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            Box(Modifier.matchParentSize().background(Color(0xCC14102E)))
        }
        if (badged && v != null) {
            val pct = (v.confidence * 100).toInt()
            val shape = RoundedCornerShape(999.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .background(Color(0xFF14102E), shape)
                    .border(1.dp, StarBrookColors.gold, shape)
                    .clickable {
                        if (blurred) revealed = true else showReasons = !showReasons
                    }
                    .padding(horizontal = 9.dp, vertical = 3.dp)
                    .semantics {
                        this.contentDescription =
                            "CADE Shield: this image is ${v.level} AI-generated, " +
                            "$pct percent confidence. ${v.reasons.joinToString(". ")}" +
                            if (blurred) ". Tap to reveal the photo." else ". Tap for details."
                    },
            ) {
                Text(
                    text = "CADE Shield · ${v.level} AI · $pct%",
                    style = StarBrookType.label,
                    color = Color(0xFFF5D67B),
                    maxLines = 1,
                )
            }
            if (showReasons && !blurred) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 6.dp, top = 38.dp, end = 6.dp)
                        .background(Color(0xFF14102E), RoundedCornerShape(10.dp))
                        .border(1.dp, StarBrookColors.gold, RoundedCornerShape(10.dp))
                        .clickable { showReasons = false }
                        .padding(10.dp),
                ) {
                    Text(
                        text = "CADE Shield — ${v.level} AI ($pct%)\n" +
                            v.reasons.joinToString("\n") +
                            "\nChecked on your device only. The photo stays — " +
                            "this label is information, not a removal.",
                        style = StarBrookType.bodySmall,
                        color = Color(0xFFF7F0D8),
                    )
                }
            }
        }
    }
}
