package com.lbr.app.engine.delivery

import com.lbr.app.domain.model.DeliveryChannel
import com.lbr.app.domain.model.DeliveryOutcome
import com.lbr.app.domain.model.DeliveryRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/**
 * In-memory M0 delivery & diagnostics log (backed by Room reminder_deliveries table in M1/M3).
 */
object DeliveryLogStore {
    private const val MAX_ENTRIES = 100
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
    }

    fun updateProximityStatus(status: String) {
        _proximityStatus.value = status
    }

    fun clear() {
        _records.value = emptyList()
    }
}
