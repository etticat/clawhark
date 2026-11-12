package ai.etti.clawhark

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.view.SurfaceHolder
import androidx.wear.watchface.CanvasType
import androidx.wear.watchface.ComplicationSlot
import androidx.wear.watchface.ComplicationSlotsManager
import androidx.wear.watchface.Renderer
import androidx.wear.watchface.TapEvent
import androidx.wear.watchface.TapType
import androidx.wear.watchface.WatchFace
import androidx.wear.watchface.WatchFaceService
import androidx.wear.watchface.WatchFaceType
import androidx.wear.watchface.WatchState
import androidx.wear.watchface.style.CurrentUserStyleRepository
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.min

class AgentWatchFaceService : WatchFaceService() {
    override suspend fun createWatchFace(
        surfaceHolder: SurfaceHolder,
        watchState: WatchState,
        complicationSlotsManager: ComplicationSlotsManager,
        currentUserStyleRepository: CurrentUserStyleRepository
    ): WatchFace {
        return WatchFace(
            WatchFaceType.DIGITAL,
            AgentWatchFaceRenderer(
                context = this,
                surfaceHolder = surfaceHolder,
                currentUserStyleRepository = currentUserStyleRepository,
                watchState = watchState
            )
        ).setTapListener(object : WatchFace.TapListener {
            override fun onTapEvent(
                tapType: Int,
                tapEvent: TapEvent,
                complicationSlot: ComplicationSlot?
            ) {
                if (tapType == TapType.UP) openClawHarkFromWatchFace(tapEvent)
            }
        })
    }

    private fun openClawHarkFromWatchFace(tapEvent: TapEvent) {
        try {
            startActivity(
                Intent(this, AgentFaceActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    putExtra(RecordingService.EXTRA_REASON, "watchface-tap")
                    putExtra("watchface_tap_x", tapEvent.xPos)
                    putExtra("watchface_tap_y", tapEvent.yPos)
                },
                Bundle.EMPTY
            )
        } catch (e: Exception) {
            AppLog.e("AgentWatchFace", "Failed to open ClawHark from watchface tap", e)
        }
    }
}

