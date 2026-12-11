package dev.bastienluben.studysuite

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.bastienluben.studysuite.ui.theme.StudySuiteTheme
import org.json.JSONObject

/**
 * The app's own settings, opened from the web app's profile page. Native on
 * purpose: a new setting lands here without touching the web app.
 */
class SettingsActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val session = Session(this)
        val displayName = session.userJson?.let { JSONObject(it).optString("displayName") }

        setContent {
            StudySuiteTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    topBar = { TopAppBar(title = { Text("Réglages de l'application") }) },
                ) { padding ->
                    Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
                        Section("Notifications")
                        Row(
                            title = "Notifications",
                            subtitle = "Canaux, sons et affichage, dans les réglages Android",
                            onClick = ::openNotificationSettings,
                        )

                        Section("Compte")
                        Row(
                            title = "Se déconnecter",
                            subtitle = displayName?.let { "Connecté en tant que $it" },
                            onClick = { logOut(session) },
                        )

                        Section("À propos")
                        Row(title = "Version", subtitle = BuildConfig.VERSION_NAME)
                        Row(title = "Serveur", subtitle = BuildConfig.BASE_URL)
                    }
                }
            }
        }
    }

    private fun openNotificationSettings() {
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        )
    }

    /**
     * Clears the native session and the WebView's storage (token, theme, the rest),
     * so the next login starts clean. MainActivity sees the empty session on resume.
     */
    private fun logOut(session: Session) {
        session.clear()
        WebStorage.getInstance().deleteAllData()
        CookieManager.getInstance().removeAllCookies(null)
        finish()
    }
}

@Composable
private fun Section(title: String) {
    Column {
        HorizontalDivider()
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
}

@Composable
private fun Row(title: String, subtitle: String? = null, onClick: (() -> Unit)? = null) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    )
}
