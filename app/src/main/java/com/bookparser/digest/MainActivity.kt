package com.bookparser.digest

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.bookparser.digest.web.AuthManager
import com.google.android.material.floatingactionbutton.FloatingActionButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "DigestApp"
        private const val PREFS_NAME = "4pda_auth_prefs"
        private const val KEY_COOKIES = "saved_cookies"
        private const val KEY_USERNAME = "saved_username"
        private const val KEY_USERNAME_MEMBER_ID = "saved_username_member_id"
        private const val URL_DIGEST_ASSET = "file:///android_asset/4pda_digest_mobile.html"
        private const val URL_FORUM_BASE = "https://4pda.to/forum/index.php"
        private const val USER_AGENT_DESKTOP =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }

    private lateinit var webViewParser: WebView
    private lateinit var forumContainer: LinearLayout
    private lateinit var webViewForum: WebView
    private lateinit var btnForumBackToDigest: Button
    private lateinit var tvForumUrl: TextView

    private lateinit var logPanel: LinearLayout
    private lateinit var logTextView: TextView
    private lateinit var logScrollView: ScrollView
    private lateinit var fabLogToggle: FloatingActionButton

    private lateinit var authManager: AuthManager
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var isWaitingForLogin = false
    private var pendingSaveFile: Pair<String, String>? = null

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback ?: return@registerForActivityResult
        filePathCallback = null
        if (result.resultCode == RESULT_OK) {
            val data = result.data
            val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, data)
                ?: data?.data?.let { arrayOf(it) }
            callback.onReceiveValue(uris)
        } else {
            callback.onReceiveValue(null)
        }
    }

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingSaveFile
        pendingSaveFile = null
        if (pending == null) return@registerForActivityResult
        if (granted) {
            performSaveTxtFile(pending.first, pending.second)
        } else {
            AppLogger.w(TAG, "Нет разрешения WRITE_EXTERNAL_STORAGE для сохранения файла")
            notifyFileSaved(false, "Нет разрешения на запись в папку Загрузки")
        }
    }

    private val logListener: (String) -> Unit = { _ ->
        runOnUiThread {
            if (!isDestroyed && ::logTextView.isInitialized && logPanel.visibility == View.VISIBLE) {
                logTextView.text = AppLogger.getAll()
                logScrollView.post { logScrollView.fullScroll(View.FOCUS_DOWN) }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        authManager = AuthManager()

        webViewParser = findViewById(R.id.webViewParser)
        forumContainer = findViewById(R.id.forumContainer)
        webViewForum = findViewById(R.id.webViewForum)
        btnForumBackToDigest = findViewById(R.id.btnForumBackToDigest)
        tvForumUrl = findViewById(R.id.tvForumUrl)

        logPanel = findViewById(R.id.logPanel)
        logTextView = findViewById(R.id.logTextView)
        logScrollView = findViewById(R.id.logScrollView)
        fabLogToggle = findViewById(R.id.fabLogToggle)

        setupLogPanel()
        setupForumWebView()
        setupParserWebView()
        setupBackNavigation()

        AppLogger.addListener(logListener)
        AppLogger.i(TAG, "Приложение запущено (4PDA Digest v6.4.1)")
    }

    override fun onDestroy() {
        AppLogger.removeListener(logListener)
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        if (::webViewParser.isInitialized) {
            webViewParser.stopLoading()
            webViewParser.removeJavascriptInterface("AndroidBridge")
            webViewParser.destroy()
        }
        if (::webViewForum.isInitialized) {
            webViewForum.stopLoading()
            webViewForum.destroy()
        }
        super.onDestroy()
    }

    private fun setupLogPanel() {
        btnForumBackToDigest.setOnClickListener {
            showParserWebView()
            syncAuthToWebView()
        }

        fabLogToggle.setOnClickListener {
            if (logPanel.visibility == View.VISIBLE) {
                logPanel.visibility = View.GONE
            } else {
                logTextView.text = AppLogger.getAll()
                logPanel.visibility = View.VISIBLE
                logScrollView.post { logScrollView.fullScroll(View.FOCUS_DOWN) }
            }
        }

        findViewById<Button>(R.id.btnCopyLog).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("AppLogs", AppLogger.getAll()))
            Toast.makeText(this, "Логи скопированы", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnClearLog).setOnClickListener {
            AppLogger.clear()
            logTextView.text = ""
        }

        findViewById<Button>(R.id.btnCloseLog).setOnClickListener {
            logPanel.visibility = View.GONE
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupParserWebView() {
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webViewParser, true)

        webViewParser.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            useWideViewPort = true
            loadWithOverviewMode = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }

        webViewParser.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                checkExistingAuth()
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase() ?: return false
                if (scheme == "http" || scheme == "https") {
                    val host = uri.host?.lowercase() ?: ""
                    if (host == "4pda.to" || host.endsWith(".4pda.to")) {
                        showForumWebView()
                        webViewForum.loadUrl(uri.toString())
                    } else {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, uri))
                        } catch (e: Exception) {
                            AppLogger.w(TAG, "Не удалось открыть внешнюю ссылку: $uri (${e.message})")
                            Toast.makeText(this@MainActivity, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show()
                        }
                    }
                    return true
                }
                return false
            }
        }

        webViewParser.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                return try {
                    val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "text/plain"
                    }
                    fileChooserLauncher.launch(intent)
                    true
                } catch (e: Exception) {
                    this@MainActivity.filePathCallback = null
                    false
                }
            }
        }

        webViewParser.addJavascriptInterface(ParserJsInterface(), "AndroidBridge")
        webViewParser.loadUrl(URL_DIGEST_ASSET)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupForumWebView() {
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webViewForum, true)

        webViewForum.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            userAgentString = USER_AGENT_DESKTOP
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            builtInZoomControls = true
            displayZoomControls = false
        }

        webViewForum.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                url ?: return
                tvForumUrl.text = url

                val cookies = CookieManager.getInstance().getCookie(url)
                    ?: CookieManager.getInstance().getCookie("https://4pda.to")
                    ?: ""

                if (authManager.hasValidSession(cookies)) {
                    saveCookies(cookies)
                    CookieManager.getInstance().flush()

                    val memberId = authManager.memberId(cookies)
                    webViewForum.evaluateJavascript(
                        // Ник берём только у ссылки на СВОЙ профиль (showuser=<member_id>
                        // из кук сессии) или из шапки залогиненного пользователя.
                        // Первая попавшаяся ссылка showuser на странице — это автор
                        // темы/последнего поста, а не текущий пользователь.
                        """
                        (function() {
                            var memberId = ${jsQuote(memberId ?: "")};
                            function clean(t) {
                                t = (t || '').trim();
                                return (t && t.length < 40 && !/профиль|выход|войти|регистрац/i.test(t)) ? t : '';
                            }
                            if (memberId) {
                                var links = document.querySelectorAll('a[href*="showuser="]');
                                for (var i = 0; i < links.length; i++) {
                                    var href = links[i].getAttribute('href') || '';
                                    var m = href.match(/showuser=(\d+)/);
                                    if (m && m[1] === memberId) {
                                        var own = clean(links[i].innerText || links[i].textContent);
                                        if (own) return own;
                                    }
                                }
                            }
                            var el = document.querySelector('#header-member-link, #user-menu .name, [data-member-name]');
                            if (el) {
                                return clean((el.getAttribute && el.getAttribute('data-member-name')) || el.innerText || el.textContent);
                            }
                            return '';
                        })();
                        """.trimIndent()
                    ) { result ->
                        val extracted = decodeJsString(result)?.takeIf {
                            it.isNotBlank() && it != "null"
                        }
                        if (extracted != null && memberId != null) {
                            saveUsername(extracted, memberId)
                        }
                        // Не определили ник надёжно — пустая строка, а не чужое имя.
                        val finalUsername = extracted ?: getSavedUsername() ?: ""
                        AppLogger.i(TAG, "Авторизация 4PDA подтверждена" + if (finalUsername.isBlank()) " (имя не определено)" else ": $finalUsername")
                        parserCallback("window.onAuthStateChanged(true, ${jsQuote(finalUsername)})")

                        if (isWaitingForLogin && !url.contains("act=auth") && !url.contains("act=login")) {
                            isWaitingForLogin = false
                            Toast.makeText(
                                this@MainActivity,
                                if (finalUsername.isBlank()) "Вход выполнен" else "Вход выполнен: $finalUsername",
                                Toast.LENGTH_SHORT
                            ).show()
                            showParserWebView()
                        }
                    }
                }
            }
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    logPanel.visibility == View.VISIBLE -> {
                        logPanel.visibility = View.GONE
                    }
                    forumContainer.visibility == View.VISIBLE && webViewForum.canGoBack() -> {
                        webViewForum.goBack()
                    }
                    forumContainer.visibility == View.VISIBLE -> {
                        showParserWebView()
                        syncAuthToWebView()
                    }
                    webViewParser.canGoBack() -> {
                        webViewParser.goBack()
                    }
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    private fun checkExistingAuth() {
        val savedCookies = getSavedCookies()
        if (!savedCookies.isNullOrBlank()) {
            restoreCookies(savedCookies)
        }
        syncAuthToWebView()
    }

    private fun syncAuthToWebView() {
        val loggedIn = authManager.isLoggedIn()
        val username = if (loggedIn) (getSavedUsername() ?: "") else ""
        parserCallback("window.onAuthStateChanged($loggedIn, ${jsQuote(username)})")
    }

    private fun saveCookies(cookies: String) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putString(KEY_COOKIES, cookies)
            .apply()
    }

    private fun getSavedCookies(): String? {
        return getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(KEY_COOKIES, null)
    }

    private fun restoreCookies(cookies: String) {
        val cm = CookieManager.getInstance()
        cookies.split(";").map { it.trim() }.filter { it.isNotEmpty() }.forEach { cookiePair ->
            cm.setCookie("https://4pda.to", "$cookiePair; Domain=.4pda.to; Path=/; Secure")
        }
        cm.flush()
    }

    private fun saveUsername(username: String, memberId: String) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putString(KEY_USERNAME, username)
            .putString(KEY_USERNAME_MEMBER_ID, memberId)
            .apply()
    }

    /**
     * Сохранённый ник отдаём только если он привязан к текущему member_id.
     * Старые записи без привязки (могли содержать чужое имя из-за бага
     * с первой ссылкой showuser) и записи другого аккаунта сбрасываем.
     */
    private fun getSavedUsername(): String? {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val saved = prefs.getString(KEY_USERNAME, null) ?: return null
        val boundMemberId = prefs.getString(KEY_USERNAME_MEMBER_ID, null)
        if (boundMemberId == null || boundMemberId != authManager.memberId()) {
            prefs.edit().remove(KEY_USERNAME).remove(KEY_USERNAME_MEMBER_ID).apply()
            return null
        }
        return saved.takeIf { it.isNotBlank() }
    }

    private fun clearCookies() {
        val cm = CookieManager.getInstance()
        cm.removeAllCookies(null)
        cm.flush()
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().clear().apply()
    }

    private fun showForumWebView() {
        forumContainer.visibility = View.VISIBLE
        webViewParser.visibility = View.GONE
    }

    private fun showParserWebView() {
        isWaitingForLogin = false
        forumContainer.visibility = View.GONE
        webViewParser.visibility = View.VISIBLE
    }

    private fun parserCallback(jsCode: String) {
        runOnUiThread {
            if (!isDestroyed && ::webViewParser.isInitialized) {
                webViewParser.evaluateJavascript(jsCode, null)
            }
        }
    }

    private fun jsQuote(value: String): String {
        return JSONObject.quote(value)
            .replace("\u2028", "\\u2028")
            .replace("\u2029", "\\u2029")
    }

    private fun decodeJsString(rawResult: String?): String? {
        if (rawResult.isNullOrBlank() || rawResult == "null") return null
        return try {
            JSONArray("[$rawResult]").optString(0, "").ifBlank { null }
        } catch (_: Exception) {
            rawResult.removeSurrounding("\"").ifBlank { null }
        }
    }

    private fun sanitizeFileName(rawName: String): String {
        val base = File(rawName.trim()).name
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
        return base.ifBlank { "novinki_knigohranilisha_post.txt" }
    }

    private fun notifyFileSaved(ok: Boolean, message: String) {
        parserCallback("if (typeof window.onFileSaved === 'function') window.onFileSaved($ok, ${jsQuote(message)})")
    }

    private fun performSaveTxtFile(fileName: String, content: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            val safeName = sanitizeFileName(fileName)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                        put(MediaStore.Downloads.MIME_TYPE, "text/plain; charset=utf-8")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("MediaStore вернул пустой URI")
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("Не удалось открыть поток записи")
                } else {
                    @Suppress("DEPRECATION")
                    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    if (!dir.exists() && !dir.mkdirs()) {
                        throw IllegalStateException("Не удалось создать папку Загрузки")
                    }
                    val file = File(dir, safeName)
                    FileOutputStream(file).use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    }
                }
                AppLogger.i(TAG, "Файл сохранён в Загрузки: $safeName")
                notifyFileSaved(true, "Файл $safeName сохранён в Загрузки")
            } catch (e: Exception) {
                AppLogger.e(TAG, "Ошибка сохранения файла $safeName", e)
                notifyFileSaved(false, "Ошибка сохранения файла: ${e.message ?: "неизвестная ошибка"}")
            }
        }
    }

    /**
     * JavaScript-мост AndroidBridge для 4pda_digest_mobile.html.
     */
    inner class ParserJsInterface {

        @JavascriptInterface
        fun getAuthState(): String {
            val loggedIn = authManager.isLoggedIn()
            val username = if (loggedIn) (getSavedUsername() ?: "") else ""
            return JSONObject().apply {
                put("loggedIn", loggedIn)
                put("username", username)
            }.toString()
        }

        @JavascriptInterface
        fun openForumUrl(url: String) {
            runOnUiThread {
                val targetUrl = url.ifBlank { URL_FORUM_BASE }
                AppLogger.i(TAG, "Открытие страницы форума: $targetUrl")
                if (targetUrl.contains("act=auth") || targetUrl.contains("act=login")) {
                    isWaitingForLogin = true
                }
                showForumWebView()
                webViewForum.loadUrl(targetUrl)
            }
        }

        @JavascriptInterface
        fun logoutFromForum() {
            runOnUiThread {
                AppLogger.i(TAG, "Выход из аккаунта 4PDA")
                clearCookies()
                parserCallback("window.onAuthStateChanged(false, '')")
                Toast.makeText(this@MainActivity, "Выход выполнен", Toast.LENGTH_SHORT).show()
            }
        }

        @JavascriptInterface
        fun goBack() {
            runOnUiThread {
                if (forumContainer.visibility == View.VISIBLE) {
                    showParserWebView()
                    syncAuthToWebView()
                } else if (webViewParser.canGoBack()) {
                    webViewParser.goBack()
                }
            }
        }

        @JavascriptInterface
        fun copyToClipboard(text: String): Boolean {
            return try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("4PDA Digest BBCode", text))
                true
            } catch (e: Exception) {
                AppLogger.e(TAG, "Ошибка копирования в буфер обмена", e)
                false
            }
        }

        /**
         * Нативный загрузчик страниц 4PDA с куками приложения.
         * Возвращает байты в Base64 и финальный URL после редиректов через:
         * window.onForumPage(callbackId, ok, b64Bytes, finalUrl)
         */
        @JavascriptInterface
        fun fetchForumPage(url: String, callbackId: String) {
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val cookies = CookieManager.getInstance().getCookie(url)
                        ?: CookieManager.getInstance().getCookie("https://4pda.to")
                        ?: getSavedCookies()
                        ?: ""

                    val reqBuilder = Request.Builder()
                        .url(url)
                        .header("User-Agent", USER_AGENT_DESKTOP)
                        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        .header("Accept-Language", "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7")

                    if (cookies.isNotBlank()) {
                        reqBuilder.header("Cookie", cookies)
                    }

                    httpClient.newCall(reqBuilder.build()).execute().use { response ->
                        val bytes = response.body?.bytes()
                        val finalUrl = response.request.url.toString()
                        if (response.isSuccessful && bytes != null && bytes.isNotEmpty()) {
                            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                            AppLogger.d(TAG, "fetchForumPage OK (${bytes.size} B): $finalUrl")
                            parserCallback(
                                "window.onForumPage(${jsQuote(callbackId)}, true, ${jsQuote(b64)}, ${jsQuote(finalUrl)})"
                            )
                        } else {
                            AppLogger.w(TAG, "fetchForumPage HTTP ${response.code}: $url")
                            parserCallback(
                                "window.onForumPage(${jsQuote(callbackId)}, false, null, ${jsQuote(finalUrl)})"
                            )
                        }
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "fetchForumPage ошибка: $url", e)
                    parserCallback("window.onForumPage(${jsQuote(callbackId)}, false, null, null)")
                }
            }
        }

        /**
         * Сохранение готового BBCode-поста в папку Загрузки (Downloads).
         */
        @JavascriptInterface
        fun saveTxtFile(fileName: String, content: String) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                val hasPerm = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasPerm) {
                    runOnUiThread {
                        pendingSaveFile = fileName to content
                        storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    }
                    return
                }
            }
            performSaveTxtFile(fileName, content)
        }

        @JavascriptInterface
        fun saveSetting(key: String, value: String) {
            val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
            prefs.edit().putString(key, value).apply()
        }

        @JavascriptInterface
        fun getSetting(key: String, defaultVal: String): String {
            val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
            return prefs.getString(key, null) ?: defaultVal
        }

        @JavascriptInterface
        fun setKeepScreenOn(keepOn: Boolean) {
            runOnUiThread {
                if (keepOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
    }
}
