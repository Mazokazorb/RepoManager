package com.mazokazorb.repomanager.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mazokazorb.repomanager.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class DetailTab(val label: String) {
    GENERAL("Geral"),
    FILES("Arquivos"),
    ACTIONS("Actions"),
    RELEASES("Releases")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepoDetailScreen(
    repo: GitHubRepo,
    token: String,
    api: GitHubApiClient,
    onBack: () -> Unit,
    onRepoUpdated: (GitHubRepo) -> Unit,
    onRequestDelete: () -> Unit,
    onMessage: (String) -> Unit
) {
    BackHandler { onBack() }

    var selectedTab by remember { mutableStateOf(DetailTab.GENERAL) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(repo.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${if (repo.isPrivate) "Privado" else "Público"} • ${repo.defaultBranch}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = selectedTab.ordinal) {
                DetailTab.entries.forEach { tab ->
                    Tab(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        text = { Text(tab.label, maxLines = 1) }
                    )
                }
            }

            when (selectedTab) {
                DetailTab.GENERAL -> GeneralTab(
                    repo = repo,
                    token = token,
                    api = api,
                    onRepoUpdated = onRepoUpdated,
                    onRequestDelete = onRequestDelete,
                    onMessage = onMessage
                )
                DetailTab.FILES -> FilesExplorerTab(
                    repo = repo,
                    token = token,
                    api = api,
                    onMessage = onMessage
                )
                DetailTab.ACTIONS -> ActionsTab(
                    repo = repo,
                    token = token,
                    api = api,
                    onMessage = onMessage
                )
                DetailTab.RELEASES -> ReleasesTab(
                    repo = repo,
                    token = token,
                    api = api,
                    onMessage = onMessage
                )
            }
        }
    }
}

