package com.dastaan.bench.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dastaan.bench.engine.BookEngine
import com.dastaan.bench.engine.PlayerCommand
import com.dastaan.bench.library.ReadyPage
import com.dastaan.bench.ui.components.AuroraBackground
import com.dastaan.bench.ui.components.BookCover
import com.dastaan.bench.ui.components.GhostButton
import com.dastaan.bench.ui.components.GlassCard
import com.dastaan.bench.ui.components.GradientButton
import com.dastaan.bench.ui.components.LeadBar
import com.dastaan.bench.ui.components.PauseGlyph
import com.dastaan.bench.ui.components.PlayGlyph
import com.dastaan.bench.ui.components.ProgressRing
import com.dastaan.bench.ui.components.RoundIconButton
import com.dastaan.bench.ui.components.SectionLabel
import com.dastaan.bench.ui.components.StatTile
import com.dastaan.bench.ui.components.StatusBadge
import com.dastaan.bench.ui.components.Waveform
import com.dastaan.bench.ui.theme.DS
import com.dastaan.bench.ui.theme.UrduText
import kotlin.math.roundToInt

@Composable
fun ListenScreen(vm: AppViewModel, bookId: String, onBack: () -> Unit) {
    LaunchedEffect(bookId) { vm.open(bookId) }
    val book = vm.books.firstOrNull { it.id == bookId } ?: BookEngine.store.get(bookId) ?: return
    val all by BookEngine.production.collectAsState()
    val pb by BookEngine.playback.collectAsState()
    val prod = all[bookId] ?: BookEngine.productionOf(bookId)
    val mine = pb.bookId == bookId
    val currentPage = if (mine) pb.page else book.lastPage
    val total = book.pageCount - book.startPage + 1
    val readyAhead = prod.ready.count { it >= currentPage }
    val aheadOfListener = prod.ready.count { it > currentPage }
    var started by remember(bookId) { mutableStateOf(false) }
    val headStartReached = readyAhead >= minOf(book.headStart, book.pageCount - currentPage + 1)
    val inPlayer = mine && (pb.playing || pb.waiting || started || pb.positionMs > 0)

    // Begin playback by itself once the head start is reached.
    LaunchedEffect(headStartReached, mine) {
        if (headStartReached && !started && mine && !pb.playing) {
            started = true
            vm.command(PlayerCommand.Play)
        }
    }

    var page by remember { mutableStateOf<ReadyPage?>(null) }
    LaunchedEffect(currentPage, prod.ready.contains(currentPage)) { page = BookEngine.store.loadPage(bookId, currentPage) }

    AuroraBackground {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 820.dp).fillMaxWidth()) {
                BackRow(book.title, onBack)
                Spacer(Modifier.height(12.dp))

                prod.error?.let { err ->
                    GlassCard(Modifier.fillMaxWidth()) {
                        StatusBadge("Reading stopped", DS.Red)
                        Spacer(Modifier.height(8.dp))
                        Text(err, color = DS.TextDim, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(12.dp))
                        GradientButton("Try again", { vm.resumeReading(bookId) })
                    }
                    Spacer(Modifier.height(16.dp))
                }

                AnimatedContent(inPlayer, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "hero") { playerMode ->
                    if (!playerMode) {
                        HeadStartHero(
                            ready = readyAhead, target = book.headStart, stage = prod.stage, running = prod.running,
                            avgPrepareMs = prod.avgPrepareMs,
                            onStartNow = { started = true; vm.command(PlayerCommand.Play) },
                        )
                    } else {
                        NowPlaying(book.title, currentPage, pb.playing, pb.waiting, page, pb.positionMs)
                    }
                }

                Spacer(Modifier.height(20.dp))
                Controls(pb.playing, pb.speed, enabled = prod.ready.isNotEmpty(),
                    onToggle = { started = true; vm.command(if (pb.playing) PlayerCommand.Pause else PlayerCommand.Play) },
                    onBack15 = { vm.command(PlayerCommand.SeekBy(-15_000)) },
                    onFwd15 = { vm.command(PlayerCommand.SeekBy(15_000)) },
                    onSpeed = { s -> vm.command(PlayerCommand.Speed(s)) })

                Spacer(Modifier.height(20.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel("Reading ahead")
                        Spacer(Modifier.weight(1f))
                        if (prod.running) StatusBadge(prod.stage, DS.Amber, pulsing = true)
                        else StatusBadge(if (prod.ready.size >= total) "All pages ready" else "Paused", if (prod.ready.size >= total) DS.Mint else DS.TextDim)
                    }
                    Spacer(Modifier.height(6.dp))
                    LeadBar(book.startPage, book.pageCount, currentPage, prod.ready, prod.workingPage)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Legend(Color.White, "Heard"); Legend(DS.Cyan, "Ready"); Legend(DS.Amber, "Reading now")
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatTile("$aheadOfListener", "pages ahead of you", Modifier.weight(1f), DS.Cyan)
                        StatTile(minutes(aheadOfListener * prod.avgAudioMs), "of audio ready", Modifier.weight(1f))
                        StatTile(if (prod.avgPrepareMs > 0) "${(prod.avgPrepareMs / 1000.0).roundToInt()} s" else "–", "to prepare a page", Modifier.weight(1f))
                    }
                    val suggestion = BookEngine.suggestedHeadStart(prod, book.pageCount - currentPage, pb.speed)
                    if (suggestion != null && suggestion > book.headStart && prod.avgPrepareMs > prod.avgAudioMs / pb.speed) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "This tablet prepares pages a little slower than you listen at ${pb.speed}×. " +
                                "A head start of $suggestion pages avoids any pauses.",
                            color = DS.Amber, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (prod.running) GhostButton("Pause reading", { vm.pauseReading() })
                        else if (prod.ready.size < total) GradientButton("Resume reading", { vm.resumeReading(bookId) })
                    }
                }

                Spacer(Modifier.height(20.dp))
                SectionLabel("Pages")
                PageStrip(book.startPage, book.pageCount, currentPage, prod.ready, prod.workingPage) { p ->
                    started = true; vm.command(PlayerCommand.Jump(p))
                }

                Spacer(Modifier.height(28.dp))
                SectionLabel("Download audio")
                val save = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.CreateDocument("audio/mp4"),
                ) { uri -> if (uri != null) vm.exportAudio(bookId, uri) }
                val voiced = prod.ready.size
                Text(
                    if (voiced == 0) "Nothing voiced yet. You can download as soon as the first page is ready."
                    else "$voiced pages voiced so far (${vm.ranges(prod.ready.sorted())}). Download them now as one audio file, or later when more are ready.",
                    color = DS.TextDim, style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(10.dp))
                GradientButton(
                    if (vm.exporting.value) "Preparing…" else "Download $voiced pages (M4A)",
                    { save.launch(vm.exportFileName(bookId)) },
                    enabled = voiced > 0 && !vm.exporting.value,
                )
                vm.exportStatus.value?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = DS.TextDim, style = MaterialTheme.typography.bodySmall)
                }

                Spacer(Modifier.height(28.dp))
                SectionLabel("Book")
                var confirm by remember { mutableStateOf<String?>(null) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton("Re-read with latest settings", { confirm = "reread" })
                    GhostButton("Remove from library", { confirm = "remove" })
                }
                confirm?.let { what ->
                    Spacer(Modifier.height(12.dp))
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(
                            if (what == "reread") "Prepared pages will be read again from page ${book.startPage} with the current settings. Your listening position stays."
                            else "This removes the book and all its prepared audio from the tablet.",
                            color = DS.TextDim, style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GradientButton(if (what == "reread") "Re-read" else "Remove", {
                                confirm = null
                                if (what == "reread") vm.rereadBook(bookId) else { vm.command(PlayerCommand.Pause); vm.deleteBook(bookId); onBack() }
                            })
                            GhostButton("Cancel", { confirm = null })
                        }
                    }
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

