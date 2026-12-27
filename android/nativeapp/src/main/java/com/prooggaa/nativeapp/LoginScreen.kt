package com.prooggaa.nativeapp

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
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(api: Api, onSignedIn: () -> Unit) {
    var phone by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var question by remember { mutableStateOf<ApiException?>(null) }
    var takeover by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun signIn() {
        busy = true
        error = null
        scope.launch {
            try {
                api.login(phone.trim(), password, takeover, restore)
                onSignedIn()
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
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = { signIn() },
            enabled = !busy && phone.isNotBlank() && password.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (busy) "Signing in..." else "Sign in") }
    }

    question?.let { asked ->
        AlertDialog(
            onDismissRequest = { question = null },
            text = { Text(asked.message.orEmpty()) },
            confirmButton = {
                TextButton(onClick = {
                    if (asked.code == "takeover_required") takeover = true else restore = true
                    question = null
                    signIn()
                }) { Text("Continue") }
            },
            dismissButton = { TextButton(onClick = { question = null }) { Text("Cancel") } },
        )
    }
}
