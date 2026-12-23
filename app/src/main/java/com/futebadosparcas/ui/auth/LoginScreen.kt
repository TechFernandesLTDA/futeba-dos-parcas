package com.futebadosparcas.ui.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.futebadosparcas.BuildConfig
import com.futebadosparcas.R
import androidx.compose.ui.res.stringResource
import com.futebadosparcas.ui.theme.AppDimensions
import com.futebadosparcas.ui.theme.imePadding
import com.futebadosparcas.ui.theme.systemBarsPadding
import com.futebadosparcas.ui.theme.surfaceGradient
import com.futebadosparcas.util.ValidationHelper
@Composable
fun LoginScreen(
    uiState: LoginState,
    versionName: String = BuildConfig.VERSION_NAME,
    onGoogleSignInClick: () -> Unit,
    onAppleSignInClick: () -> Unit = {},
    onPasskeySignInClick: () -> Unit = {},
    isPasskeyLoading: Boolean = false,
    onEmailPasswordSignIn: (email: String, password: String) -> Unit,
    onForgotPassword: (email: String) -> Unit,
    onNavigateToRegister: () -> Unit,
    onNavigateToMain: () -> Unit
) {
    val context = LocalContext.current

    // Navegar automaticamente quando login for bem-sucedido
    LaunchedEffect(uiState) {
        if (uiState is LoginState.Success) {
            onNavigateToMain()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        // Background com gradiente sutil
        // Tela rolável com altura mínima igual à da tela: quando o cartão cresce
        // (mensagem de erro, formulário de e-mail, fonte grande), o conteúdo rola
        // em vez de o título ficar escondido atrás do cartão.
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(surfaceGradient())
                .systemBarsPadding()
                .imePadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .adaptiveContentWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    .padding(AppDimensions.spacing_extraLarge),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top Section: Logo e Título
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Spacer(modifier = Modifier.height(AppDimensions.spacing_massive))

                    // Logo do App (maior e mais proeminente)
                    AppLogo()

                    Spacer(modifier = Modifier.height(AppDimensions.spacing_huge))

                    // Nome do Aplicativo
                    Text(
                        text = stringResource(R.string.auth_title),
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { heading() }
                    )

                    Spacer(modifier = Modifier.height(AppDimensions.spacing_medium))

                    // Slogan
                    Text(
                        text = stringResource(R.string.auth_slogan),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = AppDimensions.spacing_huge)
                    )

                    Spacer(modifier = Modifier.height(AppDimensions.spacing_extraLarge))
                }

                // Middle Section: Login Card
                LoginCard(
                    uiState = uiState,
                    onGoogleSignInClick = onGoogleSignInClick,
                    onAppleSignInClick = onAppleSignInClick,
                    onPasskeySignInClick = onPasskeySignInClick,
                    isPasskeyLoading = isPasskeyLoading,
                    onEmailPasswordSignIn = onEmailPasswordSignIn,
                    onForgotPassword = onForgotPassword,
                    onNavigateToRegister = onNavigateToRegister
                )

                Spacer(modifier = Modifier.height(AppDimensions.spacing_extraLarge))

                // Bottom Section: Footer
                LoginFooter(versionName = versionName)

                Spacer(modifier = Modifier.height(AppDimensions.spacing_medium))
            }
        }
    }
}

@Composable
private fun AppLogo() {
    Card(
        modifier = Modifier.size(140.dp),
        shape = RoundedCornerShape(AppDimensions.radius_full),
        elevation = CardDefaults.cardElevation(defaultElevation = AppDimensions.elevation_large),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = R.mipmap.ic_launcher,
                contentDescription = stringResource(R.string.auth_logo_description),
                modifier = Modifier
                    .size(100.dp)
                    .clip(RoundedCornerShape(AppDimensions.radius_extraLarge)),
                contentScale = ContentScale.Fit
            )
        }
    }
}