@Composable
private fun HeadStartHero(ready: Int, target: Int, stage: String, running: Boolean, avgPrepareMs: Long, onStartNow: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), padding = 28.dp) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            ProgressRing(ready / target.toFloat(), size = 230.dp) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$ready / $target", style = MaterialTheme.typography.displaySmall)
                    Text("pages ready", color = DS.TextDim, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(20.dp))
            val left = (target - ready).coerceAtLeast(0)
            Text(
                when {
                    avgPrepareMs > 0 && left > 0 -> "Ready in about ${minutes(left * avgPrepareMs)}"
                    left > 0 -> "Getting your head start ready"
                    else -> "Starting…"
                },
                style = MaterialTheme.typography.headlineSmall,
            )
            Spacer(Modifier.height(6.dp))
            Text(if (running) stage else "Waiting to start", color = DS.TextDim, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(20.dp))
            GhostButton("Start listening now", onStartNow, enabled = ready > 0)
        }
    }
}

@Composable
private fun NowPlaying(title: String, page: Int, playing: Boolean, waiting: Boolean, ready: ReadyPage?, positionMs: Long) {
    GlassCard(Modifier.fillMaxWidth(), padding = 24.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BookCover(title, size = 56.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Page $page", style = MaterialTheme.typography.titleLarge)
                Text(title, color = DS.TextDim, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            if (waiting) StatusBadge("Preparing next page…", DS.Amber, pulsing = true)
            else if (playing) StatusBadge("Playing", DS.Mint, pulsing = true)
            else StatusBadge("Paused", DS.TextDim)
        }
        Spacer(Modifier.height(20.dp))
        Waveform(playing && !waiting)
        Spacer(Modifier.height(20.dp))

        // Current sentence, with the one before and after, in Nastaliq.
        val idx = ready?.let { r ->
            r.offsetsMs.indices.lastOrNull { i -> r.offsetsMs[i] in 0..positionMs } ?: 0
        } ?: -1
        val lines = ready?.utterances ?: emptyList()
        Column(Modifier.fillMaxWidth().heightIn(min = 200.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (idx < 0 || lines.isEmpty()) {
                Text("…", style = UrduText.copy(color = DS.TextFaint))
            } else {
                lines.getOrNull(idx - 1)?.let { Text(it.text, style = UrduText.copy(fontSize = 17.sp, lineHeight = 36.sp, color = DS.TextFaint), maxLines = 2) }
                Spacer(Modifier.height(8.dp))
                AnimatedContent(idx, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "line") { i ->
                    Text(lines.getOrNull(i)?.text ?: "", style = UrduText, modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(8.dp))
                lines.getOrNull(idx + 1)?.let { Text(it.text, style = UrduText.copy(fontSize = 17.sp, lineHeight = 36.sp, color = DS.TextFaint), maxLines = 2) }
            }
        }
    }
}

@Composable
private fun Controls(playing: Boolean, speed: Float, enabled: Boolean, onToggle: () -> Unit, onBack15: () -> Unit, onFwd15: () -> Unit, onSpeed: (Float) -> Unit) {
    val speeds = listOf(0.9f, 1f, 1.15f, 1.3f)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        RoundIconButton(onBack15, size = 58.dp, enabled = enabled) { Text("−15", style = MaterialTheme.typography.labelLarge) }
        Spacer(Modifier.width(24.dp))
        RoundIconButton(onToggle, size = 84.dp, filled = true, enabled = enabled) {
            if (playing) PauseGlyph(30.dp) else PlayGlyph(32.dp)
        }
        Spacer(Modifier.width(24.dp))
        RoundIconButton(onFwd15, size = 58.dp, enabled = enabled) { Text("+15", style = MaterialTheme.typography.labelLarge) }
        Spacer(Modifier.width(24.dp))
        RoundIconButton({ onSpeed(speeds[(speeds.indexOf(speed).coerceAtLeast(0) + 1) % speeds.size]) }, size = 58.dp) {
            Text("${if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()}×", style = MaterialTheme.typography.labelLarge, color = DS.Cyan)
        }
    }
}

@Composable
private fun PageStrip(start: Int, end: Int, current: Int, ready: Set<Int>, working: Int?, onJump: (Int) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(current) { state.animateScrollToItem((current - start - 3).coerceAtLeast(0)) }
    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items((start..end).toList()) { p ->
            val shape = RoundedCornerShape(14.dp)
            val isReady = p in ready
            Box(
                Modifier.size(52.dp).clip(shape)
                    .background(
                        when {
                            p == current -> DS.brand
                            isReady -> Brush.linearGradient(listOf(DS.Surface2, DS.Surface2))
                            else -> Brush.linearGradient(listOf(DS.Surface, DS.Surface))
                        },
                    )
                    .border(1.dp, if (p == working) DS.Amber else if (isReady) DS.Violet.copy(alpha = 0.45f) else DS.Stroke, shape)
                    .clickable { onJump(p) },
                contentAlignment = Alignment.Center,
            ) {
                Text("$p", color = when { p == current -> Color.White; isReady -> DS.Text; else -> DS.TextFaint },
                    style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, color = DS.TextDim, style = MaterialTheme.typography.bodySmall)
    }
}

private fun minutes(ms: Long): String {
    if (ms <= 0) return "–"
    val m = (ms / 60000.0).roundToInt()
    return if (m < 1) "<1 min" else if (m < 60) "$m min" else "${m / 60} h ${m % 60} min"
}
