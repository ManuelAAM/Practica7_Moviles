package mx.ipn.escom.practica7.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import mx.ipn.escom.practica7.domain.DarkModePreference
import mx.ipn.escom.practica7.domain.InstitutionalTheme
import mx.ipn.escom.practica7.domain.NotificationItem
import mx.ipn.escom.practica7.domain.PermissionState
import mx.ipn.escom.practica7.domain.TargetType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Practica7AppRoot(stateHolder: CloudAppStateHolder) {
    val state by stateHolder.uiState.collectAsState()

    Practica7InstitutionalTheme(
        institutionalTheme = state.institutionalTheme,
        darkModePreference = state.darkModePreference,
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "ESCOM Cloud · Práctica 7",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "${state.institutionalTheme.displayName} · ${state.platformName}",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        titleContentColor = MaterialTheme.colorScheme.onPrimary,
                        actionIconContentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    actions = {
                        Icon(
                            imageVector = if (state.isOnline) Icons.Default.CloudQueue else Icons.Default.CloudOff,
                            contentDescription = if (state.isOnline) "Conectado a internet" else "Sin conexión a internet",
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                        IconButton(
                            onClick = {
                                val nextTheme = if (state.institutionalTheme == InstitutionalTheme.IPN_GUINDA) {
                                    InstitutionalTheme.ESCOM_AZUL
                                } else {
                                    InstitutionalTheme.IPN_GUINDA
                                }
                                stateHolder.setTheme(nextTheme, state.darkModePreference)
                            },
                            modifier = Modifier.semantics { contentDescription = "Alternar tema IPN Guinda y ESCOM Azul" },
                        ) {
                            Icon(Icons.Default.Palette, contentDescription = null)
                        }
                    },
                )
            },
            bottomBar = {
                if (state.session != null) {
                    val visibleTabs = buildList {
                        add(AppTab.INBOX)
                        add(AppTab.TASKS)
                        add(AppTab.PROFILE)
                        if (state.session?.isAdmin == true) {
                            add(AppTab.ADMIN)
                        }
                    }
                    NavigationBar {
                        visibleTabs.forEach { tab ->
                            val icon = when (tab) {
                                AppTab.INBOX -> Icons.Default.Notifications
                                AppTab.TASKS -> Icons.Default.TaskAlt
                                AppTab.PROFILE -> Icons.Default.Person
                                AppTab.ADMIN -> Icons.Default.AdminPanelSettings
                            }
                            NavigationBarItem(
                                selected = state.activeTab == tab,
                                onClick = { stateHolder.selectTab(tab) },
                                icon = { Icon(icon, contentDescription = tab.label) },
                                label = { Text(tab.label, maxLines = 1) },
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (state.isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                // Foreground push notification banner
                state.foregroundBanner?.let { banner ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        tonalElevation = 4.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Notificación en primer plano: ${banner.title}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    text = banner.body,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            TextButton(onClick = { stateHolder.openNotificationByDeepLink(banner.notificationId) }) {
                                Text("Abrir")
                            }
                            TextButton(onClick = { stateHolder.dismissForegroundBanner() }) {
                                Text("Cerrar")
                            }
                        }
                    }
                }

                // Deep-link block or security alert
                state.deepLinkAlert?.let { alert ->
                    StatusBannerCard(
                        text = alert,
                        isError = true,
                        onDismiss = { stateHolder.dismissMessages() },
                    )
                }

                state.errorMessage?.let { err ->
                    StatusBannerCard(
                        text = err,
                        isError = true,
                        onDismiss = { stateHolder.dismissMessages() },
                    )
                }

                state.statusMessage?.let { info ->
                    StatusBannerCard(
                        text = info,
                        isError = false,
                        onDismiss = { stateHolder.dismissMessages() },
                    )
                }

                if (state.session == null) {
                    AuthScreen(state = state, stateHolder = stateHolder)
                } else {
                    when (state.activeTab) {
                        AppTab.INBOX -> InboxScreen(state = state, stateHolder = stateHolder)
                        AppTab.TASKS -> TasksScreen(state = state, stateHolder = stateHolder)
                        AppTab.PROFILE -> ProfileAndSecurityScreen(state = state, stateHolder = stateHolder)
                        AppTab.ADMIN -> AdminDispatchScreen(state = state, stateHolder = stateHolder)
                    }
                }
            }
        }

        state.selectedNotification?.let { item ->
            NotificationDetailDialog(
                item = item,
                onMarkRead = { stateHolder.markNotificationAsRead(item.notificationId) },
                onDismiss = { stateHolder.closeNotificationDetail() },
            )
        }
    }
}

@Composable
private fun StatusBannerCard(
    text: String,
    isError: Boolean,
    onDismiss: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text("OK")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuthScreen(
    state: CloudAppUiState,
    stateHolder: CloudAppStateHolder,
) {
    var mode by remember { mutableStateOf("LOGIN") } // LOGIN | REGISTER | RESET
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var academicGroup by remember { mutableStateOf("7CV4") }
    var backendUrlInput by remember(state.backendBaseUrl) { mutableStateOf(state.backendBaseUrl) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!state.firebaseConfigured) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Configuración Firebase pendiente: coloca tu google-services.json (Android) o GoogleService-Info.plist (iOS) fuera de Git siguiendo docs/FIREBASE_SETUP_AND_REPRO.md.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        Text(
            text = "Autenticación en la Nube",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Identidad verificada por Firebase Auth UID y roles mediante Custom Claims en servidor confiable.",
            style = MaterialTheme.typography.bodyMedium,
        )

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = mode == "LOGIN", onClick = { mode = "LOGIN" }, label = { Text("Iniciar sesión") })
            FilterChip(selected = mode == "REGISTER", onClick = { mode = "REGISTER" }, label = { Text("Registrarse") })
            FilterChip(selected = mode == "RESET", onClick = { mode = "RESET" }, label = { Text("Restaurar clave") })
        }

        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Correo electrónico") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        if (mode != "RESET") {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Contraseña") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (mode == "REGISTER") {
            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text("Nombre completo") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = academicGroup,
                onValueChange = { academicGroup = it },
                label = { Text("Grupo académico (ej. 7CV4)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Button(
            onClick = {
                when (mode) {
                    "LOGIN" -> stateHolder.signIn(email, password)
                    "REGISTER" -> stateHolder.register(email, password, displayName, academicGroup)
                    "RESET" -> stateHolder.sendPasswordReset(email)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
        ) {
            Text(
                when (mode) {
                    "LOGIN" -> "Entrar con Firebase Auth"
                    "REGISTER" -> "Crear cuenta (rol estándar)"
                    else -> "Enviar correo de recuperación"
                }
            )
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        Text(
            text = "Servidor Backend Confiable (Docker Flask + Admin SDK)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        OutlinedTextField(
            value = backendUrlInput,
            onValueChange = { backendUrlInput = it },
            label = { Text("URL Backend (Emulador: 10.0.2.2:5000 · LAN física: IP local)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
            onClick = { stateHolder.updateBackendBaseUrl(backendUrlInput) },
            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
        ) {
            Text("Guardar URL de Backend")
        }

        // Theme selector also available before login for accessibility
        ThemeAndDarkModeSelector(
            currentTheme = state.institutionalTheme,
            currentDarkMode = state.darkModePreference,
            onSelect = { t, d -> stateHolder.setTheme(t, d) },
        )

        if (state.hardwarePushSupportNote.isNotBlank()) {
            Text(
                text = "Entorno: ${state.hardwarePushSupportNote}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun InboxScreen(
    state: CloudAppUiState,
    stateHolder: CloudAppStateHolder,
) {
    var testDeepLinkId by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Historial de Notificaciones",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (state.inboxFromOfflineCache) {
                        "Modo sin red · mostrando copia local del UID"
                    } else {
                        "Sincronizado en tiempo real con backend autorizado"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = { stateHolder.syncInbox(showStatus = true) },
                modifier = Modifier.semantics { contentDescription = "Sincronizar historial de notificaciones" },
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null)
            }
        }

        // Permission management card (handles denied, revoked, cancelled, unavailable cleanly)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Permiso de Notificaciones Push: ${state.permissionState.label}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Si el permiso es rechazado, revocado o no disponible, tu historial dentro de la aplicación permanece accesible y sincronizado.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.permissionState != PermissionState.GRANTED &&
                        state.permissionState != PermissionState.UNAVAILABLE
                    ) {
                        Button(
                            onClick = { stateHolder.requestNotificationPermission() },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text("Solicitar permiso")
                        }
                    }
                    if (state.permissionState == PermissionState.PERMANENTLY_DENIED ||
                        state.permissionState == PermissionState.REVOKED ||
                        state.permissionState == PermissionState.DENIED
                    ) {
                        OutlinedButton(
                            onClick = { stateHolder.openSystemSettingsForPermissions() },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text("Abrir Ajustes")
                        }
                    }
                }
            }
        }

        if (state.inbox.isEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Aún no tienes notificaciones en tu bandeja autorizada.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            state.inbox.forEach { item ->
                Card(
                    onClick = { stateHolder.openNotification(item) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = if (item.isRead) FontWeight.Normal else FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            AssistChip(
                                onClick = { stateHolder.openNotification(item) },
                                label = { Text(if (item.isRead) "LEÍDA" else "NO LEÍDA") },
                            )
                        }
                        Text(text = item.body, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "ID: ${item.notificationId} · FCM: ${item.deliveryStatus}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

        // Deep-link validation diagnostic helper
        Text(
            text = "Validación de Apertura por Deep Link",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = testDeepLinkId,
                onValueChange = { testDeepLinkId = it },
                label = { Text("notificationId a validar") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = { stateHolder.openNotificationByDeepLink(testDeepLinkId) },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("Validar")
            }
        }
    }
}

@Composable
private fun NotificationDetailDialog(
    item: NotificationItem,
    onMarkRead: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(item.body)
                HorizontalDivider()
                Text("ID estable: ${item.notificationId}", style = MaterialTheme.typography.bodySmall)
                Text("Estado transporte FCM: ${item.deliveryStatus}", style = MaterialTheme.typography.bodySmall)
                Text(
                    "Estado lectura usuario: ${item.readStatus}${item.readAt?.let { " ($it)" } ?: ""}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "Nota: La aceptación por FCM confirma entrega al servidor de mensajería, NO lectura del usuario.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            if (!item.isRead) {
                Button(onClick = onMarkRead) {
                    Text("Marcar como leída")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("Entendido") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        },
    )
}

@Composable
private fun TasksScreen(
    state: CloudAppUiState,
    stateHolder: CloudAppStateHolder,
) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Tareas Personales (Reutilizado de Práctica 2)",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Aisladas en Firestore por UID validado: /users/${state.session?.uid?.take(8)}.../tasks",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Título de la tarea") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            label = { Text("Descripción") },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                stateHolder.createTask(title, description)
                title = ""
                description = ""
            },
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
        ) {
            Text("Agregar tarea en la nube")
        }

        state.tasks.forEach { task ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = task.completed,
                        onCheckedChange = { checked -> stateHolder.toggleTask(task.id, checked) },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(task.title, fontWeight = FontWeight.SemiBold)
                        if (task.description.isNotBlank()) {
                            Text(task.description, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    IconButton(
                        onClick = { stateHolder.deleteTask(task.id) },
                        modifier = Modifier.semantics { contentDescription = "Eliminar tarea ${task.title}" },
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileAndSecurityScreen(
    state: CloudAppUiState,
    stateHolder: CloudAppStateHolder,
) {
    val profile = state.profile
    var displayName by remember(profile?.displayName) { mutableStateOf(profile?.displayName ?: "") }
    var phone by remember(profile?.phone) { mutableStateOf(profile?.phone ?: "") }
    var academicGroup by remember(profile?.academicGroup) { mutableStateOf(profile?.academicGroup ?: "7CV4") }
    var otherUidToProbe by remember { mutableStateOf("uid_other_account_probe") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Perfil y Autorización Segura",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("UID validado: ${state.session?.uid ?: "-"}", style = MaterialTheme.typography.bodySmall)
                Text("Correo: ${state.session?.email ?: "-"}", style = MaterialTheme.typography.bodySmall)
                Text(
                    text = "Rol (Custom Claim verificado): ${state.session?.role?.name ?: "USER"}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Token Push: ${state.currentPushToken?.let { "...${it.takeLast(14)}" } ?: "No registrado"}",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }

        OutlinedTextField(
            value = displayName,
            onValueChange = { displayName = it },
            label = { Text("Nombre visible (campo autorizado)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = phone,
            onValueChange = { phone = it },
            label = { Text("Teléfono de contacto (campo autorizado)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = academicGroup,
            onValueChange = { academicGroup = it },
            label = { Text("Grupo académico (campo autorizado)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        ThemeAndDarkModeSelector(
            currentTheme = state.institutionalTheme,
            currentDarkMode = state.darkModePreference,
            onSelect = { t, d -> stateHolder.setTheme(t, d) },
        )

        Button(
            onClick = {
                stateHolder.updateProfile(
                    displayName = displayName,
                    phone = phone,
                    academicGroup = academicGroup,
                    theme = state.institutionalTheme,
                    darkMode = state.darkModePreference,
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
        ) {
            Text("Guardar cambios de perfil")
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { stateHolder.forceRefreshRoleAndSession() },
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Text("Refrescar rol/token")
            }
            OutlinedButton(
                onClick = { stateHolder.rotatePushTokenManually() },
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Text("Rotar token FCM")
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        // Real Security Verification Lab (Required by Exercise 1!)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                text = "Laboratorio de Verificación de Seguridad (Real)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            text = "Ejecuta intentos reales de autoasignación de rol admin y lectura de otro perfil UID contra Firestore Rules y el Backend Flask para verificar que ambos son rechazados.",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(
            value = otherUidToProbe,
            onValueChange = { otherUidToProbe = it },
            label = { Text("UID de otra cuenta a intentar leer") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { stateHolder.runSecurityVerificationProbes(otherUidToProbe) },
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
        ) {
            Text("Probar autoasignación de rol y acceso a otro perfil")
        }

        state.securityProbes.forEach { probe ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (probe.rejectedAsExpected) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${if (probe.rejectedAsExpected) "[RECHAZADO OK]" else "[ATENCIÓN]"} ${probe.probeTitle}",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text("Capa: ${probe.layer}", style = MaterialTheme.typography.labelSmall)
                    Text(probe.detail, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedButton(
            onClick = { stateHolder.signOut() },
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
        ) {
            Text("Cerrar sesión (desvincular token y limpiar caché)")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdminDispatchScreen(
    state: CloudAppUiState,
    stateHolder: CloudAppStateHolder,
) {
    var targetType by remember { mutableStateOf(TargetType.SINGLE) }
    var selectedUids by remember { mutableStateOf(setOf<String>()) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Panel Admin · Envío FCM",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            IconButton(
                onClick = { stateHolder.refreshAdminData() },
                modifier = Modifier.semantics { contentDescription = "Actualizar usuarios autorizados e historial" },
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null)
            }
        }

        Text(
            text = "ID estable de borrador (Idempotency-Key): ${state.draftNotificationId}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TargetType.entries.forEach { option ->
                FilterChip(
                    selected = targetType == option,
                    onClick = {
                        targetType = option
                        if (option == TargetType.SINGLE && selectedUids.size > 1) {
                            selectedUids = setOf(selectedUids.first())
                        }
                    },
                    label = { Text(option.label) },
                )
            }
        }

        if (targetType != TargetType.ALL) {
            Text(
                text = "Destinatarios autorizados (${state.adminUsers.size}):",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            state.adminUsers.forEach { user ->
                val checked = user.uid in selectedUids
                Card(
                    onClick = {
                        selectedUids = when (targetType) {
                            TargetType.SINGLE -> setOf(user.uid)
                            TargetType.MULTIPLE -> if (checked) selectedUids - user.uid else selectedUids + user.uid
                            TargetType.ALL -> selectedUids
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { isChecked ->
                                selectedUids = when (targetType) {
                                    TargetType.SINGLE -> if (isChecked) setOf(user.uid) else emptySet()
                                    TargetType.MULTIPLE -> if (isChecked) selectedUids + user.uid else selectedUids - user.uid
                                    TargetType.ALL -> selectedUids
                                }
                            },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${user.displayName} (${user.role})", fontWeight = FontWeight.SemiBold)
                            Text(
                                "${user.email} · Dispositivos activos: ${user.activeDeviceCount}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }

        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Título visible (sin datos sensibles)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = body,
            onValueChange = { body = it },
            label = { Text("Cuerpo de la notificación (máx. 240 caracteres)") },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    stateHolder.sendAdminNotification(
                        targetType = targetType,
                        selectedUids = selectedUids,
                        title = title,
                        body = body,
                        reuseCurrentDraftId = false,
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(Icons.Default.Send, contentDescription = null)
                Text(" Enviar FCM", modifier = Modifier.padding(start = 6.dp))
            }

            OutlinedButton(
                onClick = {
                    stateHolder.sendAdminNotification(
                        targetType = targetType,
                        selectedUids = selectedUids,
                        title = title,
                        body = body,
                        reuseCurrentDraftId = true,
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Text("Probar Reintento")
            }
        }

        TextButton(onClick = { stateHolder.regenerateDraftNotificationId() }) {
            Text("Generar nuevo notificationId estable")
        }

        state.lastDispatchSummary?.let { summary ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null)
                        Text(
                            text = if (summary.deduplicated) " Reintento Deduplicado (Sin duplicar)" else " Último Envío Procesado",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text("ID: ${summary.notificationId}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Aceptados por FCM: ${summary.acceptedByFcmRecipients}/${summary.totalRecipients} · Tokens inválidos limpiados: ${summary.invalidTokensCleaned}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    summary.recipientOutcomes.forEach { out ->
                        Text(
                            "• ${out.uid.take(10)}...: FCM=${out.deliveryStatus}, Lectura=${out.readStatus}",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            text = "Auditoría de Envíos (${state.adminHistory.size})",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        state.adminHistory.forEach { item ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(item.title, fontWeight = FontWeight.SemiBold)
                    Text(item.body, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "ID: ${item.notificationId} · Modo: ${item.targetType} · Aceptados FCM: ${item.acceptedByFcmRecipients}/${item.totalRecipients}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeAndDarkModeSelector(
    currentTheme: InstitutionalTheme,
    currentDarkMode: DarkModePreference,
    onSelect: (InstitutionalTheme, DarkModePreference) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Tema Institucional", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InstitutionalTheme.entries.forEach { theme ->
                FilterChip(
                    selected = currentTheme == theme,
                    onClick = { onSelect(theme, currentDarkMode) },
                    label = { Text(theme.displayName) },
                )
            }
        }
        Text("Modo Visual", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DarkModePreference.entries.forEach { mode ->
                FilterChip(
                    selected = currentDarkMode == mode,
                    onClick = { onSelect(currentTheme, mode) },
                    label = { Text(mode.displayName) },
                )
            }
        }
    }
}
