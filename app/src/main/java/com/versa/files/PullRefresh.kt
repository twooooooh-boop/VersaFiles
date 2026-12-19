package com.versa.files

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pull down to reload, the same gesture the folder lists use. The spinner stays while [busy] is true
 * and for at least a moment, so quick reloads still show that something happened.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PullRefresh(
    busy: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier.fillMaxSize(),
    content: @Composable () -> Unit
) {
    var pulling by remember { mutableStateOf(false) }
    val busyNow by rememberUpdatedState(busy)
    val scope = rememberCoroutineScope()
    LaunchedEffect(busy) { if (!busy) pulling = false }
    PullToRefreshBox(
        isRefreshing = pulling,
        onRefresh = {
            pulling = true
            onRefresh()
            scope.launch {
                delay(700)
                if (!busyNow) pulling = false
            }
        },
        modifier = modifier
    ) {
        content()
    }
}
