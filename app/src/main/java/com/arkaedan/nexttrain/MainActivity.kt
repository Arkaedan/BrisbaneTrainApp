package com.arkaedan.nexttrain

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arkaedan.nexttrain.shortcuts.StationShortcuts
import com.arkaedan.nexttrain.ui.AppViewModel
import com.arkaedan.nexttrain.ui.HomeScreen
import com.arkaedan.nexttrain.ui.StationScreen
import com.arkaedan.nexttrain.ui.theme.NextTrainTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            NextTrainTheme {
                App(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Home-screen and launcher shortcuts open straight to a station. */
    private fun handleIntent(intent: Intent?) {
        intent?.getStringExtra(StationShortcuts.EXTRA_STATION_ID)?.let(vm::openStation)
    }
}

@Composable
private fun App(vm: AppViewModel) {
    val selectedId by vm.selectedStation.collectAsStateWithLifecycle()
    val homeListState = rememberLazyListState()
    val station = selectedId?.let(vm::station)
    if (station != null) {
        BackHandler(onBack = vm::closeStation)
        StationScreen(vm, station, onBack = vm::closeStation)
    } else {
        HomeScreen(vm, homeListState)
    }
}
