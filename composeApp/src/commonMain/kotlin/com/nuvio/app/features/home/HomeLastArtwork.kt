package com.nuvio.app.features.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The artwork Home showed last, for the pages that take their colours from it. Null until it showed any. */
internal object HomeLastArtwork {
    var url: String? by mutableStateOf(null)
}
