package pro.alyakin.uvindex

import android.content.Context

/** Сборка foss — без Google Play Services, поэтому синхронизации с часами нет. */
object WearSync {
    fun push(
        @Suppress("unused") ctx: Context, @Suppress("unused") d: UvData, @Suppress("unused") urgent: Boolean,
    ) = Unit
}
