package ai.hearth.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import java.io.File

// ---- Hearth palette ----
private val Bg     = Color(0xFF14110E)
private val Panel  = Color(0xFF1C1813)
private val Panel2 = Color(0xFF241F18)
private val Line   = Color(0xFF332B22)
private val Ember  = Color(0xFFFF7A3D)
private val Gold   = Color(0xFFE8A14D)
private val Gold2  = Color(0xFFF4C77E)
private val TextC  = Color(0xFFF3ECE1)
private val Muted  = Color(0xFFA89A86)
private val Muted2 = Color(0xFF7E7261)

class MainActivity : ComponentActivity() {

    private var sharedText by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShare(intent)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Bg, surface = Panel, primary = Ember)) {
                Surface(color = Bg, modifier = Modifier.fillMaxSize()) {
                    HearthApp(incomingShare = sharedText, onShareConsumed = { sharedText = null })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { sharedText = it }
        }
    }
}

@Composable
fun HearthApp(
    vm: ChatViewModel = viewModel(),
    incomingShare: String? = null,
    onShareConsumed: () -> Unit = {}
) {
    when {
        vm.stage != Stage.READY -> SetupScreen(vm)
        vm.screen == Screen.SETTINGS -> SettingsScreen(vm)
        else -> ChatScaffold(vm, incomingShare, onShareConsumed)
    }
}

/* ============================ setup / models ============================ */

@Composable
private fun SetupScreen(vm: ChatViewModel) {
    val context = LocalContext.current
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
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(34.dp))
        Box(
            Modifier.size(58.dp).background(Brush.linearGradient(listOf(Ember, Gold)), RoundedCornerShape(16.dp)),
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

        if (vm.stage == Stage.DOWNLOADING || vm.stage == Stage.LOADING) {
            Text(vm.statusText, color = Gold2, fontSize = 13.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            if (vm.progress >= 0f && vm.stage == Stage.DOWNLOADING) {
                LinearProgressIndicator(
                    progress = { vm.progress },
                    modifier = Modifier.fillMaxWidth().height(7.dp), color = Ember, trackColor = Panel2
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(7.dp), color = Ember, trackColor = Panel2
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "Keep this screen open. The model is saved on your phone, so this only happens once.",
                color = Muted2, fontSize = 12.sp, textAlign = TextAlign.Center, lineHeight = 17.sp
            )
        } else {
            vm.errorText?.let { err ->
                ErrorBox(err) { vm.clearError() }
                Spacer(Modifier.height(16.dp))
            }

            val installed = vm.installedModels()
            if (installed.isNotEmpty()) {
                SectionLabel("On this phone")
                installed.forEach { f ->
                    Box(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp)
                            .background(Panel2, RoundedCornerShape(12.dp))
                            .border(1.dp, Line, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(f.name.removeSuffix(".gguf"), color = TextC, fontSize = 13.5.sp)
                                Text("${f.length() / 1_048_576} MB", color = Muted2, fontSize = 11.sp)
                            }
                            TextButton(onClick = { vm.loadModel(f) }) { Text("Use", color = Gold2, fontSize = 13.sp) }
                            TextButton(onClick = { vm.deleteModel(f) }) { Text("Delete", color = Muted2, fontSize = 13.sp) }
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
            }

            SectionLabel("Download a model")
            vm.catalog.forEach { m ->
                val existing = vm.installedModels().firstOrNull { it.name == m.fileName }
                ModelCard(m, existing != null) {
                    if (existing != null) vm.loadModel(existing) else vm.downloadAndLoad(m)
                }
            }

            Spacer(Modifier.height(18.dp))
            SectionLabel("Or use your own GGUF")
            OutlinedTextField(
                value = customUrl, onValueChange = { customUrl = it },
                placeholder = { Text("Paste a .gguf link", color = Muted2, fontSize = 13.sp) },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                colors = fieldColors()
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { vm.downloadCustom(customUrl) }, modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, Line)
                ) { Text("Download link", color = TextC, fontSize = 13.sp) }
                OutlinedButton(
                    onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, Line)
                ) { Text("Import file", color = TextC, fontSize = 13.sp) }
            }
            Spacer(Modifier.height(24.dp))
            Text(
                "Everything stays on your phone — nothing is uploaded, and no account is needed.",
                color = Muted2, fontSize = 12.sp, textAlign = TextAlign.Center, lineHeight = 17.sp
            )
            Spacer(Modifier.height(30.dp))
        }
    }
}

