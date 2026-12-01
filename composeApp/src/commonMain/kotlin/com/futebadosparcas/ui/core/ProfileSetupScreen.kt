package com.futebadosparcas.ui.core

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.futebadosparcas.compose.resources.Res
import com.futebadosparcas.compose.resources.continue_button
import com.futebadosparcas.compose.resources.field_type_campo
import com.futebadosparcas.compose.resources.field_type_futsal
import com.futebadosparcas.compose.resources.field_type_society
import com.futebadosparcas.compose.resources.position_defender
import com.futebadosparcas.compose.resources.position_goalkeeper
import com.futebadosparcas.compose.resources.position_midfielder
import com.futebadosparcas.compose.resources.position_striker
import com.futebadosparcas.compose.resources.profile_setup_field_type
import com.futebadosparcas.compose.resources.profile_setup_name
import com.futebadosparcas.compose.resources.profile_setup_name_hint
import com.futebadosparcas.compose.resources.profile_setup_nickname
import com.futebadosparcas.compose.resources.profile_setup_nickname_hint
import com.futebadosparcas.compose.resources.profile_setup_position
import com.futebadosparcas.compose.resources.profile_setup_skip
import com.futebadosparcas.compose.resources.profile_setup_subtitle
import com.futebadosparcas.compose.resources.profile_setup_title
import org.jetbrains.compose.resources.stringResource

/**
 * Dados coletados na configuração inicial do perfil.
 */
data class ProfileSetupData(
    val name: String,
    val nickname: String?,
    val preferredPosition: String?,
    val preferredFieldTypes: List<String>
)

/**
 * Tela de configuração inicial do perfil.
 * Coleta informações básicas do jogador.
 */
@Composable
fun ProfileSetupScreen(
    onContinue: (ProfileSetupData) -> Unit,
    onSkip: () -> Unit
) {
    val scrollState = rememberScrollState()

    var name by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var selectedPosition by remember { mutableStateOf<String?>(null) }
    var societySelected by remember { mutableStateOf(false) }
    var futsalSelected by remember { mutableStateOf(false) }
    var campoSelected by remember { mutableStateOf(false) }

    val positions = listOf(
        stringResource(Res.string.position_goalkeeper) to "goalkeeper",
        stringResource(Res.string.position_defender) to "defender",
        stringResource(Res.string.position_midfielder) to "midfielder",
        stringResource(Res.string.position_striker) to "striker"
    )

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .heightIn(min = maxHeight)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(modifier = Modifier.height(32.dp))

                    // Título
                    Text(
                        text = stringResource(Res.string.profile_setup_title),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.semantics { heading() }
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = stringResource(Res.string.profile_setup_subtitle),
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(32.dp))

                    // Campo Nome
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(Res.string.profile_setup_name)) },
                        placeholder = { Text(stringResource(Res.string.profile_setup_name_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    // Campo Apelido
                    OutlinedTextField(
                        value = nickname,
                        onValueChange = { nickname = it },
                        label = { Text(stringResource(Res.string.profile_setup_nickname)) },
                        placeholder = { Text(stringResource(Res.string.profile_setup_nickname_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    // Posição Preferida
                    Text(
                        text = stringResource(Res.string.profile_setup_position),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        positions.take(2).forEach { (label, value) ->
                            FilterChip(
                                selected = selectedPosition == value,
                                onClick = { selectedPosition = if (selectedPosition == value) null else value },
                                label = { Text(label) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        positions.drop(2).forEach { (label, value) ->
                            FilterChip(
                                selected = selectedPosition == value,
                                onClick = { selectedPosition = if (selectedPosition == value) null else value },
                                label = { Text(label) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    // Tipo de Campo Preferido
                    Text(
                        text = stringResource(Res.string.profile_setup_field_type),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = societySelected,
                            onClick = { societySelected = !societySelected },
                            label = { Text(stringResource(Res.string.field_type_society)) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = futsalSelected,
                            onClick = { futsalSelected = !futsalSelected },
                            label = { Text(stringResource(Res.string.field_type_futsal)) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = campoSelected,
                            onClick = { campoSelected = !campoSelected },
                            label = { Text(stringResource(Res.string.field_type_campo)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(modifier = Modifier.height(32.dp))

                    // Botão Continuar
                    Button(
                        onClick = {
                            val fieldTypes = mutableListOf<String>()
                            if (societySelected) fieldTypes.add("SOCIETY")
                            if (futsalSelected) fieldTypes.add("FUTSAL")
                            if (campoSelected) fieldTypes.add("CAMPO")

                            onContinue(
                                ProfileSetupData(
                                    name = name.ifBlank { "" },
                                    nickname = nickname.ifBlank { null },
                                    preferredPosition = selectedPosition,
                                    preferredFieldTypes = fieldTypes
                                )
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(
                            text = stringResource(Res.string.continue_button),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Botão Pular
                    TextButton(onClick = onSkip) {
                        Text(
                            text = stringResource(Res.string.profile_setup_skip),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}
