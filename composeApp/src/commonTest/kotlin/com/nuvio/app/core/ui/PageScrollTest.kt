package com.nuvio.app.core.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class PageScrollTest {
    @Test
    fun `values are held while scrolling and only the newest follows`() = runTest {
        val scrolling = mutableStateOf(false)
        val source = MutableStateFlow(1)
        val seen = mutableListOf<Int>()
        backgroundScope.launch {
            source.heldWhileScrolling({ scrolling.value }) { _, next -> next == 0 }.collect { seen += it }
        }
        runCurrent()
        assertEquals(listOf(1), seen)

        scrolling.value = true
        source.value = 2
        runCurrent()
        source.value = 3
        runCurrent()
        assertEquals(listOf(1), seen)

        scrolling.value = false
        Snapshot.sendApplyNotifications()
        runCurrent()
        assertEquals(listOf(1, 3), seen)

        scrolling.value = true
        source.value = 0
        runCurrent()
        assertEquals(listOf(1, 3, 0), seen)
    }
}