@Composable
private fun ModelCard(m: ModelInfo, downloaded: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().padding(bottom = 10.dp)
            .background(Panel, RoundedCornerShape(14.dp))
            .border(1.dp, Line, RoundedCornerShape(14.dp)).padding(14.dp)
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
                onClick = onClick, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Ember, contentColor = Color(0xFF241407)),
                shape = RoundedCornerShape(11.dp)
            ) { Text(if (downloaded) "Use this model" else "Download & start", fontWeight = FontWeight.Bold) }
        }
    }
}

/* ============================ chat + drawer ============================ */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatScaffold(vm: ChatViewModel, incomingShare: String?, onShareConsumed: () -> Unit) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = { ChatDrawer(vm) { scope.launch { drawerState.close() } } }
    ) {
        ChatScreen(
            vm = vm,
            incomingShare = incomingShare,
            onShareConsumed = onShareConsumed,
            onOpenDrawer = { scope.launch { drawerState.open() } }
        )
    }
}

@Composable
private fun ChatDrawer(vm: ChatViewModel, close: () -> Unit) {
    var showNewProject by remember { mutableStateOf(false) }
    var newProjectName by remember { mutableStateOf("") }
    var renamingChat by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }

    ModalDrawerSheet(drawerContainerColor = Color(0xFF17130F), drawerContentColor = TextC) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("🔥", fontSize = 20.sp)
                Spacer(Modifier.width(8.dp))
                Text("Hearth AI", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextC)
            }
            Button(
                onClick = { vm.newChat(); close() },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Ember, contentColor = Color(0xFF241407)),
                shape = RoundedCornerShape(11.dp)
            ) { Text("+  New chat", fontWeight = FontWeight.Bold) }

            Spacer(Modifier.height(10.dp))
            LazyColumn(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                vm.projects.forEach { project ->
                    item(key = "p-${project.id}") {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                project.name.uppercase(), color = Gold2, fontSize = 11.sp,
                                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
                            )
                            Text("+", color = Muted, fontSize = 18.sp,
                                modifier = Modifier.clickable { vm.newChat(project.id); close() }.padding(horizontal = 6.dp))
                            if (vm.projects.size > 1) {
                                Text("🗑", color = Muted2, fontSize = 12.sp,
                                    modifier = Modifier.clickable { vm.deleteProject(project.id) }.padding(horizontal = 4.dp))
                            }
                        }
                    }
                    items(project.chats, key = { "c-${it.id}" }) { chat ->
                        val active = chat.id == vm.activeChatId
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp)
                                .background(if (active) Panel2 else Color.Transparent, RoundedCornerShape(9.dp))
                                .clickable { vm.selectChat(project.id, chat.id); close() }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                chat.title, color = if (active) TextC else Muted, fontSize = 13.5.sp,
                                maxLines = 1, modifier = Modifier.weight(1f)
                            )
                            Text("✎", color = Muted2, fontSize = 12.sp,
                                modifier = Modifier.clickable { renamingChat = chat.id; renameText = chat.title }.padding(horizontal = 5.dp))
                            Text("✕", color = Muted2, fontSize = 12.sp,
                                modifier = Modifier.clickable { vm.deleteChat(project.id, chat.id) }.padding(horizontal = 3.dp))
                        }
                    }
                }
            }

            HorizontalDivider(color = Line)
            Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { showNewProject = true }, modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, Line)
                ) { Text("New project", color = TextC, fontSize = 12.5.sp) }
                OutlinedButton(
                    onClick = { vm.screen = Screen.SETTINGS; close() }, modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, Line)
                ) { Text("Settings", color = TextC, fontSize = 12.5.sp) }
            }
        }
    }

    if (showNewProject) {
        InputDialog(
            title = "New project", value = newProjectName, onValueChange = { newProjectName = it },
            onConfirm = { vm.newProject(newProjectName); newProjectName = ""; showNewProject = false; close() },
            onDismiss = { showNewProject = false }
        )
    }
    renamingChat?.let { id ->
        InputDialog(
            title = "Rename chat", value = renameText, onValueChange = { renameText = it },
            onConfirm = { vm.renameChat(id, renameText); renamingChat = null },
            onDismiss = { renamingChat = null }
        )
    }
}