@Composable
private fun LoginCard(
    uiState: LoginState,
    onGoogleSignInClick: () -> Unit,
    onAppleSignInClick: () -> Unit,
    onPasskeySignInClick: () -> Unit,
    isPasskeyLoading: Boolean,
    onEmailPasswordSignIn: (email: String, password: String) -> Unit,
    onForgotPassword: (email: String) -> Unit,
    onNavigateToRegister: () -> Unit
) {
    var showEmailForm by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    // Erros de validação client-side (#3184) - exibidos inline via supportingText
    var emailError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = AppDimensions.elevation_medium),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AppDimensions.spacing_huge),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_medium)
        ) {
            Text(
                text = stringResource(R.string.auth_sign_in_title),
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            Text(
                text = stringResource(R.string.auth_sign_in_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(AppDimensions.spacing_extraSmall))

            if (!showEmailForm) {
                AnimatedVisibility(
                    visible = uiState !is LoginState.Loading,
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_medium)
                    ) {
                        GoogleSignInButton(onClick = onGoogleSignInClick)
                        AppleSignInButton(onClick = onAppleSignInClick)
                        PasskeySignInButton(
                            onClick = onPasskeySignInClick,
                            isLoading = isPasskeyLoading,
                            enabled = !isPasskeyLoading && uiState !is LoginState.Loading
                        )
                    }
                }

                TextButton(onClick = { showEmailForm = true }) {
                    Text(stringResource(R.string.auth_sign_in_with_email))
                }
            } else {
                OutlinedTextField(
                    value = email,
                    onValueChange = {
                        email = it
                        emailError = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.auth_email_label)) },
                    leadingIcon = { Icon(Icons.Default.Email, contentDescription = null) },
                    isError = emailError != null,
                    supportingText = { emailError?.let { Text(it) } },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next
                    ),
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        passwordError = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.auth_password_label)) },
                    leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (passwordVisible) stringResource(R.string.auth_password_hide) else stringResource(R.string.auth_password_show)
                            )
                        }
                    },
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    isError = passwordError != null,
                    supportingText = { passwordError?.let { Text(it) } },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )

                Button(
                    onClick = {
                        // Validação client-side antes do submit (#3184)
                        emailError = ValidationHelper.validateEmail(email, context)
                        passwordError = ValidationHelper.validatePassword(password, context)
                        if (emailError == null && passwordError == null) {
                            onEmailPasswordSignIn(email, password)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = AppDimensions.height_button_large),
                    shape = RoundedCornerShape(AppDimensions.radius_medium),
                    enabled = email.isNotBlank() && password.isNotBlank() && uiState !is LoginState.Loading
                ) {
                    Text(stringResource(R.string.auth_sign_in_title))
                }

                TextButton(
                    onClick = {
                        // Valida formato do email antes de disparar o reset (#3184)
                        emailError = ValidationHelper.validateEmail(email, context)
                        if (emailError == null) {
                            onForgotPassword(email)
                        }
                    },
                    enabled = email.isNotBlank()
                ) {
                    Text(stringResource(R.string.auth_forgot_password))
                }

                TextButton(onClick = { showEmailForm = false }) {
                    Text(stringResource(R.string.auth_back_to_google))
                }
            }

            TextButton(onClick = onNavigateToRegister) {
                Text(stringResource(R.string.auth_no_account_register))
            }

            AnimatedVisibility(
                visible = uiState is LoginState.Loading,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_medium)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(AppDimensions.icon_extraLarge),
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 4.dp
                    )
                    Text(
                        text = stringResource(R.string.auth_authenticating),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(
                visible = uiState is LoginState.Error,
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut()
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppDimensions.radius_medium),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    // Resolve o resource id do erro em string localizada (#3184)
                    (uiState as? LoginState.Error)?.let { errorState ->
                        Text(
                            text = stringResource(errorState.errorResId),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(AppDimensions.spacing_medium)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GoogleSignInButton(
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = AppDimensions.height_input),
        shape = RoundedCornerShape(AppDimensions.radius_large),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 2.dp,
            pressedElevation = 6.dp
        )
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_google),
            contentDescription = null,
            modifier = Modifier.size(AppDimensions.icon_medium),
            tint = Color.Unspecified // Mantém as cores originais do ícone do Google
        )
        Spacer(modifier = Modifier.size(AppDimensions.spacing_medium))
        Text(
            text = stringResource(R.string.auth_sign_in_google),
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.SemiBold
            )
        )
    }
}

@Composable
private fun AppleSignInButton(
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = AppDimensions.height_input),
        shape = RoundedCornerShape(AppDimensions.radius_large),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.onSurface,
            contentColor = MaterialTheme.colorScheme.surface
        ),
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 2.dp,
            pressedElevation = 6.dp
        )
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_apple),
            contentDescription = null,
            modifier = Modifier.size(AppDimensions.icon_medium)
        )
        Spacer(modifier = Modifier.size(AppDimensions.spacing_medium))
        Text(
            text = stringResource(R.string.auth_sign_in_apple),
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.SemiBold
            )
        )
    }
}

@Composable
private fun PasskeySignInButton(
    onClick: () -> Unit,
    isLoading: Boolean,
    enabled: Boolean
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = AppDimensions.height_input),
        shape = RoundedCornerShape(AppDimensions.radius_large)
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(AppDimensions.icon_medium),
                strokeWidth = 2.dp
            )
        } else {
            Icon(
                imageVector = Icons.Default.Key,
                contentDescription = null,
                modifier = Modifier.size(AppDimensions.icon_medium)
            )
        }
        Spacer(modifier = Modifier.size(AppDimensions.spacing_medium))
        Text(
            text = stringResource(R.string.auth_sign_in_passkey),
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.SemiBold
            )
        )
    }
}

@Composable
private fun LoginFooter(versionName: String) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = stringResource(R.string.auth_developed_by),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            textAlign = TextAlign.Center
        )

        Text(
            text = stringResource(R.string.auth_developer_name),
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.Bold
            ),
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(AppDimensions.spacing_extraSmall))

        Text(
            text = stringResource(R.string.auth_version, versionName),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            textAlign = TextAlign.Center
        )
    }
}
