package com.meteocool.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.meteocool.R

/** The system bars and the cutout: what a screen's content keeps clear of. */
val screenInsets: WindowInsets
    @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)

/** The way out of a screen, at the start of its bar: an arrow back, or a cross where leaving drops what was set. */
enum class Leave(val icon: Int, val label: Int) {
    BACK(R.drawable.ic_arrow_back, R.string.action_back),
    CLOSE(R.drawable.ic_close, android.R.string.cancel),
}

/**
 * A screen of its own over the map: the bar with its [title], and its content
 * on the darker background that lets the groups on it stand out. A [large]
 * title folds into the bar as the content scrolls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(
    title: String,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
    leave: Leave = Leave.BACK,
    large: Boolean = false,
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val state = rememberTopAppBarState()
    val scroll = if (large) TopAppBarDefaults.exitUntilCollapsedScrollBehavior(state) else TopAppBarDefaults.pinnedScrollBehavior(state)
    val background = MaterialTheme.colorScheme.surfaceContainer
    val colors = TopAppBarDefaults.topAppBarColors(
        containerColor = background,
        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    )
    val navigation = @Composable {
        IconButton(onClick = onLeave) { Icon(painterResource(leave.icon), stringResource(leave.label)) }
    }
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            if (large) LargeTopAppBar({ Text(title) }, navigationIcon = navigation, colors = colors, scrollBehavior = scroll)
            else TopAppBar({ Text(title) }, navigationIcon = navigation, colors = colors, scrollBehavior = scroll)
        },
        bottomBar = bottomBar,
        containerColor = background,
        contentWindowInsets = screenInsets,
        content = content,
    )
}
