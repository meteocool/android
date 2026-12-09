package com.meteocool.ui

import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.meteocool.R

/**
 * An inflater for a tab's views under the tabs' Material 3 overlay. The app theme stays Material
 * Components, so a fragment, whose views the activity's own inflater makes, has to ask for it.
 */
fun LayoutInflater.forTabs(): LayoutInflater = cloneInContext(ContextThemeWrapper(context, R.style.ThemeOverlay_Meteocool_Tabs))

/**
 * Pads a tab's root for the status bar and the sides. The bottom is the navigation bar's own business:
 * the tab container withholds the system bars' bottom from its tabs ([MeteocoolActivity]).
 */
fun View.padForTopBars() {
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val bars: Insets = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        view.updatePadding(left = bars.left, top = bars.top, right = bars.right)
        insets
    }
    // A tab is added after the first dispatch, so it asks for the insets itself.
    ViewCompat.requestApplyInsets(this)
}
