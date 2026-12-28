package com.prooggaa.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.prooggaa.app.ui.Api
import com.prooggaa.app.ui.App
import com.prooggaa.app.ui.Session
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The app: native screens drawn from the website's /api/app/v1. What only the website has
 * (mentors' console, buying, live classes, settings) opens in [WebActivity].
 */
class MainActivity : ComponentActivity() {

    private lateinit var session: Session
    private lateinit var api: Api
    private lateinit var updater: AppUpdater

    private var signedIn by mutableStateOf(false)
    /** A screen a notification or link asked for, until the UI has opened it. */
    private var wanted by mutableStateOf<String?>(null)
    private var notificationPromptShown = false

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            websiteOnlyLink(intent)?.let {
                openOutside(it)
                finish()
                return
            }
        }
        session = Session(applicationContext)
        keepWebSignIn()
        if (session.webMode) {
            startWeb(linkFrom(intent), checkUpdate = intent.getBooleanExtra(EXTRA_CHECK_UPDATE, false))
            return
        }
        enableEdgeToEdge()
        api = Api(session)
        updater = AppUpdater(this)
        signedIn = session.token != null
        if (savedInstanceState == null) handle(intent)

        setContent {
            App(
                api = api,
                signedIn = signedIn,
                wanted = wanted,
                onWantedOpened = { wanted = null },
                onSignedIn = { staff ->
                    if (staff) useWebsite(signedIn = true) else {
                        signedIn = true
                        offerNotifications()
                    }
                },
                onSignedOut = { signOut() },
                onStaff = { useWebsite(signedIn = true) },
                onWebSignIn = { useWebsite(signedIn = false) },
                onOpenSite = { openSite(it) },
                onOpenOutside = { openOutside(it) },
            )
        }
        if (signedIn) offerNotifications()
    }

    /**
     * Updating from the web app: the person stays signed in, using the web view's session as the
     * app's token. If the server won't take it (an admin), [signOut] goes back to the web view.
     */
    private fun keepWebSignIn() {
        if (session.migrated) return
        session.migrated = true
        if (session.token != null) return
        val cookies = runCatching { CookieManager.getInstance().getCookie(Site.BASE) }.getOrNull() ?: return
        val token = Regex("(?:^|; )(?:proggaa_sso|proggaa_session)=([a-f0-9]{64})").find(cookies)?.groupValues?.get(1) ?: return
        session.token = token
        session.fromWeb = true
    }

    private fun signOut() {
        if (session.fromWeb) {
            useWebsite(signedIn = true)
            return
        }
        session.token = null
        signedIn = false
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }

    /** Mentors and admins: the whole app is the website, as before. */
    private fun useWebsite(signedIn: Boolean) {
        session.webMode = true
        // A fresh sign-in has a token but no cookie yet: hand it to the web view.
        startWeb(null, handoff = if (signedIn && !session.fromWeb && session.token != null) "/dashboard" else null)
    }

    private fun startWeb(url: String?, handoff: String? = null, checkUpdate: Boolean = false) {
        startActivity(
            Intent(this, WebActivity::class.java)
                .putExtra(EXTRA_URL, url)
                .putExtra(WebActivity.EXTRA_HANDOFF, handoff)
                .putExtra(EXTRA_CHECK_UPDATE, checkUpdate)
                // the web view becomes the whole app, never stacked on an earlier one
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }

    /** A website page: signed in as this person, inside the app. */
    private fun openSite(target: String) {
        startActivity(Intent(this, WebActivity::class.java).putExtra(WebActivity.EXTRA_HANDOFF, target))
    }

    private fun linkFrom(intent: Intent?): String? {
        intent ?: return null
        intent.getStringExtra(EXTRA_URL)?.let { return Site.pageFor(it) }
        val data = intent.dataString ?: return null
        return data.takeIf { intent.action == Intent.ACTION_VIEW && Site.opensInApp(it) && !Site.isWebsiteOnly(it) }
    }

    private fun websiteOnlyLink(intent: Intent?): String? =
        intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString?.takeIf { Site.isWebsiteOnly(it) }

    private fun handle(intent: Intent) {
        if (intent.getBooleanExtra(EXTRA_CHECK_UPDATE, false)) updater.check(manual = true)
        val link = linkFrom(intent) ?: return
        if (session.token == null) return
        val target = Site.siteTarget(link) ?: return
        val native = Site.nativeScreen(target)
        if (native != null) wanted = native else openSite(target)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!::api.isInitialized) return
        websiteOnlyLink(intent)?.let {
            openOutside(it)
            return
        }
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        if (!::updater.isInitialized) return
        updater.onResume()
        updater.check(manual = false)
    }

    private fun offerNotifications() {
        if (notificationPromptShown || Notifications.allowed(this)) return
        val prefs = getSharedPreferences(NotificationPrompt.PREFS, MODE_PRIVATE)
        if (System.currentTimeMillis() < prefs.getLong(NotificationPrompt.KEY_ASK_AGAIN_AT, 0)) return
        notificationPromptShown = true
        lifecycleScope.launch {
            delay(1500)
            if (isFinishing || Notifications.allowed(this@MainActivity)) return@launch
            NotificationPrompt(
                this@MainActivity,
                onTurnOn = { Notifications.turnOn(this@MainActivity) { askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) } },
                onLater = {
                    prefs.edit().putLong(NotificationPrompt.KEY_ASK_AGAIN_AT, System.currentTimeMillis() + NotificationPrompt.ASK_AGAIN_AFTER_MS).apply()
                },
            ).show()
        }
    }

    private fun openOutside(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
        // Android must pick a browser for our own addresses, not this app again.
        if (Site.siteTarget(url) != null) {
            intent.selector = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "No app can open this.", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val EXTRA_URL = "url"
        /** Set by the "update available" notification: open the update prompt. */
        const val EXTRA_CHECK_UPDATE = "checkUpdate"
    }
}
