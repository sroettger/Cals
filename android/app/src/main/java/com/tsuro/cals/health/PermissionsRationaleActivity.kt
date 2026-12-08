package com.tsuro.cals.health

import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tsuro.cals.ui.theme.CalsBackground
import com.tsuro.cals.ui.theme.CalsBorder
import com.tsuro.cals.ui.theme.CalsMuted
import com.tsuro.cals.ui.theme.CalsSurface
import com.tsuro.cals.ui.theme.CalsTheme

/**
 * Mandatory Health Connect Permissions Rationale & Privacy Policy screen (Android 13 & Android 14+).
 */
class PermissionsRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        setContent {
            CalsTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = CalsBackground) {
                    RationaleContent(onClose = { finish() })
                }
            }
        }
    }

    companion object {
        const val PRIVACY_POLICY_URL = "https://sroettger.github.io/Cals/privacy/"
    }
}

@Composable
private fun RationaleContent(onClose: () -> Unit) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "How Cals uses Health Connect",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Cals connects to Android Health Connect only for permissions you explicitly grant, so your calorie, macro, and hydration targets adapt to your real training and recovery.",
            style = MaterialTheme.typography.bodyMedium,
            color = CalsMuted,
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = CalsSurface),
            border = BorderStroke(1.dp, CalsBorder),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Read permissions", fontWeight = FontWeight.SemiBold)
                Text(
                    "• Weight: smooths daily scale fluctuations (14-day EWMA) to compute your adaptive TDEE.\n" +
                        "• Exercise, Steps & Active calories: detects training days and adjusts carbohydrate targets.\n" +
                        "• Sleep, Resting HR & HRV: surfaces recovery context on your daily deck.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CalsMuted,
                )
                Spacer(Modifier.height(4.dp))
                Text("Write permissions", fontWeight = FontWeight.SemiBold)
                Text(
                    "• Nutrition & Hydration: writes meals (calories, macros, vitamins, minerals) and drinks you log in Cals back to Health Connect.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CalsMuted,
                )
            }
        }

        Text(
            text = "Health Connect data is never used for advertising, never sold, and can be revoked anytime in Health Connect or deleted via Settings → Delete Account & Data.",
            style = MaterialTheme.typography.bodySmall,
            color = CalsMuted,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = {
                    CustomTabsIntent.Builder().build()
                        .launchUrl(context, Uri.parse(PermissionsRationaleActivity.PRIVACY_POLICY_URL))
                },
                modifier = Modifier.weight(1f),
            ) {
                Text("Full Privacy Policy")
            }
            Button(
                onClick = onClose,
                modifier = Modifier.weight(1f),
            ) {
                Text("Done")
            }
        }
    }
}
