package com.xcluice.dieforwin.ui

import android.content.Context
import android.graphics.Typeface

/**
 * Custom bold tactical display font (Chakra Petch Bold, SIL OFL) bundled in assets/fonts/.
 * Replaces the default Android system font across all menus, buttons, and HUD readouts.
 */
object GameFont {
    @Volatile private var cachedBold: Typeface? = null

    fun bold(context: Context): Typeface {
        cachedBold?.let { return it }
        return synchronized(this) {
            cachedBold ?: try {
                Typeface.createFromAsset(context.assets, "fonts/dieforwin_bold.ttf")
            } catch (_: Throwable) {
                Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }.also { cachedBold = it }
        }
    }
}