@Composable
private fun ChatScreen(
    vm: ChatViewModel,
    incomingShare: String?,
    onShareConsumed: () -> Unit,
    onOpenDrawer: () -> Unit
) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var showPresets by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    // text shared from another app
    LaunchedEffect(incomingShare) {
        if (!incomingShare.isNullOrBlank()) { input = incomingShare; onShareConsumed() }
    }

    LaunchedEffect(vm.messages.size, vm.messages.lastOrNull()?.content?.length) {
        if (vm.messages.isNotEmpty()) listState.animateScrollToItem(vm.messages.lastIndex)
    }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) input = if (input.isBlank()) spoken else "$input $spoken"
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.attach(uri)
    }

    Column(Modifier.fillMaxSize()) {
        // ---- header ----
        Row(
            Modifier.fillMaxWidth().background(Panel).padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("☰", color = TextC, fontSize = 20.sp,
                modifier = Modifier.clickable { onOpenDrawer() }.padding(horizontal = 8.dp, vertical = 4.dp))
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text("Hearth AI", color = TextC, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(
                    if (vm.isGenerating && vm.liveTps > 0f) "generating · %.1f tok/s".format(vm.liveTps)
                    else "offline · ${vm.modelLabel}",
                    color = Muted2, fontSize = 10.5.sp, maxLines = 1
                )
            }
            Text("⇪", color = Muted, fontSize = 16.sp,
                modifier = Modifier.clickable { shareText(context, vm.exportChat()) }.padding(horizontal = 8.dp))
            Text("⚙", color = Muted, fontSize = 16.sp,
                modifier = Modifier.clickable { vm.screen = Screen.SETTINGS }.padding(horizontal = 6.dp))
        }

        vm.errorText?.let { err ->
            Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) { ErrorBox(err) { vm.clearError() } }
        }

        // ---- messages ----
        if (vm.messages.isEmpty()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(26.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("🔥", fontSize = 34.sp)
                Spacer(Modifier.height(12.dp))
                Text(
                    "Your private AI, fully on this phone.\nNo internet needed — ask anything.",
                    color = Muted2, fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 21.sp
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(vm.messages) { index, msg ->
                    MessageBubble(
                        text = vm.displayOf(index, msg),
                        msg = msg,
                        isLast = index == vm.messages.lastIndex,
                        isGenerating = vm.isGenerating,
                        onCopy = { copyText(context, vm.displayOf(index, msg)) },
                        onSpeak = { vm.speak(msg.content) },
                        onRegenerate = { vm.regenerate() }
                    )
                }
            }
        }

        // ---- attachment chip ----
        if (vm.attachName.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                    .background(Panel2, RoundedCornerShape(10.dp))
                    .border(1.dp, Line, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("📄", fontSize = 13.sp)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(vm.attachName, color = TextC, fontSize = 12.5.sp, maxLines = 1)
                    Text(if (vm.attachBusy) "reading…" else vm.attachNote, color = Muted2, fontSize = 10.5.sp)
                }
                Text("✕", color = Muted, fontSize = 14.sp,
                    modifier = Modifier.clickable { vm.clearAttachment() }.padding(6.dp))
            }
        }

        // ---- presets ----
        if (showPresets) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                vm.presets.forEach { p ->
                    Box(
                        Modifier.background(Panel2, RoundedCornerShape(99.dp))
                            .border(1.dp, Line, RoundedCornerShape(99.dp))
                            .clickable {
                                vm.send(input, p.instruction)
                                input = ""; showPresets = false
                            }
                            .padding(horizontal = 13.dp, vertical = 7.dp)
                    ) { Text(p.label, color = Gold2, fontSize = 12.sp) }
                }
            }
        }

        // ---- input row ----
        Row(
            Modifier.fillMaxWidth().background(Bg).padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconChip("✚", "Presets") { showPresets = !showPresets }
            IconChip("📎", "Attach") { filePicker.launch(arrayOf("*/*")) }
            IconChip("🎤", "Voice") { launchVoice(context, voice) }

            OutlinedTextField(
                value = input, onValueChange = { input = it },
                placeholder = { Text("Message Hearth…", color = Muted2, fontSize = 13.5.sp) },
                modifier = Modifier.weight(1f), maxLines = 4,
                shape = RoundedCornerShape(13.dp), colors = fieldColors()
            )
            Button(
                onClick = {
                    if (vm.isGenerating) vm.stopGenerating()
                    else { vm.send(input); input = "" }
                },
                modifier = Modifier.height(54.dp).widthIn(min = 58.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Ember, contentColor = Color(0xFF241407)),
                shape = RoundedCornerShape(13.dp),
                contentPadding = PaddingValues(horizontal = 10.dp)
            ) { Text(if (vm.isGenerating) "■" else "➤", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        }
    }
}

