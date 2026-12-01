package com.futebadosparcas.ui.game_experience

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.graphics.toColorInt
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.futebadosparcas.data.model.MVPVoteResult
import com.futebadosparcas.domain.model.VoteCategory
import com.futebadosparcas.R
import com.futebadosparcas.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Utilitário para gerar e compartilhar cards de resultado MVP.
 * Renderiza usando Canvas nativo do Android para compatibilidade.
 * Suporta temas claro/escuro.
 */
object ShareMVPCardHelper {

    private const val TAG = "ShareMVPCardHelper"
    private const val CARD_WIDTH = 600
    private const val CARD_HEIGHT = 800
    private const val CARD_PADDING = 32f
    private const val CORNER_RADIUS = 24f

    private const val PLAY_STORE_URL = "https://play.google.com/store/apps/details?id=com.futebadosparcas"

    // Cores do tema escuro
    private val DARK_BG = "#1A1A2E".toColorInt()
    private val DARK_SURFACE = "#2D2D44".toColorInt()
    private val DARK_TEXT_PRIMARY = "#FFFFFF".toColorInt()
    private val DARK_TEXT_SECONDARY = "#8888AA".toColorInt()

    // Cores do tema claro
    private val LIGHT_BG = "#FFFFFF".toColorInt()
    private val LIGHT_SURFACE = "#F5F5F5".toColorInt()
    private val LIGHT_TEXT_PRIMARY = "#1A1A2E".toColorInt()
    private val LIGHT_TEXT_SECONDARY = "#666688".toColorInt()

    // Cores fixas (usadas em ambos temas)
    private val GOLD_COLOR = "#FFD700".toColorInt()
    private val SILVER_COLOR = "#E0E0E0".toColorInt()
    private val BRONZE_COLOR = "#CD7F32".toColorInt()
    private val GREEN_COLOR = "#00852A".toColorInt()
    private val MVP_COLOR = "#FFD700".toColorInt()
    private val GK_COLOR = "#4CAF50".toColorInt()
    private val WORST_COLOR = "#FF5722".toColorInt()

