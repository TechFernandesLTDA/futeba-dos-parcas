package com.futebadosparcas.ui.components

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.widget.Toast
import androidx.core.content.FileProvider
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.futebadosparcas.domain.model.LevelTable
import com.futebadosparcas.domain.model.Statistics
import com.futebadosparcas.domain.model.PlayerRatingRole
import com.futebadosparcas.domain.model.User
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
 * Utilitário para compartilhar o PlayerCard como imagem PNG
 * Usa Canvas nativo do Android para garantir renderização correta
 * Suporta tema claro/escuro do sistema
 */
object PlayerCardShareHelper {

    private const val TAG = "PlayerCardShareHelper"
    private const val CARD_WIDTH = 600
    private const val CARD_PADDING = 32f
    private const val CORNER_RADIUS = 32f

    private const val PLAY_STORE_URL = "https://play.google.com/store/apps/details?id=com.futebadosparcas"

    // Cores do tema escuro
    private val DARK_BG = AndroidColor.parseColor("#1A1A2E")
    private val DARK_SURFACE = AndroidColor.parseColor("#2D2D44")
    private val DARK_DIVIDER = AndroidColor.parseColor("#3D3D5C")
    private val DARK_TEXT_PRIMARY = AndroidColor.parseColor("#FFFFFF")
    private val DARK_TEXT_SECONDARY = AndroidColor.parseColor("#8888AA")

    // Cores do tema claro
    private val LIGHT_BG = AndroidColor.parseColor("#FFFFFF")
    private val LIGHT_SURFACE = AndroidColor.parseColor("#F5F5F5")
    private val LIGHT_DIVIDER = AndroidColor.parseColor("#E0E0E0")
    private val LIGHT_TEXT_PRIMARY = AndroidColor.parseColor("#1A1A2E")
    private val LIGHT_TEXT_SECONDARY = AndroidColor.parseColor("#666688")

    // Cores fixas (usadas em ambos temas)
    private val GOLD_COLOR = AndroidColor.parseColor("#FFD700")
    private val GREEN_COLOR = AndroidColor.parseColor("#00852A")
    private val ATTACK_COLOR = AndroidColor.parseColor("#FF6B6B")
    private val MID_COLOR = AndroidColor.parseColor("#4ECDC4")
    private val DEFENSE_COLOR = AndroidColor.parseColor("#45B7D1")
    private val GOALKEEPER_COLOR = AndroidColor.parseColor("#FFBE0B")