@Composable
private fun IconChip(label: String, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp, 54.dp).background(Panel, RoundedCornerShape(12.dp))
            .border(1.dp, Line, RoundedCornerShape(12.dp)).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) { Text(label, fontSize = 15.sp) }
}

@Composable
private fun MessageBubble(
    text: String,
    msg: Msg,
    isLast: Boolean,
    isGenerating: Boolean,
    onCopy: () -> Unit,
    onSpeak: () -> Unit,
    onRegenerate: () -> Unit
) {
    val isUser = msg.role == "user"
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
        ) {
            Column(
                Modifier.fillMaxWidth(0.9f)
                    .background(if (isUser) Panel2 else Panel, RoundedCornerShape(14.dp))
                    .border(1.dp, Line, RoundedCornerShape(14.dp))
                    .padding(12.dp)
            ) {
                if (msg.docName.isNotEmpty()) {
                    Text("📄 ${msg.docName}", color = Gold2, fontSize = 11.sp)
                    Spacer(Modifier.height(6.dp))
                }
                if (isUser) {
                    Text(text.ifBlank { "…" }, color = TextC, fontSize = 14.5.sp, lineHeight = 21.sp)
                } else {
                    val blocks = remember(text) { parseMarkdown(text, Gold2, Muted) }
                    if (text.isBlank()) {
                        Text("…", color = Muted2, fontSize = 14.5.sp)
                    } else {
                        blocks.forEach { b ->
                            when (b) {
                                is MdBlock.Text -> Text(b.text, color = TextC, fontSize = 14.5.sp, lineHeight = 21.sp)
                                is MdBlock.Code -> Box(
                                    Modifier.fillMaxWidth().padding(vertical = 6.dp)
                                        .background(Color(0xFF0F0C09), RoundedCornerShape(9.dp))
                                        .border(1.dp, Line, RoundedCornerShape(9.dp))
                                        .horizontalScroll(rememberScrollState()).padding(10.dp)
                                ) {
                                    Text(b.code, color = Gold2, fontSize = 12.5.sp,
                                        fontFamily = FontFamily.Monospace, lineHeight = 18.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // action row under assistant replies
        if (!isUser && text.isNotBlank() && !(isLast && isGenerating)) {
            Row(Modifier.padding(start = 4.dp, top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Copy", color = Muted2, fontSize = 11.sp,
                    modifier = Modifier.clickable { onCopy() }.padding(horizontal = 6.dp, vertical = 3.dp))
                Text("Speak", color = Muted2, fontSize = 11.sp,
                    modifier = Modifier.clickable { onSpeak() }.padding(horizontal = 6.dp, vertical = 3.dp))
                if (isLast) {
                    Text("Regenerate", color = Muted2, fontSize = 11.sp,
                        modifier = Modifier.clickable { onRegenerate() }.padding(horizontal = 6.dp, vertical = 3.dp))
                }
                if (msg.tokensPerSec > 0f) {
                    Text("%.1f tok/s".format(msg.tokensPerSec), color = Muted2.copy(alpha = 0.7f),
                        fontSize = 10.sp, modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
    }
}

/* ============================ settings ============================ */

@Composable
private fun SettingsScreen(vm: ChatViewModel) {
    val s = vm.settings
    var prompt by remember(s.systemPrompt) { mutableStateOf(s.systemPrompt) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(
            Modifier.fillMaxWidth().background(Panel).padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("←", color = TextC, fontSize = 20.sp,
                modifier = Modifier.clickable { vm.screen = Screen.CHAT }.padding(horizontal = 6.dp))
            Text("Settings", color = TextC, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 8.dp))
        }

        Column(Modifier.padding(16.dp)) {
            SectionLabel("Personality")
            Text("Tell the AI how it should behave.", color = Muted2, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = prompt, onValueChange = { prompt = it },
                modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp),
                colors = fieldColors(), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp)
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.updateSettings { it.copy(systemPrompt = prompt) } },
                    colors = ButtonDefaults.buttonColors(containerColor = Ember, contentColor = Color(0xFF241407)),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("Save", fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                OutlinedButton(
                    onClick = { prompt = DEFAULT_SYSTEM; vm.updateSettings { it.copy(systemPrompt = DEFAULT_SYSTEM) } },
                    border = BorderStroke(1.dp, Line)
                ) { Text("Reset", color = Muted, fontSize = 13.sp) }
            }

            Spacer(Modifier.height(22.dp))
            SectionLabel("Replies")

            SliderRow("Creativity (temperature)", s.temperature, 0f, 1.5f,
                "%.2f".format(s.temperature),
                "Low = focused and factual. High = more varied.") {
                vm.updateSettings { st -> st.copy(temperature = it) }
            }
            SliderRow("Longest reply (tokens)", s.maxTokens.toFloat(), 64f, 1024f,
                s.maxTokens.toString(),
                "Shorter replies finish faster on a phone.") {
                vm.updateSettings { st -> st.copy(maxTokens = it.toInt()) }
            }
            SliderRow("Repeat penalty", s.repeatPenalty, 1f, 1.5f,
                "%.2f".format(s.repeatPenalty),
                "Raise this if the model keeps repeating itself.") {
                vm.updateSettings { st -> st.copy(repeatPenalty = it) }
            }
            SliderRow("Messages remembered", s.historyTurns.toFloat(), 2f, 20f,
                s.historyTurns.toString(),
                "More context is smarter but slower, and can overflow a small model.") {
                vm.updateSettings { st -> st.copy(historyTurns = it.toInt()) }
            }

            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Read replies aloud", color = TextC, fontSize = 13.5.sp)
                    Text("Speaks each reply when it finishes.", color = Muted2, fontSize = 11.sp)
                }
                Switch(
                    checked = s.speakReplies,
                    onCheckedChange = { on ->
                        vm.updateSettings { st -> st.copy(speakReplies = on) }
                        if (!on) vm.stopSpeaking()
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Ember, checkedTrackColor = Panel2)
                )
            }

            Spacer(Modifier.height(24.dp))
            SectionLabel("Model")
            Text(vm.modelLabel, color = Muted, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { vm.screen = Screen.CHAT; vm.backToModels() },
                border = BorderStroke(1.dp, Line), modifier = Modifier.fillMaxWidth()
            ) { Text("Change model", color = TextC, fontSize = 13.sp) }

            Spacer(Modifier.height(30.dp))
            Text(
                "Everything runs on this phone. No account, no server, no data leaves the device.",
                color = Muted2, fontSize = 11.5.sp, lineHeight = 17.sp
            )
            Spacer(Modifier.height(30.dp))
        }
    }
}

@Composable
private fun SliderRow(
    label: String, value: Float, min: Float, max: Float,
    display: String, hint: String, onChange: (Float) -> Unit
) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Row {
            Text(label, color = TextC, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(display, color = Gold2, fontSize = 13.sp)
        }
        Slider(
            value = value, onValueChange = onChange, valueRange = min..max,
            colors = SliderDefaults.colors(thumbColor = Ember, activeTrackColor = Gold, inactiveTrackColor = Panel2)
        )
        Text(hint, color = Muted2, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

/* ============================ shared bits ============================ */

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(), color = Gold2, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
    )
}

@Composable
private fun ErrorBox(message: String, onDismiss: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(Color(0x22E87B6B), RoundedCornerShape(12.dp))
            .border(1.dp, Color(0x55E87B6B), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(message, color = Color(0xFFE8A99B), fontSize = 12.5.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
        Text("✕", color = Color(0xFFE8A99B), fontSize = 14.sp,
            modifier = Modifier.clickable { onDismiss() }.padding(start = 8.dp))
    }
}

@Composable
private fun InputDialog(
    title: String, value: String, onValueChange: (String) -> Unit,
    onConfirm: () -> Unit, onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text(title, color = TextC, fontSize = 16.sp) },
        text = {
            OutlinedTextField(
                value = value, onValueChange = onValueChange, singleLine = true,
                colors = fieldColors(), modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("OK", color = Gold2) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted) } }
    )
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Gold, unfocusedBorderColor = Line,
    focusedTextColor = TextC, unfocusedTextColor = TextC,
    focusedContainerColor = Panel, unfocusedContainerColor = Panel,
    cursorColor = Ember
)

/* ============================ helpers ============================ */

private fun copyText(context: Context, text: String) {
    try {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Hearth AI", text))
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    } catch (_: Exception) { }
}

private fun shareText(context: Context, text: String) {
    if (text.isBlank()) { Toast.makeText(context, "Nothing to share yet", Toast.LENGTH_SHORT).show(); return }
    try {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(i, "Share chat"))
    } catch (_: Exception) { }
}

private fun launchVoice(
    context: Context,
    launcher: androidx.activity.result.ActivityResultLauncher<Intent>
) {
    try {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak now")
        }
        launcher.launch(i)
    } catch (e: Exception) {
        Toast.makeText(context, "Voice input isn't available on this phone", Toast.LENGTH_SHORT).show()
    }
}
