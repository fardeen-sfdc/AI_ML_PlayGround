package com.dastaan.bench.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dastaan.bench.ui.theme.DS

/** Screens: "library", "add", "setup", "labs", or "book:<id>". */
@Composable
fun AppRoot(vm: AppViewModel, labs: @Composable () -> Unit) {
    var screen by rememberSaveable { mutableStateOf("library") }
    BackHandler(enabled = screen != "library") { screen = "library"; vm.refresh() }
    AnimatedContent(
        screen,
        transitionSpec = { (fadeIn() + slideInHorizontally { it / 12 }) togetherWith fadeOut() },
        label = "screen",
    ) { s ->
        when {
            s == "library" -> LibraryScreen(
                vm,
                onOpen = { screen = "book:$it" },
                onAdd = { screen = "add" },
                onSetup = { screen = "setup" },
                onLabs = { screen = "labs" },
            )
            s == "add" -> AddBookScreen(vm, onBack = { screen = "library" }, onCreated = { screen = "book:$it" })
            s == "setup" -> SetupScreen(vm, onBack = { screen = "library"; vm.refresh() })
            s == "labs" -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.statusBarsPadding().padding(16.dp)) { BackRow("Labs · Phase 0 tests") { screen = "library" } }
                labs()
            }
            s.startsWith("book:") -> ListenScreen(vm, s.removePrefix("book:"), onBack = { screen = "library"; vm.refresh() })
        }
    }
}
