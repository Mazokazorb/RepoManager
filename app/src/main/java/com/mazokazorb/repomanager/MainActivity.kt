package com.mazokazorb.repomanager

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mazokazorb.repomanager.data.*
import com.mazokazorb.repomanager.ui.FilePickerUtils
import com.mazokazorb.repomanager.ui.RepoDetailScreen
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
    var progressBanner by remember { mutableStateOf<String?>(null) }

    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(RepoFilter.ALL) }

    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val selectionMode = selectedIds.isNotEmpty()

    var showCreateDialog by remember { mutableStateOf(false) }
    var repoToDelete by remember { mutableStateOf<GitHubRepo?>(null) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var activeRepo by remember { mutableStateOf<GitHubRepo?>(null) }

    fun showMessage(msg: String) {
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    fun loadDashboard(activeToken: String) {
        scope.launch {
            isLoading = true
            api.getAuthenticatedUser(activeToken)
                .onSuccess { u ->
                    user = u
                    api.listRepositories(activeToken)
                        .onSuccess { repos = it }
                        .onFailure { showMessage(it.message ?: "Erro ao listar repositórios") }
                }
                .onFailure {
                    showMessage(it.message ?: "Erro ao autenticar")
                    tokenStore.clearToken()
                    token = null
                    user = null
                }
            isLoading = false
        }
    }

    LaunchedEffect(token) {
        token?.let { loadDashboard(it) }
    }

    if (activeRepo != null && token != null) {
        RepoDetailScreen(
            repo = activeRepo!!,
            token = token!!,
            api = api,
            onBack = { activeRepo = null },
            onRepoUpdated = { updated ->
                repos = repos.map { if (it.id == updated.id) updated else it }
                activeRepo = updated
            },
            onRequestDelete = {
                repoToDelete = activeRepo
            },
            onMessage = { showMessage(it) }
        )
    } else {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                if (token != null) {
                    if (selectionMode) {
                        TopAppBar(
                            title = { Text("${selectedIds.size} selecionado(s)") },
                            navigationIcon = {
                                IconButton(onClick = { selectedIds = emptySet() }) {
                                    Icon(Icons.Default.Close, contentDescription = "Cancelar seleção")
                                }
                            },
                            actions = {
                                IconButton(onClick = {
                                    scope.launch {
                                        val targets = repos.filter { it.id in selectedIds }
                                        progressBanner = "Tornando ${targets.size} público(s)..."
                                        targets.forEach { r ->
                                            api.updateRepository(token!!, r.ownerLogin, r.name, isPrivate = false)
                                                .onSuccess { upd -> repos = repos.map { if (it.id == upd.id) upd else it } }
                                        }
                                        progressBanner = null
                                        selectedIds = emptySet()
                                        showMessage("Visibilidade atualizada para Público.")
                                    }
                                }) {
                                    Icon(Icons.Default.Public, contentDescription = "Tornar Públicos")
                                }
                                IconButton(onClick = {
                                    scope.launch {
                                        val targets = repos.filter { it.id in selectedIds }
                                        progressBanner = "Tornando ${targets.size} privado(s)..."
                                        targets.forEach { r ->
                                            api.updateRepository(token!!, r.ownerLogin, r.name, isPrivate = true)
                                                .onSuccess { upd -> repos = repos.map { if (it.id == upd.id) upd else it } }
                                        }
                                        progressBanner = null
                                        selectedIds = emptySet()
                                        showMessage("Visibilidade atualizada para Privado.")
                                    }
                                }) {
                                    Icon(Icons.Default.Lock, contentDescription = "Tornar Privados")
                                }
                                IconButton(onClick = { showBatchDeleteDialog = true }) {
                                    Icon(Icons.Default.DeleteForever, contentDescription = "Deletar selecionados", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        )
                    } else {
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
                }
            },
            floatingActionButton = {
                if (token != null && !selectionMode) {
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
                        if (progressBanner != null) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                progressBanner!!,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                        }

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
                                Text("Nenhum repositório encontrado.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(filteredRepos, key = { it.id }) { repo ->
                                    val isSelected = repo.id in selectedIds
                                    RepoCard(
                                        repo = repo,
                                        isSelected = isSelected,
                                        selectionMode = selectionMode,
                                        onClick = {
                                            if (selectionMode) {
                                                selectedIds = if (isSelected) selectedIds - repo.id else selectedIds + repo.id
                                            } else {
                                                activeRepo = repo
                                            }
                                        },
                                        onLongClick = {
                                            selectedIds = if (isSelected) selectedIds - repo.id else selectedIds + repo.id
                                        },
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
    }

    if (showCreateDialog && token != null) {
        CreateRepoFlowDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name, desc, homepage, isPrivate, autoInit, uploadFiles, enablePages ->
                showCreateDialog = false
                scope.launch {
                    progressBanner = "Criando '$name'..."
                    val shouldInit = autoInit || uploadFiles.isNotEmpty() || enablePages
                    api.createRepository(token!!, name, desc, homepage, isPrivate, shouldInit)
                        .onSuccess { created ->
                            var updatedRepo = created
                            if (uploadFiles.isNotEmpty()) {
                                var okCount = 0
                                uploadFiles.forEachIndexed { idx, f ->
                                    progressBanner = "Enviando ${idx + 1}/${uploadFiles.size}: ${f.relativePath}"
                                    val up = api.uploadOrUpdateFile(
                                        token = token!!,
                                        owner = created.ownerLogin,
                                        repo = created.name,
                                        branch = created.defaultBranch,
                                        path = f.relativePath,
                                        bytes = f.bytes,
                                        commitMessage = "Initial upload via RepoManager"
                                    )
                                    if (up.isSuccess) okCount++
                                }
                                showMessage("$okCount/${uploadFiles.size} arquivos enviados!")
                            }
                            if (enablePages) {
                                progressBanner = "Ativando GitHub Pages..."
                                api.enablePages(token!!, created.ownerLogin, created.name, created.defaultBranch, "/")
                                    .onSuccess {
                                        updatedRepo = created.copy(hasPages = true)
                                        showMessage("Repo criado e GitHub Pages ativado!")
                                    }
                                    .onFailure {
                                        showMessage("Repo criado, mas Pages falhou: ${it.message}")
                                    }
                            } else if (uploadFiles.isEmpty()) {
                                showMessage("Repositório '${created.name}' criado!")
                            }
                            repos = listOf(updatedRepo) + repos
                        }
                        .onFailure {
                            showMessage(it.message ?: "Erro ao criar repositório")
                        }
                    progressBanner = null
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
                    progressBanner = "Deletando '${target.name}'..."
                    api.deleteRepository(token!!, target.ownerLogin, target.name)
                        .onSuccess {
                            repos = repos.filterNot { it.id == target.id }
                            if (activeRepo?.id == target.id) activeRepo = null
                            showMessage("Repositório '${target.name}' deletado.")
                        }
                        .onFailure { showMessage(it.message ?: "Erro ao deletar") }
                    progressBanner = null
                }
            }
        )
    }

    if (showBatchDeleteDialog && token != null) {
        BatchDeleteDialog(
            count = selectedIds.size,
            onDismiss = { showBatchDeleteDialog = false },
            onConfirm = {
                showBatchDeleteDialog = false
                scope.launch {
                    val targets = repos.filter { it.id in selectedIds }
                    var deletedCount = 0
                    targets.forEachIndexed { idx, r ->
                        progressBanner = "Deletando ${idx + 1}/${targets.size}: ${r.name}"
                        if (api.deleteRepository(token!!, r.ownerLogin, r.name).isSuccess) {
                            repos = repos.filterNot { it.id == r.id }
                            deletedCount++
                        }
                    }
                    selectedIds = emptySet()
                    progressBanner = null
                    showMessage("$deletedCount repositório(s) deletado(s).")
                }
            }
        )
    }
}

@Composable
fun LoginScreen(isLoading: Boolean, onConnect: (String) -> Unit) {
    val context = LocalContext.current
    var tokenInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("RepoManager", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Gerencie repositórios, edite arquivos, acompanhe Actions/Releases e publique no GitHub Pages direto do celular.",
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RepoCard(
    repo: GitHubRepo,
    isSelected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    ElevatedCard(
        colors = if (isSelected) CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.primaryContainer) else CardDefaults.elevatedCardColors(),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (selectionMode) {
                    Checkbox(checked = isSelected, onCheckedChange = { onClick() })
                } else {
                    Icon(
                        imageVector = if (repo.isPrivate) Icons.Default.Lock else Icons.Default.Public,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = repo.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (repo.hasPages) {
                    AssistChip(onClick = onClick, label = { Text("Pages", style = MaterialTheme.typography.labelSmall) }, modifier = Modifier.height(26.dp))
                }
                if (!selectionMode) {
                    IconButton(onClick = onDeleteClick) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Deletar", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (repo.description.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(repo.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "${if (repo.isPrivate) "Privado" else "Público"} • ${repo.defaultBranch} • ${repo.updatedAt}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun CreateRepoFlowDialog(
    onDismiss: () -> Unit,
    onCreate: (
        name: String,
        description: String,
        homepage: String,
        isPrivate: Boolean,
        autoInit: Boolean,
        files: List<UploadFileItem>,
        enablePages: Boolean
    ) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var homepage by remember { mutableStateOf("") }
    var isPrivate by remember { mutableStateOf(false) }
    var autoInit by remember { mutableStateOf(true) }
    var enablePages by remember { mutableStateOf(false) }
    var stagedFiles by remember { mutableStateOf<List<UploadFileItem>>(emptyList()) }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            scope.launch {
                stagedFiles = withContext(Dispatchers.IO) { FilePickerUtils.readTreeAsFiles(context, uri) }
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                stagedFiles = withContext(Dispatchers.IO) { FilePickerUtils.readUrisAsFiles(context, uris) }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Novo Repositório") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = homepage,
                    onValueChange = { homepage = it },
                    label = { Text("URL do site (opcional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Privado", modifier = Modifier.weight(1f))
                    Switch(checked = isPrivate, onCheckedChange = { isPrivate = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Inicializar com README", modifier = Modifier.weight(1f))
                    Switch(checked = autoInit, onCheckedChange = { autoInit = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Ativar GitHub Pages ao criar", modifier = Modifier.weight(1f))
                    Switch(checked = enablePages, onCheckedChange = { enablePages = it })
                }
                Text("Publicação em 1 fluxo (opcional):", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { folderPicker.launch(null) }, modifier = Modifier.weight(1f)) {
                        Text("Pasta")
                    }
                    OutlinedButton(onClick = { filePicker.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) {
                        Text("Arquivos")
                    }
                }
                if (stagedFiles.isNotEmpty()) {
                    Text("${stagedFiles.size} arquivo(s) selecionado(s) para envio.", style = MaterialTheme.typography.labelSmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, description, homepage, isPrivate, autoInit, stagedFiles, enablePages) },
                enabled = name.isNotBlank()
            ) { Text("Criar") }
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
                Text("Esta ação é permanente e apagará '${repo.fullName}'.")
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
            ) { Text("Deletar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
fun BatchDeleteDialog(
    count: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    var confirmText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text("Deletar $count repositórios?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Todos os $count repositórios selecionados serão apagados permanentemente.")
                OutlinedTextField(
                    value = confirmText,
                    onValueChange = { confirmText = it },
                    label = { Text("Digite DELETAR para confirmar") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = confirmText.trim() == "DELETAR",
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) { Text("Deletar Tudo") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}
