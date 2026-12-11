package dev.bastienluben.studysuite

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject

private val siteOrigin: String = Uri.parse(BuildConfig.BASE_URL).let { "${it.scheme}://${it.authority}" }

/** The JS global the bridge appears as in the page (`window.studySuiteNative`). */
private const val BRIDGE = "studySuiteNative"

/**
 * Runs in every page of the site before the page's own scripts. Three jobs:
 *
 * 0. On first launch (no `study_suite_theme` yet), start the web app in the
 *    device's theme. After that the web app's own toggle owns the key.
 * 1. Put the native session into localStorage, where the web app's auth store
 *    reads it (`auth_token`, `auth_user`). Once per native token, remembered in
 *    `android_token`, so later page loads keep whatever the web app refreshed
 *    since; a new native login (another account) has a new token and writes again.
 * 2. Then wrap `setItem` / `removeItem` and report every change to those two keys
 *    to Kotlin: a refresh carries the new token, a logout removes it. The wrap
 *    goes after steps 0 and 1 so our own writes are not reported back.
 *
 * 3. Report the hidden courses (`study_suite_hidden_courses`) on each page load
 *    and whenever they change, so the pill skips them like the web planning does.
 * 4. Report the web theme (`study_suite_theme`) the same way, so the status bar
 *    takes the colour of the web app's toolbar, including after its toggle.
 *
 * Messages to Kotlin are JSON with a `type`: `auth`, `hiddenCourses` and `theme` from here,
 * and from the web app (apps/web/src/lib/android-app.ts) `ready` once its client render
 * is on screen and `openSettings` from its profile page.
 *
 * Coupled to the key names in apps/web/src/stores/auth.ts, stores/hidden-courses.ts
 * and App.vue of study_suite.
 */
private fun bridgeScript(token: String, userJson: String, dark: Boolean): String {
    val t = JSONObject.quote(token)
    val u = JSONObject.quote(userJson)
    val theme = if (dark) "'dark'" else "'light'"
    return """
        (function () {
          var KEYS = ['auth_token', 'auth_user'];
          if (localStorage.getItem('study_suite_theme') === null) {
            localStorage.setItem('study_suite_theme', $theme);
          }
          if (localStorage.getItem('android_token') !== $t) {
            localStorage.setItem('auth_token', $t);
            localStorage.setItem('auth_user', $u);
            localStorage.setItem('android_token', $t);
          }
          var HIDDEN = 'study_suite_hidden_courses';
          function reportHidden() {
            $BRIDGE.postMessage(JSON.stringify({
              type: 'hiddenCourses',
              titles: localStorage.getItem(HIDDEN) || '[]'
            }));
          }
          var THEME = 'study_suite_theme';
          function reportTheme() {
            $BRIDGE.postMessage(JSON.stringify({
              type: 'theme',
              dark: localStorage.getItem(THEME) === 'dark'
            }));
          }
          function report(storage, key) {
            if (storage !== localStorage) return;
            if (key === HIDDEN) return reportHidden();
            if (key === THEME) return reportTheme();
            if (KEYS.indexOf(key) < 0) return;
            $BRIDGE.postMessage(JSON.stringify({
              type: 'auth',
              token: localStorage.getItem('auth_token'),
              user: localStorage.getItem('auth_user')
            }));
          }
          // The bridge object should exist by now; if not, it does once the DOM is up.
          function reportAll() { reportHidden(); reportTheme(); }
          try { reportAll(); } catch (e) { addEventListener('DOMContentLoaded', reportAll); }
          var setItem = Storage.prototype.setItem;
          var removeItem = Storage.prototype.removeItem;
          Storage.prototype.setItem = function (key, value) {
            setItem.call(this, key, value);
            report(this, key);
          };
          Storage.prototype.removeItem = function (key) {
            removeItem.call(this, key);
            report(this, key);
          };
        })();
    """.trimIndent()
}

/** Both arrived with WebView 8x (2020); the Play Store keeps WebView updated from Android 8 on. */
private fun webViewSupported() =
    WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
        WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)

/**
 * The web app's toolbar (Vuetify `primary`) and page background, per web theme:
 * the status bar and the strip under the gesture bar take them, so the app reads
 * as one surface. These are Vuetify's default light and dark theme colours.
 */
private val TOOLBAR_LIGHT = Color(0xFF1867C0)
private val TOOLBAR_DARK = Color(0xFF2196F3)
private val PAGE_LIGHT = Color(0xFFFFFFFF)
private val PAGE_DARK = Color(0xFF121212)

/** Whether a URL is a page of the site, which the WebView loads itself. */
fun isSitePage(url: Uri): Boolean = "${url.scheme}://${url.authority}" == siteOrigin

/**
 * The study-suite web app, signed in as the native session, which it keeps in step:
 * [onTokenChanged] gets each token the web app refreshes, [onLoggedOut] runs when
 * it signs out. [onOpenSettings] is the profile page's "app settings" button,
 * [onHiddenCourses] the web app's list of hidden course titles, [onThemeChanged]
 * the web theme, for the system bars' icons.
 *
 * [navigateTo] is a site URL to show (an App Link, the pill, a shortcut): loaded
 * then handed back through [onNavigated]. [onFirstFrame] fires once, when the
 * page reports `ready` or the offline screen is up: the splash screen waits for it.
 */
@SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
@Composable
fun WebAppScreen(
    token: String,
    userJson: String,
    navigateTo: String?,
    onNavigated: () -> Unit,
    onFirstFrame: () -> Unit,
    onTokenChanged: (token: String, userJson: String?) -> Unit,
    onLoggedOut: () -> Unit,
    onOpenSettings: () -> Unit,
    onHiddenCourses: (List<String>) -> Unit,
    onThemeChanged: (dark: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!webViewSupported()) {
        LaunchedEffect(Unit) { onFirstFrame() }
        Box(modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
            Text("Mettez à jour « Android System WebView » depuis le Play Store, puis rouvrez l'application.")
        }
        return
    }

    val context = LocalContext.current
    val deviceDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    // Until the page reports its theme, guess the device's: it is what a first launch picks.
    var webDark by remember { mutableStateOf(deviceDark) }
    /** Why the main page failed to load, or null. Chrome's error page stays hidden under ours. */
    var loadError by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = canGoBack && loadError == null) { webView?.goBack() }

    LaunchedEffect(navigateTo, webView) {
        val view = webView ?: return@LaunchedEffect
        if (navigateTo == null) return@LaunchedEffect
        view.loadUrl(navigateTo)
        onNavigated()
    }

    // Back online after a failed load: retry without waiting for a tap.
    DisposableEffect(Unit) {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                webView?.post { if (loadError != null) webView?.reload() }
            }
        }
        connectivity.registerDefaultNetworkCallback(callback)
        onDispose { connectivity.unregisterNetworkCallback(callback) }
    }

    Column(
        modifier
            .fillMaxSize()
            .background(if (webDark) PAGE_DARK else PAGE_LIGHT)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(if (webDark) TOOLBAR_DARK else TOOLBAR_LIGHT),
        )
        Box(Modifier.weight(1f)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        // The web app draws its own dark theme; WebView must not invert it.
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, false)
                        }
                        // No white flash between the splash and the first paint.
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)

                        // The splash stays up until the page says its client render is on screen
                        // (`ready`), so the pre-rendered light, signed-out HTML underneath never
                        // shows; or until the offline screen replaces the page.
                        var firstFrameSent = false
                        fun firstFrame() {
                            if (firstFrameSent) return
                            firstFrameSent = true
                            onFirstFrame()
                        }

                        WebViewCompat.addDocumentStartJavaScript(this, bridgeScript(token, userJson, deviceDark), setOf(siteOrigin))
                        // Only pages of the site get the bridge object, and only from its main frame.
                        WebViewCompat.addWebMessageListener(this, BRIDGE, setOf(siteOrigin)) { _, message, _, isMainFrame, _ ->
                            if (!isMainFrame) return@addWebMessageListener
                            val json = JSONObject(message.data ?: return@addWebMessageListener)
                            when (json.optString("type")) {
                                "auth" -> {
                                    val newToken = json.optString("token").takeUnless { json.isNull("token") }
                                    val newUser = json.optString("user").takeUnless { json.isNull("user") }
                                    if (newToken == null) onLoggedOut() else onTokenChanged(newToken, newUser)
                                }
                                "openSettings" -> onOpenSettings()
                                "ready" -> firstFrame()
                                "hiddenCourses" -> {
                                    val titles = runCatching { JSONArray(json.getString("titles")) }.getOrNull()
                                        ?: return@addWebMessageListener
                                    onHiddenCourses(List(titles.length()) { titles.optString(it) })
                                }
                                "theme" -> {
                                    webDark = json.optBoolean("dark")
                                    onThemeChanged(webDark)
                                }
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (isSitePage(request.url)) return false
                                // Links off the site (Discord, docs...) open in the browser.
                                CustomTabsIntent.Builder().build().launchUrl(ctx, request.url)
                                return true
                            }

                            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                                loadError = null
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                if (!request.isForMainFrame) return
                                loadError = error.description?.toString() ?: "erreur réseau"
                                firstFrame()
                            }

                            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                                if (!request.isForMainFrame || response.statusCode < 500) return
                                loadError = "le serveur répond ${response.statusCode}"
                                firstFrame()
                            }

                            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                                // Fires for full loads and for the SPA's pushState navigations alike.
                                canGoBack = view.canGoBack()
                            }
                        }

                        webView = this
                        // The first URL is navigateTo's job (see the LaunchedEffect above)
                        // when there is one, so a link opening the app lands straight there.
                        if (navigateTo == null) loadUrl(BuildConfig.BASE_URL)
                    }
                },
            )
            loadError?.let { error ->
                OfflineScreen(error, dark = webDark, onRetry = { webView?.reload() })
            }
        }
    }
}

/** Instead of Chrome's error page. The pill runs on its cache, so it says so. */
@Composable
private fun OfflineScreen(error: String, dark: Boolean, onRetry: () -> Unit) {
    val text = if (dark) Color.White else Color(0xFF1B1B1F)
    Column(
        Modifier.fillMaxSize().background(if (dark) PAGE_DARK else PAGE_LIGHT).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Pas de connexion", style = MaterialTheme.typography.headlineSmall, color = text)
        Text(
            "Study Suite n'arrive pas à joindre le serveur ($error). La pastille de cours continue " +
                "de fonctionner avec l'emploi du temps déjà téléchargé.",
            textAlign = TextAlign.Center,
            color = text.copy(alpha = 0.7f),
        )
        Button(onClick = onRetry) { Text("Réessayer") }
        Text(
            "La page se recharge toute seule dès que le réseau revient.",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = text.copy(alpha = 0.5f),
        )
    }
}