    /**
     * Gera e compartilha o card de resultado da votação.
     */
    fun shareResultCard(
        context: Context,
        category: VoteCategory,
        results: List<MVPVoteResult>,
        gameInfo: GameResultInfo?,
        scope: CoroutineScope
    ) {
        if (results.isEmpty()) return

        // Usa o scope lifecycle-aware do caller (viewModelScope) em vez de
        // um CoroutineScope solto, evitando vazamento de coroutine.
        scope.launch {
            try {
                // Carregar fotos dos jogadores
                val photoBitmaps = mutableMapOf<String, Bitmap?>()
                results.take(3).forEach { result ->
                    photoBitmaps[result.playerId] = loadPlayerPhoto(context, result.playerPhoto)
                }

                // Detectar tema
                val isDarkMode = (context.resources.configuration.uiMode and
                        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

                // Criar bitmap
                val bitmap = createResultCardBitmap(
                    context, category, results, gameInfo, isDarkMode, photoBitmaps
                )

                // Salvar em arquivo
                val cachePath = File(context.cacheDir, "images")
                cachePath.mkdirs()
                val file = File(cachePath, "mvp_result_${category.name}_${System.currentTimeMillis()}.png")

                withContext(Dispatchers.IO) {
                    FileOutputStream(file).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                }

                // Obter URI via FileProvider
                val contentUri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )

                // Texto de compartilhamento
                val winner = results.first()
                val categoryName = context.getString(getCategoryDisplayNameRes(category))
                val shareText = context.getString(
                    R.string.share_card_share_text_winner,
                    winner.playerName,
                    categoryName,
                    winner.voteCount,
                    winner.percentage.toInt(),
                    gameInfo?.team1Name ?: "",
                    gameInfo?.team1Score ?: 0,
                    gameInfo?.team2Score ?: 0,
                    gameInfo?.team2Name ?: "",
                    gameInfo?.location ?: "",
                    PLAY_STORE_URL
                )

                // Criar intent de compartilhamento
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, contentUri)
                    putExtra(Intent.EXTRA_TEXT, shareText)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }

                // Tentar Instagram primeiro, senão abre seletor
                try {
                    shareIntent.setPackage("com.instagram.android")
                    context.startActivity(shareIntent)
                } catch (e: Exception) {
                    shareIntent.setPackage(null)
                    context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.share_card_share_via)))
                }

                // Limpar recursos
                bitmap.recycle()
                photoBitmaps.values.forEach { it?.recycle() }

            } catch (e: Exception) {
                AppLogger.e(TAG, "Erro ao compartilhar card MVP", e)
                Toast.makeText(
                    context,
                    context.getString(R.string.share_card_error, e.message ?: ""),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    /**
     * Carrega a foto do jogador usando Coil.
     */
    private suspend fun loadPlayerPhoto(context: Context, photoUrl: String?): Bitmap? {
        if (photoUrl.isNullOrBlank()) return null

        return withContext(Dispatchers.IO) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(photoUrl)
                    .size(150, 150)
                    .allowHardware(false)
                    .build()

                val result = context.imageLoader.execute(request)
                if (result is SuccessResult) {
                    result.image.toBitmap()
                } else null
            } catch (e: Exception) {
                null
            }
        }
    }

    private data class ResultCardPalette(
        val bgColor: Int,
        val textPrimary: Int,
        val textSecondary: Int
    )

    private data class ResultDrawContext(
        val canvas: Canvas,
        val paint: Paint,
        val palette: ResultCardPalette
    )

    private data class PodiumSlot(
        val result: MVPVoteResult,
        val photo: Bitmap?,
        val centerX: Float,
        val yPos: Float,
        val photoRadius: Float,
        val positionColor: Int,
        val positionLabel: String,
        val isWinner: Boolean,
        val votesText: String
    )

    private fun createResultPalette(isDarkMode: Boolean): ResultCardPalette = if (isDarkMode) {
        ResultCardPalette(DARK_BG, DARK_TEXT_PRIMARY, DARK_TEXT_SECONDARY)
    } else {
        ResultCardPalette(LIGHT_BG, LIGHT_TEXT_PRIMARY, LIGHT_TEXT_SECONDARY)
    }

    private fun getCategoryVisual(category: VoteCategory): Pair<Int, String> = when (category) {
        VoteCategory.MVP -> MVP_COLOR to "🏆"
        VoteCategory.BEST_GOALKEEPER -> GK_COLOR to "🧤"
        VoteCategory.WORST -> WORST_COLOR to "😅"
        VoteCategory.CUSTOM -> GREEN_COLOR to "⭐"
    }

    /**
     * Cria o bitmap do card de resultado usando Canvas nativo.
     */
    private fun createResultCardBitmap(
        context: Context,
        category: VoteCategory,
        results: List<MVPVoteResult>,
        gameInfo: GameResultInfo?,
        isDarkMode: Boolean,
        photoBitmaps: Map<String, Bitmap?>
    ): Bitmap {
        val palette = createResultPalette(isDarkMode)
        val bitmap = createBitmap(CARD_WIDTH, CARD_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint().apply { isAntiAlias = true }

        paint.color = palette.bgColor
        canvas.drawRoundRect(RectF(0f, 0f, CARD_WIDTH.toFloat(), CARD_HEIGHT.toFloat()), CORNER_RADIUS, CORNER_RADIUS, paint)

        val drawCtx = ResultDrawContext(canvas, paint, palette)
        var yPos = drawResultHeader(drawCtx, context, category)
        yPos = drawPodiumSection(drawCtx, context, results, photoBitmaps, yPos)
        if (gameInfo != null) {
            drawGameInfoSection(drawCtx, context, gameInfo, yPos)
        }
        drawResultFooter(drawCtx, context)

        return bitmap
    }

    private fun drawResultHeader(
        drawCtx: ResultDrawContext,
        context: Context,
        category: VoteCategory
    ): Float {
        var yPos = CARD_PADDING + 20f
        drawCtx.paint.apply {
            color = GOLD_COLOR
            textSize = 24f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.15f
        }
        drawCtx.canvas.drawText(context.getString(R.string.share_card_app_name), CARD_WIDTH / 2f, yPos, drawCtx.paint)
        yPos += 50f

        val (categoryColor, categoryEmoji) = getCategoryVisual(category)
        val categoryName = context.getString(getCategoryDisplayNameRes(category))
        drawCtx.paint.apply {
            color = categoryColor
            textSize = 28f
        }
        drawCtx.canvas.drawText("$categoryEmoji $categoryName", CARD_WIDTH / 2f, yPos, drawCtx.paint)
        return yPos + 60f
    }

    private fun drawPodiumSection(
        drawCtx: ResultDrawContext,
        context: Context,
        results: List<MVPVoteResult>,
        photoBitmaps: Map<String, Bitmap?>,
        startY: Float
    ): Float {
        var yPos = startY
        val top3 = results.take(3)
        val winner = top3.getOrNull(0) ?: return yPos

        drawPodiumPlayer(
            drawCtx,
            buildPodiumSlot(context, winner, photoBitmaps, CARD_WIDTH / 2f, yPos, 80f, GOLD_COLOR, R.string.share_card_podium_first, true)
        )
        yPos += 180f

        val second = top3.getOrNull(1)
        val third = top3.getOrNull(2)
        if (second != null || third != null) {
            if (second != null) {
                drawPodiumPlayer(
                    drawCtx,
                    buildPodiumSlot(context, second, photoBitmaps, CARD_WIDTH / 4f, yPos, 50f, SILVER_COLOR, R.string.share_card_podium_second, false)
                )
            }
            if (third != null) {
                drawPodiumPlayer(
                    drawCtx,
                    buildPodiumSlot(context, third, photoBitmaps, CARD_WIDTH * 3f / 4f, yPos, 50f, BRONZE_COLOR, R.string.share_card_podium_third, false)
                )
            }
            yPos += 140f
        }
        return yPos
    }

    private fun buildPodiumSlot(
        context: Context,
        result: MVPVoteResult,
        photoBitmaps: Map<String, Bitmap?>,
        centerX: Float,
        yPos: Float,
        photoRadius: Float,
        positionColor: Int,
        labelResId: Int,
        isWinner: Boolean
    ): PodiumSlot = PodiumSlot(
        result = result,
        photo = photoBitmaps[result.playerId],
        centerX = centerX,
        yPos = yPos,
        photoRadius = photoRadius,
        positionColor = positionColor,
        positionLabel = context.getString(labelResId),
        isWinner = isWinner,
        votesText = context.getString(R.string.share_card_votes_format, result.voteCount, result.percentage.toInt())
    )

    private fun drawGameInfoSection(
        drawCtx: ResultDrawContext,
        context: Context,
        gameInfo: GameResultInfo,
        startY: Float
    ) {
        var yPos = startY + 20f
        val paint = drawCtx.paint
        paint.apply {
            color = drawCtx.palette.textSecondary
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        drawCtx.canvas.drawText(
            context.getString(
                R.string.share_card_team_score_format,
                gameInfo.team1Name,
                gameInfo.team1Score,
                gameInfo.team2Score,
                gameInfo.team2Name
            ),
            CARD_WIDTH / 2f,
            yPos,
            paint
        )
        yPos += 24f
        paint.textSize = 14f
        drawCtx.canvas.drawText(gameInfo.location, CARD_WIDTH / 2f, yPos, paint)
        yPos += 20f
        drawCtx.canvas.drawText(gameInfo.date, CARD_WIDTH / 2f, yPos, paint)
    }

    private fun drawResultFooter(drawCtx: ResultDrawContext, context: Context) {
        var yPos = CARD_HEIGHT - 60f
        drawCtx.paint.apply {
            color = GOLD_COLOR
            textSize = 16f
        }
        drawCtx.canvas.drawText(context.getString(R.string.share_card_download_promo), CARD_WIDTH / 2f, yPos, drawCtx.paint)
        yPos += 22f
        drawCtx.paint.apply {
            color = GREEN_COLOR
            textSize = 12f
        }
        drawCtx.canvas.drawText(PLAY_STORE_URL, CARD_WIDTH / 2f, yPos, drawCtx.paint)
    }

    /**
     * Desenha um jogador no pódio.
     */
    private fun drawPodiumPlayer(
        drawCtx: ResultDrawContext,
        slot: PodiumSlot
    ) {
        val canvas = drawCtx.canvas
        val paint = drawCtx.paint
        val photoCenterY = slot.yPos + slot.photoRadius

        if (slot.photo != null) {
            drawCircularBitmap(canvas, slot.photo, slot.centerX, photoCenterY, slot.photoRadius)
        } else {
            paint.color = slot.positionColor
            canvas.drawCircle(slot.centerX, photoCenterY, slot.photoRadius, paint)

            paint.apply {
                color = AndroidColor.BLACK
                textSize = slot.photoRadius * 0.6f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val initials = slot.result.playerName.split(" ")
                .take(2)
                .mapNotNull { it.firstOrNull()?.uppercaseChar() }
                .joinToString("")
            canvas.drawText(initials, slot.centerX, photoCenterY + slot.photoRadius * 0.2f, paint)
        }

        val badgeRadius = slot.photoRadius * 0.35f
        val badgeX = slot.centerX + slot.photoRadius - badgeRadius * 0.5f
        val badgeY = photoCenterY + slot.photoRadius - badgeRadius * 0.5f
        paint.color = slot.positionColor
        canvas.drawCircle(badgeX, badgeY, badgeRadius, paint)

        paint.apply {
            color = AndroidColor.BLACK
            textSize = badgeRadius * 1.2f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(slot.positionLabel, badgeX, badgeY + badgeRadius * 0.4f, paint)

        var nameY = photoCenterY + slot.photoRadius + 28f
        paint.apply {
            color = drawCtx.palette.textPrimary
            textSize = if (slot.isWinner) 24f else 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val displayName = if (slot.isWinner) {
            slot.result.playerName
        } else {
            slot.result.playerName.split(" ").firstOrNull() ?: slot.result.playerName
        }
        canvas.drawText(displayName, slot.centerX, nameY, paint)

        nameY += if (slot.isWinner) 28f else 22f
        paint.apply {
            color = drawCtx.palette.textSecondary
            textSize = if (slot.isWinner) 18f else 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        canvas.drawText(slot.votesText, slot.centerX, nameY, paint)
    }

    /**
     * Desenha uma imagem circular no canvas.
     */
    private fun drawCircularBitmap(canvas: Canvas, bitmap: Bitmap, centerX: Float, centerY: Float, radius: Float) {
        val scaledBitmap = bitmap.scale((radius * 2).toInt(), (radius * 2).toInt(), true)

        val paint = Paint().apply {
            isAntiAlias = true
            shader = BitmapShader(scaledBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }

        val matrix = android.graphics.Matrix()
        matrix.setTranslate(centerX - radius, centerY - radius)
        paint.shader.setLocalMatrix(matrix)

        canvas.drawCircle(centerX, centerY, radius, paint)
    }

    /**
     * Retorna o nome de exibição da categoria.
     */
    private fun getCategoryDisplayName(category: VoteCategory): String {
        return when (category) {
            VoteCategory.MVP -> "Craque da Partida"
            VoteCategory.BEST_GOALKEEPER -> "Melhor Goleiro"
            VoteCategory.WORST -> "Bola Murcha"
            VoteCategory.CUSTOM -> "Categoria Especial"
        }
    }

    private fun getCategoryDisplayNameRes(category: VoteCategory): Int {
        return when (category) {
            VoteCategory.MVP -> R.string.share_card_category_mvp
            VoteCategory.BEST_GOALKEEPER -> R.string.share_card_category_goalkeeper
            VoteCategory.WORST -> R.string.share_card_category_worst
            VoteCategory.CUSTOM -> R.string.share_card_category_custom
        }
    }
}
