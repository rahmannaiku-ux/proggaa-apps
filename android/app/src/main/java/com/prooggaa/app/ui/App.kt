package com.prooggaa.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.colorResource
import com.prooggaa.app.R

/** Where screens send people when something isn't a native screen. */
class Exits(
    /** A website path, opened inside the app as the signed-in person. */
    val site: (String) -> Unit,
    /** Anything else: the browser or another app. */
    val outside: (String) -> Unit,
    /** This account turned out to be a mentor's. */
    val staff: () -> Unit,
)

val LocalExits = staticCompositionLocalOf<Exits> { error("No exits provided") }

@Composable
fun App(
    api: Api,
    signedIn: Boolean,
    wanted: String?,
    onWantedOpened: () -> Unit,
    onSignedIn: (staff: Boolean) -> Unit,
    onSignedOut: () -> Unit,
    onStaff: () -> Unit,
    onWebSignIn: () -> Unit,
    onOpenSite: (String) -> Unit,
    onOpenOutside: (String) -> Unit,
) {
    val colors = lightColorScheme(
        primary = colorResource(R.color.proggaa_primary),
        secondary = colorResource(R.color.proggaa_accent),
        tertiary = colorResource(R.color.proggaa_xp),
        background = colorResource(R.color.proggaa_bg),
        surface = colorResource(R.color.proggaa_surface),
        surfaceVariant = colorResource(R.color.proggaa_muted),
        onBackground = colorResource(R.color.proggaa_ink),
        onSurface = colorResource(R.color.proggaa_ink),
        onSurfaceVariant = colorResource(R.color.proggaa_muted_ink),
        error = colorResource(R.color.proggaa_danger),
    )
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalExits provides Exits(onOpenSite, onOpenOutside, onStaff)) {
            Surface(Modifier.fillMaxSize(), color = colors.background) {
                if (signedIn) {
                    MainScreen(api, wanted, onWantedOpened, onSignedOut)
                } else {
                    LoginScreen(api, onSignedIn, onWebSignIn)
                }
            }
        }
    }
}
