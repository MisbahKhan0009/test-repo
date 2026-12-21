package com.misbahkhan.grab.media

import org.json.JSONArray

object PageScanner {

    /** Runs inside the page and returns a list of raw media entries. */
    val SCRIPT = """
    (function () {
      var out = [];
      function abs(u) { try { return new URL(u, document.baseURI).href; } catch (e) { return null; } }
      var players = 0;
      function add(type, u, thumb, w, h, alt, extra) {
        var a = u && abs(u);
        if (!a || a.indexOf('http') !== 0) return;
        var item = {type: type, url: a, thumb: thumb ? abs(thumb) : null, w: w || 0, h: h || 0, alt: alt || ''};
        for (var k in extra || {}) item[k] = extra[k];
        out.push(item);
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
          var group = ++players;
          add('video', v.currentSrc || v.src, v.poster, v.videoWidth, v.videoHeight, '', {group: group});
          v.querySelectorAll('source[src]').forEach(function (s) {
            var label = s.getAttribute('res') || s.getAttribute('label') || s.getAttribute('data-res') ||
                        s.getAttribute('size') || s.getAttribute('title') || '';
            add('video', s.src, v.poster, 0, 0, '', {group: group, label: label});
          });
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

    /** Returns the address of the page's "next" link, or an empty string. */
    val NEXT = """
    (function () {
      function abs(u) { try { return new URL(u, document.baseURI).href; } catch (e) { return ''; } }
      var rel = document.querySelector('link[rel~="next"][href],a[rel~="next"][href]');
      if (rel) return abs(rel.getAttribute('href'));
      var words = /^(next|next page|older|older posts|more|load more|\u203a|\u00bb|>|>>|\u2192)${'$'}/i;
      var links = document.querySelectorAll('a[href]');
      for (var i = 0; i < links.length; i++) {
        var a = links[i];
        var label = (a.getAttribute('aria-label') || a.title || a.textContent || '').trim();
        if (words.test(label) && a.offsetParent !== null && a.getAttribute('href').charAt(0) !== '#') return abs(a.getAttribute('href'));
      }
      return '';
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

    private class Clip(
        val url: String, val title: String, val thumb: String?, val height: Int,
        val player: Int, val fromPage: Boolean,
    )

    fun parse(json: String?, sniffed: Collection<String>): List<Found> {
        val images = LinkedHashMap<String, Found>()
        val clips = ArrayList<Clip>()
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
                val named = Videos.heightIn(text("label")).takeIf { it > 0 } ?: Videos.heightIn(url)
                val group = o.optInt("group")
                clips.add(
                    Clip(
                        url, text("alt"), thumb, named.takeIf { it > 0 } ?: minOf(width, height),
                        group, group > 0,
                    )
                )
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
            if (full !in images) {
                images[full] = Found(
                    full, Kind.IMAGE, text("alt").ifEmpty { MediaUrls.baseName(best) }, thumb ?: best,
                    if (full != best) best else null, width, height,
                )
            }
        }
        for (url in sniffed) {
            val kind = MediaUrls.kindOf(url)
            // Images seen on the network are mostly interface art, the page scan covers the real ones.
            if (kind == Kind.VIDEO || kind == Kind.STREAM) {
                clips.add(Clip(url, "", null, Videos.heightIn(url), 0, true))
            }
        }
        return videos(clips) + images.values
    }

    /** One entry for each video, however many qualities or copies were seen. */
    private fun videos(clips: List<Clip>): List<Found> {
        val groups = ArrayList<MutableList<Clip>>()
        val byPlayer = HashMap<Int, MutableList<Clip>>()
        val byFamily = HashMap<String, MutableList<Clip>>()
        for (clip in clips) {
            val family = Videos.family(clip.url)
            val group = byFamily[family] ?: (if (clip.player > 0) byPlayer[clip.player] else null)
                ?: ArrayList<Clip>().also { groups.add(it) }
            group.add(clip)
            byFamily[family] = group
            if (clip.player > 0) byPlayer[clip.player] = group
        }
        return groups.map { group ->
            val variants = group.map { Variant(it.url, it.height) }.distinctBy { it.url }
            val main = Videos.pick(variants, 720) { it.height }.url
            val title = group.firstOrNull { it.title.isNotEmpty() }?.title ?: MediaUrls.baseName(main)
            val kind = if (MediaUrls.kindOf(main) == Kind.STREAM) Kind.STREAM else Kind.VIDEO
            Found(
                main, kind, title, group.firstNotNullOfOrNull { it.thumb },
                variants = variants, player = group.any { it.fromPage },
            )
        }
    }

    private fun resolve(base: String, relative: String): String = try {
        java.net.URI(base).resolve(relative).toString()
    } catch (e: Exception) {
        ""
    }
}
