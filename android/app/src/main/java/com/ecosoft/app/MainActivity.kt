package com.ecosoft.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.ecosoft.app.core.designsystem.theme.EcoAppAppearance
import com.ecosoft.app.core.navigation.EcoNavHost
import com.ecosoft.app.core.session.SessionManager
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var sessionManager: SessionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        captureDeepLink(intent)
        setContent {
            EcoAppAppearance {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    EcoNavHost()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        captureDeepLink(intent)
    }

    /** Deep links received without a session are parked until login (D2-T11). */
    private fun captureDeepLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "ecosoft" || data.host != "reports") return
        val reportId = data.pathSegments.singleOrNull() ?: return
        if (reportId.matches(ReportIdPattern)) sessionManager.offerReportDeepLink(reportId)
    }

    private companion object {
        val ReportIdPattern = Regex("[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}")
    }
}
