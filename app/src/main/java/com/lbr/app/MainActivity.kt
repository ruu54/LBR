package com.lbr.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.hilt.navigation.compose.hiltViewModel
import com.lbr.app.engine.delivery.ReminderDeliveryEngine
import com.lbr.app.ui.LbrAppRoot
import com.lbr.app.ui.LbrAppViewModel
import com.lbr.app.ui.theme.LbrTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ReminderDeliveryEngine.ensureChannels(this)
        enableEdgeToEdge()
        setContent {
            val viewModel: LbrAppViewModel = hiltViewModel()
            val settings by viewModel.settings.collectAsState()
            LbrTheme(
                darkTheme = settings.useDarkTheme,
                accentColor = Color(settings.identity.accentHex)
            ) {
                Box(modifier = Modifier.safeDrawingPadding()) {
                    LbrAppRoot(viewModel = viewModel)
                }
            }
        }
    }
}
