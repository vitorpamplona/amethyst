/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.amethyst.commons.browser

import kotlin.io.encoding.Base64

/**
 * Declared-favicon capture for the in-app browser, the same on every front end whose web view has
 * no rasterised-icon callback for it (Android's WebView skips SVG icons; iOS's WKWebView reports none):
 * after the page settles the host runs [startScript] in the page, polls with [pollScript] on
 * [POLL_DELAYS_MS], and reads the outcome with [outcome].
 *
 * Privacy: every byte is fetched by `fetch()` inside the loaded page's own context, so the request
 * rides the network path the page rides (Tor when the page is on Tor), with `credentials: 'omit'`.
 * The app itself never fetches an icon URL a page named.
 *
 * Trust: the bytes come from a page we do not trust, so they are size-bounded and magic-byte checked
 * ([decode]); anything unrecognised is dropped, and the site simply has no icon.
 */
object BrowserFaviconCapture {
    /** Hard cap on the icon payload. */
    const val MAX_ICON_BYTES = 384 * 1024

    /** The largest edge, in pixels, an icon is stored at once a host scales it. */
    const val ICON_MAX_PX = 96

    /** When the host polls for the in-page fetch to settle; it gives up after the last one. */
    val POLL_DELAYS_MS = longArrayOf(400, 900, 1_800, 3_000, 5_000)

    sealed interface Outcome {
        /** The page has not produced a result for this attempt yet: poll again. */
        data object Pending : Outcome

        /** The page has no icon that loaded. */
        data object None : Outcome

        /** The icon's bytes: a raster image, or SVG text that starts at its `<`. */
        class Icon(
            val bytes: ByteArray,
        ) : Outcome
    }

    /**
     * Picks the best declared icon and fetches it **in page context**, stashing the result on `window`
     * for [pollScript] to collect. Candidates, best first: a raster `rel="icon"`, the SVG `rel="icon"`,
     * an `apple-touch-icon`, then `/favicon.ico` as a last resort. Each is tried in turn until one
     * loads, so a declared-but-404 icon falls through instead of losing to nothing. [seq] scopes the
     * attempt to one navigation.
     */
    fun startScript(seq: String): String =
        """
        (function () {
          try {
            var K = '__amethystFavicon';
            var st = { seq: '$seq', state: 'pending', data: '' };
            window[K] = st;
            var cands = [];
            var links = document.querySelectorAll('link[rel]');
            for (var i = 0; i < links.length; i++) {
              var l = links[i];
              var rel = (l.getAttribute('rel') || '').toLowerCase();
              var type = (l.getAttribute('type') || '').toLowerCase();
              var href = l.href;
              if (!href) continue;
              var isIcon = /(^|\s)(shortcut\s+)?icon(\s|${'$'})/.test(rel);
              var isApple = rel.indexOf('apple-touch-icon') >= 0;
              var isSvg = type.indexOf('svg') >= 0 || /\.svg([?#]|${'$'})/i.test(href);
              if (isIcon && !isSvg) cands.push({ h: href, s: 100 });
              else if (isIcon && isSvg) cands.push({ h: href, s: 80 });
              else if (isApple) cands.push({ h: href, s: 60 });
            }
            if (location.origin && location.origin.indexOf('http') === 0) {
              cands.push({ h: location.origin + '/favicon.ico', s: 10 });
            }
            cands.sort(function (a, b) { return b.s - a.s; });
            if (!cands.length) { st.state = 'none'; return; }
            (function next(i) {
              if (i >= cands.length) { st.state = 'none'; return; }
              fetch(cands[i].h, { credentials: 'omit', redirect: 'follow' })
                .then(function (r) { if (!r.ok) throw 0; return r.blob(); })
                .then(function (blob) {
                  if (!blob || !blob.size || blob.size > $MAX_ICON_BYTES) throw 0;
                  return new Promise(function (res, rej) {
                    var fr = new FileReader();
                    fr.onload = function () { res(String(fr.result)); };
                    fr.onerror = function () { rej(0); };
                    fr.readAsDataURL(blob);
                  });
                })
                .then(function (durl) {
                  var c = durl.indexOf(',');
                  if (c < 0) throw 0;
                  st.data = durl.substring(c + 1);
                  st.state = 'ok';
                })
                .catch(function () { next(i + 1); });
            })(0);
          } catch (e) {
            window['__amethystFavicon'] = { seq: '$seq', state: 'none', data: '' };
          }
        })();
        """.trimIndent()

