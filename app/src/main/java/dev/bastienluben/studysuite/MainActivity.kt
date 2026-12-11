package dev.bastienluben.studysuite

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import dev.bastienluben.studysuite.ui.theme.StudySuiteTheme
import kotlinx.coroutines.launch

private sealed interface Screen {
    data object Loading : Screen
    data class Login(val error: String? = null) : Screen
    data class WebApp(val token: String, val userJson: String) : Screen
}

class MainActivity : ComponentActivity() {
    private lateinit var session: Session
    private var screen by mutableStateOf<Screen>(Screen.Loading)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = Session(this)
        enableEdgeToEdge()

        if (!handleCallback(intent)) {
            val token = session.token
            val user = session.userJson
            screen = if (token != null && user != null) Screen.WebApp(token, user) else Screen.Login()
        }

        setContent {
            StudySuiteTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
                    val inner = Modifier.padding(padding)
                    when (val s = screen) {
                        Screen.Loading -> Box(inner.fillMaxSize(), Alignment.Center) {
                            CircularProgressIndicator()
                        }
                        is Screen.Login -> LoginScreen(s.error, inner)
                        // The screen keeps the token it started with: the bridge script
                        // compares against it, and a new value would rebuild the WebView.
                        is Screen.WebApp -> WebAppScreen(
                            token = s.token,
                            userJson = s.userJson,
                            onTokenChanged = session::update,
                            onLoggedOut = ::logOut,
                            onOpenSettings = {
                                startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
                            },
                            modifier = inner,
                        )
                    }
                }
            }
        }
    }

    // Back from SettingsActivity after "Se déconnecter": the session is gone.
    override fun onResume() {
        super.onResume()
        if (screen is Screen.WebApp && session.token == null) screen = Screen.Login()
    }

    // singleTask: the login callback comes back to this activity, not a new one.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleCallback(intent)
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
        session.clear()
        screen = Screen.Login()
    }
}
