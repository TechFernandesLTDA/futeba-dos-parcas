package com.futebadosparcas.ui.components

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import com.futebadosparcas.R
import androidx.compose.ui.res.stringResource

/**
 * Galeria de fotos horizontal com suporte a:
 * - Thumbnails clicáveis
 * - Visualização em tela cheia
 * - Navegação por swipe
 * - Indicador de posição
 */
@Composable
fun PhotoGalleryPreview(
    photos: List<String>,
    modifier: Modifier = Modifier,
    maxVisibleThumbnails: Int = 4,
    thumbnailHeight: Int = 100,
    onViewAll: (() -> Unit)? = null
) {
    var showFullScreen by remember { mutableStateOf(false) }
    var selectedIndex by remember { mutableIntStateOf(0) }

    if (photos.isEmpty()) {
        // Estado vazio
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(thumbnailHeight.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PhotoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.photo_gallery_no_photos),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    val visiblePhotos = remember(photos, maxVisibleThumbnails) {
        photos.take(maxVisibleThumbnails)
    }

    Column(modifier = modifier) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(
                items = visiblePhotos,
                key = { index, photo -> "${index}_$photo" },
                contentType = { _, _ -> "photo_thumbnail" }
            ) { index, photo ->
                Box(
                    modifier = Modifier
                        .size(thumbnailHeight.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            selectedIndex = index
                            showFullScreen = true
                        }
                ) {
                    AsyncImage(
                        model = photo,
                        contentDescription = stringResource(R.string.cd_photo_number, index + 1),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )

                    // Overlay para última foto mostrando quantidade restante
                    if (index == maxVisibleThumbnails - 1 && photos.size > maxVisibleThumbnails) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "+${photos.size - maxVisibleThumbnails}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Botão "Ver todas"
            if (onViewAll != null && photos.size > maxVisibleThumbnails) {
                item {
                    Box(
                        modifier = Modifier
                            .size(thumbnailHeight.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .clickable { onViewAll() },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.PhotoLibrary,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = stringResource(R.string.photo_gallery_view_all),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        }

        // Contador de fotos
        if (photos.size > 1) {
            Text(
                text = stringResource(R.string.photo_gallery_count_label, photos.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }

    // Dialog de visualização em tela cheia
    if (showFullScreen) {
        FullScreenPhotoGallery(
            photos = photos,
            initialIndex = selectedIndex,
            onDismiss = { showFullScreen = false }
        )
    }
}

/**
 * Galeria de fotos em tela cheia com paginação e zoom.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullScreenPhotoGallery(
    photos: List<String>,
    initialIndex: Int = 0,
    onDismiss: () -> Unit
) {
    val pagerState = rememberPagerState(
        initialPage = initialIndex,
        pageCount = { photos.size }
    )
    val scope = rememberCoroutineScope()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        // Fundo usa scrim do tema para respeitar dark/light mode (#2138)
        val scrimColor = MaterialTheme.colorScheme.scrim
        val onScrimColor = MaterialTheme.colorScheme.inverseOnSurface
        val overlayColor = scrimColor.copy(alpha = 0.5f)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimColor)
        ) {
            // Pager de fotos
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                ZoomableImage(
                    imageUrl = photos[page],
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Top bar com botão de fechar
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(
                            R.string.photo_gallery_count,
                            pagerState.currentPage + 1,
                            photos.size
                        ),
                        color = onScrimColor
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.photo_gallery_close),
                            tint = onScrimColor
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = overlayColor
                ),
                modifier = Modifier.align(Alignment.TopCenter)
            )

            // Indicadores de página
            if (photos.size > 1) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    repeat(photos.size) { index ->
                        val isSelected = pagerState.currentPage == index
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .size(if (isSelected) 10.dp else 8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) onScrimColor
                                    else onScrimColor.copy(alpha = 0.5f)
                                )
                                .clickable {
                                    scope.launch {
                                        pagerState.animateScrollToPage(index)
                                    }
                                }
                        )
                    }
                }
            }

            // Botões de navegação (para telas maiores)
            if (photos.size > 1) {
                // Botão anterior
                if (pagerState.currentPage > 0) {
                    IconButton(
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage - 1)
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 8.dp)
                            .size(48.dp)
                            .background(overlayColor, CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.photo_gallery_previous),
                            tint = onScrimColor
                        )
                    }
                }

                // Botão próximo
                if (pagerState.currentPage < photos.size - 1) {
                    IconButton(
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 8.dp)
                            .size(48.dp)
                            .background(overlayColor, CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = stringResource(R.string.photo_gallery_next),
                            tint = onScrimColor
                        )
                    }
                }
            }
        }
    }
}

/**
 * Imagem com suporte a zoom (pinch-to-zoom e double-tap).
 */
@Composable
private fun ZoomableImage(
    imageUrl: String,
    modifier: Modifier = Modifier
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    val minScale = 1f
    val maxScale = 3f

    val zoomOutLabel = stringResource(R.string.photo_gallery_zoom_out)
    val zoomResetLabel = stringResource(R.string.photo_gallery_zoom_reset)
    val zoomInLabel = stringResource(R.string.photo_gallery_zoom_in)
    val controlsContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f)
    val controlsContentColor = MaterialTheme.colorScheme.onSurface
    val disabledContentColor = controlsContentColor.copy(alpha = 0.38f)

    Box(
        modifier = modifier
            .onSizeChanged { containerSize = it }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    // Aplicar zoom
                    val newScale = (scale * zoom).coerceIn(minScale, maxScale)

                    // Calcular limites de pan baseados no zoom
                    val maxOffsetX = (size.width * (newScale - 1) / 2)
                    val maxOffsetY = (size.height * (newScale - 1) / 2)

                    // Aplicar pan com limites
                    if (newScale > 1f) {
                        offsetX = (offsetX + pan.x).coerceIn(-maxOffsetX, maxOffsetX)
                        offsetY = (offsetY + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }

                    scale = newScale
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        // Toggle entre zoom 1x e 2x
                        if (scale > 1f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            scale = 2f
                        }
                    }
                )
            }
    ) {
        AsyncImage(
            model = imageUrl,
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offsetX,
                    translationY = offsetY
                ),
            contentScale = ContentScale.Fit
        )

        // WCAG 2.5.1: Controles visíveis de toque simples para zoom
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 48.dp),
            shape = RoundedCornerShape(24.dp),
            color = controlsContainerColor,
            contentColor = controlsContentColor
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        val newScale = (scale - 0.5f).coerceAtLeast(minScale)
                        if (newScale <= 1f) {
                            offsetX = 0f
                            offsetY = 0f
                        } else if (containerSize.width > 0 && containerSize.height > 0) {
                            val maxOffsetX = containerSize.width * (newScale - 1f) / 2f
                            val maxOffsetY = containerSize.height * (newScale - 1f) / 2f
                            offsetX = offsetX.coerceIn(-maxOffsetX, maxOffsetX)
                            offsetY = offsetY.coerceIn(-maxOffsetY, maxOffsetY)
                        }
                        scale = newScale
                    },
                    enabled = scale > minScale,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ZoomOut,
                        contentDescription = zoomOutLabel,
                        tint = if (scale > minScale) controlsContentColor else disabledContentColor
                    )
                }

                IconButton(
                    onClick = {
                        scale = 1f
                        offsetX = 0f
                        offsetY = 0f
                    },
                    enabled = scale > 1f,
                    modifier = Modifier
                        .size(48.dp)
                        .semantics { contentDescription = zoomResetLabel }
                ) {
                    Text(
                        text = "1x",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (scale > 1f) controlsContentColor else disabledContentColor,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                }

                IconButton(
                    onClick = {
                        scale = (scale + 0.5f).coerceAtMost(maxScale)
                    },
                    enabled = scale < maxScale,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ZoomIn,
                        contentDescription = zoomInLabel,
                        tint = if (scale < maxScale) controlsContentColor else disabledContentColor
                    )
                }
            }
        }
    }
}

/**
 * Carousel simples para exibição de fotos em cards.
 */
@Composable
fun PhotoCarousel(
    photos: List<String>,
    modifier: Modifier = Modifier,
    height: Int = 180
) {
    if (photos.isEmpty()) return

    val pagerState = rememberPagerState(pageCount = { photos.size })

    Box(modifier = modifier.height(height.dp)) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            AsyncImage(
                model = photos[page],
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }

            // Indicadores de página
        if (photos.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp)
                    .background(
                        MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f),
                        RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                repeat(photos.size) { index ->
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 2.dp)
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                if (pagerState.currentPage == index) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.5f)
                                }
                            )
                    )
                }
            }
        }
    }
}