@Composable
private fun GeneralTab(
    repo: GitHubRepo,
    token: String,
    api: GitHubApiClient,
    onRepoUpdated: (GitHubRepo) -> Unit,
    onRequestDelete: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var pagesInfo by remember { mutableStateOf<GitHubPagesInfo?>(null) }
    var busyText by remember { mutableStateOf<String?>(null) }
    var showEditDialog by remember { mutableStateOf(false) }

    LaunchedEffect(repo.id) {
        api.getPagesInfo(token, repo.ownerLogin, repo.name).onSuccess { pagesInfo = it }
    }

    val multiFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                busyText = "Enviando ${uris.size} arquivo(s)..."
                val items = withContext(Dispatchers.IO) { FilePickerUtils.readUrisAsFiles(context, uris) }
                var okCount = 0
                for (item in items) {
                    val res = api.uploadOrUpdateFile(
                        token = token,
                        owner = repo.ownerLogin,
                        repo = repo.name,
                        branch = repo.defaultBranch,
                        path = item.relativePath,
                        bytes = item.bytes,
                        commitMessage = "Upload ${item.relativePath} via RepoManager"
                    )
                    if (res.isSuccess) okCount++
                }
                busyText = null
                onMessage("$okCount de ${items.size} arquivo(s) enviados!")
            }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            scope.launch {
                busyText = "Lendo pasta..."
                val items = withContext(Dispatchers.IO) { FilePickerUtils.readTreeAsFiles(context, treeUri) }
                var okCount = 0
                items.forEachIndexed { idx, item ->
                    busyText = "Enviando ${idx + 1}/${items.size}: ${item.relativePath}"
                    val res = api.uploadOrUpdateFile(
                        token = token,
                        owner = repo.ownerLogin,
                        repo = repo.name,
                        branch = repo.defaultBranch,
                        path = item.relativePath,
                        bytes = item.bytes,
                        commitMessage = "Upload ${item.relativePath} via RepoManager"
                    )
                    if (res.isSuccess) okCount++
                }
                busyText = null
                onMessage("$okCount de ${items.size} arquivo(s) enviados da pasta!")
            }
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (busyText != null) {
            item {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                Text(busyText!!, style = MaterialTheme.typography.bodySmall)
            }
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Metadados do Repositório", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Text("Descrição: ${repo.description.ifBlank { "Sem descrição" }}", style = MaterialTheme.typography.bodyMedium)
                    Text("Site (homepage): ${repo.homepage.ifBlank { "Não definido" }}", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showEditDialog = true }, enabled = busyText == null) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Renomear / Editar")
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    busyText = "Alterando visibilidade..."
                                    api.updateRepository(token, repo.ownerLogin, repo.name, isPrivate = !repo.isPrivate)
                                        .onSuccess {
                                            onRepoUpdated(it)
                                            onMessage("Agora é ${if (it.isPrivate) "Privado" else "Público"}!")
                                        }
                                        .onFailure { onMessage(it.message ?: "Erro ao atualizar") }
                                    busyText = null
                                }
                            },
                            enabled = busyText == null
                        ) {
                            Text(if (repo.isPrivate) "Tornar Público" else "Tornar Privado")
                        }
                    }
                }
            }
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Enviar Arquivos / Pasta", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { multiFilePicker.launch(arrayOf("*/*")) },
                            enabled = busyText == null,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.UploadFile, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Arquivos")
                        }
                        OutlinedButton(
                            onClick = { folderPicker.launch(null) },
                            enabled = busyText == null,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Pasta inteira")
                        }
                    }
                }
            }
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("GitHub Pages", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    if (pagesInfo != null) {
                        Text("Status: ${pagesInfo!!.status} (${pagesInfo!!.branch}${pagesInfo!!.path})")
                        Text(pagesInfo!!.htmlUrl, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pagesInfo!!.htmlUrl)))
                            }) { Text("Abrir site") }
                            OutlinedButton(onClick = {
                                clipboard.setText(AnnotatedString(pagesInfo!!.htmlUrl))
                                onMessage("URL copiada!")
                            }) { Text("Copiar URL") }
                        }
                    } else {
                        Text("GitHub Pages desativado neste repositório.")
                        Button(
                            onClick = {
                                scope.launch {
                                    busyText = "Ativando GitHub Pages..."
                                    api.enablePages(token, repo.ownerLogin, repo.name, repo.defaultBranch, "/")
                                        .onSuccess {
                                            pagesInfo = it
                                            onRepoUpdated(repo.copy(hasPages = true))
                                            onMessage("GitHub Pages ativado!")
                                        }
                                        .onFailure { onMessage(it.message ?: "Erro ao ativar Pages") }
                                    busyText = null
                                }
                            },
                            enabled = busyText == null
                        ) {
                            Text("Ativar GitHub Pages (${repo.defaultBranch} /)")
                        }
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(repo.htmlUrl))) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Abrir no GitHub")
                }
                Button(
                    onClick = onRequestDelete,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Deletar")
                }
            }
        }
    }

    if (showEditDialog) {
        var newName by remember { mutableStateOf(repo.name) }
        var newDesc by remember { mutableStateOf(repo.description) }
        var newHomepage by remember { mutableStateOf(repo.homepage) }

        AlertDialog(
            onDismissRequest = { showEditDialog = false },
            title = { Text("Editar Repositório") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it.replace(" ", "-") },
                        label = { Text("Nome") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newDesc,
                        onValueChange = { newDesc = it },
                        label = { Text("Descrição") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newHomepage,
                        onValueChange = { newHomepage = it },
                        label = { Text("URL do site (homepage)") },
                        placeholder = { Text("https://...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEditDialog = false
                        scope.launch {
                            busyText = "Salvando alterações..."
                            api.updateRepository(
                                token = token,
                                owner = repo.ownerLogin,
                                repo = repo.name,
                                newName = newName,
                                description = newDesc,
                                homepage = newHomepage
                            ).onSuccess { updated ->
                                onRepoUpdated(updated)
                                onMessage("Repositório atualizado!")
                            }.onFailure {
                                onMessage(it.message ?: "Erro ao atualizar")
                            }
                            busyText = null
                        }
                    },
                    enabled = newName.isNotBlank()
                ) { Text("Salvar") }
            },
            dismissButton = {
                TextButton(onClick = { showEditDialog = false }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun FilesExplorerTab(
    repo: GitHubRepo,
    token: String,
    api: GitHubApiClient,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentPath by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<GitHubContentItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }

    var editingFile by remember { mutableStateOf<Triple<GitHubContentItem, String, String>?>(null) }
    var fileToDelete by remember { mutableStateOf<GitHubContentItem?>(null) }

    fun loadDir(path: String) {
        scope.launch {
            isLoading = true
            api.listContents(token, repo.ownerLogin, repo.name, path, repo.defaultBranch)
                .onSuccess {
                    items = it
                    currentPath = path
                }
                .onFailure { onMessage(it.message ?: "Erro ao listar arquivos") }
            isLoading = false
        }
    }

    LaunchedEffect(repo.id) { loadDir("") }

    val uploadToDirPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                isLoading = true
                val files = withContext(Dispatchers.IO) { FilePickerUtils.readUrisAsFiles(context, uris) }
                var okCount = 0
                for (f in files) {
                    val targetPath = if (currentPath.isEmpty()) f.relativePath else "$currentPath/${f.relativePath}"
                    val res = api.uploadOrUpdateFile(
                        token, repo.ownerLogin, repo.name, repo.defaultBranch,
                        targetPath, f.bytes, "Upload $targetPath via RepoManager"
                    )
                    if (res.isSuccess) okCount++
                }
                onMessage("$okCount arquivo(s) enviado(s) para /${currentPath}")
                loadDir(currentPath)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (currentPath.isNotEmpty()) {
                IconButton(onClick = {
                    val parent = currentPath.substringBeforeLast('/', "")
                    loadDir(parent)
                }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Subir pasta")
                }
            }
            Text(
                text = "/${currentPath}",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            IconButton(onClick = { uploadToDirPicker.launch(arrayOf("*/*")) }) {
                Icon(Icons.Default.UploadFile, contentDescription = "Subir arquivo aqui")
            }
            IconButton(onClick = { loadDir(currentPath) }) {
                Icon(Icons.Default.Refresh, contentDescription = "Atualizar")
            }
        }

        if (isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (!isLoading && items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Pasta vazia ou repositório sem arquivos.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(items, key = { it.path }) { item ->
                    ElevatedCard(
                        onClick = {
                            if (item.isDir) {
                                loadDir(item.path)
                            } else {
                                scope.launch {
                                    isLoading = true
                                    api.readFileBytes(token, repo.ownerLogin, repo.name, item.path, repo.defaultBranch)
                                        .onSuccess { (sha, bytes) ->
                                            if (GitHubFormatters.isLikelyTextFile(item.name, bytes)) {
                                                editingFile = Triple(item, sha, bytes.toString(Charsets.UTF_8))
                                            } else {
                                                onMessage("Arquivo binário ou >512 KB (${GitHubFormatters.formatBytes(item.size)}).")
                                            }
                                        }
                                        .onFailure { onMessage(it.message ?: "Erro ao abrir arquivo") }
                                    isLoading = false
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (item.isDir) Icons.Default.Folder else Icons.Default.Description,
                                contentDescription = null,
                                tint = if (item.isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (!item.isDir) {
                                    Text(
                                        GitHubFormatters.formatBytes(item.size),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (!item.isDir) {
                                IconButton(onClick = { fileToDelete = item }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Deletar", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingFile?.let { (item, sha, initialText) ->
        var codeText by remember(item.path) { mutableStateOf(initialText) }
        var commitMsg by remember(item.path) { mutableStateOf("Update ${item.name} via RepoManager") }

        AlertDialog(
            onDismissRequest = { editingFile = null },
            title = { Text("Editar ${item.name}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = codeText,
                        onValueChange = { codeText = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 320.dp),
                        textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace)
                    )
                    OutlinedTextField(
                        value = commitMsg,
                        onValueChange = { commitMsg = it },
                        label = { Text("Mensagem do commit") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val target = editingFile!!
                    editingFile = null
                    scope.launch {
                        isLoading = true
                        api.uploadOrUpdateFile(
                            token = token,
                            owner = repo.ownerLogin,
                            repo = repo.name,
                            branch = repo.defaultBranch,
                            path = target.first.path,
                            bytes = codeText.toByteArray(Charsets.UTF_8),
                            commitMessage = commitMsg.ifBlank { "Update ${target.first.name}" },
                            knownSha = target.second
                        ).onSuccess {
                            onMessage("Arquivo '${target.first.name}' salvo!")
                            loadDir(currentPath)
                        }.onFailure {
                            onMessage(it.message ?: "Erro ao salvar arquivo")
                            isLoading = false
                        }
                    }
                }) { Text("Commit") }
            },
            dismissButton = {
                TextButton(onClick = { editingFile = null }) { Text("Cancelar") }
            }
        )
    }

    fileToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { fileToDelete = null },
            title = { Text("Deletar arquivo?") },
            text = { Text("Remover '${target.path}' da branch ${repo.defaultBranch}?") },
            confirmButton = {
                Button(
                    onClick = {
                        fileToDelete = null
                        scope.launch {
                            isLoading = true
                            api.deleteFile(
                                token, repo.ownerLogin, repo.name, repo.defaultBranch,
                                target.path, target.sha, "Delete ${target.name} via RepoManager"
                            ).onSuccess {
                                onMessage("Arquivo deletado.")
                                loadDir(currentPath)
                            }.onFailure {
                                onMessage(it.message ?: "Erro ao deletar arquivo")
                                isLoading = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Deletar") }
            },
            dismissButton = {
                TextButton(onClick = { fileToDelete = null }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun ActionsTab(
    repo: GitHubRepo,
    token: String,
    api: GitHubApiClient,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var workflows by remember { mutableStateOf<List<GitHubWorkflow>>(emptyList()) }
    var runs by remember { mutableStateOf<List<GitHubWorkflowRun>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }

    fun loadActions() {
        scope.launch {
            isLoading = true
            api.listWorkflows(token, repo.ownerLogin, repo.name).onSuccess { workflows = it }
            api.listWorkflowRuns(token, repo.ownerLogin, repo.name)
                .onSuccess { runs = it }
                .onFailure { onMessage(it.message ?: "Erro ao carregar Actions") }
            isLoading = false
        }
    }

    LaunchedEffect(repo.id) { loadActions() }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Workflows (${workflows.size})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = { loadActions() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Atualizar")
                }
            }
        }

        if (isLoading) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        }

        items(workflows, key = { it.id }) { wf ->
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(wf.name, fontWeight = FontWeight.SemiBold)
                        Text(wf.path, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = {
                        scope.launch {
                            api.dispatchWorkflow(token, repo.ownerLogin, repo.name, wf.id, repo.defaultBranch)
                                .onSuccess {
                                    onMessage("Build disparado em ${repo.defaultBranch}!")
                                    loadActions()
                                }
                                .onFailure { onMessage(it.message ?: "Este workflow não possui workflow_dispatch") }
                        }
                    }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Run")
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(6.dp))
            Text("Últimas Execuções", style = MaterialTheme.typography.titleSmall)
        }

        if (!isLoading && runs.isEmpty()) {
            item {
                Text("Nenhuma execução registrada.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        items(runs, key = { it.id }) { run ->
            val statusIcon = when {
                run.status != "completed" -> Icons.Default.HourglassTop
                run.conclusion == "success" -> Icons.Default.CheckCircle
                else -> Icons.Default.Error
            }
            val statusColor = when {
                run.status != "completed" -> MaterialTheme.colorScheme.tertiary
                run.conclusion == "success" -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.error
            }

            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(statusIcon, contentDescription = null, tint = statusColor, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(run.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    }
                    Text(
                        "${run.status}${if (run.conclusion.isNotBlank()) " • ${run.conclusion}" else ""} • ${run.headBranch} • ${run.createdAt}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                api.rerunWorkflow(token, repo.ownerLogin, repo.name, run.id)
                                    .onSuccess {
                                        onMessage("Re-run solicitado!")
                                        loadActions()
                                    }
                                    .onFailure { onMessage(it.message ?: "Erro ao reexecutar") }
                            }
                        }) {
                            Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Re-run")
                        }
                        if (run.htmlUrl.isNotBlank()) {
                            TextButton(onClick = {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(run.htmlUrl)))
                            }) { Text("Abrir logs") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReleasesTab(
    repo: GitHubRepo,
    token: String,
    api: GitHubApiClient,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var releases by remember { mutableStateOf<List<GitHubRelease>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }

    fun loadReleases() {
        scope.launch {
            isLoading = true
            api.listReleases(token, repo.ownerLogin, repo.name)
                .onSuccess { releases = it }
                .onFailure { onMessage(it.message ?: "Erro ao carregar Releases") }
            isLoading = false
        }
    }

    LaunchedEffect(repo.id) { loadReleases() }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (isLoading) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        }

        if (!isLoading && releases.isEmpty()) {
            item {
                Text("Nenhum release publicado neste repositório.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        items(releases, key = { it.id }) { rel ->
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(rel.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        AssistChip(onClick = {}, label = { Text(rel.tagName) })
                    }
                    if (rel.publishedAt.isNotBlank()) {
                        Text("Publicado em ${rel.publishedAt}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    rel.assets.forEach { asset ->
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    onMessage("Baixando ${asset.name}...")
                                    api.downloadReleaseAsset(context, token, asset)
                                        .onSuccess { onMessage(it) }
                                        .onFailure { onMessage(it.message ?: "Erro ao baixar") }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("${asset.name} (${GitHubFormatters.formatBytes(asset.size)})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
