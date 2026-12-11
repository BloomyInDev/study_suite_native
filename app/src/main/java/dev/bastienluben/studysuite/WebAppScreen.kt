package dev.bastienluben.studysuite

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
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
 * Messages to Kotlin are JSON with a `type`: `auth` from here, `openSettings`
 * from the web app's profile page (apps/web/src/lib/android-app.ts).
 *
 * Coupled to the key names in apps/web/src/stores/auth.ts and App.vue of study_suite.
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
          function report(storage, key) {
            if (storage !== localStorage || KEYS.indexOf(key) < 0) return;
            $BRIDGE.postMessage(JSON.stringify({
              type: 'auth',
              token: localStorage.getItem('auth_token'),
              user: localStorage.getItem('auth_user')
            }));
          }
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
 * The study-suite web app, signed in as the native session, which it keeps in step:
 * [onTokenChanged] gets each token the web app refreshes, [onLoggedOut] runs when
 * it signs out. [onOpenSettings] is the profile page's "app settings" button.
 */
@SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
@Composable
fun WebAppScreen(
    token: String,
    userJson: String,
    onTokenChanged: (token: String, userJson: String?) -> Unit,
    onLoggedOut: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!webViewSupported()) {
        Box(modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
            Text("Update \"Android System WebView\" from the Play Store, then reopen the app.")
        }
        return
    }

    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    BackHandler(enabled = canGoBack) { webView?.goBack() }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // The web app draws its own dark theme; WebView must not invert it.
                if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                    WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, false)
                }

                val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
                WebViewCompat.addDocumentStartJavaScript(this, bridgeScript(token, userJson, dark), setOf(siteOrigin))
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
                    }
                }

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val url = request.url
                        if ("${url.scheme}://${url.authority}" == siteOrigin) return false
                        // Links off the site (Discord, docs...) open in the browser.
                        CustomTabsIntent.Builder().build().launchUrl(context, url)
                        return true
                    }

                    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                        // Fires for full loads and for the SPA's pushState navigations alike.
                        canGoBack = view.canGoBack()
                    }
                }

                loadUrl(BuildConfig.BASE_URL)
                webView = this
            }
        },
    )
}
