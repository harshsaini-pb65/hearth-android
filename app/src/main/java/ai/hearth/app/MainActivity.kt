package ai.hearth.app

import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.File

// ---- Hearth palette ----
private val Bg      = Color(0xFF14110E)
private val Panel   = Color(0xFF1C1813)
private val Panel2  = Color(0xFF241F18)
private val Line    = Color(0xFF332B22)
private val Ember   = Color(0xFFFF7A3D)
private val Gold    = Color(0xFFE8A14D)
private val Gold2   = Color(0xFFF4C77E)
private val TextC   = Color(0xFFF3ECE1)
private val Muted   = Color(0xFFA89A86)
private val Muted2  = Color(0xFF7E7261)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Bg, surface = Panel, primary = Ember)) {
                Surface(color = Bg, modifier = Modifier.fillMaxSize()) { HearthApp() }
            }
        }
    }
}

@Composable
fun HearthApp(vm: ChatViewModel = viewModel()) {
    when (vm.stage) {
        Stage.READY -> ChatScreen(vm)
        else        -> SetupScreen(vm)
    }
}

// ---------------- setup / model picker ----------------
@Composable
private fun SetupScreen(vm: ChatViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var customUrl by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            var name = "imported.gguf"
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0 && c.moveToFirst()) name = c.getString(i)
            }
            vm.importModel(uri, name)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(34.dp))
        Box(
            Modifier.size(58.dp)
                .background(Brush.linearGradient(listOf(Ember, Gold)), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) { Text("🔥", fontSize = 28.sp) }

        Spacer(Modifier.height(14.dp))
        Text("Hearth AI", color = TextC, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "A private AI that runs entirely on your phone. Download a model once — then it works with no internet at all.",
            color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 20.sp
        )
        Spacer(Modifier.height(22.dp))

        when (vm.stage) {
            Stage.DOWNLOADING, Stage.LOADING -> {
                Text(vm.statusText, color = Gold2, fontSize = 13.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                if (vm.progress >= 0f && vm.stage == Stage.DOWNLOADING) {
                    LinearProgressIndicator(
                        progress = { vm.progress },
                        modifier = Modifier.fillMaxWidth().height(7.dp),
                        color = Ember, trackColor = Panel2
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(7.dp),
                        color = Ember, trackColor = Panel2
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    "Keep this screen open. The model is saved on your phone, so this only happens once.",
                    color = Muted2, fontSize = 12.sp, textAlign = TextAlign.Center, lineHeight = 17.sp
                )
            }

            else -> {
                vm.errorText?.let { err ->
                    Box(
                        Modifier.fillMaxWidth()
                            .background(Color(0x22E87B6B), RoundedCornerShape(12.dp))
                            .border(1.dp, Color(0x55E87B6B), RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) { Text(err, color = Color(0xFFE8A99B), fontSize = 13.sp, lineHeight = 18.sp) }
                    Spacer(Modifier.height(16.dp))
                }

                // already-installed models
                val installed = vm.installedModels()
                if (installed.isNotEmpty()) {
                    SectionLabel("On this phone")
                    installed.forEach { f -> InstalledRow(f, onUse = { vm.loadModel(f) }, onDelete = { vm.deleteModel(f) }) }
                    Spacer(Modifier.height(18.dp))
                }

                SectionLabel("Download a model")
                vm.catalog.forEach { m ->
                    ModelCard(m, downloaded = vm.isDownloaded(m)) {
                        val existing: File? = vm.installedModels().firstOrNull { it.name == m.fileName }
                        if (existing != null) vm.loadModel(existing) else vm.downloadAndLoad(m)
                    }
                }

                Spacer(Modifier.height(18.dp))
                SectionLabel("Or use your own GGUF")
                OutlinedTextField(
                    value = customUrl,
                    onValueChange = { customUrl = it },
                    placeholder = { Text("Paste a .gguf link", color = Muted2, fontSize = 13.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions.Default,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Gold, unfocusedBorderColor = Line,
                        focusedTextColor = TextC, unfocusedTextColor = TextC,
                        focusedContainerColor = Panel, unfocusedContainerColor = Panel
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vm.downloadCustom(customUrl) },
                        modifier = Modifier.weight(1f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Line)
                    ) { Text("Download link", color = TextC, fontSize = 13.sp) }
                    OutlinedButton(
                        onClick = { picker.launch(arrayOf("*/*")) },
                        modifier = Modifier.weight(1f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Line)
                    ) { Text("Import file", color = TextC, fontSize = 13.sp) }
                }

                Spacer(Modifier.height(22.dp))
                Text(
                    "Everything stays on your phone — nothing is uploaded, and no account is needed.",
                    color = Muted2, fontSize = 12.sp, textAlign = TextAlign.Center, lineHeight = 17.sp
                )
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(), color = Gold2, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
    )
}

@Composable
private fun ModelCard(m: ModelInfo, downloaded: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().padding(bottom = 10.dp)
            .background(Panel, RoundedCornerShape(14.dp))
            .border(1.dp, Line, RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(m.name, color = TextC, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(if (downloaded) "saved" else m.sizeLabel, color = if (downloaded) Gold2 else Muted2, fontSize = 12.sp)
            }
            Spacer(Modifier.height(4.dp))
            Text(m.note, color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp)
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onClick,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Ember, contentColor = Color(0xFF241407)),
                shape = RoundedCornerShape(11.dp)
            ) { Text(if (downloaded) "Use this model" else "Download & start", fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun InstalledRow(file: File, onUse: () -> Unit, onDelete: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().padding(bottom = 8.dp)
            .background(Panel2, RoundedCornerShape(12.dp))
            .border(1.dp, Line, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(file.name.removeSuffix(".gguf"), color = TextC, fontSize = 13.5.sp)
                Text("${file.length() / 1_048_576} MB", color = Muted2, fontSize = 11.sp)
            }
            TextButton(onClick = onUse) { Text("Use", color = Gold2, fontSize = 13.sp) }
            TextButton(onClick = onDelete) { Text("Delete", color = Muted2, fontSize = 13.sp) }
        }
    }
}

// ---------------- chat ----------------
@Composable
private fun ChatScreen(vm: ChatViewModel) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(vm.messages.size, vm.messages.lastOrNull()?.content?.length) {
        if (vm.messages.isNotEmpty()) listState.animateScrollToItem(vm.messages.lastIndex)
    }

    Column(Modifier.fillMaxSize()) {
        // header
        Row(
            Modifier.fillMaxWidth().background(Panel).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Hearth AI", color = TextC, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("offline · ${vm.modelLabel}", color = Muted2, fontSize = 11.sp, maxLines = 1)
            }
            TextButton(onClick = { vm.newChat() }) { Text("New", color = Gold2, fontSize = 13.sp) }
            TextButton(onClick = { vm.backToModels() }) { Text("Models", color = Muted, fontSize = 13.sp) }
        }

        // messages
        if (vm.messages.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) {
                Text(
                    "🔥\n\nYour private AI, fully on this phone.\nNo internet needed — ask anything.",
                    color = Muted2, fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 22.sp
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(vm.messages) { msg -> MessageBubble(msg) }
            }
        }

        // input
        Row(
            Modifier.fillMaxWidth().background(Bg).padding(12.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Message Hearth…", color = Muted2, fontSize = 14.sp) },
                modifier = Modifier.weight(1f),
                maxLines = 4,
                shape = RoundedCornerShape(13.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Gold, unfocusedBorderColor = Line,
                    focusedTextColor = TextC, unfocusedTextColor = TextC,
                    focusedContainerColor = Panel, unfocusedContainerColor = Panel
                )
            )
            Button(
                onClick = {
                    if (vm.isGenerating) vm.stopGenerating()
                    else { vm.send(input); input = "" }
                },
                modifier = Modifier.height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Ember, contentColor = Color(0xFF241407)),
                shape = RoundedCornerShape(13.dp)
            ) { Text(if (vm.isGenerating) "Stop" else "Send", fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun MessageBubble(msg: ChatMessage) {
    val isUser = msg.role == "user"
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Box(
            Modifier.fillMaxWidth(0.88f)
                .background(if (isUser) Panel2 else Panel, RoundedCornerShape(14.dp))
                .border(1.dp, Line, RoundedCornerShape(14.dp))
                .padding(12.dp)
        ) {
            Text(
                msg.content.ifBlank { "…" },
                color = TextC, fontSize = 14.5.sp, lineHeight = 21.sp
            )
        }
    }
}
