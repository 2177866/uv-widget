package pro.alyakin.uvindex.wear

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
import pro.alyakin.uvindex.UvScale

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
                .addContent(text(getString(R.string.uv_index), 16f, WHITE, bold = true))
                .addContent(text(getString(R.string.open_app), 13f, GRAY))
                .addContent(text(getString(R.string.on_phone), 13f, GRAY))
                .build()
        }
        val uv = sp.getFloat("uv", 0f).toDouble()
        val updated = sp.getLong("time", 0)
        val age = System.currentTimeMillis() - updated
        // Телефон давно не присылал данные — не выдаём старый UV за текущий.
        val outdated = age > OUTDATED_MS
        val color = if (outdated) GRAY else UvScale.color(uv)
        val label = if (outdated) getString(R.string.outdated) else getString(levelName(UvScale.level(uv)))
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(updated)) + if (age > STALE_MS) " ⚠" else ""

        val from = sp.getInt("win_from", -1)
        val to = sp.getInt("win_to", -1)
        val max = sp.getFloat("max", -1f)
        val window = listOfNotNull(
            if (from >= 0) getString(R.string.window_fmt, from, to) else getString(R.string.window_none),
            max.takeIf { it >= 0 }?.let { getString(R.string.max_fmt, formatUv(it.toDouble())) },
        ).joinToString(" · ")
        val burn = sp.getInt("burn_min", -1).takeIf { it > 0 }
            ?.let { getString(R.string.burn_fmt, minutes(it)) }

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
            .addContent(text(
                formatUv(uv),
                if (uv >= 9.95) 22f else 28f, BLACK, bold = true,
            ))
            .build()

        val col = Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(circle)
            .addContent(Spacer.Builder().setHeight(dp(4f)).build())
            .addContent(text(label, 15f, WHITE, bold = true))
        if (!outdated) {
            col.addContent(text(window, 13f, WHITE))
            if (burn != null) col.addContent(text(burn, 13f, WHITE))
        }
        col.addContent(text(listOf(sp.getString("place", "").orEmpty(), time)
            .filter { it.isNotEmpty() }.joinToString(" · "), 11f, GRAY))
        return col.build()
    }

    private fun levelName(l: UvScale.Level) = when (l) {
        UvScale.Level.LOW -> R.string.level_low
        UvScale.Level.MODERATE -> R.string.level_moderate
        UvScale.Level.HIGH -> R.string.level_high
        UvScale.Level.VERY_HIGH -> R.string.level_very_high
        UvScale.Level.EXTREME -> R.string.level_extreme
    }

    private fun minutes(min: Int) = when {
        min < 60 -> getString(R.string.min_fmt, min)
        min % 60 == 0 -> getString(R.string.hour_fmt, min / 60)
        else -> getString(R.string.hour_min_fmt, min / 60, min % 60)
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

    companion object {
        private const val RES_VERSION = "1"
        /** Старше 2 часов — значок ⚠, старше 6 часов — UV не показываем как текущий. */
        private const val STALE_MS = 2 * 60 * 60 * 1000L
        private const val OUTDATED_MS = 6 * 60 * 60 * 1000L
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val GRAY = 0xFFAAAAAA.toInt()
        private const val BLACK = 0xFF000000.toInt()
    }

    /** Как в телефоне: один знак после запятой, целое — без дроби. */
    private fun formatUv(uv: Double): String {
        val tenths = Math.round(uv * 10)
        return if (tenths % 10 == 0L) (tenths / 10).toString()
               else String.format(java.util.Locale.getDefault(), "%.1f", tenths / 10.0)
    }
}
