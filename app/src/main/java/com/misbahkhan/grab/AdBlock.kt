package com.misbahkhan.grab

import android.content.Context
import android.net.Uri
import kotlin.concurrent.thread

/** Blocks requests to known ad and tracker hosts and hides the boxes they leave. */
object AdBlock {
    @Volatile private var hosts: Set<String> = emptySet()
    @Volatile var enabled = true
        private set

    val size get() = hosts.size

    fun load(context: Context) {
        val app = context.applicationContext
        enabled = app.getSharedPreferences("browser", Context.MODE_PRIVATE).getBoolean("adblock", true)
        thread(name = "adblock-list") {
            hosts = app.assets.open("adhosts.txt").bufferedReader().useLines { it.toHashSet() }
        }
    }

    fun set(context: Context, on: Boolean) {
        enabled = on
        context.getSharedPreferences("browser", Context.MODE_PRIVATE).edit().putBoolean("adblock", on).apply()
    }

    fun blocks(url: String): Boolean = enabled && matches(Uri.parse(url).host, hosts)

    /** True if the host or one of its parent domains is listed. */
    fun matches(host: String?, list: Set<String>): Boolean {
        var name = host?.lowercase() ?: return false
        while ('.' in name) {
            if (name in list) return true
            name = name.substringAfter('.')
        }
        return false
    }

    /** Run in the page: hides ad boxes and skips video ads on YouTube. */
    val SCRIPT = """
    (function () {
      if (window.__grabAds) return;
      window.__grabAds = true;
      var style = document.createElement('style');
      style.textContent = 'ins.adsbygoogle,[id^="google_ads"],[id^="div-gpt-ad"],[data-ad-slot],.ad-slot,' +
        '.ad-container,.ad-banner,iframe[src*="doubleclick.net"],ytd-ad-slot-renderer,ytm-promoted-sparkles-web-renderer,' +
        'ytm-companion-ad-renderer,ytm-promoted-video-renderer,ytd-banner-promo-renderer{display:none!important}';
      (document.head || document.documentElement).appendChild(style);
      if (/(^|\.)youtube\.com${'$'}/.test(location.hostname)) {
        setInterval(function () {
          var skip = document.querySelector('.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button');
          if (skip) skip.click();
          var video = document.querySelector('.ad-showing video');
          if (video && isFinite(video.duration)) video.currentTime = video.duration;
        }, 300);
      }
    })()
    """.trimIndent()
}
