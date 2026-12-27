package com.nuvio.app.features.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.FloatingNavigationBar
import com.nuvio.app.core.ui.glass.LiquidGlassEffectDefaults
import com.nuvio.app.core.ui.glass.LiquidGlassEffectSettings
import com.nuvio.app.core.ui.glass.LiquidGlassStyle
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.FloatingNavigationItem
import com.nuvio.app.AppScreenTab
import com.nuvio.app.TabletFloatingTopBar
import com.nuvio.app.core.ui.NuvioClassicNavigationBar
import com.nuvio.app.core.ui.NuvioNavBarScrollState
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.verticalGlideScroll
import com.nuvio.app.features.shorts.ShortsTabIcon
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun NavigationBarPreview(
    style: NavBarStyle,
    isTablet: Boolean,
    glowEnabled: Boolean,
    position: NavBarPosition = NavBarPosition.BOTTOM,
    tabletLayout: Boolean = false,
    floatingBarEffects: LiquidGlassEffectSettings = LiquidGlassEffectDefaults.floatingBar,
    selectionLensEffects: LiquidGlassEffectSettings = LiquidGlassEffectDefaults.selectionLens,
    scrollBounceTrigger: Int = 0,
    scrollBounceDirection: Float = 0f,
    defaultIconColorOverride: Color? = null,
    glassStyle: LiquidGlassStyle = LiquidGlassStyle.Default,
) {
    val tokens = MaterialTheme.nuvio
    val previewBackdrop = rememberNuvioBackdrop()
    val tabletClassic = style == NavBarStyle.CLASSIC && (isTablet || tabletLayout)
    val topPill = isTablet
    val pillOnTop = topPill || (style != NavBarStyle.CLASSIC && position == NavBarPosition.TOP)
    val barScrollState = remember(style, topPill) {
        NuvioNavBarScrollState().apply {
            if (topPill || style == NavBarStyle.COMPACT) collapse()
        }
    }
    // The classic and the floating bar do not share all of their tabs.
    var selectedIndex by remember(style == NavBarStyle.CLASSIC) { mutableIntStateOf(0) }
    @Composable
    fun item(index: Int, label: StringResource, icon: ImageVector? = null, drawable: DrawableResource? = null, detached: Boolean = false) =
        FloatingNavigationItem(
            label = stringResource(label),
            selected = selectedIndex == index,
            onClick = { selectedIndex = index },
            icon = icon,
            drawable = drawable,
            detached = detached,
        )
    val home = item(0, Res.string.compose_nav_home, icon = Icons.Default.Home)
    val library = item(2, Res.string.compose_nav_library, drawable = Res.drawable.sidebar_library)
    val items = if (style == NavBarStyle.CLASSIC && !topPill) {
        listOf(
            home,
            item(1, Res.string.compose_nav_search, drawable = Res.drawable.sidebar_search),
            library,
            item(3, Res.string.compose_nav_profile, icon = Icons.Default.Person),
        )
    } else {
        listOf(
            home,
            item(4, Res.string.compose_nav_shorts, icon = ShortsTabIcon),
            library,
            item(1, Res.string.compose_nav_search, drawable = Res.drawable.sidebar_search, detached = true),
        )
    }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Box(
            Modifier.fillMaxWidth()
                .height(156.dp)
                .clip(tokens.shapes.card),
        ) {
            Column(
                Modifier.matchParentSize()
                    .nuvioBackdropSource(previewBackdrop)
                    .then(if (!topPill && style == NavBarStyle.ADAPTIVE) Modifier.nestedScroll(barScrollState.nestedScrollConnection) else Modifier)
                    .verticalGlideScroll(rememberScrollState())
                    .background(tokens.colors.surfaceCard)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                repeat(3) { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        repeat(3) { column ->
                            Box(
                                Modifier.weight(1f).height(72.dp).clip(tokens.shapes.compactCard)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                tokens.colors.accent.copy(alpha = 0.25f + (row + column) * 0.12f),
                                                tokens.colors.surfacePopover,
                                            ),
                                        ),
                                    ),
                            )
                        }
                    }
                }
            }
            if (tabletClassic) {
                val previewTabs = listOf(AppScreenTab.Home, AppScreenTab.Search, AppScreenTab.Library, AppScreenTab.Settings)
                TabletFloatingTopBar(
                    selectedTab = previewTabs[selectedIndex],
                    showLiveTv = false,
                    onTabSelected = { tab -> previewTabs.indexOf(tab).takeIf { it >= 0 }?.let { selectedIndex = it } },
                    onProfileSelected = {},
                    onAddProfileRequested = {},
                    modifier = Modifier.align(Alignment.TopCenter),
                    topInset = 12.dp,
                )
            } else if (style == NavBarStyle.CLASSIC && !topPill) {
                NuvioClassicNavigationBar(
                    Modifier.align(Alignment.BottomCenter).background(tokens.colors.background),
                ) {
                    items.forEach { item ->
                        if (item.icon != null) {
                            NavItem(item.selected, item.onClick, item.icon, item.label)
                        } else if (item.drawable != null) {
                            NavItem(item.selected, item.onClick, item.drawable, item.label)
                        }
                    }
                }
            } else {
                FloatingNavigationBar(
                    items = items,
                    modifier = Modifier.align(if (pillOnTop) Alignment.TopCenter else Alignment.BottomCenter)
                        .then(if (topPill) Modifier.widthIn(max = 416.dp) else Modifier),
                    scrollState = barScrollState,
                    backdrop = previewBackdrop,
                    contentPadding = PaddingValues(vertical = 16.dp),
                    compactSize = topPill,
                    glowEnabled = glowEnabled,
                    liquidGlassBarEffects = floatingBarEffects,
                    liquidGlassSelectionEffects = selectionLensEffects,
                    inlineLabels = tabletLayout,
                    defaultIconColorOverride = defaultIconColorOverride,
                    glassStyle = glassStyle,
                    foldsWhenCollapsed = !topPill && style == NavBarStyle.ADAPTIVE,
                    scrollBounceTrigger = scrollBounceTrigger,
                    scrollBounceDirection = scrollBounceDirection,
                )
            }
        }
        Text(
            text = stringResource(
                if (!topPill && style == NavBarStyle.ADAPTIVE) Res.string.settings_nav_bar_preview_hint
                else Res.string.settings_nav_bar_preview_tap_hint,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textMuted,
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp),
        )
    }
}

internal class NavigationPreviewScrollBounceGate {
    private var wasAwayFromTop = false

    fun onScrollabilityChanged(canScrollBackward: Boolean): Float? {
        if (canScrollBackward == wasAwayFromTop) return null
        wasAwayFromTop = canScrollBackward
        return if (canScrollBackward) 1f else -1f
    }
}
