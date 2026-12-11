package dev.bastienluben.studysuite

import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * One button per provider the api offers. A button opens the login in a Custom
 * Tab (the real browser, so Discord's captcha and passkeys work); the api ends it
 * on the App Link callback, which MainActivity catches.
 */
@Composable
fun LoginScreen(error: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var providers by remember { mutableStateOf<List<AuthProvider>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(attempt) {
        loadError = null
        providers = try {
            StudySuiteApi.providers()
        } catch (e: Exception) {
            loadError = e.message ?: "network error"
            null
        }
    }

    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Study Suite", style = MaterialTheme.typography.headlineMedium)
        if (error != null) {
            Text("Échec de la connexion : $error", color = MaterialTheme.colorScheme.error)
        }
        val list = providers
        when {
            loadError != null -> {
                Text("Serveur injoignable ($loadError)")
                OutlinedButton(onClick = { attempt++ }) { Text("Réessayer") }
            }
            list == null -> CircularProgressIndicator()
            else -> list.forEach { provider ->
                Button(
                    onClick = {
                        CustomTabsIntent.Builder().build()
                            .launchUrl(context, StudySuiteApi.loginUrl(provider))
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Se connecter avec ${provider.label}") }
            }
        }
    }
}
