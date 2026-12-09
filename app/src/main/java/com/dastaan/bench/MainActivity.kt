package com.dastaan.bench

import android.content.Intent
import android.os.Bundle
import android.speech.tts.Voice
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dastaan.bench.tts.ArabicMode

class MainActivity : ComponentActivity() {
    private val benchVm: BenchViewModel by viewModels()
    private val appVm: com.dastaan.bench.ui.AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent {
            com.dastaan.bench.ui.theme.DastaanTheme {
                com.dastaan.bench.ui.AppRoot(appVm) { BenchLabs(benchVm) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        appVm.refresh()
    }
}

/** The original Phase 0 test screens, kept under "Labs". */
@Composable
fun BenchLabs(vm: BenchViewModel) {
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(Modifier.fillMaxSize().statusBarsPadding()) { BenchScreen(vm) }
    }
}

@OptIn(ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun BenchScreen(vm: BenchViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val pickBook = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            // Some file pickers don't offer a lasting permission; reading still works for this session.
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            vm.setBook(uri)
        }
    }
    val pickModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importModel(uri)
    }
    val busy = vm.busy.value

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Dastaan Bench · Phase 0", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Tests on-device OCR, the Director and offline voices on your own pages. Everything runs on this device.",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (busy != null) {
            Text("Working: $busy", style = MaterialTheme.typography.labelLarge)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        Step("1 · Book and model") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickBook.launch(arrayOf("application/pdf")) }, enabled = busy == null) { Text("Pick book PDF") }
                OutlinedButton(onClick = { pickModel.launch(arrayOf("*/*")) }, enabled = busy == null) { Text("Import model (.litertlm)") }
            }
            val bookOk = vm.bookUri.value != null && vm.bookPages.value > 0
            Text(
                if (bookOk) "✓ Book: ${vm.bookName.value} · ${vm.bookPages.value} pages"
                else "✗ Book: not chosen yet. Tap Pick book PDF.",
                color = if (bookOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            val modelName = vm.modelPath.value?.substringAfterLast('/')
            Text(
                when {
                    modelName == null -> "✗ Model: not imported yet."
                    vm.modelLoaded.value -> "✓ Model: $modelName (loaded)"
                    else -> "• Model: $modelName (imported, tap Load model)"
                },
                color = if (vm.modelLoaded.value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = vm.useGpu.value, onCheckedChange = { vm.useGpu.value = it })
                Text("Use GPU")
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = vm::loadModel, enabled = busy == null && vm.modelPath.value != null) { Text("Load model") }
                OutlinedButton(onClick = vm::quickCheck, enabled = busy == null && vm.modelLoaded.value) { Text("Quick model check") }
                OutlinedButton(onClick = vm::unloadModel, enabled = busy == null && vm.modelLoaded.value) { Text("Unload") }
            }
        }

        Step("2 · Read pages (OCR)") {
            OutlinedTextField(
                value = vm.pagesText.value, onValueChange = { vm.pagesText.value = it },
                label = { Text("Pages, e.g. 7,14 or 7-12") }, singleLine = true,
            )
            Text("Lines per band: ${vm.linesPerBand.value.toInt()}  (smaller = bigger letters for the model, slower)")
            Slider(value = vm.linesPerBand.value, onValueChange = { vm.linesPerBand.value = it }, valueRange = 1f..12f, steps = 10)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = vm::runGemmaOcr, enabled = busy == null) { Text("Urdu OCR (Gemma)") }
                OutlinedButton(onClick = vm::runOcrSweep, enabled = busy == null) { Text("Compare 4/2/1 lines") }
                OutlinedButton(onClick = vm::runMlKitOcr, enabled = busy == null) { Text("Hindi OCR (ML Kit)") }
            }
            Rtl(vm.ocrText.value)
        }

        Step("3 · Director (performance script)") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.dastaan.bench.director.Genre.entries.forEach { g ->
                    FilterChip(selected = vm.genre.value == g, onClick = { vm.genre.value = g }, label = { Text(g.label) })
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.runDirector(true) }, enabled = busy == null) { Text("Direct with Gemma") }
                OutlinedButton(onClick = { vm.runDirector(false) }, enabled = busy == null) { Text("Direct with rules") }
            }
            Text("Without OCR results, page 7's reference text is used.", style = MaterialTheme.typography.bodySmall)
            Rtl(vm.scriptPreview.value)
        }

        Step("4 · Voices") {
            OutlinedButton(onClick = { context.startActivity(vm.installVoiceDataIntent()) }) { Text("Install voice data (Urdu, Arabic, Hindi)") }
            VoicePicker("Urdu voice", vm.urduVoices, vm.urduVoice.value, vm::describe) { vm.urduVoice.value = it }
            VoicePicker("Arabic voice", vm.arabicVoices, vm.arabicVoice.value, vm::describe) { vm.arabicVoice.value = it }
            Text("Hindi voices installed: ${vm.hindiVoices.size}")
            Text("Arabic passages:")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ArabicMode.entries.forEach { m ->
                    FilterChip(selected = vm.arabicMode.value == m, onClick = { vm.arabicMode.value = m }, label = {
                        Text(when (m) { ArabicMode.ARABIC_VOICE -> "Arabic voice"; ArabicMode.URDU_VOICE -> "Urdu voice"; ArabicMode.SKIP -> "Skip" })
                    })
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = vm::renderPerformance, enabled = busy == null) { Text("Render performance") }
                OutlinedButton(onClick = vm::prosodyDemo, enabled = busy == null) { Text("Emotion demo") }
                OutlinedButton(onClick = { vm.play(vm.lastAudio.value) }, enabled = vm.lastAudio.value != null) { Text("Play") }
                OutlinedButton(onClick = vm::stop) { Text("Stop") }
            }
            OutlinedButton(onClick = vm::reloadVoices) { Text("Refresh voice list") }
        }

        Step("5 · Report") {
            Button(onClick = { context.startActivity(Intent.createChooser(vm.shareIntent(), "Share bench results")) }) {
                Text("Share results (report, text, audio)")
            }
            Text("Files are also in: ${vm.outDir.absolutePath}", style = MaterialTheme.typography.bodySmall)
            vm.log.take(60).forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
        }
    }
}

@Composable
private fun Step(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Rtl(text: String) {
    if (text.isBlank()) return
    Text(
        text,
        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Rtl, fontSize = 18.sp, lineHeight = 34.sp),
    )
}

@OptIn(ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun VoicePicker(
    label: String,
    voices: List<Voice>,
    selected: Voice?,
    describe: (Voice) -> String,
    onPick: (Voice) -> Unit,
) {
    Text("$label: " + (selected?.let(describe) ?: "none installed"))
    if (voices.size > 1) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            voices.forEach { v ->
                FilterChip(selected = v == selected, onClick = { onPick(v) }, label = { Text(v.name.takeLast(18)) })
            }
        }
    }
}
