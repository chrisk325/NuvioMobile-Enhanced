package com.nuvio.app.features.usenet

/**
 * The memory target handed to the Usenet engine. The engine sizes its read-ahead window from it
 * (two articles per provider connection, roughly 2 MiB of budget each, less 48 MiB of headroom),
 * so the former 144 MiB held any account above about 30 connections to a fraction of its
 * bandwidth. Devices under [LARGE_BUDGET_MIN_DEVICE_MB] keep the former, smaller targets.
 */
internal object UsenetEngineMemory {
    const val LARGE_BUDGET_MIN_DEVICE_MB = 3 * 1024
    const val LARGEST_BUDGET_MIN_DEVICE_MB = 4 * 1024

    fun memoryMiB(profile: String, deviceMemoryMb: Int): Int {
        if (deviceMemoryMb < LARGE_BUDGET_MIN_DEVICE_MB) {
            return when (profile) {
                UsenetConfiguration.PROFILE_LOW_MEMORY -> 96
                UsenetConfiguration.PROFILE_THROUGHPUT -> 224
                else -> 144
            }
        }
        return when (profile) {
            UsenetConfiguration.PROFILE_LOW_MEMORY -> 128
            UsenetConfiguration.PROFILE_THROUGHPUT ->
                if (deviceMemoryMb >= LARGEST_BUDGET_MIN_DEVICE_MB) 512 else 320
            else -> 320
        }
    }
}
