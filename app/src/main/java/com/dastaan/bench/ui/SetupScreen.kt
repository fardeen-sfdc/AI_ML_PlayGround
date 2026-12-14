package com.dastaan.bench.ui

import android.content.Intent
import android.speech.tts.TextToSpeech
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dastaan.bench.tts.ArabicMode
import com.dastaan.bench.ui.components.AuroraBackground
import com.dastaan.bench.ui.components.GhostButton
import com.dastaan.bench.ui.components.GlassCard
import com.dastaan.bench.ui.components.GradientButton
import com.dastaan.bench.ui.components.Pill
import com.dastaan.bench.ui.components.SectionLabel
import com.dastaan.bench.ui.components.StatusBadge
import com.dastaan.bench.ui.theme.DS
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SetupScreen(vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.refreshUsage() }
    val pickModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importModel(uri)
    }
    AuroraBackground {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                BackRow("Setup", onBack)
                Spacer(Modifier.height(12.dp))

                GlassCard(Modifier.fillMaxWidth()) {
                    SectionLabel("Online reading · Gemini")
                    if (vm.geminiKeySet.value) StatusBadge("Gemini reads the pages", DS.Mint) else StatusBadge("Off · pages read offline", DS.TextDim)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Paste your free API key from aistudio.google.com (Get API key). Pages are sent to Google once; the text is kept on this tablet and the audio is made here.",
                        color = DS.TextDim, style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(10.dp))
                    var keyText by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
                    androidx.compose.material3.OutlinedTextField(
                        value = keyText, onValueChange = { keyText = it.trim() },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        placeholder = { Text(if (vm.geminiKeySet.value) "Key saved · paste a new one to replace" else "AIza…", color = DS.TextDim) },
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            focusedTextColor = DS.Text, unfocusedTextColor = DS.Text,
                            focusedBorderColor = DS.Violet, unfocusedBorderColor = DS.Stroke, cursorColor = DS.Cyan,
                        ),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GradientButton("Save key", { vm.saveGeminiKey(keyText); keyText = "" }, enabled = keyText.length > 20)
                        if (vm.geminiKeySet.value) GhostButton("Test", { vm.testGemini() })
                        if (vm.geminiKeySet.value) GhostButton("Remove", { vm.saveGeminiKey("") })
                    }
                    vm.geminiStatus.value?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = DS.TextDim, style = MaterialTheme.typography.bodySmall)
                    }
                    if (vm.geminiModels.value.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Pill("Auto · share fairly", vm.geminiModel.value == null, { vm.setGeminiModel(null) })
                            vm.geminiModels.value.forEach { m -> Pill(m.displayName, vm.geminiModel.value == m.id, { vm.setGeminiModel(m.id) }) }
                        }
                    }
                    if (vm.geminiUsage.value.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text("Used today (free allowance, resets 1:30 pm India time)", color = DS.TextDim, style = MaterialTheme.typography.bodySmall)
                        vm.geminiUsage.value.forEach { u ->
                            Text("${u.model}   ${u.used} / ${u.limit}" + (u.note?.let { "   · skipped today: $it" } ?: ""),
                                color = if (u.used >= u.limit || u.note != null) DS.Amber else DS.Text, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionLabel("Offline reader (used without a key)")
                    StatusBadge("Built in · UTRNet", DS.Mint)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Pages are read by UTRNet, a model made for printed Nastaliq (IIT Delhi, ICDAR 2023, CC BY-NC 4.0). Nothing to download.",
                        color = DS.TextDim, style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.height(16.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionLabel("Story director (optional)")
                    if (vm.modelName.value != null) StatusBadge("Installed · ${vm.modelName.value}", DS.Mint)
                    else StatusBadge("Not installed", DS.Amber)
                    Spacer(Modifier.height(12.dp))
                    Text("Gemma adds emotion labels to stories.", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Not needed for reading. Religious and guide books use built-in pauses and tone. For stories, import gemma-4-E4B-it.litertlm (about 3.5 GB) from huggingface.co/litert-community.",
                        color = DS.TextDim, style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(16.dp))
                    val progress = vm.importProgress.value
                    if (progress != null) {
                        Text("Importing… ${(progress * 100).toInt()}%", color = DS.TextDim, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = DS.Cyan, trackColor = DS.Surface2)
                    } else {
                        GradientButton(if (vm.modelName.value == null) "Import model file" else "Replace model", { pickModel.launch(arrayOf("*/*")) })
                    }
                    vm.message.value?.let { Spacer(Modifier.height(10.dp)); Text(it, color = DS.TextDim, style = MaterialTheme.typography.bodySmall) }
                }

                Spacer(Modifier.height(16.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionLabel("Accuracy")
                    Text("Extra proof-reading pass", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Gemma already reads each page with understanding: it follows the sentences, picks the word " +
                            "that makes sense and punctuates as it reads. This optional second look adds about 15–25 s per page.",
                        color = DS.TextDim, style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Pill("On", vm.proofread.value, { vm.setProofread(true) })
                        Pill("Off (recommended)", !vm.proofread.value, { vm.setProofread(false) })
                    }
                }

                Spacer(Modifier.height(16.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionLabel("Urdu voice")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (vm.geminiKeySet.value) Pill("Expressive · Gemini (online)", vm.geminiVoice.value, { vm.setGeminiVoice(true) })
                        Pill("Natural · Matcha (built in)", vm.matcha.value && !vm.geminiVoice.value, { vm.setMatcha(true) })
                        vm.urduVoices.forEachIndexed { i, v -> Pill("Google ${i + 1} · ${v.locale.country}", !vm.geminiVoice.value && !vm.matcha.value && vm.urduVoice.value == v.name, { vm.setMatcha(false); vm.setGeminiVoice(false); vm.setUrduVoice(v.name) }) }
                    }
                    if (vm.geminiVoice.value) {
                        Spacer(Modifier.height(10.dp))
                        Text("Who tells the story", color = DS.TextDim, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            com.dastaan.bench.cloud.GeminiVoice.personas.forEach { p -> Pill(p.label, vm.geminiPersona.value == p.id, { vm.setGeminiPersona(p.id) }) }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("Voice (optional: each storyteller already has a fitting one)", color = DS.TextDim, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf("Algenib", "Gacrux", "Sadaltager", "Sulafat", "Vindemiatrix", "Charon", "Achird", "Zubenelgenubi").forEach { n ->
                                Pill(n, vm.geminiVoiceName.value == n && com.dastaan.bench.engine.BookEngine.geminiVoiceOverride, { vm.setGeminiVoiceName(n) })
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Free allowance: about 10 pages a day per Gemini speech model (around 40 pages a day in all). Voiced pages stay on the tablet.", color = DS.TextDim, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Matcha Urdu voice (Apache-2.0) with the Vocos vocoder, fully offline. Tap Re-read on a book to hear it.", color = DS.TextDim, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(20.dp))
                    SectionLabel("Arabic voice (Quran and hadith)")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        vm.arabicVoices.forEachIndexed { i, v -> Pill("Voice ${i + 1}", vm.arabicVoice.value == v.name, { vm.setArabicVoice(v.name) }) }
                    }
                    Spacer(Modifier.height(20.dp))
                    SectionLabel("Arabic passages")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Pill("Arabic voice", vm.arabicMode.value == ArabicMode.ARABIC_VOICE, { vm.setArabicMode(ArabicMode.ARABIC_VOICE) })
                        Pill("Skip, read translation only", vm.arabicMode.value == ArabicMode.SKIP, { vm.setArabicMode(ArabicMode.SKIP) })
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GhostButton("Install voice data", { context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) })
                        GhostButton("Refresh", { scope.launch { vm.loadVoices() } })
                    }
                    Text("Voice changes apply to pages read from now on.", color = DS.TextFaint, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
                }
            }
        }
    }
}
