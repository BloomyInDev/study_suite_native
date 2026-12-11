package dev.bastienluben.studysuite

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateUtils
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.bastienluben.studysuite.pill.Pill
import dev.bastienluben.studysuite.pill.PillPrefs
import dev.bastienluben.studysuite.pill.SyncWorker
import dev.bastienluben.studysuite.ui.theme.StudySuiteTheme
import org.json.JSONObject

/**
 * The app's own settings, opened from the web app's profile page. Native on
 * purpose: a new setting lands here without touching the web app.
 */
class SettingsActivity : ComponentActivity() {
    /** Bumped on resume: the user may have just changed a permission in Android's settings. */
    private var tick by mutableIntStateOf(0)

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        Pill.refresh(this)
        tick++
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = PillPrefs(this)
        val displayName = Session(this).userJson?.let { JSONObject(it).optString("displayName") }

        setContent {
            StudySuiteTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    topBar = { TopAppBar(title = { Text("Réglages de l'application") }) },
                ) { padding ->
                    @Suppress("UNUSED_EXPRESSION") tick // recompose on resume and after each change
                    Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
                        Section("Pastille de cours")
                        ListItem(
                            headlineContent = { Text("Afficher la pastille") },
                            supportingContent = { Text("Le cours en cours ou le prochain, dans la barre d'état") },
                            trailingContent = {
                                Switch(checked = prefs.enabled, onCheckedChange = {
                                    prefs.enabled = it
                                    Pill.refresh(this@SettingsActivity)
                                    tick++
                                })
                            },
                        )
                        ListItem(
                            headlineContent = { Text("Apparaît avant le cours") },
                            supportingContent = {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PillPrefs.LEAD_CHOICES.forEach { minutes ->
                                        FilterChip(
                                            selected = prefs.leadMinutes == minutes,
                                            onClick = {
                                                prefs.leadMinutes = minutes
                                                Pill.refresh(this@SettingsActivity)
                                                tick++
                                            },
                                            label = { Text("$minutes min") },
                                        )
                                    }
                                }
                            },
                        )
                        Item(
                            title = "Tester la pastille",
                            subtitle = "Un faux cours qui commence dans 2 minutes",
                            onClick = { Pill.test(this@SettingsActivity) },
                        )

                        Section("Fiabilité")
                        Check(
                            title = "Notifications",
                            ok = notificationsAllowed(),
                            fix = "Autoriser",
                            onFix = ::fixNotifications,
                        )
                        if (Build.VERSION.SDK_INT >= 36) {
                            Check(
                                title = "Pastille dans la barre d'état",
                                ok = promotedAllowed(),
                                fix = "Autoriser les Live Updates",
                                onFix = ::openNotificationSettings,
                            )
                        }
                        if (Build.VERSION.SDK_INT >= 31) {
                            Check(
                                title = "Alarmes exactes",
                                ok = getSystemService(AlarmManager::class.java).canScheduleExactAlarms(),
                                fix = "Autoriser",
                                onFix = {
                                    startActivity(
                                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))
                                    )
                                },
                            )
                        }
                        Check(
                            title = "Sans optimisation de batterie",
                            ok = batteryExempt(),
                            fix = "Le téléphone peut retarder ou bloquer la pastille",
                            onFix = ::askBatteryExemption,
                        )
                        Item(
                            title = "Mon téléphone bloque quand même",
                            subtitle = "Réglages propres à chaque marque (dontkillmyapp.com)",
                            onClick = {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(dontKillMyAppUrl())))
                            },
                        )

                        Section("Synchronisation")
                        Item(
                            title = "Synchroniser maintenant",
                            subtitle = syncStatus(prefs),
                            onClick = {
                                SyncWorker.runNow(this@SettingsActivity)
                                tick++
                            },
                        )

                        Section("Notifications")
                        Item(
                            title = "Réglages Android",
                            subtitle = "Canaux, sons et affichage",
                            onClick = ::openNotificationSettings,
                        )

                        Section("Compte")
                        Item(
                            title = "Se déconnecter",
                            subtitle = displayName?.let { "Connecté en tant que $it" },
                            onClick = ::logOut,
                        )

                        Section("À propos")
                        Item(title = "Version", subtitle = BuildConfig.VERSION_NAME)
                        Item(title = "Serveur", subtitle = BuildConfig.BASE_URL)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        tick++
    }

    private fun notificationsAllowed() =
        getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    @SuppressLint("NewApi")
    private fun promotedAllowed() =
        getSystemService(NotificationManager::class.java).canPostPromotedNotifications()

    private fun batteryExempt() =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    /** The runtime prompt while Android still offers it, the settings page after a refusal. */
    private fun fixNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openNotificationSettings()
        }
    }

    @SuppressLint("BatteryLife") // Sideloaded, and timely reminders are the app's point.
    private fun askBatteryExemption() {
        startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
        )
    }

    private fun openNotificationSettings() {
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        )
    }

    private fun dontKillMyAppUrl(): String {
        val brand = Build.MANUFACTURER.lowercase().replace(" ", "-")
        return "https://dontkillmyapp.com/$brand"
    }

    private fun syncStatus(prefs: PillPrefs): String {
        val at = prefs.lastSyncAt
        val last = if (at == 0L) "Jamais synchronisé" else "Dernière synchro " +
            DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
        return prefs.lastSyncError?.let { "$last · échec : $it" } ?: last
    }

    /**
     * Drops the native session and the pill, and the WebView's storage (token,
     * theme, the rest), so the next login starts clean. MainActivity sees the
     * empty session on resume.
     */
    private fun logOut() {
        signOut(this)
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
private fun Item(title: String, subtitle: String? = null, onClick: (() -> Unit)? = null) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    )
}

/** A requirement for on-time pills: green when met, a tap to fix it otherwise. */
@Composable
private fun Check(title: String, ok: Boolean, fix: String, onFix: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = {
            if (ok) {
                Text("OK", color = MaterialTheme.colorScheme.primary)
            } else {
                Text(fix, color = MaterialTheme.colorScheme.error)
            }
        },
        trailingContent = { Text(if (ok) "✓" else "!", style = MaterialTheme.typography.titleLarge) },
        modifier = if (ok) Modifier else Modifier.clickable(onClick = onFix),
    )
}
