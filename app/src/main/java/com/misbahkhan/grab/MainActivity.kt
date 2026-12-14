package com.misbahkhan.grab

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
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
import com.misbahkhan.grab.ui.Style
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Collections
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private class Tab(val web: WebView) {
        /** Media addresses requested by the current page. */
        val sniffed: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet<String>())
    }

    private val tabs = ArrayList<Tab>()
    private var current = 0
    private var desktop = false
    private var mobileAgent = ""

    private lateinit var root: FrameLayout
    private lateinit var holder: FrameLayout
    private lateinit var address: EditText
    private lateinit var tabsButton: android.widget.TextView
    private lateinit var downloadsButton: android.widget.TextView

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
        page.background = GrainBackground()

        val top = Style.row(this)
        val pad = Style.dp(this, 8)
        top.setPadding(pad, pad, pad, pad)
        address = EditText(this).apply {
            hint = "Search or type an address"
            setHintTextColor(Style.dim)
            setTextColor(Style.text)
            textSize = 15f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            background = Style.box(context, Style.surface)
            setPadding(Style.dp(context, 14), 0, Style.dp(context, 14), 0)
            minHeight = Style.dp(context, 44)
            setSelectAllOnFocus(true)
            setOnEditorActionListener { _, action, event ->
                val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
                if (action == EditorInfo.IME_ACTION_GO || enter) {
                    open(text.toString())
                    true
                } else false
            }
        }
        top.addView(address, Style.weighted())
        val reload = Style.button(this, "↻") { tab.web.reload() }
        top.addView(reload)
        Style.gap(reload, left = 6)
        page.addView(top)

        holder = FrameLayout(this)
        page.addView(holder, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = Style.row(this)
        bar.setPadding(pad, pad, pad, pad)
        val back = Style.button(this, "‹") { if (tab.web.canGoBack()) tab.web.goBack() }
        val forward = Style.button(this, "›") { if (tab.web.canGoForward()) tab.web.goForward() }
        tabsButton = Style.button(this, "1") { showTabs() }
        val grab = Style.button(this, "Download", filled = true) { scan() }
        downloadsButton = Style.button(this, "↓") {
            startActivity(Intent(this, DownloadsActivity::class.java))
        }
        val menu = Style.button(this, "⋯") { showMenu() }
        listOf(back, forward, tabsButton).forEach {
            bar.addView(it)
            Style.gap(it, right = 6)
        }
        bar.addView(grab, Style.weighted())
        listOf(downloadsButton, menu).forEach {
            bar.addView(it)
            Style.gap(it, left = 6)
        }
        page.addView(bar)

        root.addView(page)
        setContentView(root)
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
            if (mobileAgent.isEmpty()) mobileAgent = userAgentString.replace("; wv", "")
            userAgentString = agent()
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                // Only web pages; app links such as intent:// are ignored.
                val scheme = request.url.scheme
                return scheme != "http" && scheme != "https"
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val address = request.url.toString()
                val kind = MediaUrls.kindOf(address)
                if (kind == Kind.VIDEO || kind == Kind.STREAM) tab.sniffed.add(address)
                return null
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                tab.sniffed.clear()
                if (isCurrent(tab) && !address.hasFocus()) address.setText(url)
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                if (isCurrent(tab) && !address.hasFocus()) address.setText(url)
            }
        }
        web.webChromeClient = object : WebChromeClient() {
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
                Downloads.add(listOf(Found(link, Kind.VIDEO, name)), web.url ?: link, userAgent)
                toast("Added to downloads")
            }
        }
        tabs.add(tab)
        web.loadUrl(url)
        if (show) show(tabs.size - 1) else tabsButton.text = tabs.size.toString()
    }

    private fun agent(): String = if (desktop) {
        val chrome = Regex("Chrome/[\\d.]+").find(mobileAgent)?.value ?: "Chrome/130.0.0.0"
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
    } else mobileAgent

    private fun isCurrent(tab: Tab) = tabs.getOrNull(current) === tab

    private fun show(index: Int) {
        current = index
        holder.removeAllViews()
        holder.addView(tab.web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        address.clearFocus()
        address.setText(tab.web.url ?: "")
        tabsButton.text = tabs.size.toString()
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
        val url = when {
            text.startsWith("http://") || text.startsWith("https://") -> text
            ' ' !in text && '.' in text -> "https://$text"
            else -> "https://duckduckgo.com/?q=" + Uri.encode(text)
        }
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(address.windowToken, 0)
        address.clearFocus()
        tab.web.loadUrl(url)
    }

    // Finding media

    private fun scan() {
        val source = tab
        val page = source.web.url ?: return
        val userAgent = source.web.settings.userAgentString
        val view = Picker(
            this, page, userAgent,
            onDownload = {
                Downloads.add(it, page, userAgent)
                closeOverlay()
                toast(if (it.size == 1) "1 item added" else "${it.size} items added")
            },
            onScroll = { scrollAndRescan(source) },
            onClose = { closeOverlay() },
        )
        setOverlay(view)
        picker = view
        collect(source, view)
        probe(page, userAgent, view)
    }

    private fun collect(source: Tab, view: Picker) {
        source.web.evaluateJavascript(PageScanner.SCRIPT) { json ->
            val sniffed = synchronized(source.sniffed) { source.sniffed.toList() }
            view.add(PageScanner.parse(json, sniffed))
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
        val cookies = File(cacheDir, "probe-cookies.txt")
        val hasCookies = Cookies.writeFile(cookies, listOf(page))
        thread {
            val found = try {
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
            runOnUiThread {
                view.add(found, first = true)
                view.note = if (found.isEmpty()) "yt-dlp found no video at this address" else ""
            }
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
            return listOf(Found(page, Kind.PAGE, text(info, "title").ifEmpty { page }, thumb(info)))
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

    private fun sheet(title: String, rows: List<View>) {
        val shade = FrameLayout(this)
        shade.setBackgroundColor(Color.argb(170, 0, 0, 0))
        shade.setOnClickListener { closeOverlay() }
        val panel = Style.column(this)
        panel.background = Style.box(this, Style.surface, 20)
        panel.isClickable = true
        val pad = Style.dp(this, 14)
        panel.setPadding(pad, pad, pad, pad)
        panel.addView(Style.label(this, title, 18f))
        val list = Style.column(this)
        rows.forEach {
            list.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            Style.gap(it, top = 8)
        }
        panel.addView(ScrollView(this).apply { addView(list) })
        shade.addView(panel, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
        ))
        setOverlay(shade)
    }

    private fun entry(title: String, onRemove: () -> Unit, onOpen: () -> Unit): View {
        val row = Style.row(this)
        val name = Style.button(this, title) { onOpen() }
        name.gravity = Gravity.CENTER_VERTICAL
        row.addView(name, Style.weighted())
        val remove = Style.button(this, "✕") { onRemove() }
        row.addView(remove)
        Style.gap(remove, left = 6)
        return row
    }

    private fun showTabs() {
        val rows = tabs.mapIndexed { i, t ->
            val title = t.web.title?.takeIf { it.isNotBlank() } ?: t.web.url ?: "New tab"
            entry((if (i == current) "• " else "") + title, onRemove = { closeTab(i); showTabs() }) {
                show(i)
                closeOverlay()
            }
        }
        sheet("Tabs", rows + Style.button(this, "New tab", filled = true) {
            closeOverlay()
            newTab(HOME)
        })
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
            entry(mark.first, onRemove = {
                list.removeAt(i)
                saveBookmarks(list)
                showBookmarks()
            }) {
                closeOverlay()
                tab.web.loadUrl(mark.second)
            }
        }
        sheet("Bookmarks", rows.ifEmpty { listOf(Style.label(this, "No bookmarks yet", 14f, Style.dim)) })
    }

    private fun showMenu() {
        fun item(title: String, action: () -> Unit) = Style.button(this, title) {
            closeOverlay()
            action()
        }
        sheet("Menu", listOf(
            item("Bookmark this page") {
                val url = tab.web.url ?: return@item
                saveBookmarks(bookmarks().filter { it.second != url } + ((tab.web.title ?: url) to url))
                toast("Bookmarked")
            },
            item("Bookmarks") { showBookmarks() },
            item(if (desktop) "Mobile site" else "Desktop site") {
                desktop = !desktop
                prefs.edit().putBoolean("desktop", desktop).apply()
                tabs.forEach { it.web.settings.userAgentString = agent() }
                tab.web.reload()
            },
            item("Update yt-dlp") { updateEngine() },
            item("Sign out of all sites") {
                CookieManager.getInstance().removeAllCookies(null)
                toast("Cookies cleared")
            },
        ))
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
        downloadsButton.text = if (count == 0) "↓" else "↓ $count"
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
        tabs.forEach { urls.put(it.web.url ?: HOME) }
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
            tab.web.canGoBack() -> tab.web.goBack()
            tabs.size > 1 -> closeTab(current)
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private companion object {
        const val HOME = "https://duckduckgo.com/"
    }
}
