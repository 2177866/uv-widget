package io.uvwidget

import android.content.Context

/** Сборка foss — без Google Play Services, поэтому синхронизации с часами нет. */
object WearSync {
    @Suppress("UNUSED_PARAMETER")
    fun push(ctx: Context, d: UvData) = Unit
}
