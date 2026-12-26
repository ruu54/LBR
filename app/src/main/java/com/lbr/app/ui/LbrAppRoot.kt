package com.lbr.app.ui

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
import com.lbr.app.data.repository.TaskWithDetails
import com.lbr.app.domain.command.AppCommand
import com.lbr.app.ui.health.ReminderHealthScreen
import com.lbr.app.ui.health.evaluateCoreHealth
import com.lbr.app.ui.home.TaskEditorSheet
import com.lbr.app.ui.home.TasksHomeScreen
import com.lbr.app.ui.live.GeminiLiveAssistantSheet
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
    val placesWithTags by viewModel.placesWithTags.collectAsState()
    val allTags by viewModel.tags.collectAsState()
    val tasksWithDetails by viewModel.tasksWithDetails.collectAsState()
    val habitNotes by viewModel.habitNotes.collectAsState()
    val spokenLogs by viewModel.spokenLogs.collectAsState()
    val routineEvents by viewModel.routineEvents.collectAsState()
    val deliveries by viewModel.deliveries.collectAsState()
    val geofences by viewModel.geofences.collectAsState()
    val hasGeminiKey by viewModel.hasGeminiKey.collectAsState()
    val hasMapsKey by viewModel.hasMapsKey.collectAsState()
    val hasCrashLog by viewModel.hasCrashLog.collectAsState()

    var currentTab by remember { mutableStateOf(LbrTab.TASKS) }
    var overlayRoute by remember { mutableStateOf(LbrOverlayRoute.NONE) }
    var showTaskEditor by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<TaskWithDetails?>(null) }
    var showLiveSheet by remember { mutableStateOf(false) }

    val coreHealth = remember(geofences.size, settings.onboardingCompleted, overlayRoute) {
        evaluateCoreHealth(context, geofences.size)
    }
    val healthLines = remember(coreHealth) {
        coreHealth.map { "${if (it.ok) "OK" else "WARN"} | ${it.title}: ${it.detail}" }
    }
    val healthAllGood = remember(coreHealth) {
        coreHealth.take(3).all { it.ok }
    }

    if (!settings.onboardingCompleted) {
        OnboardingScreen(
            settings = settings,
            hasGeminiKey = hasGeminiKey,
            placeCount = placesWithTags.size,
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
                hasCrashLog = hasCrashLog,
                onBack = { overlayRoute = LbrOverlayRoute.NONE },
                onTestReminder = viewModel::testReminderWithIdentity,
                onTestVoice = viewModel::testVoiceWithIdentity,
                onResyncGeofences = viewModel::resyncGeofences,
                onOpenM0Lab = { overlayRoute = LbrOverlayRoute.M0_LAB },
                onExportDebugLog = viewModel::exportDebugLog,
                onBuildDebugLog = viewModel::buildDebugLogReport,
                onClearDebugLogs = viewModel::clearDebugLogs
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
                            tasks = tasksWithDetails,
                            allPlaces = placesWithTags,
                            placeCount = placesWithTags.size,
                            healthAllGood = healthAllGood,
                            onOpenReminderHealth = { overlayRoute = LbrOverlayRoute.REMINDER_HEALTH },
                            onOpenSettings = { currentTab = LbrTab.SETTINGS },
                            onAddTask = {
                                editingTask = null
                                showTaskEditor = true
                            },
                            onEditTask = { task ->
                                editingTask = task
                                showTaskEditor = true
                            },
                            onCompleteTask = viewModel::completeTask,
                            onReopenTask = viewModel::reopenTask,
                            onTestTriggerTask = viewModel::testTriggerTask,
                            onOpenLiveAssistant = { showLiveSheet = true }
                        )

                        LbrTab.MAP -> MapPlacesScreen(
                            settings = settings,
                            placesWithTags = placesWithTags,
                            allTags = allTags,
                            onSearchPlaces = viewModel::searchPlaces,
                            onUpdateDefaultRadius = { outer, inner ->
                                viewModel.executeCommand(AppCommand.SetRadius(outer, inner))
                            },
                            onSavePlaceWithTags = viewModel::savePlaceWithTags,
                            onDeletePlace = viewModel::deletePlace,
                            onCreateTag = viewModel::createTag,
                            onDeleteTag = viewModel::deleteTag
                        )

                        LbrTab.MEMORY -> MemoryRoutineScreen(
                            settings = settings,
                            habitNotes = habitNotes,
                            spokenLogs = spokenLogs,
                            routineEvents = routineEvents,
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
                            onSetVoiceOutputMode = viewModel::setVoiceOutputMode,
                            onPickAvatarUri = viewModel::saveAvatarFromUri,
                            onRemoveAvatar = viewModel::removeAvatar,
                            onSaveGeminiKey = viewModel::saveGeminiKey,
                            onClearGeminiKey = viewModel::clearGeminiKey,
                            onTestGeminiKey = viewModel::testGeminiConnection,
                            onSaveMapsKey = viewModel::saveMapsKey,
                            onClearMapsKey = viewModel::clearMapsKey,
                            onOpenReminderHealth = { overlayRoute = LbrOverlayRoute.REMINDER_HEALTH },
                            onOpenM0Lab = { overlayRoute = LbrOverlayRoute.M0_LAB },
                            hasCrashLog = hasCrashLog,
                            onExportDebugLog = { viewModel.exportDebugLog(healthLines) },
                            onCopyDebugLog = { viewModel.buildDebugLogReport(healthLines) },
                            onClearDebugLogs = viewModel::clearDebugLogs,
                            onExportJson = viewModel::exportLocalJsonSummary,
                            onResetOnboarding = viewModel::resetOnboarding,
                            onDeleteAllData = viewModel::deleteAllLocalData
                        )
                    }
                }
            }

            if (showTaskEditor) {
                TaskEditorSheet(
                    existing = editingTask,
                    places = placesWithTags,
                    tags = allTags,
                    onDismiss = { showTaskEditor = false; editingTask = null },
                    onSave = { task, checklist, placeIds, tagIds ->
                        viewModel.saveTask(task, checklist, placeIds, tagIds)
                        showTaskEditor = false
                        editingTask = null
                    },
                    onDelete = { taskId ->
                        viewModel.deleteTask(taskId)
                        showTaskEditor = false
                        editingTask = null
                    }
                )
            }

            if (showLiveSheet) {
                GeminiLiveAssistantSheet(
                    settings = settings,
                    apiKey = viewModel.getGeminiApiKey(),
                    sessionClient = viewModel.liveSessionClient,
                    onSaveDraftNow = viewModel::saveDraftAndSync,
                    onOpenSettings = { currentTab = LbrTab.SETTINGS },
                    onDismiss = { showLiveSheet = false }
                )
            }
        }
    }
}
