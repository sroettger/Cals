package com.tsuro.cals.ui.screens

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.tsuro.cals.BuildConfig
import com.tsuro.cals.health.PermissionsRationaleActivity
import com.tsuro.cals.ui.CalsViewModel
import com.tsuro.cals.ui.theme.CalsBorder
import com.tsuro.cals.ui.theme.CalsMint
import com.tsuro.cals.ui.theme.CalsMuted
import com.tsuro.cals.ui.theme.CalsSurface

@Composable
fun AuthScreen(
    viewModel: CalsViewModel,
    busy: Boolean,
    message: String?,
) {
    val context = LocalContext.current
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isSignUp by remember { mutableStateOf(false) }
    val isTestLab = remember { viewModel.isFirebaseTestLab() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = CalsSurface),
            border = BorderStroke(1.dp, CalsBorder),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = CalsMint.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, CalsMint.copy(alpha = 0.4f)),
                    ) {
                        Text(
                            text = "CALS",
                            color = CalsMint,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                    Text(
                        text = "AI Nutrition & Micros",
                        style = MaterialTheme.typography.labelMedium,
                        color = CalsMuted,
                    )
                }

                Text(
                    text = "Snap your plate. Hit your macros & micros.",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    text = "Adaptive 14-day TDEE, training-aware carbs, USDA micronutrient radar, and two-way Health Connect.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CalsMuted,
                )

                if (BuildConfig.SUPABASE_URL.contains("placeholder.supabase.co")) {
                    Text(
                        text = "Backend not configured yet: provision Supabase via deploy-supabase workflow or build with SUPABASE_URL / SUPABASE_ANON_KEY.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                if (!message.isNullOrBlank()) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CalsMint,
                    )
                }

                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password (6+ chars)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )

                Button(
                    onClick = {
                        if (isSignUp) viewModel.signUp(email, password)
                        else viewModel.signIn(email, password)
                    },
                    enabled = !busy && email.isNotBlank() && password.length >= 6 && !(isSignUp && isTestLab),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp),
                        )
                    } else {
                        Text(if (isSignUp) "Create account" else "Sign in")
                    }
                }

                OutlinedButton(
                    onClick = {
                        CustomTabsIntent.Builder().build()
                            .launchUrl(context, Uri.parse(viewModel.googleOAuthUrl()))
                    },
                    enabled = !busy && !isTestLab,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, CalsBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text("Continue with Google")
                }

                Spacer(Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { isSignUp = !isSignUp }) {
                        Text(
                            text = if (isSignUp) "Have an account? Sign in" else "New here? Sign up",
                            color = CalsMuted,
                        )
                    }
                    TextButton(
                        onClick = {
                            CustomTabsIntent.Builder().build()
                                .launchUrl(context, Uri.parse(PermissionsRationaleActivity.PRIVACY_POLICY_URL))
                        }
                    ) {
                        Text("Privacy", color = CalsMuted)
                    }
                }
            }
        }
    }
}
