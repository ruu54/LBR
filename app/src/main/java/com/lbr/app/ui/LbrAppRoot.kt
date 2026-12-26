package com.lbr.app.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.lbr.app.domain.command.AppCommand
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.ui.health.ReminderHealthScreen
import com.lbr.app.ui.health.evaluateCoreHealth
import com.lbr.app.ui.home.TasksHomeScreen
import com.lbr.app.ui.m0.M0FeasibilityLabScreen
import com.lbr.app.ui.map.MapPlacesScreen
import com.lbr.app.ui.memory.MemoryRoutineScreen
import com.lbr.app.ui.onboarding.OnboardingScreen
import com.lbr.app.ui.settings.SettingsScreen
import com.lbr.app.ui.theme.LocalLbrPalette

private enum class LbrTab(val label: String, val icon: ImageVector) {
    TASKS("Tasks", Icons.Filled.CheckCircle),
    MAP("Map", Icons.Filled.Map),
    MEMORY("Memory", Icons.Filled.Psychology),
    SETTINGS("Settings", Icons.Filled.Settings)
}

private enum class LbrOverlayRoute {
    NONE,
    REMINDER_HEALTH,
    M0_LAB
}

@Composable
fun LbrAppRoot(viewModel: LbrAppViewModel) {
    val context = LocalContext.current
    val palette = LocalLbrPalette.current
    val settings by viewModel.settings.collectAsState()
    val places by viewModel.places.collectAsState()
    val tasks by viewModel.tasks.collectAsState()
    val habitNotes by viewModel.habitNotes.collectAsState()
    val spokenLogs by viewModel.spokenLogs.collectAsState()
    val deliveries by viewModel.deliveries.collectAsState()
    val geofences by viewModel.geofences.collectAsState()
    val hasGeminiKey by viewModel.hasGeminiKey.collectAsState()
    val hasMapsKey by viewModel.hasMapsKey.collectAsState()

    var currentTab by remember { mutableStateOf(LbrTab.TASKS) }
    var overlayRoute by remember { mutableStateOf(LbrOverlayRoute.NONE) }

    val coreHealth = remember(geofences.size, settings.onboardingCompleted, overlayRoute) {
        evaluateCoreHealth(context, geofences.size)
    }
    val healthAllGood = remember(coreHealth) {
        coreHealth.take(3).all { it.ok }
    }

    if (!settings.onboardingCompleted) {
        OnboardingScreen(
            settings = settings,
            hasGeminiKey = hasGeminiKey,
            placeCount = places.size,
            onUpdateSettings = viewModel::updateSettings,
            onPickAvatarUri = viewModel::saveAvatarFromUri,
            onRemoveAvatar = viewModel::removeAvatar,
            onPinAnchorHere = viewModel::pinAnchorPlace,
            onSaveGeminiKey = viewModel::saveGeminiKey,
            onFinish = viewModel::completeOnboarding
        )
        return
    }

    when (overlayRoute) {
        LbrOverlayRoute.REMINDER_HEALTH -> {
            ReminderHealthScreen(
                settings = settings,
                geofences = geofences,
                deliveries = deliveries,
                onBack = { overlayRoute = LbrOverlayRoute.NONE },
                onTestReminder = viewModel::testReminderWithIdentity,
                onTestVoice = viewModel::testVoiceWithIdentity,
                onOpenM0Lab = { overlayRoute = LbrOverlayRoute.M0_LAB }
            )
        }

        LbrOverlayRoute.M0_LAB -> {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { overlayRoute = LbrOverlayRoute.REMINDER_HEALTH }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = palette.textPrimary
                        )
                    }
                    Text(
                        text = "Back to Reminder Health",
                        color = palette.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Box(modifier = Modifier.weight(1f)) {
                    M0FeasibilityLabScreen()
                }
            }
        }

        LbrOverlayRoute.NONE -> {
            Scaffold(
                containerColor = palette.canvas,
                bottomBar = {
                    NavigationBar(containerColor = palette.surface) {
                        LbrTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label, fontSize = 12.sp) }
                            )
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    when (currentTab) {
                        LbrTab.TASKS -> TasksHomeScreen(
                            settings = settings,
                            tasks = tasks,
                            placeCount = places.size,
                            healthAllGood = healthAllGood,
                            onOpenReminderHealth = { overlayRoute = LbrOverlayRoute.REMINDER_HEALTH },
                            onOpenSettings = { currentTab = LbrTab.SETTINGS },
                            onAddManualHint = {
                                Toast.makeText(context, "Manual task editor arrives in Milestone M2", Toast.LENGTH_SHORT).show()
                            },
                            onLiveMicHint = {
                                Toast.makeText(
                                    context,
                                    "${settings.identity.companionName}'s Live Voice & Settings control arrives in M5",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        )

                        LbrTab.MAP -> MapPlacesScreen(
                            settings = settings,
                            places = places,
                            onUpdateDefaultRadius = { outer, inner ->
                                viewModel.executeCommand(AppCommand.SetRadius(outer, inner))
                            },
                            onPinPlace = viewModel::pinAnchorPlace,
                            onDeletePlace = viewModel::deletePlace
                        )

                        LbrTab.MEMORY -> MemoryRoutineScreen(
                            settings = settings,
                            habitNotes = habitNotes,
                            spokenLogs = spokenLogs,
                            syncProviderName = viewModel.memorySyncAdapter.providerName,
                            onToggleRoutineLearning = { enabled ->
                                viewModel.executeCommand(
                                    AppCommand.SetFeatureToggle("routine_learning", enabled, confirmed = true)
                                )
                            },
                            onAddHabitNote = viewModel::addHabitNote,
                            onDeleteHabitNote = viewModel::softDeleteHabitNote
                        )

                        LbrTab.SETTINGS -> SettingsScreen(
                            settings = settings,
                            hasGeminiKey = hasGeminiKey,
                            hasMapsKey = hasMapsKey,
                            healthAllGood = healthAllGood,
                            onUpdateSettings = viewModel::updateSettings,
                            onPickAvatarUri = viewModel::saveAvatarFromUri,
                            onRemoveAvatar = viewModel::removeAvatar,
                            onSaveGeminiKey = viewModel::saveGeminiKey,
                            onClearGeminiKey = viewModel::clearGeminiKey,
                            onSaveMapsKey = viewModel::saveMapsKey,
                            onClearMapsKey = viewModel::clearMapsKey,
                            onOpenReminderHealth = { overlayRoute = LbrOverlayRoute.REMINDER_HEALTH },
                            onOpenM0Lab = { overlayRoute = LbrOverlayRoute.M0_LAB },
                            onExportJson = viewModel::exportLocalJsonSummary,
                            onResetOnboarding = viewModel::resetOnboarding,
                            onDeleteAllData = viewModel::deleteAllLocalData
                        )
                    }
                }
            }
        }
    }
}
