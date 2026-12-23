package com.futebadosparcas.ui.locations.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.futebadosparcas.data.service.CommunityVenuePhotoItem
import com.futebadosparcas.data.service.CommunityVenuePostItem
import com.futebadosparcas.data.service.VenueSelfServiceSnapshot

private val POST_TYPE_OPTIONS = listOf(
    "RESENHA" to "Resenha",
    "VAGA_ABERTA" to "Vaga",
    "ALERTA_QUADRA" to "Alerta",
    "CONVITE_GRUPO" to "Convite"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VenueCommunitySelfServiceCard(
    snapshot: VenueSelfServiceSnapshot,
    currentUserId: String?,
    isBusy: Boolean,
    onPickPhoto: () -> Unit,
    onVotePhoto: (photoId: String, vote: String) -> Unit,
    onPostMessage: (type: String, message: String) -> Unit,
    onReactMessage: (postId: String, action: String) -> Unit,
    onCreateGroupClick: () -> Unit,
    onShareWhatsAppClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showComposer by remember { mutableStateOf(false) }
    var selectedType by remember { mutableStateOf("RESENHA") }
    var messageDraft by remember { mutableStateOf("") }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Comunidade Autossuficiente",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Envie e valide fotos, converse na resenha, convide no WhatsApp ou crie seu grupo direto desta quadra.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Quick Actions (alvos >= 48dp)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onPickPhoto,
                    enabled = !isBusy,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Enviar foto")
                }
                FilledTonalButton(
                    onClick = { showComposer = !showComposer },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Resenha")
                }
                FilledTonalButton(
                    onClick = onCreateGroupClick,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Default.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Criar grupo")
                }
                OutlinedButton(
                    onClick = onShareWhatsAppClick,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("WhatsApp")
                }
            }

            if (isBusy) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Atualizando comunidade...",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Inline Resenha Composer
            if (showComposer) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            POST_TYPE_OPTIONS.forEach { (key, label) ->
                                FilterChip(
                                    selected = selectedType == key,
                                    onClick = { selectedType = key },
                                    label = { Text(label) }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = messageDraft,
                            onValueChange = { if (it.length <= 600) messageDraft = it },
                            label = { Text("Recado para a comunidade") },
                            placeholder = { Text("Vaga aberta, chuva, gramado ou convite...") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = { showComposer = false }) {
                                Text("Cancelar")
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    val trimmed = messageDraft.trim()
                                    if (trimmed.length >= 5) {
                                        onPostMessage(selectedType, trimmed)
                                        messageDraft = ""
                                        showComposer = false
                                    }
                                },
                                enabled = !isBusy && messageDraft.trim().length >= 5,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Publicar")
                            }
                        }
                    }
                }
            }

            // Community Photos Gallery
            if (snapshot.photos.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    text = "Fotos da comunidade (${snapshot.photos.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(snapshot.photos, key = { it.id }) { photo ->
                        CommunityPhotoTile(
                            photo = photo,
                            isOwn = currentUserId != null && currentUserId == photo.uploaderUid,
                            enabled = !isBusy,
                            onConfirm = { onVotePhoto(photo.id, "CONFIRM") },
                            onReject = { onVotePhoto(photo.id, "REJECT") }
                        )
                    }
                }
            }

            // Community Resenha Feed
            if (snapshot.posts.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    text = "Resenha ao vivo (${snapshot.posts.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                snapshot.posts.take(6).forEach { post ->
                    CommunityPostRow(
                        post = post,
                        isOwn = currentUserId != null && currentUserId == post.authorUid,
                        enabled = !isBusy,
                        onLike = { onReactMessage(post.id, "LIKE") },
                        onFlag = { onReactMessage(post.id, "FLAG") }
                    )
                }
            }
        }
    }
}

@Composable
private fun CommunityPhotoTile(
    photo: CommunityVenuePhotoItem,
    isOwn: Boolean,
    enabled: Boolean,
    onConfirm: () -> Unit,
    onReject: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.width(196.dp)
    ) {
        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AsyncImage(
                model = photo.photoUrl,
                contentDescription = photo.caption ?: "Foto da comunidade",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
            Text(
                text = if (photo.status == "APPROVED") "Aprovada • ${photo.uploaderName}" else "Em validação • ${photo.uploaderName}",
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!photo.caption.isNullOrBlank()) {
                Text(
                    text = photo.caption,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!isOwn) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(
                        onClick = onConfirm,
                        enabled = enabled,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.ThumbUp, contentDescription = "Confirmar foto", modifier = Modifier.size(16.dp))
                    }
                    OutlinedButton(
                        onClick = onReject,
                        enabled = enabled,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.ThumbDown, contentDescription = "Reportar foto", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CommunityPostRow(
    post: CommunityVenuePostItem,
    isOwn: Boolean,
    enabled: Boolean,
    onLike: () -> Unit,
    onFlag: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val typeLabel = POST_TYPE_OPTIONS.firstOrNull { it.first == post.type }?.second ?: "Resenha"
            Text(
                text = "${post.authorName} • $typeLabel",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = post.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onLike, enabled = enabled) {
                    Icon(Icons.Default.ThumbUp, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (post.likesCount > 0) "Curtir (${post.likesCount})" else "Curtir")
                }
                if (!isOwn) {
                    TextButton(onClick = onFlag, enabled = enabled && !post.flaggedByMe) {
                        Icon(Icons.Default.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (post.flaggedByMe) "Sinalizado" else "Sinalizar")
                    }
                }
            }
        }
    }
}
