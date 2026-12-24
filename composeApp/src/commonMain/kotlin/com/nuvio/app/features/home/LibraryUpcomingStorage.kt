package com.nuvio.app.features.home

/** Persists the upcoming releases found for library titles, per profile, across app launches. */
internal expect object LibraryUpcomingStorage {
    fun loadPayload(): String?
    fun savePayload(payload: String)
}
