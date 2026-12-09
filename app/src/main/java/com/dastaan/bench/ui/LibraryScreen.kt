package com.dastaan.bench.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dastaan.bench.engine.BookEngine
import com.dastaan.bench.library.Book
import com.dastaan.bench.ui.components.AuroraBackground
import com.dastaan.bench.ui.components.BookCover
import com.dastaan.bench.ui.components.GhostButton
import com.dastaan.bench.ui.components.GlassCard
import com.dastaan.bench.ui.components.GradientButton
import com.dastaan.bench.ui.components.LeadBar
import com.dastaan.bench.ui.components.ProgressRing
import com.dastaan.bench.ui.components.StatusBadge
import com.dastaan.bench.ui.theme.DS

@Composable
fun LibraryScreen(vm: AppViewModel, onOpen: (String) -> Unit, onAdd: () -> Unit, onSetup: () -> Unit, onLabs: () -> Unit) {
    val production by BookEngine.production.collectAsState()
    val playback by BookEngine.playback.collectAsState()
    AuroraBackground {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(340.dp),
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(24.dp, 20.dp, 24.dp, 120.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Dastaan",
                            style = MaterialTheme.typography.displaySmall.copy(brush = DS.brand),
                        )
                        Text("Books that speak · Urdu · Hindi · on-device", color = DS.TextDim, style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("Labs", color = DS.TextDim, style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.clip(CircleShape).clickable(onClick = onLabs).padding(12.dp))
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(DS.Surface2).clickable(onClick = onSetup),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Settings, contentDescription = "Setup", tint = DS.Text) }
                }
            }

            if (vm.modelName.value == null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    GlassCard {
                        StatusBadge("One-time setup", DS.Amber)
                        Spacer(Modifier.height(12.dp))
                        Text("Bring the reader onto your tablet", style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Import the Gemma model once. After that, every book is read and voiced right here, fully offline.",
                            color = DS.TextDim, style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(16.dp))
                        GradientButton("Set up the reader", onSetup)
                    }
                }
            }

            if (vm.books.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { EmptyLibrary(onAdd) }
            } else {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("Your library", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
                }
                items(vm.books, key = { it.id }) { book ->
                    val p = production[book.id] ?: BookEngine.productionOf(book.id)
                    val heard = if (playback.bookId == book.id) playback.page else book.lastPage
                    BookCard(book, p.ready, p.workingPage, p.running, heard) { onOpen(book.id) }
                }
            }
        }
        Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.BottomEnd) {
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(DS.brand).clickable(onClick = onAdd),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Add, contentDescription = "Add book", tint = Color.White, modifier = Modifier.size(30.dp)) }
        }
    }
}

@Composable
private fun EmptyLibrary(onAdd: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), padding = 32.dp) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            ProgressRing(0.68f, size = 140.dp, stroke = 10.dp) {
                Text("د", style = TextStyle(brush = DS.brand, fontSize = 56.sp))
            }
            Spacer(Modifier.height(20.dp))
            Text("Your first audiobook is one PDF away", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(6.dp))
            Text("Add an Urdu or Hindi book. Start listening after the first pages, while the rest is read in the background.",
                color = DS.TextDim, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(20.dp))
            GradientButton("Add a book", onAdd)
        }
    }
}

@Composable
private fun BookCard(book: Book, ready: Set<Int>, working: Int?, running: Boolean, heard: Int, onClick: () -> Unit) {
    val total = book.pageCount - book.startPage + 1
    val readyCount = ready.count { it >= book.startPage }
    GlassCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BookCover(book.title, size = 84.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text("${book.genre.label} · ${book.pageCount} pages", color = DS.TextDim, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                when {
                    readyCount >= total -> StatusBadge("Ready to listen", DS.Mint)
                    running -> StatusBadge("Reading page ${working ?: "…"}", DS.Amber, pulsing = true)
                    else -> StatusBadge("$readyCount of $total pages ready", DS.TextDim)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        LeadBar(book.startPage, book.pageCount, heard, ready, working, height = 6.dp)
    }
}

@Composable
fun BackRow(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        GhostButton("←  Back", onBack)
        Spacer(Modifier.width(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
