package com.misbahkhan.grab

import android.Manifest
import java.net.URL
import java.net.HttpURLConnection
import com.misbahkhan.grab.media.Videos
import com.misbahkhan.grab.media.Filters
import com.misbahkhan.grab.download.Settings
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewCompat
import androidx.webkit.ScriptHandler
import android.webkit.ServiceWorkerController
import android.webkit.ServiceWorkerClient
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.misbahkhan.grab.download.Cookies
import com.misbahkhan.grab.download.Downloads
import com.misbahkhan.grab.media.Found
import com.misbahkhan.grab.media.Kind
import com.misbahkhan.grab.media.MediaUrls
import com.misbahkhan.grab.media.PageScanner
import com.misbahkhan.grab.ui.GrainBackground
import com.misbahkhan.grab.ui.Picker
import com.misbahkhan.grab.ui.StartPage
import com.misbahkhan.grab.ui.Style
import com.misbahkhan.grab.ui.Toggle
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Collections
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private class Tab(val web: WebView) {
        @Volatile var pageUrl = ""
        @Volatile var hideScript = ""
        var early: ScriptHandler? = null

        /** Media addresses requested by the current page. */
        val sniffed: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet<String>())
        val blocked = AtomicInteger()
        @Volatile var home = false
    }

    private val tabs = ArrayList<Tab>()
    private var current = 0
    private var desktop = false
    private var mobileAgent = ""

    private lateinit var root: FrameLayout
    private lateinit var holder: FrameLayout
    private lateinit var address: EditText
    private lateinit var tabsButton: TextView
    private lateinit var downloadsBadge: TextView
    private lateinit var shield: ImageView
    private lateinit var shieldCount: TextView
    private lateinit var loading: View
    private lateinit var start: StartPage

    private var overlay: View? = null
    private var picker: Picker? = null
    private var fullScreen: View? = null

    private val prefs by lazy { getSharedPreferences("browser", MODE_PRIVATE) }
    private val downloadsChanged: () -> Unit = { showDownloadCount() }

    private val tab get() = tabs[current]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        desktop = prefs.getBoolean("desktop", false)
        build()
        blockInServiceWorkers()
        val saved = try { JSONArray(prefs.getString("tabs", "[]")) } catch (e: Exception) { JSONArray() }
        for (i in 0 until saved.length()) newTab(saved.getString(i), show = false)
        if (tabs.isEmpty()) newTab(HOME, show = false)
        show(prefs.getInt("current", 0).coerceIn(0, tabs.size - 1))
        linkFrom(intent)?.let { newTab(it) }
        askPermissions()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        linkFrom(intent)?.let {
            closeOverlay()
            newTab(it)
        }
    }

    private fun linkFrom(intent: Intent?): String? = when (intent?.action) {
        Intent.ACTION_VIEW -> intent.dataString
        Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            ?.let { Regex("https?://\\S+").find(it)?.value }
        else -> null
    }

    private fun build() {
        root = FrameLayout(this)
        val page = Style.column(this)
        page.setBackgroundColor(Color.BLACK)
        val pad = Style.dp(this, 10)

        val top = Style.row(this)
        top.setPadding(pad, pad, pad, Style.dp(this, 8))
        top.addView(Style.iconButton(this, R.drawable.i_house, "Home") { load(HOME) })

        val field = Style.row(this)
        field.background = Style.box(this, Style.surfaceHigh, 24)
        address = EditText(this).apply {
            hint = "Search Google"
            setHintTextColor(Style.dim)
            setTextColor(Style.text)
            textSize = 15f
            typeface = Style.font(context)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            background = null
            highlightColor = 0x66FF7A59
            setPadding(Style.dp(context, 18), 0, Style.dp(context, 4), 0)
            setSelectAllOnFocus(true)
            setOnEditorActionListener { _, action, event ->
                val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
                if (action == EditorInfo.IME_ACTION_GO || enter) {
                    open(text.toString())
                    true
                } else false
            }
        }
        field.addView(address, Style.weighted(height = Style.dp(this, 46)))
        field.addView(Style.iconButton(this, R.drawable.i_rotate_cw, "Reload", size = 46) { tab.web.reload() })
        top.addView(field, Style.weighted())
        Style.gap(field, left = 4, right = 4)

        val guard = FrameLayout(this)
        shield = Style.iconButton(this, R.drawable.i_shield_check, "Ad block") { setAdBlock(!AdBlock.enabled) }
        guard.addView(shield, FrameLayout.LayoutParams(Style.dp(this, 46), Style.dp(this, 46)))
        shieldCount = badge()
        guard.addView(shieldCount, FrameLayout.LayoutParams(-2, Style.dp(this, 17), Gravity.TOP or Gravity.END))
        top.addView(guard)
        page.addView(top)

        val track = FrameLayout(this)
        loading = View(this)
        loading.setBackgroundColor(Style.accent)
        loading.pivotX = 0f
        loading.visibility = View.INVISIBLE
        track.addView(loading, FrameLayout.LayoutParams(-1, -1))
        page.addView(track, Style.fill(Style.dp(this, 2)))

        holder = FrameLayout(this)
        page.addView(holder, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val dock = Style.row(this)
        dock.background = Style.box(this, Style.surface, 34)
        val inner = Style.dp(this, 7)
        dock.setPadding(inner, inner, inner, inner)
        dock.addView(Style.iconButton(this, R.drawable.i_arrow_left, "Back", size = 44) { goBack() })
        dock.addView(Style.iconButton(this, R.drawable.i_arrow_right, "Forward", size = 44) {
            if (tab.web.canGoForward()) tab.web.goForward()
        })
        val grab = Style.pill(this, "Download", R.drawable.i_download, Style.accent, Style.onAccent) { scan() }
        dock.addView(grab, Style.weighted(height = Style.dp(this, 50)))
        Style.gap(grab, left = 4, right = 4)

        tabsButton = Style.label(this, "1", 13f, Style.text, "SemiBold")
        tabsButton.gravity = Gravity.CENTER
        tabsButton.background = Style.box(this, Color.TRANSPARENT, 7).apply {
            setStroke(Style.dp(this@MainActivity, 2), Style.text)
        }
        val tabsTarget = FrameLayout(this)
        tabsTarget.contentDescription = "Tabs"
        tabsTarget.addView(tabsButton, FrameLayout.LayoutParams(Style.dp(this, 23), Style.dp(this, 23), Gravity.CENTER))
        Style.pressable(tabsTarget) { showTabs() }
        dock.addView(tabsTarget, LinearLayout.LayoutParams(Style.dp(this, 42), Style.dp(this, 44)))

        val saved = FrameLayout(this)
        saved.addView(
            Style.iconButton(this, R.drawable.i_folder_down, "Downloads", size = 44) {
                startActivity(Intent(this, DownloadsActivity::class.java))
            },
            FrameLayout.LayoutParams(Style.dp(this, 42), Style.dp(this, 44)),
        )
        downloadsBadge = badge()
        saved.addView(downloadsBadge, FrameLayout.LayoutParams(-2, Style.dp(this, 17), Gravity.TOP or Gravity.END))
        dock.addView(saved)
        dock.addView(Style.iconButton(this, R.drawable.i_ellipsis, "Menu", size = 42) { showMenu() })

        page.addView(dock, Style.fill())
        Style.gap(dock, left = 8, top = 8, right = 8, bottom = 8)

        start = StartPage(
            this,
            onSearch = {
                address.requestFocus()
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                    .showSoftInput(address, InputMethodManager.SHOW_IMPLICIT)
            },
            onOpen = { load(it) },
            onAdBlock = { setAdBlock(it, fromStart = true) },
        )

        root.addView(page)
        setContentView(root)
    }

    private fun badge() = Style.label(this, "", 10f, Style.onAccent, "Bold").apply {
        gravity = Gravity.CENTER
        background = Style.box(context, Style.accent, 9)
        minWidth = Style.dp(context, 17)
        setPadding(Style.dp(context, 4), 0, Style.dp(context, 4), 0)
        visibility = View.GONE
    }

    private fun setAdBlock(on: Boolean, fromStart: Boolean = false) {
        AdBlock.set(this, on)
        tabs.forEach { applyEarlyScript(it) }
        tab.blocked.set(0)
        showShield()
        if (tab.home) {
            if (!fromStart) start.show(bookmarks())
        } else {
            tab.web.reload()
        }
        toast(if (on) "Ad block on" else "Ad block off")
    }

    private fun site(url: String) = MediaUrls.baseDomain(Uri.parse(url).host ?: "")

    private fun typeOf(request: WebResourceRequest): Filters.Type {
        val accept = request.requestHeaders["Accept"] ?: ""
        val path = request.url.path?.lowercase() ?: ""
        return when {
            path.endsWith(".js") -> Filters.Type.SCRIPT
            accept.startsWith("text/html") -> Filters.Type.FRAME
            accept.startsWith("text/css") || path.endsWith(".css") -> Filters.Type.STYLE
            accept.startsWith("image/") || MediaUrls.kindOf(request.url.toString()) == Kind.IMAGE -> Filters.Type.IMAGE
            path.endsWith(".woff") || path.endsWith(".woff2") || path.endsWith(".ttf") -> Filters.Type.FONT
            MediaUrls.kindOf(request.url.toString()) == Kind.VIDEO -> Filters.Type.MEDIA
            else -> Filters.Type.OTHER
        }
    }

    /** Adds or removes the script that has to run before a page's own scripts. */
    private fun applyEarlyScript(tab: Tab) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        tab.early?.remove()
        tab.early = if (AdBlock.enabled) {
            WebViewCompat.addDocumentStartJavaScript(tab.web, AdBlock.EARLY, setOf("*"))
        } else null
    }

    /** Works out the page's hiding rules away from the main thread, then applies them. */
    private fun prepareHiding(tab: Tab, url: String) {
        tab.hideScript = ""
        if (!AdBlock.enabled || !url.startsWith("http")) return
        thread {
            val script = AdBlock.hideScript(url)
            runOnUiThread {
                if (tab.pageUrl == url && tab in tabs) {
                    tab.hideScript = script
                    hide(tab)
                }
            }
        }
    }

    private fun hide(tab: Tab) {
        if (!AdBlock.enabled) return
        // Older WebViews cannot run the early script at the start, so it runs here too.
        tab.web.evaluateJavascript(AdBlock.EARLY, null)
        if (tab.hideScript.isNotEmpty()) tab.web.evaluateJavascript(tab.hideScript, null)
    }

    /** Requests made by service workers skip the page's own filter, so they get one here. */
    private fun blockInServiceWorkers() {
        if (Build.VERSION.SDK_INT < 24) return
        ServiceWorkerController.getInstance().setServiceWorkerClient(object : ServiceWorkerClient() {
            override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? =
                if (AdBlock.blocks(request.url.toString(), request.requestHeaders["Referer"] ?: "")) empty() else null
        })
    }

    private fun empty() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    private fun showShield() {
        shield.setImageResource(if (AdBlock.enabled) R.drawable.i_shield_check else R.drawable.i_shield_off)
        shield.imageTintList = ColorStateList.valueOf(if (AdBlock.enabled) Style.accent else Style.dim)
        val count = if (tabs.isEmpty()) 0 else tab.blocked.get()
        shieldCount.visibility = if (AdBlock.enabled && count > 0 && !tab.home) View.VISIBLE else View.GONE
        shieldCount.text = if (count > 99) "99+" else count.toString()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun newTab(url: String, show: Boolean = true) {
        val web = WebView(this)
        val tab = Tab(web)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            if (mobileAgent.isEmpty()) mobileAgent = userAgentString.replace("; wv", "").replace("Version/4.0 ", "")
            userAgentString = agent()
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        applyEarlyScript(tab)
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                // Only web pages; app links such as intent:// are ignored.
                val scheme = request.url.scheme
                if (scheme != "http" && scheme != "https") return true
                // Ads that take over the whole tab are stopped here.
                if (!request.isForMainFrame || !AdBlock.enabled) return false
                val target = request.url.toString()
                val from = view.url ?: ""
                // A page sending itself to another site without a tap is a forced redirect.
                val forced = Build.VERSION.SDK_INT >= 24 && !request.hasGesture() && !request.isRedirect &&
                    from.startsWith("http") && site(from) != site(target)
                if (AdBlock.blocksPage(target, from) || forced) {
                    toast("Blocked a redirect to ${request.url.host}")
                    return true
                }
                tab.pageUrl = target
                return false
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val address = request.url.toString()
                if (!request.isForMainFrame && AdBlock.blocks(address, tab.pageUrl, typeOf(request))) {
                    tab.blocked.incrementAndGet()
                    view.post { if (isCurrent(tab)) showShield() }
                    return empty()
                }
                val kind = MediaUrls.kindOf(address)
                if (kind == Kind.VIDEO || kind == Kind.STREAM) tab.sniffed.add(address)
                return null
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                tab.sniffed.clear()
                tab.blocked.set(0)
                tab.pageUrl = url
                prepareHiding(tab, url)
                if (isCurrent(tab)) {
                    showShield()
                    showAddress(tab, url)
                }
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                if (isCurrent(tab)) showAddress(tab, url)
            }

            override fun onPageCommitVisible(view: WebView, url: String) {
                hide(tab)
            }

            override fun onPageFinished(view: WebView, url: String) {
                hide(tab)
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, progress: Int) {
                if (!isCurrent(tab)) return
                loading.visibility = if (progress < 100 && !tab.home) View.VISIBLE else View.INVISIBLE
                loading.scaleX = progress / 100f
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                fullScreen = view
                view.setBackgroundColor(Color.BLACK)
                root.addView(view)
            }

            override fun onHideCustomView() {
                fullScreen?.let { root.removeView(it) }
                fullScreen = null
            }
        }
        // A link the page offers as a file goes to the queue.
        web.setDownloadListener { link, userAgent, disposition, mime, _ ->
            if (link.startsWith("http")) {
                val name = URLUtil.guessFileName(link, disposition, mime)
                Downloads.add(listOf(Found(link, Kind.VIDEO, name)), web.url ?: link, userAgent, 0)
                toast("Added to downloads")
            }
        }
        tabs.add(tab)
        if (url == HOME || url == OLD_HOME) tab.home = true else web.loadUrl(url)
        if (show) show(tabs.size - 1) else tabsButton.text = tabs.size.toString()
    }

    private fun agent(): String = if (desktop) {
        val chrome = Regex("Chrome/[\\d.]+").find(mobileAgent)?.value ?: "Chrome/130.0.0.0"
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
    } else mobileAgent

    private fun isCurrent(tab: Tab) = tabs.getOrNull(current) === tab

    private fun showAddress(tab: Tab, url: String) {
        if (tab.home) return
        if (!address.hasFocus()) address.setText(url)
    }

    private fun show(index: Int) {
        current = index
        holder.removeAllViews()
        if (tab.home) {
            start.show(bookmarks())
            holder.addView(start)
        } else {
            holder.addView(tab.web, FrameLayout.LayoutParams(-1, -1))
        }
        loading.visibility = View.INVISIBLE
        address.clearFocus()
        address.setText(if (tab.home) "" else tab.web.url ?: "")
        tabsButton.text = tabs.size.toString()
        showShield()
    }

    /** Opens an address, or the start page, in the current tab. */
    private fun load(url: String) {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(address.windowToken, 0)
        address.clearFocus()
        if (url == HOME) {
            tab.web.stopLoading()
            tab.web.onPause()
            tab.home = true
        } else {
            tab.home = false
            tab.web.onResume()
            tab.web.loadUrl(url)
        }
        show(current)
        if (url != HOME) address.setText(url)
    }

    /** Back through the page history, then to the start page. False when there is nowhere to go. */
    private fun goBack(): Boolean {
        if (tab.home) return false
        if (tab.web.canGoBack()) tab.web.goBack() else load(HOME)
        return true
    }

    private fun closeTab(index: Int) {
        val gone = tabs.removeAt(index)
        holder.removeView(gone.web)
        gone.web.destroy()
        if (tabs.isEmpty()) newTab(HOME, show = false)
        show(if (index < current) current - 1 else current.coerceAtMost(tabs.size - 1))
    }

    private fun open(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        load(
            when {
                text.startsWith("http://") || text.startsWith("https://") -> text
                ' ' !in text && '.' in text -> "https://$text"
                else -> "https://www.google.com/search?q=" + Uri.encode(text)
            }
        )
    }

    // Finding media

    private fun scan() {
        val source = tab
        if (source.home) {
            toast("Open a page first, then press Download")
            return
        }
        val page = source.web.url ?: return
        val userAgent = source.web.settings.userAgentString
        val view = Picker(
            this, page, userAgent, Settings.quality(this),
            onDownload = { chosen, quality ->
                Downloads.add(chosen, page, userAgent, quality)
                closeOverlay()
                toast(if (chosen.size == 1) "1 item added" else "${chosen.size} items added")
            },
            onAll = { pages, quality, videos -> downloadAll(source, view = picker, page, userAgent, pages, quality, videos) },
            onScroll = { scrollAndRescan(source) },
            onClose = { closeOverlay() },
        )
        setOverlay(view)
        picker = view
        collect(source, view)
        probe(page, userAgent, view)
    }

    /** One tap: every video here, plus the ones on the next [pages] pages when asked. */
    private fun downloadAll(
        source: Tab, view: Picker?, page: String, userAgent: String, pages: Int, quality: Int, videos: List<Found>,
    ) {
        fun finish(all: Collection<Found>) {
            Downloads.add(all.toList(), page, userAgent, quality)
            closeOverlay()
            toast(if (all.size == 1) "1 video added" else "${all.size} videos added")
        }
        if (pages == 0 || view == null) return finish(videos)

        val collected = LinkedHashMap<String, Found>()
        videos.forEach { collected[it.url] = it }
        val seen = hashSetOf(page)
        val hidden = WebView(this)
        hidden.settings.javaScriptEnabled = true
        hidden.settings.domStorageEnabled = true
        hidden.settings.mediaPlaybackRequiresUserGesture = true
        hidden.settings.userAgentString = userAgent
        var ticket = 0
        var current = page

        fun done() {
            hidden.stopLoading()
            hidden.destroy()
            if (picker === view) finish(collected.values)
        }

        lateinit var step: (WebView, Int) -> Unit

        fun scanHidden(number: Int, url: String) {
            hidden.evaluateJavascript(PageScanner.SCRIPT) { json ->
                val onPage = PageScanner.parse(json, emptyList()).filter { it.kind != Kind.IMAGE }
                thread {
                    val named = probeSync(url, userAgent)
                    runOnUiThread {
                        val all = if (named.isNotEmpty()) named + onPage.filter { !it.player } else onPage
                        all.forEach { if (it.url !in collected) collected[it.url] = it }
                        step(hidden, number)
                    }
                }
            }
        }

        step = { from, number ->
            if (picker !== view) {
                hidden.destroy()
            } else {
                from.evaluateJavascript(PageScanner.NEXT) { raw ->
                    val next = raw?.trim('"')?.replace("\\/", "/") ?: ""
                    if (number > pages || !next.startsWith("http") || !seen.add(next)) {
                        done()
                    } else {
                        view.note = "Collecting page ${number + 1} of ${pages + 1}, ${collected.size} videos so far..."
                        current = next
                        val mine = ++ticket
                        hidden.loadUrl(next)
                        // A page that never finishes loading is used as it is after a while.
                        hidden.postDelayed({
                            if (mine == ticket) {
                                ticket++
                                scanHidden(seen.size, next)
                            }
                        }, 25_000)
                    }
                }
            }
        }
        hidden.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (!request.isForMainFrame && AdBlock.blocks(request.url.toString(), current)) empty() else null

            override fun onPageFinished(view: WebView, url: String) {
                val mine = ticket
                // Pages fill in after loading, so give them a moment.
                view.postDelayed({
                    if (mine == ticket) {
                        ticket++
                        val at = current
                        scanHidden(seen.size, at)
                    }
                }, 2500)
            }
        }
        view.note = "Collecting page 1 of ${pages + 1}..."
        step(source.web, 1)
    }

    private fun collect(source: Tab, view: Picker) {
        source.web.evaluateJavascript(PageScanner.SCRIPT) { json ->
            val sniffed = synchronized(source.sniffed) { source.sniffed.toList() }
            val found = PageScanner.parse(json, sniffed)
                .filterNot { AdBlock.enabled && AdBlock.blocks(it.url, source.pageUrl) }
            view.add(found)
            checkPlaylists(found, source.web.settings.userAgentString, source.pageUrl, view)
        }
    }

    /** A master playlist and its qualities are one video, so only the master stays listed. */
    private fun checkPlaylists(found: List<Found>, userAgent: String, page: String, view: Picker) {
        val streams = found.filter { it.kind == Kind.STREAM && ".m3u8" in it.url }.take(20)
        if (streams.isEmpty()) return
        thread {
            val parts = streams.flatMap { stream ->
                try {
                    val connection = URL(stream.url).openConnection() as HttpURLConnection
                    connection.connectTimeout = 8_000
                    connection.readTimeout = 8_000
                    connection.setRequestProperty("User-Agent", userAgent)
                    connection.setRequestProperty("Referer", page)
                    CookieManager.getInstance().getCookie(stream.url)?.let { connection.setRequestProperty("Cookie", it) }
                    val text = connection.inputStream.bufferedReader().use { it.readText() }
                    Videos.playlistParts(stream.url, text)
                } catch (e: Exception) {
                    emptyList()
                }
            }
            if (parts.isNotEmpty()) runOnUiThread { view.cover(parts) }
        }
    }

    private fun scrollAndRescan(source: Tab) {
        val view = picker ?: return
        view.note = "Scrolling the page..."
        source.web.evaluateJavascript(PageScanner.SCROLL, null)
        source.web.postDelayed({
            if (picker === view) {
                collect(source, view)
                view.note = ""
            }
        }, 5500)
    }

    /** Asks yt-dlp what the page itself holds: one video, a playlist or nothing. */
    private fun probe(page: String, userAgent: String, view: Picker) {
        view.note = "Checking the page with yt-dlp..."
        thread {
            val found = probeSync(page, userAgent)
            runOnUiThread {
                view.add(found, first = true)
                view.note = if (found.isEmpty()) "yt-dlp found no video at this address" else ""
            }
        }
    }

    /** Waits for yt-dlp's answer, so call it away from the main thread. */
    private fun probeSync(page: String, userAgent: String): List<Found> {
        val cookies = File(cacheDir, "probe-cookies-${Thread.currentThread().id}.txt")
        val hasCookies = Cookies.writeFile(cookies, listOf(page))
        return try {
            App.awaitEngine()
            val request = YoutubeDLRequest(page)
                .addOption("--dump-single-json")
                .addOption("--flat-playlist")
                .addOption("--playlist-end", 200)
                .addOption("--user-agent", userAgent)
            if (hasCookies) request.addOption("--cookies", cookies.absolutePath)
            read(JSONObject(YoutubeDL.getInstance().execute(request, null, null).out), page)
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun read(info: JSONObject, page: String): List<Found> {
        fun text(o: JSONObject, key: String) = if (o.isNull(key)) "" else o.optString(key)
        fun thumb(o: JSONObject): String? {
            val list = o.optJSONArray("thumbnails")
            return text(o, "thumbnail").ifEmpty {
                list?.optJSONObject(list.length() - 1)?.let { text(it, "url") } ?: ""
            }.ifEmpty { null }
        }
        val entries = info.optJSONArray("entries")
        if (entries == null) {
            val title = text(info, "title").ifEmpty { page }
            return listOf(Found(page, Kind.PAGE, title, thumb(info)))
        }
        return (0 until entries.length()).mapNotNull { i ->
            val entry = entries.optJSONObject(i) ?: return@mapNotNull null
            val url = text(entry, "webpage_url").ifEmpty { text(entry, "url") }
            if (!url.startsWith("http")) null
            else Found(url, Kind.PAGE, text(entry, "title").ifEmpty { MediaUrls.baseName(url) }, thumb(entry))
        }
    }

    // Overlays

    private fun setOverlay(view: View) {
        closeOverlay()
        overlay = view
        root.addView(view)
    }

    private fun closeOverlay() {
        overlay?.let { root.removeView(it) }
        overlay = null
        picker = null
    }

    private fun sheet(title: String, rows: List<View>, animate: Boolean = true) {
        val shade = FrameLayout(this)
        shade.setBackgroundColor(Color.argb(180, 0, 0, 0))
        shade.setOnClickListener { closeOverlay() }
        val panel = Style.column(this)
        panel.background = Style.box(this, Style.surface, 30)
        panel.isClickable = true
        val pad = Style.dp(this, 18)
        panel.setPadding(pad, pad, pad, pad)
        panel.addView(Style.label(this, title, 24f, Style.text, "Bold"))
        val list = Style.column(this)
        rows.forEach {
            list.addView(it, Style.fill())
            Style.gap(it, top = 6)
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
        }
        panel.addView(scroll, Style.fill())
        Style.gap(scroll, top = 10)
        val margin = Style.dp(this, 8)
        shade.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            setMargins(margin, margin * 6, margin, margin)
        })
        setOverlay(shade)
        if (!animate) return
        panel.translationY = Style.dp(this, 80).toFloat()
        panel.animate().translationY(0f).setDuration(220).setInterpolator(DecelerateInterpolator(2f)).start()
    }

    private fun line(icon: Int, title: String, onClick: () -> Unit): LinearLayout {
        val row = Style.row(this)
        row.minimumHeight = Style.dp(this, 54)
        row.contentDescription = title
        row.addView(Style.icon(this, icon, Style.accent))
        val name = Style.label(this, title, 16f)
        name.isSingleLine = true
        row.addView(name, Style.weighted())
        Style.gap(name, left = 16)
        Style.pressable(row, onClick)
        return row
    }

    private fun entry(icon: Int, title: String, onRemove: () -> Unit, onOpen: () -> Unit): View {
        val row = line(icon, title, onOpen)
        row.addView(Style.iconButton(this, R.drawable.i_x, "Remove", size = 42) { onRemove() })
        return row
    }

    private fun showTabs() {
        val rows = tabs.mapIndexed { i, t ->
            val title = if (t.home) "Start page" else t.web.title?.takeIf { it.isNotBlank() } ?: t.web.url ?: "New tab"
            val row = entry(R.drawable.i_layers, title, onRemove = { closeTab(i); showTabs() }) {
                show(i)
                closeOverlay()
            }
            if (i == current) row.background = Style.box(this, Style.surfaceHigh, 18)
            row.setPadding(Style.dp(this, 12), 0, 0, 0)
            row
        }
        val new = Style.pill(this, "New tab", R.drawable.i_plus, Style.accent, Style.onAccent) {
            closeOverlay()
            newTab(HOME)
        }
        sheet("Tabs", rows + new)
    }

    private fun bookmarks(): MutableList<Pair<String, String>> {
        val array = try { JSONArray(prefs.getString("bookmarks", "[]")) } catch (e: Exception) { JSONArray() }
        return MutableList(array.length()) { array.getJSONObject(it).run { getString("title") to getString("url") } }
    }

    private fun saveBookmarks(list: List<Pair<String, String>>) {
        val array = JSONArray()
        list.forEach { array.put(JSONObject().put("title", it.first).put("url", it.second)) }
        prefs.edit().putString("bookmarks", array.toString()).apply()
    }

    private fun showBookmarks() {
        val list = bookmarks()
        val rows = list.mapIndexed { i, mark ->
            entry(R.drawable.i_bookmark, mark.first, onRemove = {
                list.removeAt(i)
                saveBookmarks(list)
                if (tab.home) start.show(list)
                showBookmarks()
            }) {
                closeOverlay()
                load(mark.second)
            }
        }
        sheet("Bookmarks", rows.ifEmpty { listOf(Style.label(this, "No bookmarks yet", 15f, Style.dim)) })
    }

    private fun showMenu() {
        fun item(icon: Int, title: String, action: () -> Unit) = line(icon, title) {
            closeOverlay()
            action()
        }
        val toggle = Toggle(this, AdBlock.enabled)
        val ads = line(if (AdBlock.enabled) R.drawable.i_shield_check else R.drawable.i_shield_off, "Block ads") {
            closeOverlay()
            setAdBlock(!AdBlock.enabled)
        }
        ads.addView(toggle)
        sheet("Menu", listOf(
            ads,
            item(R.drawable.i_star, "Bookmark this page") {
                val url = tab.web.url
                if (tab.home || url == null) {
                    toast("Open a page first")
                } else {
                    saveBookmarks(bookmarks().filter { it.second != url } + ((tab.web.title ?: url) to url))
                    toast("Bookmarked")
                }
            },
            item(R.drawable.i_bookmark, "Bookmarks") { showBookmarks() },
            item(
                if (desktop) R.drawable.i_smartphone else R.drawable.i_monitor,
                if (desktop) "Mobile site" else "Desktop site",
            ) {
                desktop = !desktop
                prefs.edit().putBoolean("desktop", desktop).apply()
                tabs.forEach { it.web.settings.userAgentString = agent() }
                if (!tab.home) tab.web.reload()
            },
            item(R.drawable.i_settings, "Settings") { showSettings() },
            item(R.drawable.i_refresh_cw, "Update yt-dlp") { updateEngine() },
            item(R.drawable.i_log_out, "Sign out of all sites") {
                CookieManager.getInstance().removeAllCookies(null)
                toast("Cookies cleared")
            },
        ))
    }

    private fun stepper(title: String, value: Int, onChange: (Int) -> Unit): View {
        val row = Style.row(this)
        row.minimumHeight = Style.dp(this, 58)
        row.addView(Style.label(this, title, 16f), Style.weighted())
        row.addView(Style.iconButton(this, R.drawable.i_minus, "Less: $title", Style.surfaceHigh, size = 42) {
            onChange(value - 1)
        })
        val number = Style.label(this, value.toString(), 18f, Style.text, "SemiBold")
        number.gravity = Gravity.CENTER
        row.addView(number, LinearLayout.LayoutParams(Style.dp(this, 44), -2))
        row.addView(Style.iconButton(this, R.drawable.i_plus, "More: $title", Style.surfaceHigh, size = 42) {
            onChange(value + 1)
        })
        return row
    }

    private fun showSettings() {
        val atOnce = stepper("Downloads at once", Settings.atOnce(this)) {
            Settings.setAtOnce(this, it)
            showSettings()
        }
        val parts = stepper("Parts per file", Settings.parts(this)) {
            Settings.setParts(this, it)
            showSettings()
        }
        val heading = Style.label(this, "Video quality", 16f)
        val chips = Style.row(this)
        Videos.qualities.forEach { q ->
            val on = Settings.quality(this) == q
            val chip = Style.pill(
                this, Videos.name(q), fill = if (on) Style.accent else Style.surfaceHigh,
                tint = if (on) Style.onAccent else Style.text,
            ) {
                Settings.setQuality(this, q)
                showSettings()
            }
            chip.setPadding(0, 0, 0, 0)
            chips.addView(chip, Style.weighted())
            Style.gap(chip, right = 6)
        }
        sheet("Settings", listOf(atOnce, parts, heading, chips), animate = overlay == null)
    }

    private fun updateEngine() {
        toast("Updating yt-dlp...")
        thread {
            val message = try {
                App.awaitEngine()
                val result = YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.STABLE)
                if (result == YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE) "yt-dlp is already up to date"
                else "yt-dlp updated"
            } catch (e: Exception) {
                "Update failed: ${e.message}"
            }
            runOnUiThread { toast(message) }
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun showDownloadCount() {
        val count = Downloads.activeCount
        downloadsBadge.visibility = if (count == 0) View.GONE else View.VISIBLE
        downloadsBadge.text = count.toString()
    }

    private fun askPermissions() {
        val wanted = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT <= 29) wanted.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onResume() {
        super.onResume()
        Downloads.observe(downloadsChanged)
        showDownloadCount()
    }

    override fun onPause() {
        Downloads.forget(downloadsChanged)
        val urls = JSONArray()
        tabs.forEach { urls.put(if (it.home) HOME else it.web.url ?: HOME) }
        prefs.edit().putString("tabs", urls.toString()).putInt("current", current).apply()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onDestroy() {
        holder.removeAllViews()
        tabs.forEach { it.web.destroy() }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            fullScreen != null -> tab.web.webChromeClient?.onHideCustomView()
            overlay != null -> closeOverlay()
            goBack() -> Unit
            tabs.size > 1 -> closeTab(current)
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private companion object {
        const val HOME = "grab:home"
        /** Start address of version 0.1, saved in the tab list. */
        const val OLD_HOME = "https://duckduckgo.com/"
    }
}
