package com.dastaan.bench.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dastaan.bench.director.Genre
import com.dastaan.bench.ui.components.AuroraBackground
import com.dastaan.bench.ui.components.BookCover
import com.dastaan.bench.ui.components.GhostButton
import com.dastaan.bench.ui.components.GlassCard
import com.dastaan.bench.ui.components.GradientButton
import com.dastaan.bench.ui.components.Pill
import com.dastaan.bench.ui.components.SectionLabel
import com.dastaan.bench.ui.theme.DS
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddBookScreen(vm: AppViewModel, onBack: () -> Unit, onCreated: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf<PickedPdf?>(null) }
    var title by remember { mutableStateOf("") }
    var startPage by remember { mutableIntStateOf(1) }
    var genre by remember { mutableStateOf(Genre.GUIDE) }
    var headStart by remember { mutableFloatStateOf(10f) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching { vm.inspectPdf(uri) }
                .onSuccess { picked = it; title = it.name; error = null }
                .onFailure { error = "Could not open this PDF: ${it.message}" }
        }
    }
    LaunchedEffect(Unit) { pick.launch(arrayOf("application/pdf")) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = DS.Violet, unfocusedBorderColor = DS.Stroke,
        focusedContainerColor = DS.Surface2, unfocusedContainerColor = DS.Surface2,
        cursorColor = DS.Cyan,
    )

    AuroraBackground {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                BackRow("New book", onBack)
                Spacer(Modifier.height(12.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BookCover(title.ifBlank { "د" }, size = 88.dp)
                        Spacer(Modifier.width(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text(picked?.let { "${it.pages} pages" } ?: "No PDF chosen yet",
                                color = DS.TextDim, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(8.dp))
                            GhostButton(if (picked == null) "Choose PDF" else "Choose another", { pick.launch(arrayOf("application/pdf")) })
                        }
                    }
                    error?.let { Spacer(Modifier.height(10.dp)); Text(it, color = DS.Red, style = MaterialTheme.typography.bodySmall) }
                }

                if (picked != null) {
                    Spacer(Modifier.height(16.dp))
                    GlassCard(Modifier.fillMaxWidth()) {
                        SectionLabel("Title")
                        OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), singleLine = true,
                            shape = RoundedCornerShape(16.dp), colors = fieldColors)

                        Spacer(Modifier.height(22.dp))
                        SectionLabel("Start reading at page")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            GhostButton("−", { if (startPage > 1) startPage-- })
                            Text("$startPage", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 24.dp))
                            GhostButton("+", { if (startPage < (picked?.pages ?: 1)) startPage++ })
                            Spacer(Modifier.width(16.dp))
                            Text("Skip the cover and contents pages", color = DS.TextDim, style = MaterialTheme.typography.bodySmall)
                        }

                        Spacer(Modifier.height(22.dp))
                        SectionLabel("What kind of book")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Genre.entries.forEach { g -> Pill(g.label, genre == g, { genre = g }) }
                        }
                        Text(
                            if (genre == Genre.GUIDE) "Calm, respectful narration with weight on headings and rulings."
                            else "Gemma picks an emotion for every line.",
                            color = DS.TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp),
                        )

                        Spacer(Modifier.height(22.dp))
                        SectionLabel("Head start")
                        Text("Start listening after ${headStart.toInt()} pages are ready", style = MaterialTheme.typography.titleMedium)
                        Slider(headStart, { headStart = it }, valueRange = 3f..20f, steps = 16,
                            colors = SliderDefaults.colors(thumbColor = DS.Cyan, activeTrackColor = DS.Violet, inactiveTrackColor = DS.Surface2))
                        Text("The rest is read in the background while you listen.", color = DS.TextDim, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(20.dp))
                    GradientButton(
                        if (busy) "Adding…" else "Start reading",
                        enabled = !busy,
                        onClick = {
                            val p = picked ?: return@GradientButton
                            busy = true
                            scope.launch {
                                runCatching { vm.addBook(p, title, startPage, genre, headStart.toInt()) }
                                    .onSuccess { onCreated(it.id) }
                                    .onFailure { error = it.message; busy = false }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
