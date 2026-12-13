package com.futebadosparcas.ui.groups

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextOverflow
import com.futebadosparcas.ui.components.design.AppTopBar
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource as androidStringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.components.CachedProfileImage
import com.futebadosparcas.ui.theme.FutebaTheme
import com.futebadosparcas.ui.theme.AppDimensions
import com.futebadosparcas.ui.theme.imePadding
import java.io.File
import com.futebadosparcas.R
import com.futebadosparcas.domain.model.GameGender
import androidx.compose.ui.res.stringResource

/**
 * Tela moderna de criação de grupo em Jetpack Compose
 *
 * Features:
 * - Material Design 3
 * - Image picker para câmera/galeria
 * - Validação inline em tempo real
 * - Upload progress indicator
 * - Animações fluidas
 * - Preparado para KMP (lógica no ViewModel)
 * - Acessibilidade completa
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CreateGroupScreen(
    viewModel: GroupsViewModel,
    onNavigateBack: () -> Unit,
    onGroupCreated: (groupId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val createGroupState by viewModel.createGroupState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current

    // Estados locais da UI (sobrevivem a rotação / process death)
    var groupName by rememberSaveable { mutableStateOf("") }
    var groupDescription by rememberSaveable { mutableStateOf("") }
    var selectedPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var showPhotoOptionsDialog by remember { mutableStateOf(false) }
    var nameTouched by rememberSaveable { mutableStateOf(false) }
    var submitAttempted by rememberSaveable { mutableStateOf(false) }
    var nameHadFocus by remember { mutableStateOf(false) }
    // Genero padrao do grupo (FASE 2). null = "Sem padrao".
    var defaultGender by rememberSaveable { mutableStateOf<String?>(null) }
    // Visibilidade pública/privada (paridade 2027 Web/Android/iOS)
    var isPublic by rememberSaveable { mutableStateOf(false) }

    // Validação após interação (blur ou submit) para não piscar erro no 1º caractere
    val rawNameError = remember(groupName, resources) {
        when {
            groupName.trim().isEmpty() -> resources.getString(R.string.validation_name_required)
            groupName.trim().length < 3 -> resources.getString(R.string.create_group_error_name_min)
            groupName.trim().length > 50 -> resources.getString(R.string.create_group_error_name_max)
            !groupName.trim().matches(Regex("^[\\p{L}\\p{N}\\s\\-_']+$")) ->
                resources.getString(R.string.create_group_error_name_invalid)
            else -> null
        }
    }
    val nameError = if (nameTouched || submitAttempted) rawNameError else null

    val isSubmitting = createGroupState is CreateGroupUiState.Loading
    val isCreateButtonEnabled = !isSubmitting

    // FIX android-audit A1-H4: dirty guard previne perda de dados em system back gesture
    // ou no botão fechar do TopBar quando user já preencheu campos.
    val isDirty = groupName.isNotEmpty() ||
                  groupDescription.isNotEmpty() ||
                  selectedPhotoUri != null ||
                  defaultGender != null ||
                  isPublic
    val attemptExit = com.futebadosparcas.ui.components.rememberDiscardChangesGuard(
        isDirty = isDirty,
        onConfirmedExit = onNavigateBack,
    )

    // Launcher para galeria
    // FIX Play Store policy (2026-05-08): Photo Picker em vez de GetContent
    // pra evitar uso inválido de READ_MEDIA_IMAGES.
    val pickImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        selectedPhotoUri = uri
    }

    // Launcher para câmera
    val tempCameraUri = remember { mutableStateOf<Uri?>(null) }
    val takePictureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            selectedPhotoUri = tempCameraUri.value
        }
    }

    // Observa estado de criação
    LaunchedEffect(createGroupState) {
        when (val state = createGroupState) {
            is CreateGroupUiState.Success -> {
                // Navega para detalhes do grupo criado
                onGroupCreated(state.group.id)
                viewModel.resetCreateGroupState()
            }
            is CreateGroupUiState.Error -> {
                // Erro já é mostrado na UI
            }
            else -> {}
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.create_group_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() }
                    )
                },
                navigationIcon = {
                    val closeCd = stringResource(R.string.create_group_cd_close)
                    IconButton(
                        onClick = attemptExit,
                        modifier = Modifier.semantics {
                            contentDescription = closeCd
                        }
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null)
                    }
                },
                colors = AppTopBar.surfaceColors()
            )
        }
    ) { paddingValues ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .adaptiveContentWidth()
                .padding(paddingValues)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Seção de foto do grupo
            GroupPhotoSection(
                photoUri = selectedPhotoUri,
                onPhotoClick = { showPhotoOptionsDialog = true },
                modifier = Modifier.padding(bottom = 24.dp)
            )

            // Campo de nome
            OutlinedTextField(
            // FIX #4137: teclado com capitalização para campos de texto livre.
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                value = groupName,
                onValueChange = { if (it.length <= 50) groupName = it },
                label = { Text(stringResource(R.string.fragment_create_group_hint_2)) },
                isError = nameError != null,
                supportingText = nameError?.let { { Text(it) } },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused) {
                            nameHadFocus = true
                        } else if (nameHadFocus) {
                            nameTouched = true
                        }
                    }
                    .padding(bottom = 8.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                )
            )

            // Contador de caracteres
            Text(
                text = "${groupName.length}/50",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(bottom = 16.dp)
            )

            // Campo de descrição
            OutlinedTextField(
            // FIX #4137: teclado com capitalização para campos de texto livre.
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                value = groupDescription,
                onValueChange = {
                    if (it.length <= 200) groupDescription = it
                },
                label = { Text(stringResource(R.string.fragment_create_group_hint_3)) },
                minLines = 3,
                maxLines = 5,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                )
            )

            // Contador de caracteres descrição
            Text(
                text = "${groupDescription.length}/200",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(bottom = 24.dp)
            )

            // Dica informativa
            Text(
                text = stringResource(R.string.fragment_create_group_text_4),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 24.dp)
            )

            // Genero padrao dos jogos do grupo (FASE 2). Opcional: "Sem padrao" = null.
            Text(
                text = stringResource(R.string.group_default_gender),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .align(Alignment.Start)
                    .padding(bottom = 8.dp)
            )
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val genderOptions: List<Pair<String?, String>> = listOf(
                    null to stringResource(R.string.group_default_gender_none),
                    GameGender.MALE.name to stringResource(R.string.game_gender_male),
                    GameGender.FEMALE.name to stringResource(R.string.game_gender_female),
                    GameGender.MIXED.name to stringResource(R.string.game_gender_mixed)
                )
                genderOptions.forEach { (value, label) ->
                    FilterChip(
                        selected = defaultGender == value,
                        onClick = { defaultGender = value },
                        label = { Text(label) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .semantics { contentDescription = label }
                    )
                }
            }

            // Visibilidade pública/privada (paridade Web/Android/iOS)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 20.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.create_group_public_toggle_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.create_group_public_toggle_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = isPublic,
                        onCheckedChange = { isPublic = it }
                    )
                }
            }

            // Indicador de upload
            AnimatedVisibility(
                visible = createGroupState is CreateGroupUiState.Loading,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(bottom = 16.dp)
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    )
                    Text(
                        text = if (selectedPhotoUri != null) {
                            stringResource(R.string.create_group_uploading)
                        } else {
                            stringResource(R.string.create_group_creating)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Mensagem de erro
            AnimatedVisibility(
                visible = createGroupState is CreateGroupUiState.Error,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                ) {
                    Text(
                        text = (createGroupState as? CreateGroupUiState.Error)?.message ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            // Botão de criar
            Button(
                onClick = {
                    submitAttempted = true
                    if (rawNameError == null) {
                        viewModel.createGroup(
                            name = groupName.trim(),
                            description = groupDescription.trim(),
                            photoUri = selectedPhotoUri,
                            defaultGender = defaultGender,
                            isPublic = isPublic
                        )
                    }
                },
                enabled = isCreateButtonEnabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                if (createGroupState is CreateGroupUiState.Loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(
                        text = stringResource(R.string.fragment_create_group_text_5),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }

    // Dialog de opções de foto
    if (showPhotoOptionsDialog) {
        PhotoOptionsDialog(
            onDismiss = { showPhotoOptionsDialog = false },
            onCameraClick = {
                showPhotoOptionsDialog = false
                try {
                    val photoFile = File.createTempFile(
                        "group_photo_",
                        ".jpg",
                        context.cacheDir
                    )
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        photoFile
                    )
                    tempCameraUri.value = uri
                    takePictureLauncher.launch(uri)
                } catch (e: Exception) {
                    // Erro será tratado pelo launcher
                }
            },
            onGalleryClick = {
                showPhotoOptionsDialog = false
                pickImageLauncher.launch(
                    PickVisualMediaRequest(
                        ActivityResultContracts.PickVisualMedia.ImageOnly
                    )
                )
            }
        )
    }
}

/**
 * Seção de foto do grupo com animação de borda ao selecionar
 */
