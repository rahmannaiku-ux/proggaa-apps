package com.prooggaa.nativeapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.colorResource

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val session = Session(applicationContext)
        val api = Api(session)

        setContent {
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
                Surface(Modifier.fillMaxSize(), color = colors.background) {
                    var signedIn by remember { mutableStateOf(session.token != null) }
                    if (signedIn) {
                        MainScreen(api, onSignedOut = { session.token = null; signedIn = false })
                    } else {
                        LoginScreen(api, onSignedIn = { signedIn = true })
                    }
                }
            }
        }
    }
}
