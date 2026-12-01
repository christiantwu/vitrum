package io.github.christiantwu.aevum.share

// Vitrum's side of the setup copy.

/** This app's design, as the other Aevum app is told. */
internal const val DESIGN = "glass"

/** The other Aevum app: Aevum, whose id is this one's with aevum for vitrum (any build suffix carries over). */
internal fun siblingPackage(own: String): String = own.replace(".vitrum", ".aevum")

/**
 * The settings that belong to this app's design: taken from the other app when it has them saved.
 * Aevum keeps the ones from when it had a glass style, so the first copy brings them back.
 */
internal val DESIGN_PREF_KEYS: Set<String> = setOf("glass_icons", "glass_clarity")

/** Vitrum never had themed icons: an install from before the icon theme starts with it off. */
internal const val HAD_THEMED_ICONS = false