private class AgentWatchFaceRenderer(
    private val context: AgentWatchFaceService,
    surfaceHolder: SurfaceHolder,
    currentUserStyleRepository: CurrentUserStyleRepository,
    watchState: WatchState
) : Renderer.CanvasRenderer(
    surfaceHolder,
    currentUserStyleRepository,
    watchState,
    CanvasType.SOFTWARE,
    RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS,
    false
) {
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val store = AgentFaceStore(context)
    private var cachedBackground = CachedBackground.empty()

    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(5, 8, 12)
        style = Paint.Style.FILL
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(91, 214, 172)
        style = Paint.Style.FILL
    }
    private val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val eyebrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(161, 176, 187)
        textAlign = Paint.Align.CENTER
    }
    private val headlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(221, 228, 234)
        textAlign = Paint.Align.CENTER
    }

    override fun render(canvas: Canvas, bounds: Rect, zonedDateTime: ZonedDateTime) {
        val payload = store.read()
        val nowMs = System.currentTimeMillis()
        val status = readStatus()
        val watchFaceDecision = WatchFaceDecisionSelector.select(status, payload, nowMs)
        val presentation = watchFaceDecision.presentation
        val dynamicState = watchFaceDecision.selectedDynamicFace
        val densityScale = min(bounds.width(), bounds.height()) / 390f
        val centerX = bounds.exactCenterX()
        val top = bounds.top.toFloat()

        if (dynamicState != null) {
            resetNormalPaints()
            renderDynamicState(canvas, bounds, zonedDateTime, dynamicState, presentation, densityScale, centerX, top)
            return
        }

        val driveBackedPresentation = presentation.mode == "agent_drive"
        resetNormalPaints()
        if (presentation.warning) {
            accentPaint.color = Color.rgb(255, 76, 112)
            headlinePaint.color = Color.rgb(255, 236, 240)
        }
        drawNormalBackground(canvas, bounds, payload, driveBackedPresentation)

        timePaint.textSize = 48f * densityScale
        eyebrowPaint.textSize = 17f * densityScale
        headlinePaint.textSize = 25f * densityScale
        bodyPaint.textSize = 19f * densityScale

        canvas.drawText(zonedDateTime.format(timeFormatter), centerX, top + 62f * densityScale, timePaint)

        val metricLabels = WatchFaceMetricLabels.from(status, nowMs)
        val metricLeft = centerX - 112f * densityScale
        val metricRight = centerX + 112f * densityScale
        val metricMiddle = centerX
        val metricWidth = 96f * densityScale
        eyebrowPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(
            metricLabels.heartRate.fitForWidth(eyebrowPaint, metricWidth),
            metricLeft,
            top + 94f * densityScale,
            eyebrowPaint
        )
        eyebrowPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(
            metricLabels.stress.fitForWidth(eyebrowPaint, metricWidth),
            metricMiddle,
            top + 94f * densityScale,
            eyebrowPaint
        )
        eyebrowPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(
            metricLabels.battery.fitForWidth(eyebrowPaint, metricWidth),
            metricRight,
            top + 94f * densityScale,
            eyebrowPaint
        )
        val accentTop = top + (if (driveBackedPresentation) 126f else 132f) * densityScale
        val accentBottom = top + (if (driveBackedPresentation) 131f else 137f) * densityScale
        val accentRect = RectF(
            centerX - 34f * densityScale,
            accentTop,
            centerX + 34f * densityScale,
            accentBottom
        )
        canvas.drawRoundRect(accentRect, 8f * densityScale, 8f * densityScale, accentPaint)

        if (driveBackedPresentation) {
            headlinePaint.textSize = 37f * densityScale
            bodyPaint.textSize = 29f * densityScale
            drawCenteredLines(
                canvas = canvas,
                text = presentation.title,
                paint = headlinePaint,
                centerX = centerX,
                startY = top + 152f * densityScale,
                maxWidth = bounds.width() * 0.88f,
                lineHeight = 39f * densityScale,
                maxLines = 1
            )
            drawCenteredLines(
                canvas = canvas,
                text = presentation.watchFaceBodyText(),
                paint = bodyPaint,
                centerX = centerX,
                startY = top + 194f * densityScale,
                maxWidth = bounds.width() * 0.90f,
                lineHeight = 35f * densityScale,
                maxLines = MAX_DRIVE_BODY_LINES
            )
        } else {
            drawCenteredLines(
                canvas = canvas,
                text = presentation.title,
                paint = headlinePaint,
                centerX = centerX,
                startY = top + 166f * densityScale,
                maxWidth = bounds.width() * 0.86f,
                lineHeight = 27f * densityScale,
                maxLines = 2
            )

            drawCenteredLines(
                canvas = canvas,
                text = presentation.watchFaceBodyText(),
                paint = bodyPaint,
                centerX = centerX,
                startY = top + 226f * densityScale,
                maxWidth = bounds.width() * 0.88f,
                lineHeight = 27f * densityScale,
                maxLines = 4
            )
        }
    }

    override fun renderHighlightLayer(canvas: Canvas, bounds: Rect, zonedDateTime: ZonedDateTime) = Unit

    private fun resetNormalPaints() {
        backgroundPaint.color = Color.rgb(5, 8, 12)
        accentPaint.color = Color.rgb(91, 214, 172)
        timePaint.color = Color.WHITE
        eyebrowPaint.color = Color.rgb(161, 176, 187)
        headlinePaint.color = Color.WHITE
        bodyPaint.color = Color.rgb(221, 228, 234)
        timePaint.textAlign = Paint.Align.CENTER
        eyebrowPaint.textAlign = Paint.Align.CENTER
        headlinePaint.textAlign = Paint.Align.CENTER
        bodyPaint.textAlign = Paint.Align.CENTER
    }

    private fun drawNormalBackground(
        canvas: Canvas,
        bounds: Rect,
        payload: AgentFacePayload,
        driveBackedPresentation: Boolean
    ) {
        val bitmap = if (driveBackedPresentation &&
            AgentFaceBackgroundImage.normalizedDriveFileName(payload.backgroundImage) != null
        ) {
            backgroundBitmap(bounds)
        } else {
            null
        }
        if (bitmap == null) {
            canvas.drawRect(bounds, backgroundPaint)
            return
        }
        canvas.drawRect(bounds, backgroundPaint)
        val src = bitmap.centerCropSourceFor(bounds.width(), bounds.height())
        canvas.drawBitmap(bitmap, src, bounds, null)
        canvas.drawColor(Color.argb(126, 0, 0, 0))
    }

    private fun backgroundBitmap(bounds: Rect): android.graphics.Bitmap? {
        val file = AgentFaceBackgroundImage.destination(context.filesDir)
        val modified = file.lastModified()
        val length = file.length()
        if (modified == cachedBackground.lastModifiedMs && length == cachedBackground.length) {
            return cachedBackground.bitmap
        }
        val bitmap = AgentFaceBackgroundImage.decodeForDisplay(
            filesDir = context.filesDir,
            targetWidth = bounds.width(),
            targetHeight = bounds.height()
        )
        cachedBackground = CachedBackground(modified, length, bitmap)
        return bitmap
    }

    private fun ClawHarkPresentation.watchFaceBodyText(): String {
        return WatchFaceCenterText.body(this)
    }

    private fun dynamicPresentationBodyText(presentation: ClawHarkPresentation): String {
        return WatchFaceCenterText.body(presentation)
    }

    private fun renderDynamicState(
        canvas: Canvas,
        bounds: Rect,
        zonedDateTime: ZonedDateTime,
        state: DynamicFaceState,
        presentation: ClawHarkPresentation,
        densityScale: Float,
        centerX: Float,
        top: Float
    ) {
        backgroundPaint.color = state.backgroundColor
        accentPaint.color = state.accentColor
        canvas.drawRect(bounds, backgroundPaint)

        if (state.minimal) {
            renderMinimalDynamicState(canvas, bounds, zonedDateTime, state, presentation, densityScale, centerX, top)
            return
        }

        timePaint.textSize = 34f * densityScale
        eyebrowPaint.textSize = 13f * densityScale
        headlinePaint.textSize = 58f * densityScale * state.metricScale
        bodyPaint.textSize = 18f * densityScale

        canvas.drawText(zonedDateTime.format(timeFormatter), centerX, top + 48f * densityScale, timePaint)
        canvas.drawText(state.mode.replace('_', ' '), centerX, top + 72f * densityScale, eyebrowPaint)

        val accentRect = RectF(
            centerX - 44f * densityScale,
            top + 86f * densityScale,
            centerX + 44f * densityScale,
            top + 93f * densityScale
        )
        canvas.drawRoundRect(accentRect, 10f * densityScale, 10f * densityScale, accentPaint)

        drawCenteredLines(
            canvas = canvas,
            text = state.largeText,
            paint = headlinePaint,
            centerX = centerX,
            startY = top + 168f * densityScale,
            maxWidth = bounds.width() * 0.90f,
            lineHeight = 62f * densityScale,
            maxLines = 1
        )
        drawCenteredLines(
            canvas = canvas,
            text = dynamicPresentationBodyText(presentation),
            paint = bodyPaint,
            centerX = centerX,
            startY = top + 228f * densityScale,
            maxWidth = bounds.width() * 0.88f,
            lineHeight = 28f * densityScale,
            maxLines = 3
        )
    }

    private fun renderMinimalDynamicState(
        canvas: Canvas,
        bounds: Rect,
        zonedDateTime: ZonedDateTime,
        state: DynamicFaceState,
        presentation: ClawHarkPresentation,
        densityScale: Float,
        centerX: Float,
        top: Float
    ) {
        timePaint.textSize = 44f * densityScale
        headlinePaint.textSize = 76f * densityScale * state.metricScale
        eyebrowPaint.textSize = 15f * densityScale
        timePaint.color = Color.WHITE
        headlinePaint.color = state.accentColor
        eyebrowPaint.color = Color.rgb(176, 190, 197)

        canvas.drawText(zonedDateTime.format(timeFormatter), centerX, top + 70f * densityScale, timePaint)
        drawCenteredLines(
            canvas = canvas,
            text = state.largeText,
            paint = headlinePaint,
            centerX = centerX,
            startY = bounds.exactCenterY() + 32f * densityScale,
            maxWidth = bounds.width() * 0.92f,
            lineHeight = 82f * densityScale,
            maxLines = 1
        )
        val bodyFooter = dynamicPresentationBodyText(presentation)
            .lineSequence()
            .map { it.trim() }
            .firstOrNull {
                it.isNotEmpty() &&
                    !it.equals(state.largeText, ignoreCase = true) &&
                    !it.equals(state.headline, ignoreCase = true)
            }
        val headlineFooter = state.headline.takeIf { it.isNotBlank() }
        val footer = if (state.largeText == "HR --") {
            bodyFooter ?: headlineFooter
        } else {
            headlineFooter ?: bodyFooter
        }
        if (!footer.isNullOrBlank()) {
            drawCenteredLines(
                canvas = canvas,
                text = footer,
                paint = eyebrowPaint,
                centerX = centerX,
                startY = bounds.bottom - 42f * densityScale,
                maxWidth = bounds.width() * 0.88f,
                lineHeight = 18f * densityScale,
                maxLines = 1
            )
        }
    }

    private fun readStatus(): ClawHarkStatus {
        val fallbackChunks = ClawHarkStatusReader.countPendingChunks(context.filesDir)
        return try {
            ClawHarkStatusReader.read(context.filesDir, fallbackChunks)
        } catch (_: Exception) {
            ClawHarkStatus(
                recording = false,
                pendingChunks = fallbackChunks,
                uploadFields = StatusUploadFields(
                    lastUnexpected = "Status read failed"
                )
            )
        }
    }

    private fun drawCenteredLines(
        canvas: Canvas,
        text: String,
        paint: Paint,
        centerX: Float,
        startY: Float,
        maxWidth: Float,
        lineHeight: Float,
        maxLines: Int
    ) {
        var y = startY
        for (line in text.wrap(paint, maxWidth, maxLines)) {
            canvas.drawText(line, centerX, y, paint)
            y += lineHeight
        }
    }

    private fun String.wrap(paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        val lines = mutableListOf<String>()
        val paragraphs = trim()
            .split(Regex("\\r?\\n"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        for (paragraph in paragraphs) {
            val words = paragraph.split(Regex("\\s+")).filter { it.isNotBlank() }
            var current = ""
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) <= maxWidth) {
                    current = candidate
                } else {
                    if (current.isNotEmpty()) lines += current
                    current = word
                    if (lines.size >= maxLines) return lines.take(maxLines)
                }
                if (lines.size >= maxLines) break
            }
            if (lines.size < maxLines && current.isNotEmpty()) lines += current
            if (lines.size >= maxLines) break
        }
        return lines.take(maxLines).map { line ->
            if (paint.measureText(line) <= maxWidth) line else line.fitForWidth(paint, maxWidth)
        }
    }

    private fun String.fitForWidth(paint: Paint, maxWidth: Float): String {
        if (paint.measureText(this) <= maxWidth) return this
        val ellipsis = "..."
        var end = length
        while (end > 0 && paint.measureText(substring(0, end).trimEnd() + ellipsis) > maxWidth) {
            end--
        }
        return substring(0, end).trimEnd() + ellipsis
    }

    companion object {
        private const val TAG = "AgentWatchFace"
        private const val MAX_DRIVE_BODY_LINES = 4
    }

    private data class CachedBackground(
        val lastModifiedMs: Long,
        val length: Long,
        val bitmap: android.graphics.Bitmap?
    ) {
        companion object {
            fun empty() = CachedBackground(lastModifiedMs = -1L, length = -1L, bitmap = null)
        }
    }

    private fun android.graphics.Bitmap.centerCropSourceFor(targetWidth: Int, targetHeight: Int): Rect {
        if (targetWidth <= 0 || targetHeight <= 0 || width <= 0 || height <= 0) {
            return Rect(0, 0, width, height)
        }
        val sourceRatio = width.toFloat() / height.toFloat()
        val targetRatio = targetWidth.toFloat() / targetHeight.toFloat()
        return if (sourceRatio > targetRatio) {
            val cropWidth = (height * targetRatio).toInt().coerceAtLeast(1)
            val left = ((width - cropWidth) / 2).coerceAtLeast(0)
            Rect(left, 0, (left + cropWidth).coerceAtMost(width), height)
        } else {
            val cropHeight = (width / targetRatio).toInt().coerceAtLeast(1)
            val top = ((height - cropHeight) / 2).coerceAtLeast(0)
            Rect(0, top, width, (top + cropHeight).coerceAtMost(height))
        }
    }
}
