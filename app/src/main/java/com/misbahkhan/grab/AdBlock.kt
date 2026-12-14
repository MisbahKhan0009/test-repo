package com.misbahkhan.grab

import android.content.Context
import android.net.Uri
import com.misbahkhan.grab.media.Filters
import com.misbahkhan.grab.media.Hosts
import com.misbahkhan.grab.media.MediaUrls
import org.json.JSONArray
import java.io.DataInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Blocks ad and tracker requests, popups and redirects, and hides the boxes ads leave.
 * Hosts come from StevenBlack and HaGeZi, rules and selectors from EasyList.
 */
object AdBlock {
    @Volatile private var hosts = Hosts(LongArray(0))
    @Volatile private var filters = Filters()
    @Volatile var enabled = true
        private set
    private val ready = CountDownLatch(1)

    fun load(context: Context) {
        val app = context.applicationContext
        enabled = app.getSharedPreferences("browser", Context.MODE_PRIVATE).getBoolean("adblock", true)
        thread(name = "adblock-lists") {
            try {
                val bytes = app.assets.open("adhosts.bin").use { it.readBytes() }
                val data = DataInputStream(bytes.inputStream())
                hosts = Hosts(LongArray(bytes.size / 8) { data.readLong() })
                val rules = Filters()
                app.assets.open("filters.txt").bufferedReader().useLines { lines -> lines.forEach(rules::add) }
                filters = rules
            } finally {
                ready.countDown()
            }
        }
    }

    fun set(context: Context, on: Boolean) {
        enabled = on
        context.getSharedPreferences("browser", Context.MODE_PRIVATE).edit().putBoolean("adblock", on).apply()
    }

    private fun host(url: String) = Uri.parse(url).host?.lowercase() ?: ""

    /** For requests made while showing a page. */
    fun blocks(url: String, page: String, type: Filters.Type = Filters.Type.OTHER): Boolean {
        if (!enabled) return false
        // The very first page waits a moment for the lists instead of slipping through.
        ready.await(2, TimeUnit.SECONDS)
        val name = host(url)
        val from = host(page)
        // A site's own files are never stopped by the host list, only by a specific rule.
        val own = from.isNotEmpty() && MediaUrls.baseDomain(name) == MediaUrls.baseDomain(from)
        if (!own && hosts.contains(name)) return !filters.allowed(url, name, from, type)
        return filters.blocks(url, name, from, type)
    }

    /** For a page about to replace the current one. */
    fun blocksPage(url: String, page: String): Boolean {
        if (!enabled) return false
        val name = host(url)
        val from = host(page)
        if (MediaUrls.baseDomain(name) == MediaUrls.baseDomain(from)) return false
        return hosts.contains(name) || filters.isPopup(url, name, from)
    }

    /** Script that hides the ad boxes of the page at [url]. Call from a background thread. */
    fun hideScript(url: String): String {
        ready.await()
        val css = StringBuilder(
            "ytd-ad-slot-renderer,ytm-promoted-sparkles-web-renderer,ytm-companion-ad-renderer," +
                "ytm-promoted-video-renderer,ytd-banner-promo-renderer,ytm-promoted-sparkles-text-search-renderer," +
                "#player-ads,ad-slot-renderer,ins.adsbygoogle{display:none!important}\n"
        )
        // One bad selector spoils its whole group, so groups are kept small.
        filters.selectors(host(url)).chunked(20).forEach {
            css.append(it.joinToString(",")).append("{display:none!important}\n")
        }
        val text = JSONArray().put(css.toString()).toString()
        return "(function(){if(document.getElementById('__grabHide'))return;" +
            "var s=document.createElement('style');s.id='__grabHide';s.textContent=$text[0];" +
            "(document.head||document.documentElement).appendChild(s);})()"
    }

    /**
     * Runs before the page's own scripts. Stops windows opening on other sites and, on YouTube,
     * removes ads from the player data and skips any that still play.
     */
    val EARLY = """
    (function () {
      if (window.__grabEarly) return;
      window.__grabEarly = true;
      var open = window.open;
      window.open = function (url) {
        try {
          if (url && new URL(url, location.href).hostname === location.hostname) return open.apply(window, arguments);
        } catch (e) {}
        return null;
      };
      if (!/(^|\.)youtube(-nocookie)?\.com${'$'}/.test(location.hostname)) return;
      var keys = ['adPlacements', 'adSlots', 'playerAds', 'adBreakHeartbeatParams'];
      function prune(o) {
        if (o && typeof o === 'object') {
          keys.forEach(function (k) { delete o[k]; if (o.playerResponse) delete o.playerResponse[k]; });
        }
        return o;
      }
      var parse = JSON.parse;
      JSON.parse = function () { return prune(parse.apply(this, arguments)); };
      var json = Response.prototype.json;
      Response.prototype.json = function () { return json.apply(this, arguments).then(prune); };
      var first;
      try {
        Object.defineProperty(window, 'ytInitialPlayerResponse', {
          configurable: true,
          get: function () { return first; },
          set: function (v) { first = prune(v); }
        });
      } catch (e) {}
      setInterval(function () {
        var skip = document.querySelector('.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button');
        if (skip) skip.click();
        var video = document.querySelector('.ad-showing video');
        if (video) {
          video.muted = true;
          if (isFinite(video.duration)) video.currentTime = video.duration;
        }
      }, 250);
    })()
    """.trimIndent()
}
