package com.prooggaa.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.prooggaa.app.R
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun LoginScreen(api: Api, onSignedIn: (staff: Boolean) -> Unit, onWebSignIn: () -> Unit) {
    // "signin", "register" or "reset"
    var mode by rememberSaveable { mutableStateOf("signin") }
    var codeSent by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    var phone by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var question by remember { mutableStateOf<ApiException?>(null) }
    var takeover by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun submit() {
        busy = true
        error = null
        note = null
        scope.launch {
            try {
                when {
                    mode == "signin" -> onSignedIn(api.login(phone.trim(), password, takeover, restore))
                    !codeSent -> {
                        api.auth("$mode-code", JSONObject().put("phone", phone.trim()))
                        codeSent = true
                        password = ""
                        note = "We sent a code to ${phone.trim()} by SMS."
                    }
                    mode == "register" -> {
                        api.register(phone.trim(), code.trim(), password)
                        onSignedIn(false)
                    }
                    else -> {
                        api.auth("reset", JSONObject().put("phone", phone.trim()).put("otp", code.trim()).put("password", password))
                        mode = "signin"
                        codeSent = false
                        password = ""
                        note = "Password changed. Sign in with the new one."
                    }
                }
            } catch (e: ApiException) {
                if (e.code == "takeover_required" || e.code == "deletion_pending") question = e else error = e.message
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(painterResource(R.drawable.proggaa_logo), contentDescription = "Proggaa", modifier = Modifier.height(96.dp))
        OutlinedTextField(
            value = phone,
            onValueChange = { phone = it; takeover = false; restore = false },
            label = { Text("Phone number") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (mode != "signin" && codeSent) {
            OutlinedTextField(
                value = code,
                onValueChange = { code = it },
                label = { Text("Code from the SMS") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (mode == "signin" || codeSent) {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(if (mode == "signin") "Password" else "New password") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        note?.let { Text(it) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val needsMore = if (mode == "signin") password.isEmpty() else codeSent && (password.isEmpty() || code.isBlank())
        Button(
            onClick = { submit() },
            enabled = !busy && phone.isNotBlank() && !needsMore,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                when {
                    busy -> "Please wait..."
                    mode == "signin" -> "Sign in"
                    !codeSent -> "Send code"
                    mode == "register" -> "Create account"
                    else -> "Change password"
                }
            )
        }

        fun switch(to: String) {
            mode = to
            codeSent = false
            code = ""
            password = ""
            error = null
            note = null
        }
        if (mode == "signin") {
            TextButton(onClick = { switch("register") }) { Text("Create an account") }
            TextButton(onClick = { switch("reset") }) { Text("Forgot password?") }
            TextButton(onClick = onWebSignIn) { Text("Mentor or admin? Sign in on the website") }
        } else {
            TextButton(onClick = { switch("signin") }) { Text("Back to sign in") }
        }
    }

    question?.let { asked ->
        AlertDialog(
            onDismissRequest = { question = null },
            text = { Text(asked.message.orEmpty()) },
            confirmButton = {
                TextButton(onClick = {
                    if (asked.code == "takeover_required") takeover = true else restore = true
                    question = null
                    submit()
                }) { Text("Continue") }
            },
            dismissButton = { TextButton(onClick = { question = null }) { Text("Cancel") } },
        )
    }
}
