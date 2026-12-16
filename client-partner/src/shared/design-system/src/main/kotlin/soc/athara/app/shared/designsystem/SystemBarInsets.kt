package soc.athara.app.shared.designsystem

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier






@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Modifier.stableStatusBarsPadding(): Modifier = windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Modifier.stableNavigationBarsPadding(): Modifier = windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Modifier.stableSystemBarsPadding(): Modifier = windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility)
