package com.lbr.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import com.lbr.app.engine.delivery.ReminderDeliveryEngine
import com.lbr.app.ui.m0.M0FeasibilityLabScreen
import com.lbr.app.ui.theme.LbrTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ReminderDeliveryEngine.ensureChannels(this)
        enableEdgeToEdge()
        setContent {
            LbrTheme {
                Box(modifier = Modifier.safeDrawingPadding()) {
                    M0FeasibilityLabScreen()
                }
            }
        }
    }
}
