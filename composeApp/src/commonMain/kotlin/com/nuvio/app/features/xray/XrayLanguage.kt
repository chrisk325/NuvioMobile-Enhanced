package com.nuvio.app.features.xray

import androidx.compose.ui.text.intl.Locale

/** The app's language in two letters. The server falls back to English. */
internal fun xrayLanguage(): String = Locale.current.language.lowercase().ifBlank { "en" }