    /** Returns the stashed result as an object, or null when it is not this attempt's. */
    fun pollScript(seq: String): String =
        """
        (function () {
          var s = window['__amethystFavicon'];
          if (!s || s.seq !== '$seq') return null;
          return { state: s.state, data: s.data || '' };
        })();
        """.trimIndent()

    /** What a poll found: the stashed [state] and its base64 [data] (both null when nothing is stashed). */
    fun outcome(
        state: String?,
        data: String?,
    ): Outcome =
        when (state?.ifBlank { null }) {
            null, "pending" -> Outcome.Pending
            "ok" -> decode(data.orEmpty())?.let { Outcome.Icon(it) } ?: Outcome.None
            else -> Outcome.None
        }

    // Tolerates line breaks and missing padding, as Android's Base64.DEFAULT does.
    private val lenientBase64 = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)

    /**
     * Base64 → validated image bytes. Rejects anything that is not a recognisable image, and trims any
     * leading whitespace/BOM off an SVG so content sniffing (which wants `<` at offset 0 to recognise an
     * SVG) still fires though the icon registry stores every icon under a `.png` name.
     */
    fun decode(base64: String): ByteArray? {
        if (base64.isBlank()) return null
        // 4 base64 chars per 3 bytes; reject before allocating the decoded array.
        if (base64.length > (MAX_ICON_BYTES / 3) * 4 + 4) return null
        val bytes = runCatching { lenientBase64.decode(base64) }.getOrNull() ?: return null
        if (bytes.isEmpty() || bytes.size > MAX_ICON_BYTES) return null
        if (isRaster(bytes)) return bytes
        return trimmedSvg(bytes)
    }

    /** PNG, JPEG, GIF, BMP, ICO/CUR or RIFF (WebP), by their magic bytes. */
    fun isRaster(b: ByteArray): Boolean {
        if (b.size < 4) return false

        fun at(i: Int) = b[i].toInt() and 0xFF
        if (at(0) == 0x89 && at(1) == 0x50 && at(2) == 0x4E && at(3) == 0x47) return true
        if (at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF) return true
        if (at(0) == 0x47 && at(1) == 0x49 && at(2) == 0x46 && at(3) == 0x38) return true
        if (at(0) == 0x42 && at(1) == 0x4D) return true
        if (at(0) == 0x00 && at(1) == 0x00 && (at(2) == 0x01 || at(2) == 0x02) && at(3) == 0x00) return true
        if (at(0) == 0x52 && at(1) == 0x49 && at(2) == 0x46 && at(3) == 0x46) return true
        return false
    }

    /** Non-null only when the payload really is SVG text, re-based so byte 0 is the opening `<`. */
    private fun trimmedSvg(b: ByteArray): ByteArray? {
        var start = 0
        // UTF-8 BOM.
        if (b.size >= 3 && (b[0].toInt() and 0xFF) == 0xEF && (b[1].toInt() and 0xFF) == 0xBB && (b[2].toInt() and 0xFF) == 0xBF) start = 3
        while (start < b.size && b[start].toInt().toChar().isWhitespace()) start++
        if (start >= b.size || b[start].toInt().toChar() != '<') return null
        // Must actually mention an <svg tag, not just be arbitrary XML/HTML (a 404 page, say).
        val head = b.decodeToString(start, minOf(b.size, start + 2048))
        if (!head.contains("<svg", ignoreCase = true)) return null
        return if (start == 0) b else b.copyOfRange(start, b.size)
    }
}
