package io.uvwidget.wear

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.LayoutElementBuilders.Box
import androidx.wear.protolayout.LayoutElementBuilders.Column
import androidx.wear.protolayout.LayoutElementBuilders.FontStyle
import androidx.wear.protolayout.LayoutElementBuilders.Spacer
import androidx.wear.protolayout.LayoutElementBuilders.Text
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/** Плитка: UV в цветном круге, уровень, окно защиты, время до ожога и время обновления. */
class UvTileService : TileService() {

    override fun onTileRequest(req: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        CallbackToFutureAdapter.getFuture { c ->
            c.set(
                TileBuilders.Tile.Builder()
                    .setResourcesVersion(RES_VERSION)
                    .setFreshnessIntervalMillis(30 * 60 * 1000L)
                    .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout()))
                    .build()
            )
            "tile"
        }

    override fun onTileResourcesRequest(
        req: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> =
        CallbackToFutureAdapter.getFuture { c ->
            c.set(ResourceBuilders.Resources.Builder().setVersion(RES_VERSION).build())
            "res"
        }

    private fun layout(): LayoutElementBuilders.LayoutElement {
        val sp = getSharedPreferences("uv", MODE_PRIVATE)
        if (!sp.contains("uv")) {
            return Column.Builder()
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                .addContent(text("UV-индекс", 16f, WHITE, bold = true))
                .addContent(text("Откройте приложение", 13f, GRAY))
                .addContent(text("на телефоне", 13f, GRAY))
                .build()
        }
        val uv = sp.getFloat("uv", 0f).toDouble()
        val (fallback, color) = level(uv)
        // Подпись уровня приходит с телефона на выбранном там языке.
        val label = sp.getString("label", null)?.ifBlank { null } ?: fallback
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(sp.getLong("time", 0)))
        val burn = sp.getString("burn", "").orEmpty()

        val circle = Box.Builder()
            .setWidth(dp(60f)).setHeight(dp(60f))
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder().setBackground(
                    ModifiersBuilders.Background.Builder()
                        .setColor(argb(color))
                        .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(30f)).build())
                        .build()
                ).build()
            )
            .addContent(text(uv.roundToInt().toString(), 28f, BLACK, bold = true))
            .build()

        val col = Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(circle)
            .addContent(Spacer.Builder().setHeight(dp(4f)).build())
            .addContent(text(label, 15f, WHITE, bold = true))
            .addContent(text(sp.getString("window", "").orEmpty(), 13f, WHITE))
        if (burn.isNotEmpty()) col.addContent(text(burn, 13f, WHITE))
        col.addContent(text(listOf(sp.getString("place", "").orEmpty(), time)
            .filter { it.isNotEmpty() }.joinToString(" · "), 11f, GRAY))
        return col.build()
    }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) =
        Text.Builder()
            .setText(s)
            .setMaxLines(1)
            .setFontStyle(
                FontStyle.Builder()
                    .setSize(sp(size))
                    .setColor(argb(color))
                    .setWeight(
                        if (bold) LayoutElementBuilders.FONT_WEIGHT_BOLD
                        else LayoutElementBuilders.FONT_WEIGHT_NORMAL
                    )
                    .build()
            )
            .build()

    /** Шкала ВОЗ — те же цвета, что на телефоне. */
    private fun level(uv: Double): Pair<String, Int> = when {
        uv < 3 -> "Низкий" to 0xFF4CAF50.toInt()
        uv < 6 -> "Умеренный" to 0xFFFDD835.toInt()
        uv < 8 -> "Высокий" to 0xFFFB8C00.toInt()
        uv < 11 -> "Очень высокий" to 0xFFE53935.toInt()
        else -> "Экстремальный" to 0xFF8E24AA.toInt()
    }

    companion object {
        private const val RES_VERSION = "1"
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val GRAY = 0xFFAAAAAA.toInt()
        private const val BLACK = 0xFF000000.toInt()
    }
}
