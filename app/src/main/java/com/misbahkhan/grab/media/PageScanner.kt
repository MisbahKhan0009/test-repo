package com.misbahkhan.grab.media

import org.json.JSONArray

object PageScanner {

    /** Runs inside the page and returns a list of raw media entries. */
    val SCRIPT = """
    (function () {
      var out = [];
      function abs(u) { try { return new URL(u, document.baseURI).href; } catch (e) { return null; } }
      function add(type, u, thumb, w, h, alt) {
        var a = u && abs(u);
        if (!a || a.indexOf('http') !== 0) return;
        out.push({type: type, url: a, thumb: thumb ? abs(thumb) : null, w: w || 0, h: h || 0, alt: alt || ''});
      }
      var imageLink = /\.(jpe?g|png|gif|webp|avif|bmp)(\?|#|$)/i;
      var videoLink = /\.(mp4|webm|mkv|mov|m4v|m3u8|mpd)(\?|#|$)/i;
      function walk(doc) {
        doc.querySelectorAll('img').forEach(function (img) {
          var set = img.getAttribute('srcset') || img.getAttribute('data-srcset') || '';
          if (!set && img.parentElement && img.parentElement.tagName === 'PICTURE') {
            var s = img.parentElement.querySelector('source[srcset]');
            if (s) set = s.getAttribute('srcset');
          }
          var shown = img.currentSrc || img.src;
          var lazy = img.getAttribute('data-src') || img.getAttribute('data-original') ||
                     img.getAttribute('data-lazy-src') || img.getAttribute('data-full');
          var link = img.closest('a[href]');
          var full = link && imageLink.test(link.href) ? link.href : null;
          out.push({type: 'image', url: full ? abs(full) : null, srcset: set, base: doc.baseURI,
                    src: abs(lazy || shown), thumb: abs(shown || lazy),
                    w: full ? 0 : img.naturalWidth, h: full ? 0 : img.naturalHeight, alt: img.alt || ''});
        });
        doc.querySelectorAll('video').forEach(function (v) {
          add('video', v.currentSrc || v.src, v.poster, v.videoWidth, v.videoHeight);
          v.querySelectorAll('source[src]').forEach(function (s) { add('video', s.src, v.poster); });
        });
        doc.querySelectorAll('a[href]').forEach(function (a) {
          if (videoLink.test(a.href)) add('video', a.href, null, 0, 0, a.textContent.trim().slice(0, 80));
          else if (imageLink.test(a.href) && !a.querySelector('img')) add('link-image', a.href, a.href);
        });
        doc.querySelectorAll('[style*="background"]').forEach(function (el) {
          var m = /url\(["']?([^"')]+)/.exec(el.style.backgroundImage || '');
          if (m) add('link-image', m[1], m[1], el.clientWidth, el.clientHeight);
        });
        doc.querySelectorAll('meta[property="og:image"]').forEach(function (m) { add('link-image', m.content, m.content); });
        doc.querySelectorAll('meta[property="og:video"],meta[property="og:video:url"]').forEach(function (m) {
          if (videoLink.test(m.content)) add('video', m.content);
        });
        doc.querySelectorAll('iframe').forEach(function (f) {
          try { if (f.contentDocument) walk(f.contentDocument); } catch (e) {}
        });
      }
      walk(document);
      return out;
    })()
    """.trimIndent()

    /** Scrolls down a screen at a time so lazy loaded items appear. */
    val SCROLL = """
    (function () {
      var n = 0;
      var t = setInterval(function () {
        window.scrollBy(0, window.innerHeight * 0.9);
        if (++n >= 12) clearInterval(t);
      }, 350);
    })()
    """.trimIndent()

    fun parse(json: String?, sniffed: Collection<String>): List<Found> {
        val result = LinkedHashMap<String, Found>()
        fun put(f: Found) {
            if (!result.containsKey(f.url)) result[f.url] = f
        }
        val array = try {
            JSONArray(json ?: "[]")
        } catch (e: Exception) {
            JSONArray()
        }
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            fun text(key: String) = if (o.isNull(key)) "" else o.optString(key)
            val thumb = text("thumb").takeIf { it.startsWith("http") }
            val width = o.optInt("w")
            val height = o.optInt("h")
            if (o.optString("type") == "video") {
                val url = text("url")
                val kind = if (MediaUrls.kindOf(url) == Kind.STREAM) Kind.STREAM else Kind.VIDEO
                put(Found(url, kind, text("alt").ifEmpty { MediaUrls.baseName(url) }, thumb, null, width, height))
                continue
            }
            var best = text("url")
            val linked = best.isNotEmpty()
            if (!linked) {
                best = MediaUrls.largestInSrcset(text("srcset")) ?: ""
                if (best.isNotEmpty() && !best.startsWith("http")) best = resolve(text("base"), best)
                if (best.isEmpty()) best = text("src")
            }
            if (!best.startsWith("http")) continue
            val full = MediaUrls.fullSize(best)
            put(
                Found(
                    full, Kind.IMAGE, text("alt").ifEmpty { MediaUrls.baseName(best) }, thumb ?: best,
                    if (full != best) best else null, width, height,
                )
            )
        }
        for (url in sniffed) {
            val kind = MediaUrls.kindOf(url) ?: continue
            // Images seen on the network are mostly interface art, the page scan covers the real ones.
            if (kind == Kind.IMAGE) continue
            put(Found(url, kind, MediaUrls.baseName(url)))
        }
        return result.values.toList()
    }

    private fun resolve(base: String, relative: String): String = try {
        java.net.URI(base).resolve(relative).toString()
    } catch (e: Exception) {
        ""
    }
}