@Composable
private fun GroupPhotoSection(
    photoUri: Uri?,
    onPhotoClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val photoCd = stringResource(R.string.create_group_cd_photo)
    val hasPhoto = photoUri != null

    // Valores estáticos para otimização - sem animação
    val borderColor = if (hasPhoto)
        MaterialTheme.colorScheme.primary
    else
        MaterialTheme.colorScheme.outlineVariant

    val borderWidth = if (hasPhoto) 3.dp else 1.dp

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        // Preview da foto
        Box(
            modifier = Modifier
                .size(120.dp)
                .clip(CircleShape)
                .border(
                    width = borderWidth,
                    color = borderColor,
                    shape = CircleShape
                )
                .clickable(onClick = onPhotoClick)
                .semantics {
                    contentDescription = photoCd
                },
            contentAlignment = Alignment.Center
        ) {
            if (photoUri != null) {
                CachedProfileImage(
                    photoUrl = photoUri.toString(),
                    userName = "Grupo",
                    size = 120.dp
                )
            } else {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = CircleShape
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_groups),
                        contentDescription = null,
                        modifier = Modifier.padding(30.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Botão de adicionar/alterar foto
        TextButton(
            onClick = onPhotoClick,
            modifier = Modifier.padding(top = 8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                modifier = Modifier.size(AppDimensions.spacing_medium)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(
                    if (hasPhoto)
                        R.string.create_group_change_photo
                    else
                        R.string.create_group_add_photo
                )
            )
        }
    }
}

/**
 * Dialog para escolher entre câmera ou galeria
 */
@Composable
private fun PhotoOptionsDialog(
    onDismiss: () -> Unit,
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(R.string.create_group_photo_dialog_title))
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Opção câmera
                OutlinedCard(
                    onClick = onCameraClick,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = stringResource(R.string.create_group_photo_dialog_camera),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }

                // Opção galeria
                OutlinedCard(
                    onClick = onGalleryClick,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = stringResource(R.string.create_group_photo_dialog_gallery),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
