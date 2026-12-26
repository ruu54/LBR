package com.lbr.app.domain.sync

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Plug-in boundary for the future unified personal Firebase Memory Hub
 * (shared across LBR, ChatGPT Custom GPT Actions/MCP, and other AI clients).
 * Default M1 binding is strictly local/offline NoOpLocalMemorySync.
 */
interface MemorySyncAdapter {
    val isConfigured: Boolean
    val providerName: String
    suspend fun syncNow(): Result<Int>
}

@Singleton
class NoOpLocalMemorySync @Inject constructor() : MemorySyncAdapter {
    override val isConfigured: Boolean = false
    override val providerName: String = "Local-Only (Firebase Hub Planned)"
    override suspend fun syncNow(): Result<Int> = Result.success(0)
}