    /**
     * Compartilha o card do jogador como imagem PNG via WhatsApp ou outro app
     */
    fun shareAsImage(
        context: Context,
        user: User,
        stats: Statistics?,
        scope: CoroutineScope,
        generatedBy: String = "Futeba dos Parças"
    ) {
        // Usa o scope lifecycle-aware do caller (rememberCoroutineScope) em vez
        // de um CoroutineScope solto, evitando vazamento de coroutine.
        scope.launch {
            try {
                // Carregar foto do jogador
                val photoBitmap = loadUserPhoto(context, user.photoUrl)

                // Detectar tema
                val isDarkMode = (context.resources.configuration.uiMode and
                        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

                // Criar bitmap usando Canvas nativo
                val bitmap = createPlayerCardBitmap(context, user, stats, generatedBy, isDarkMode, photoBitmap)

                // Salvar em arquivo
                val cachePath = File(context.cacheDir, "images")
                cachePath.mkdirs()
                val file = File(cachePath, "player_card_${user.id}_${System.currentTimeMillis()}.png")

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

                // Criar intent de compartilhamento
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, contentUri)
                    putExtra(
                        Intent.EXTRA_TEXT,
                        context.getString(R.string.share_card_share_text_player_card, user.getDisplayName(), PLAY_STORE_URL)
                    )
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    setPackage("com.whatsapp")
                }

                try {
                    context.startActivity(shareIntent)
                } catch (e: Exception) {
                    // Se WhatsApp não estiver instalado, mostrar seletor
                    shareIntent.setPackage(null)
                    context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.share_card_share_card_via)))
                }

                // Reciclar bitmaps
                bitmap.recycle()
                photoBitmap?.recycle()

            } catch (e: Exception) {
                AppLogger.e(TAG, "Erro ao compartilhar player card", e)
                Toast.makeText(
                    context,
                    context.getString(R.string.share_card_error, e.message ?: ""),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    /**
     * Carrega a foto do usuário usando Coil
     */
    private suspend fun loadUserPhoto(context: Context, photoUrl: String?): Bitmap? {
        if (photoUrl.isNullOrBlank()) return null

        return withContext(Dispatchers.IO) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(photoUrl)
                    .size(200, 200)
                    .allowHardware(false)
                    .build()

                val result = context.imageLoader.execute(request)
                if (result is SuccessResult) {
                    result.image.toBitmap()
                } else null
            } catch (e: Exception) {
                AppLogger.e(TAG, "Erro ao carregar foto do jogador", e)
                null
            }
        }
    }

    private data class CardPalette(
        val bgColor: Int,
        val surfaceColor: Int,
        val dividerColor: Int,
        val textPrimary: Int,
        val textSecondary: Int
    )

    private data class CardDrawContext(
        val canvas: Canvas,
        val textPaint: Paint,
        val palette: CardPalette
    )

    private data class StatSpec(
        val x: Float,
        val y: Float,
        val label: String,
        val value: String
    )

    private fun createCardPalette(isDarkMode: Boolean): CardPalette = if (isDarkMode) {
        CardPalette(DARK_BG, DARK_SURFACE, DARK_DIVIDER, DARK_TEXT_PRIMARY, DARK_TEXT_SECONDARY)
    } else {
        CardPalette(LIGHT_BG, LIGHT_SURFACE, LIGHT_DIVIDER, LIGHT_TEXT_PRIMARY, LIGHT_TEXT_SECONDARY)
    }

    /**
     * Cria o bitmap do card usando Canvas nativo do Android
     */
    private fun createPlayerCardBitmap(
        context: Context,
        user: User,
        stats: Statistics?,
        generatedBy: String,
        isDarkMode: Boolean,
        photoBitmap: Bitmap?
    ): Bitmap {
        val palette = createCardPalette(isDarkMode)
        val cardHeight = if (stats != null) 880 else 780
        val bitmap = Bitmap.createBitmap(CARD_WIDTH, cardHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bgPaint = Paint().apply {
            color = palette.bgColor
            isAntiAlias = true
        }
        val textPaint = Paint().apply {
            isAntiAlias = true
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawRoundRect(
            RectF(0f, 0f, CARD_WIDTH.toFloat(), cardHeight.toFloat()),
            CORNER_RADIUS,
            CORNER_RADIUS,
            bgPaint
        )

        val drawCtx = CardDrawContext(canvas, textPaint, palette)
        var yPos = drawCardHeader(drawCtx, context)
        yPos = drawPlayerAvatar(drawCtx, user, photoBitmap, yPos)
        yPos = drawPlayerIdentity(drawCtx, user, yPos)
        yPos = drawStatsSection(drawCtx, context, stats, yPos)
        yPos = drawRatingsSection(drawCtx, context, user, yPos)
        drawCardFooter(drawCtx, context, generatedBy, yPos)

        return bitmap
    }

    private fun drawCardHeader(drawCtx: CardDrawContext, context: Context): Float {
        var yPos = CARD_PADDING + 20f
        drawCtx.textPaint.apply {
            color = GOLD_COLOR
            textSize = 28f
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.15f
        }
        drawCtx.canvas.drawText(
            context.getString(R.string.share_card_app_name),
            CARD_WIDTH / 2f,
            yPos,
            drawCtx.textPaint
        )
        yPos += 50f
        return yPos
    }

    private fun drawPlayerAvatar(
        drawCtx: CardDrawContext,
        user: User,
        photoBitmap: Bitmap?,
        startY: Float
    ): Float {
        val photoRadius = 70f
        val photoCenterX = CARD_WIDTH / 2f
        val photoCenterY = startY + photoRadius

        if (photoBitmap != null) {
            drawCircularBitmap(drawCtx.canvas, photoBitmap, photoCenterX, photoCenterY, photoRadius)
        } else {
            val photoBgPaint = Paint().apply {
                color = drawCtx.palette.surfaceColor
                isAntiAlias = true
            }
            drawCtx.canvas.drawCircle(photoCenterX, photoCenterY, photoRadius, photoBgPaint)

            drawCtx.textPaint.apply {
                color = drawCtx.palette.textPrimary
                textSize = 48f
                textAlign = Paint.Align.CENTER
            }
            val initials = user.getDisplayName().split(" ")
                .take(2)
                .mapNotNull { it.firstOrNull()?.uppercaseChar() }
                .joinToString("")
            drawCtx.canvas.drawText(initials, photoCenterX, photoCenterY + 16f, drawCtx.textPaint)
        }

        val badgePaint = Paint().apply {
            color = GOLD_COLOR
            isAntiAlias = true
        }
        val badgeRadius = 24f
        val badgeX = photoCenterX + photoRadius - 10f
        val badgeY = photoCenterY + photoRadius - 10f
        drawCtx.canvas.drawCircle(badgeX, badgeY, badgeRadius, badgePaint)

        drawCtx.textPaint.apply {
            color = AndroidColor.BLACK
            textSize = 22f
            textAlign = Paint.Align.CENTER
        }
        drawCtx.canvas.drawText(user.level.toString(), badgeX, badgeY + 8f, drawCtx.textPaint)

        return photoCenterY + photoRadius + 40f
    }

    private fun drawPlayerIdentity(drawCtx: CardDrawContext, user: User, startY: Float): Float {
        var yPos = startY
        val textPaint = drawCtx.textPaint
        val canvas = drawCtx.canvas

        textPaint.apply {
            color = drawCtx.palette.textPrimary
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.05f
        }
        canvas.drawText(user.getDisplayName().uppercase(), CARD_WIDTH / 2f, yPos, textPaint)
        yPos += 40f

        val levelName = LevelTable.getLevelName(user.level)
        val levelChipText = user.level.toString()
        textPaint.textSize = 22f
        val levelNameWidth = textPaint.measureText(levelName)
        val chipWidth = 50f
        val startX = (CARD_WIDTH - (chipWidth + 12f + levelNameWidth)) / 2f

        val chipPaint = Paint().apply {
            color = GOLD_COLOR
            isAntiAlias = true
        }
        canvas.drawRoundRect(RectF(startX, yPos - 22f, startX + chipWidth, yPos + 8f), 8f, 8f, chipPaint)

        textPaint.apply {
            color = AndroidColor.BLACK
            textSize = 20f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(levelChipText, startX + chipWidth / 2f, yPos, textPaint)

        textPaint.apply {
            color = GOLD_COLOR
            textSize = 22f
            textAlign = Paint.Align.LEFT
        }
        canvas.drawText(levelName, startX + chipWidth + 12f, yPos, textPaint)
        textPaint.textAlign = Paint.Align.CENTER
        yPos += 36f

        textPaint.apply {
            color = GREEN_COLOR
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("${user.experiencePoints} XP", CARD_WIDTH / 2f, yPos, textPaint)
        yPos += 40f

        val dividerPaint = Paint().apply {
            color = drawCtx.palette.dividerColor
            strokeWidth = 2f
        }
        canvas.drawLine(CARD_PADDING + 32f, yPos, CARD_WIDTH - CARD_PADDING - 32f, yPos, dividerPaint)
        return yPos + 32f
    }

    private fun drawStatsSection(
        drawCtx: CardDrawContext,
        context: Context,
        stats: Statistics?,
        startY: Float
    ): Float {
        if (stats == null) return startY
        val statSpacing = (CARD_WIDTH - CARD_PADDING * 2) / 4f
        val items = listOf(
            StatSpec(CARD_PADDING + statSpacing * 0.5f, startY, context.getString(R.string.share_card_stat_games), stats.totalGames.toString()),
            StatSpec(CARD_PADDING + statSpacing * 1.5f, startY, context.getString(R.string.share_card_stat_goals), stats.totalGoals.toString()),
            StatSpec(CARD_PADDING + statSpacing * 2.5f, startY, context.getString(R.string.share_card_stat_assists), stats.totalAssists.toString()),
            StatSpec(CARD_PADDING + statSpacing * 3.5f, startY, context.getString(R.string.share_card_stat_mvps), stats.mvpCount.toString())
        )
        items.forEach { spec -> drawStatItem(drawCtx, spec) }
        return startY + 70f
    }

    private fun drawRatingsSection(
        drawCtx: CardDrawContext,
        context: Context,
        user: User,
        startY: Float
    ): Float {
        var yPos = startY
        drawCtx.textPaint.apply {
            color = drawCtx.palette.textSecondary
            textSize = 18f
            letterSpacing = 0.2f
            textAlign = Paint.Align.CENTER
        }
        drawCtx.canvas.drawText(
            context.getString(R.string.share_card_stat_ratings),
            CARD_WIDTH / 2f,
            yPos,
            drawCtx.textPaint
        )
        yPos += 32f

        val ratings = listOf(
            Triple(context.getString(R.string.share_card_position_attack), user.getEffectiveRating(PlayerRatingRole.STRIKER), ATTACK_COLOR),
            Triple(context.getString(R.string.share_card_position_mid), user.getEffectiveRating(PlayerRatingRole.MID), MID_COLOR),
            Triple(context.getString(R.string.share_card_position_defense), user.getEffectiveRating(PlayerRatingRole.DEFENDER), DEFENSE_COLOR),
            Triple(context.getString(R.string.share_card_position_goalkeeper), user.getEffectiveRating(PlayerRatingRole.GOALKEEPER), GOALKEEPER_COLOR)
        )
        for (ratingSpec in ratings) {
            drawRatingBar(drawCtx, yPos, ratingSpec)
            yPos += 40f
        }
        yPos += 16f

        val dividerPaint = Paint().apply {
            color = drawCtx.palette.dividerColor
            strokeWidth = 2f
        }
        drawCtx.canvas.drawLine(CARD_PADDING + 64f, yPos, CARD_WIDTH - CARD_PADDING - 64f, yPos, dividerPaint)
        return yPos + 28f
    }

    private fun drawCardFooter(
        drawCtx: CardDrawContext,
        context: Context,
        generatedBy: String,
        startY: Float
    ) {
        val dateFormat = SimpleDateFormat(
            context.getString(R.string.share_card_date_format),
            Locale.forLanguageTag(context.getString(R.string.share_card_date_format_locale))
        )
        var yPos = startY
        val textPaint = drawCtx.textPaint
        val canvas = drawCtx.canvas

        textPaint.apply {
            color = drawCtx.palette.textSecondary
            textSize = 14f
            letterSpacing = 0f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(context.getString(R.string.share_card_generated_at, dateFormat.format(Date())), CARD_WIDTH / 2f, yPos, textPaint)
        yPos += 20f
        canvas.drawText(context.getString(R.string.share_card_by, generatedBy), CARD_WIDTH / 2f, yPos, textPaint)
        yPos += 32f

        textPaint.apply {
            color = GOLD_COLOR
            textSize = 16f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(context.getString(R.string.share_card_download_promo), CARD_WIDTH / 2f, yPos, textPaint)
        yPos += 18f

        textPaint.apply {
            color = GREEN_COLOR
            textSize = 12f
        }
        canvas.drawText(PLAY_STORE_URL, CARD_WIDTH / 2f, yPos, textPaint)
    }

    /**
     * Desenha uma imagem circular no canvas
     */
    private fun drawCircularBitmap(canvas: Canvas, bitmap: Bitmap, centerX: Float, centerY: Float, radius: Float) {
        val scaledBitmap = Bitmap.createScaledBitmap(bitmap, (radius * 2).toInt(), (radius * 2).toInt(), true)

        val paint = Paint().apply {
            isAntiAlias = true
            shader = BitmapShader(scaledBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }

        // Ajustar posição do shader
        val matrix = android.graphics.Matrix()
        matrix.setTranslate(centerX - radius, centerY - radius)
        paint.shader.setLocalMatrix(matrix)

        canvas.drawCircle(centerX, centerY, radius, paint)
    }

    private fun drawStatItem(drawCtx: CardDrawContext, spec: StatSpec) {
        val paint = drawCtx.textPaint
        paint.apply {
            color = drawCtx.palette.textPrimary
            textSize = 32f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        drawCtx.canvas.drawText(spec.value, spec.x, spec.y, paint)

        paint.apply {
            color = drawCtx.palette.textSecondary
            textSize = 12f
        }
        drawCtx.canvas.drawText(spec.label, spec.x, spec.y + 20f, paint)
    }

    private fun drawRatingBar(
        drawCtx: CardDrawContext,
        y: Float,
        ratingSpec: Triple<String, Double, Int>
    ) {
        val (label, rating, color) = ratingSpec
        val paint = drawCtx.textPaint
        val canvas = drawCtx.canvas
        val barStartX = CARD_PADDING + 90f
        val barEndX = CARD_WIDTH - CARD_PADDING - 70f
        val barWidth = barEndX - barStartX
        val barHeight = 16f

        paint.apply {
            this.color = drawCtx.palette.textSecondary
            textSize = 16f
            textAlign = Paint.Align.LEFT
        }
        canvas.drawText(label, CARD_PADDING, y + 5f, paint)

        val barBgPaint = Paint().apply {
            this.color = drawCtx.palette.surfaceColor
            isAntiAlias = true
        }
        canvas.drawRoundRect(RectF(barStartX, y - 8f, barEndX, y - 8f + barHeight), 8f, 8f, barBgPaint)

        val fillWidth = (barWidth * (rating / 5.0)).toFloat().coerceIn(0f, barWidth)
        val barFillPaint = Paint().apply {
            this.color = color
            isAntiAlias = true
        }
        canvas.drawRoundRect(RectF(barStartX, y - 8f, barStartX + fillWidth, y - 8f + barHeight), 8f, 8f, barFillPaint)

        paint.apply {
            this.color = color
            textSize = 20f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(String.format(Locale.getDefault(), "%.1f", rating), CARD_WIDTH - CARD_PADDING, y + 5f, paint)
    }
}
