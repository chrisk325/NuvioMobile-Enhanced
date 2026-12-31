package com.nuvio.app.features.settings

import com.nuvio.app.features.membership.CosmeticEntitlement

internal enum class AppIconOption(
    val key: String,
    val platformName: String?,
    val entitlement: CosmeticEntitlement? = null,
) {
    GRAPHITE(
        key = "graphite",
        platformName = null,
    ),
    ORIGINAL(
        key = "original",
        platformName = "AppIconOriginal",
    ),
    GOLD(
        key = "gold",
        platformName = "AppIconGold",
        entitlement = CosmeticEntitlement.GOLD_THEME,
    ),
    ARCTIC_BLUE(
        key = "arctic_blue",
        platformName = "AppIconArcticBlue",
    ),
    EMERALD(
        key = "emerald",
        platformName = "AppIconEmerald",
    ),
    ROSE_GOLD(
        key = "rose_gold",
        platformName = "AppIconRoseGold",
    ),
    COPPER(
        key = "copper",
        platformName = "AppIconCopper",
    ),
    ;

    companion object {
        /** The icon the app is installed with, which the platforms report as null. */
        val DEFAULT = GRAPHITE

        fun fromPlatformName(name: String?): AppIconOption =
            entries.firstOrNull { it.platformName == name } ?: DEFAULT
    }
}
