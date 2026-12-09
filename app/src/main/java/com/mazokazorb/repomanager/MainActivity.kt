package com.mazokazorb.repomanager

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.mazokazorb.repomanager.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val tokenStore = TokenStore(this)
        val api = GitHubApiClient()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                RepoManagerApp(tokenStore = tokenStore, api = api)
            }
        }
    }
}

enum class RepoFilter(val label: String) {
    ALL("Todos"),
    PUBLIC("Públicos"),
    PRIVATE("Privados"),
    PAGES("Com Pages")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepoManagerApp(tokenStore: TokenStore, api: GitHubApiClient) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var token by remember { mutableStateOf(tokenStore.getToken()) }
    var user by remember { mutableStateOf<GitHubUser?>(null) }
    var repos by remember { mutableStateOf<List<GitHubRepo>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }

    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(RepoFilter.ALL) }

    var showCreateDialog by remember { mutableStateOf(false) }
    var repoToDelete by remember { mutableStateOf<GitHubRepo?>(null) }
    var selectedRepo by remember { mutableStateOf<GitHubRepo?>(null) }

    fun showMessage(msg: String) {
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    fun loadDashboard(activeToken: String) {
        scope.launch {
            isLoading = true
            val userRes = api.getAuthenticatedUser(activeToken)
            userRes.onSuccess { u ->
                user = u
                api.listRepositories(activeToken)
                    .onSuccess { repos = it }
                    .onFailure { showMessage(it.message ?: "Erro ao listar repositórios") }
            }.onFailure {
                showMessage(it.message ?: "Erro ao autenticar")
                tokenStore.clearToken()
                token = null
                user = null
            }
            isLoading = false
        }
    }

    LaunchedEffect(token) {
        val t = token
        if (t != null) {
            loadDashboard(t)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (token != null) {
                TopAppBar(
                    title = {
                        Column {
                            Text("RepoManager", fontWeight = FontWeight.Bold)
                            user?.let {
                                Text(
                                    "@${it.login} • ${repos.size} repos",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { token?.let { loadDashboard(it) } }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Atualizar")
                        }
                        IconButton(onClick = {
                            tokenStore.clearToken()
                            token = null
                            user = null
                            repos = emptyList()
                        }) {
                            Icon(Icons.Default.Logout, contentDescription = "Sair")
                        }
                    }
                )
            }
        },
        floatingActionButton = {
            if (token != null) {
                FloatingActionButton(onClick = { showCreateDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = "Criar repositório")
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (token == null) {
                LoginScreen(
                    isLoading = isLoading,
                    onConnect = { newToken ->
                        isLoading = true
                        scope.launch {
                            api.getAuthenticatedUser(newToken)
                                .onSuccess {
                                    tokenStore.saveToken(newToken)
                                    token = newToken
                                }
                                .onFailure {
                                    showMessage(it.message ?: "Falha ao validar token")
                                }
                            isLoading = false
                        }
                    }
                )
            } else {
                val filteredRepos = remember(repos, searchQuery, selectedFilter) {
                    repos.filter { r ->
                        val matchesQuery = searchQuery.isBlank() ||
                            r.name.contains(searchQuery, ignoreCase = true) ||
                            r.description.contains(searchQuery, ignoreCase = true)
                        val matchesFilter = when (selectedFilter) {
                            RepoFilter.ALL -> true
                            RepoFilter.PUBLIC -> !r.isPrivate
                            RepoFilter.PRIVATE -> r.isPrivate
                            RepoFilter.PAGES -> r.hasPages
                        }
                        matchesQuery && matchesFilter
                    }
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        placeholder = { Text("Buscar repositório...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Limpar")
                                }
                            }
                        },
                        singleLine = true
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RepoFilter.entries.forEach { filter ->
                            FilterChip(
                                selected = selectedFilter == filter,
                                onClick = { selectedFilter = filter },
                                label = { Text(filter.label) }
                            )
                        }
                    }

                    if (isLoading && repos.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    } else if (filteredRepos.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "Nenhum repositório encontrado.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(filteredRepos, key = { it.id }) { repo ->
                                RepoCard(
                                    repo = repo,
                                    onClick = { selectedRepo = repo },
                                    onDeleteClick = { repoToDelete = repo }
                                )
                            }
                            item { Spacer(Modifier.height(72.dp)) }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog && token != null) {
        CreateRepoDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name, desc, isPrivate, autoInit ->
                showCreateDialog = false
                scope.launch {
                    isLoading = true
                    api.createRepository(token!!, name, desc, isPrivate, autoInit)
                        .onSuccess { created ->
                            repos = listOf(created) + repos
                            showMessage("Repositório '${created.name}' criado!")
                        }
                        .onFailure {
                            showMessage(it.message ?: "Erro ao criar repositório")
                        }
                    isLoading = false
                }
            }
        )
    }

    repoToDelete?.let { target ->
        DeleteRepoDialog(
            repo = target,
            onDismiss = { repoToDelete = null },
            onConfirm = {
                repoToDelete = null
                scope.launch {
                    isLoading = true
                    api.deleteRepository(token!!, target.ownerLogin, target.name)
                        .onSuccess {
                            repos = repos.filterNot { it.id == target.id }
                            if (selectedRepo?.id == target.id) selectedRepo = null
                            showMessage("Repositório '${target.name}' deletado.")
                        }
                        .onFailure {
                            showMessage(it.message ?: "Erro ao deletar repositório")
                        }
                    isLoading = false
                }
            }
        )
    }

    selectedRepo?.let { repo ->
        RepoDetailSheet(
            repo = repo,
            token = token!!,
            api = api,
            onDismiss = { selectedRepo = null },
            onRepoUpdated = { updated ->
                repos = repos.map { if (it.id == updated.id) updated else it }
                selectedRepo = updated
            },
            onRequestDelete = {
                selectedRepo = null
                repoToDelete = repo
            },
            onMessage = { showMessage(it) }
        )
    }
}

@Composable
fun LoginScreen(isLoading: Boolean, onConnect: (String) -> Unit) {
    val context = LocalContext.current
    var tokenInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Default.Code,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "RepoManager",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Crie, delete, gerencie visibilidade e envie arquivos direto para o GitHub Pages pelo celular.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))

        Button(
            onClick = {
                val tokenUrl = "https://github.com/settings/tokens/new?description=RepoManager+Android&scopes=repo,delete_repo,workflow"
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(tokenUrl)))
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.OpenInBrowser, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("1. Gerar Token no GitHub (1 toque)")
        }

        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = tokenInput,
            onValueChange = { tokenInput = it },
            label = { Text("2. Cole seu GitHub Token (ghp_...)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(16.dp))

        Button(
            onClick = { onConnect(tokenInput.trim()) },
            enabled = tokenInput.isNotBlank() && !isLoading,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                Text("Conectar")
            }
        }
    }
}

