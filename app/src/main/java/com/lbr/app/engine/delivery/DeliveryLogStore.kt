package com.lbr.app.engine.delivery

import com.lbr.app.domain.model.DeliveryChannel
import com.lbr.app.domain.model.DeliveryOutcome
import com.lbr.app.domain.model.DeliveryRecord
import com.lbr.app.engine.diagnostics.AppDebugLogStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * In-memory M0 delivery & diagnostics log (backed by Room reminder_deliveries table in M1/M3).
 */
object DeliveryLogStore {
    private const val MAX_ENTRIES = 250
    private val _records = MutableStateFlow<List<DeliveryRecord>>(emptyList())
    val records: StateFlow<List<DeliveryRecord>> = _records.asStateFlow()

    private val _proximityStatus = MutableStateFlow("Idle (passive)")
    val proximityStatus: StateFlow<String> = _proximityStatus.asStateFlow()

    fun record(
        label: String,
        channel: DeliveryChannel,
        outcome: DeliveryOutcome,
        detail: String,
        latencyMs: Long? = null
    ) {
        val entry = DeliveryRecord(
            id = UUID.randomUUID().toString(),
            timestampMs = System.currentTimeMillis(),
            label = label,
            channel = channel,
            outcome = outcome,
            detail = detail,
            latencyMs = latencyMs
        )
        _records.update { listOf(entry) + it.take(MAX_ENTRIES - 1) }
        if (outcome != DeliveryOutcome.DELIVERED) {
            AppDebugLogStore.w("Delivery", "$label | ${channel.name} | ${outcome.name} | $detail")
        }
    }

    fun updateProximityStatus(status: String) {
        _proximityStatus.value = status
    }

    fun formatPlainTextReport(
        healthLines: List<String>,
        deviceSummary: String
    ): String {
        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        return buildString {
            appendLine("LBR M0 Feasibility Report")
            appendLine("Device: $deviceSummary")
            appendLine("Proximity: ${_proximityStatus.value}")
            appendLine()
            appendLine("=== REMINDER HEALTH ===")
            healthLines.forEach { appendLine(it) }
            appendLine()
            appendLine("=== EVENTS (${_records.value.size}) ===")
            _records.value.forEach { rec ->
                val ts = timeFmt.format(Date(rec.timestampMs))
                val latency = rec.latencyMs?.let { "${it}ms" } ?: "-"
                appendLine("[$ts] ${rec.label} | ${rec.channel.name} | ${rec.outcome.name} | $latency | ${rec.detail}")
            }
        }.trimEnd()
    }

    fun clear() {
        _records.value = emptyList()
    }
}
