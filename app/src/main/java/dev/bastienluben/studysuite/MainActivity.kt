package dev.bastienluben.studysuite

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import dev.bastienluben.studysuite.pill.Pill
import dev.bastienluben.studysuite.pill.PillPrefs
import dev.bastienluben.studysuite.pill.SyncWorker
import dev.bastienluben.studysuite.ui.theme.StudySuiteTheme
import kotlinx.coroutines.launch
import org.json.JSONObject

private sealed interface Screen {
    data object Loading : Screen
    data class Login(val error: String? = null) : Screen
    data class WebApp(val token: String, val userJson: String) : Screen
}

class MainActivity : ComponentActivity() {
    private lateinit var session: Session
    private var screen by mutableStateOf<Screen>(Screen.Loading)

    /** A site page to show once the web app is up: an App Link, the pill, a shortcut. */
    private var pendingUrl by mutableStateOf<String?>(null)

    /** The splash stays until the web app's first frame, or this long at most. */
    private var keepSplash = true

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { keepSplash }
        super.onCreate(savedInstanceState)
        session = Session(this)
        enableEdgeToEdge()
        window.decorView.postDelayed({ keepSplash = false }, SPLASH_MAX_MS)
        publishShortcuts()

        if (!handleCallback(intent)) {
            takeSiteLink(intent)
            val token = session.token
            val user = session.userJson
            screen = if (token != null && user != null) Screen.WebApp(token, user) else Screen.Login()
        }

        setContent {
            StudySuiteTheme {
                when (val s = screen) {
                    // The screen keeps the token it started with: the bridge script
                    // compares against it, and a new value would rebuild the WebView.
                    // It draws under the system bars itself, in the web app's colours.
                    is Screen.WebApp -> {
                        LaunchedEffect(Unit) { startPill() }
                        WebAppScreen(
                            token = s.token,
                            userJson = s.userJson,
                            navigateTo = pendingUrl,
                            onNavigated = { pendingUrl = null },
                            onFirstFrame = { keepSplash = false },
                            onTokenChanged = ::onTokenChanged,
                            onLoggedOut = ::logOut,
                            onOpenSettings = {
                                startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
                            },
                            onHiddenCourses = ::onHiddenCourses,
                            onThemeChanged = ::webBars,
                        )
                    }
                    else -> {
                        LaunchedEffect(Unit) {
                            keepSplash = false
                            enableEdgeToEdge()
                        }
                        Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
                            val inner = Modifier.padding(padding)
                            if (s is Screen.Login) {
                                LoginScreen(s.error, inner)
                            } else {
                                Box(inner.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Over the web app: white status bar icons on its blue toolbar, and gesture bar
     * icons that contrast with its page, which follows the web theme.
     */
    private fun webBars(dark: Boolean) {
        val transparent = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(transparent),
            navigationBarStyle = if (dark) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent),
        )
    }

    /** Long-press on the icon: straight to a page, through the same path as App Links. */
    private fun publishShortcuts() {
        fun shortcut(id: String, label: String, path: String, icon: Int) =
            ShortcutInfoCompat.Builder(this, id)
                .setShortLabel(label)
                .setIcon(IconCompat.createWithResource(this, icon))
                .setIntent(
                    Intent(Intent.ACTION_VIEW, Uri.parse("${BuildConfig.BASE_URL}$path"), this, MainActivity::class.java)
                )
                .build()
        ShortcutManagerCompat.setDynamicShortcuts(
            this,
            listOf(
                shortcut("planning", "Planning", "/planning", R.drawable.ic_shortcut_planning),
                shortcut("homework", "Devoirs", "/homework", R.drawable.ic_shortcut_homework),
            ),
        )
    }

    /** A site page in [intent] (App Link, pill, shortcut) becomes [pendingUrl]. */
    private fun takeSiteLink(intent: Intent?) {
        val uri = intent?.data ?: return
        if (intent.action != Intent.ACTION_VIEW || !isSitePage(uri)) return
        intent.data = null
        pendingUrl = uri.toString()
    }

    // Back from SettingsActivity after "Se déconnecter": the session is gone.
    override fun onResume() {
        super.onResume()
        if (screen is Screen.WebApp && session.token == null) screen = Screen.Login()
    }

    // singleTask: the login callback comes back to this activity, not a new one.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!handleCallback(intent)) takeSiteLink(intent)
    }

    /** Handles `<BASE_URL>/app/callback?token=...` (or `?error=...`). False if [intent] is not one. */
    private fun handleCallback(intent: Intent?): Boolean {
        val uri = intent?.data ?: return false
        if (!uri.toString().startsWith(StudySuiteApi.callbackUrl)) return false
        intent.data = null // a rotation must not replay it

        val token = uri.getQueryParameter("token")
        if (token == null) {
            screen = Screen.Login(uri.getQueryParameter("error") ?: "no token")
            return true
        }
        screen = Screen.Loading
        lifecycleScope.launch {
            screen = when (val me = StudySuiteApi.me(token)) {
                is MeResult.Ok -> {
                    session.save(me.token, me.userJson)
                    Screen.WebApp(me.token, me.userJson)
                }
                MeResult.Unauthorized -> Screen.Login("the server refused the token")
                is MeResult.Failed -> Screen.Login(me.reason)
            }
        }
        return true
    }

    private fun logOut() {
        signOut(this)
        screen = Screen.Login()
    }

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        Pill.refresh(this)
    }

    /**
     * Signed in and the web app is up: make sure the sync runs, and show the pill
     * for the cached timetable straight away. Asks for the notification permission
     * once (Android 13+); the settings screen can ask again later.
     */
    private fun startPill() {
        SyncWorker.schedule(this)
        SyncWorker.runNow(this)
        Pill.refresh(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** A token the web app refreshed. A new class or teacher link means another timetable. */
    private fun onTokenChanged(token: String, userJson: String?) {
        val before = session.userJson?.let(::timetableOwner)
        session.update(token, userJson)
        if (userJson != null && timetableOwner(userJson) != before) SyncWorker.runNow(this)
    }

    private fun timetableOwner(userJson: String): String {
        val u = JSONObject(userJson)
        return listOf("role", "studentGroupId", "teacherId").joinToString("/") { u.optString(it) }
    }

    private companion object {
        const val SPLASH_MAX_MS = 3_000L
    }

    private fun onHiddenCourses(titles: List<String>) {
        val prefs = PillPrefs(this)
        if (titles.sorted() == prefs.hiddenTitles.sorted()) return
        prefs.hiddenTitles = titles
        SyncWorker.runNow(this)
    }
}