@Composable
fun RepoCard(
    repo: GitHubRepo,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    ElevatedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (repo.isPrivate) Icons.Default.Lock else Icons.Default.Public,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = repo.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (repo.hasPages) {
                    AssistChip(
                        onClick = onClick,
                        label = { Text("Pages", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.height(26.dp)
                    )
                }
                IconButton(onClick = onDeleteClick) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "Deletar",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
            if (repo.description.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = repo.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "${if (repo.isPrivate) "Privado" else "Público"} • Branch: ${repo.defaultBranch} • Atualizado: ${repo.updatedAt}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun CreateRepoDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, description: String, isPrivate: Boolean, autoInit: Boolean) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var isPrivate by remember { mutableStateOf(false) }
    var autoInit by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Novo Repositório") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.replace(" ", "-") },
                    label = { Text("Nome do repositório") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Descrição (opcional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Repositório privado", modifier = Modifier.weight(1f))
                    Switch(checked = isPrivate, onCheckedChange = { isPrivate = it })
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Inicializar com README.md", modifier = Modifier.weight(1f))
                    Switch(checked = autoInit, onCheckedChange = { autoInit = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, description, isPrivate, autoInit) },
                enabled = name.isNotBlank()
            ) {
                Text("Criar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
fun DeleteRepoDialog(
    repo: GitHubRepo,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    var confirmText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text("Deletar repositório?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Esta ação é permanente e apagará '${repo.fullName}' e todo o histórico.")
                OutlinedTextField(
                    value = confirmText,
                    onValueChange = { confirmText = it },
                    label = { Text("Digite '${repo.name}' para confirmar") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = confirmText.trim() == repo.name,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text("Deletar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepoDetailSheet(
    repo: GitHubRepo,
    token: String,
    api: GitHubApiClient,
    onDismiss: () -> Unit,
    onRepoUpdated: (GitHubRepo) -> Unit,
    onRequestDelete: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var pagesInfo by remember { mutableStateOf<GitHubPagesInfo?>(null) }
    var busyText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(repo.id) {
        api.getPagesInfo(token, repo.ownerLogin, repo.name)
            .onSuccess { pagesInfo = it }
    }

    val multiFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                busyText = "Enviando ${uris.size} arquivo(s)..."
                val items = withContext(Dispatchers.IO) { readUrisAsFiles(context, uris) }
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
                onMessage("$okCount de ${items.size} arquivo(s) enviados para ${repo.defaultBranch}!")
            }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            scope.launch {
                busyText = "Lendo pasta..."
                val items = withContext(Dispatchers.IO) { readTreeAsFiles(context, treeUri) }
                var okCount = 0
                items.forEachIndexed { index, item ->
                    busyText = "Enviando ${index + 1}/${items.size}: ${item.relativePath}"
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

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(repo.fullName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

            if (busyText != null) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(busyText!!, style = MaterialTheme.typography.bodySmall)
            }

            Text("Arquivos & GitHub Pages", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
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

            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (pagesInfo != null) {
                        Text("GitHub Pages ativo (${pagesInfo!!.branch}${pagesInfo!!.path})", fontWeight = FontWeight.SemiBold)
                        Text(pagesInfo!!.htmlUrl, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pagesInfo!!.htmlUrl)))
                            }) {
                                Text("Abrir site")
                            }
                            OutlinedButton(onClick = {
                                clipboard.setText(AnnotatedString(pagesInfo!!.htmlUrl))
                                onMessage("URL copiada!")
                            }) {
                                Text("Copiar URL")
                            }
                        }
                    } else {
                        Text("GitHub Pages desativado", fontWeight = FontWeight.SemiBold)
                        Button(
                            onClick = {
                                scope.launch {
                                    busyText = "Ativando GitHub Pages..."
                                    api.enablePages(token, repo.ownerLogin, repo.name, repo.defaultBranch, "/")
                                        .onSuccess { info ->
                                            pagesInfo = info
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

            Text("Administração", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            busyText = "Alterando visibilidade..."
                            api.updateRepositoryVisibility(token, repo.ownerLogin, repo.name, !repo.isPrivate)
                                .onSuccess { updated ->
                                    onRepoUpdated(updated)
                                    onMessage("Agora é ${if (updated.isPrivate) "Privado" else "Público"}!")
                                }
                                .onFailure { onMessage(it.message ?: "Erro ao alterar visibilidade") }
                            busyText = null
                        }
                    },
                    enabled = busyText == null,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (repo.isPrivate) "Tornar Público" else "Tornar Privado")
                }

                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(repo.htmlUrl)))
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Abrir no GitHub")
                }
            }

            Button(
                onClick = onRequestDelete,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.DeleteForever, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Deletar Repositório")
            }
        }
    }
}

private fun readUrisAsFiles(context: Context, uris: List<Uri>): List<UploadFileItem> {
    val result = mutableListOf<UploadFileItem>()
    for (uri in uris) {
        val name = getDisplayName(context, uri) ?: continue
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: continue
        result.add(UploadFileItem(name, bytes))
    }
    return result
}

private fun readTreeAsFiles(context: Context, treeUri: Uri): List<UploadFileItem> {
    val root = DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList()
    val result = mutableListOf<UploadFileItem>()
    fun walk(dir: DocumentFile, prefix: String) {
        for (child in dir.listFiles()) {
            val name = child.name ?: continue
            if (name == ".git" || name == "node_modules") continue
            val path = if (prefix.isEmpty()) name else "$prefix/$name"
            if (child.isDirectory) {
                walk(child, path)
            } else if (child.isFile) {
                val bytes = context.contentResolver.openInputStream(child.uri)?.use { it.readBytes() }
                if (bytes != null) {
                    result.add(UploadFileItem(path, bytes))
                }
            }
        }
    }
    walk(root, "")
    return result
}

private fun getDisplayName(context: Context, uri: Uri): String? {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) return cursor.getString(idx)
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/')
}
