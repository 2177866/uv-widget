package pro.alyakin.uvindex

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/** Состояние главного экрана. Переживает поворот экрана: данные не загружаются заново. */
class MainViewModel(app: Application) : AndroidViewModel(app) {

    data class State(
        val forecast: Forecast? = null,
        val loading: Boolean = false,
        @StringRes val error: Int? = null,
    )

    private val prefs = Prefs(app)
    private val _state = MutableStateFlow(State(forecast = prefs.cachedForecast()))
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null

    /**
     * Показать кеш и, если нужно, загрузить заново. Без force данные моложе 10 минут не перезагружаются;
     * повторный вызов во время загрузки ничего не запускает.
     */
    fun refresh(force: Boolean) {
        val cached = prefs.cachedForecast()
        // Кеш мог измениться в настройках (город, «ясное небо») или в фоне.
        _state.update { it.copy(forecast = cached ?: it.forecast) }
        val fresh = cached != null && !prefs.fetchFailed &&
            System.currentTimeMillis() - cached.today.updatedAt < RELOAD_AFTER_MS
        if ((fresh && !force) || job?.isActive == true) return
        job = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val error = try {
                val f = UvUpdater.refresh(getApplication())
                _state.update { it.copy(forecast = f) }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorText(e, hasData = _state.value.forecast != null)
            }
            _state.update { it.copy(loading = false, error = error) }
        }
    }

    companion object {
        private const val RELOAD_AFTER_MS = 10 * 60 * 1000L

        /** Понятное сообщение вместо текста исключения. */
        @StringRes
        fun errorText(e: Exception, hasData: Boolean = true): Int = when (e) {
            is UvUpdater.NoTargetException -> R.string.no_target
            is Http.HttpException -> R.string.error_service
            is IOException -> if (hasData) R.string.error_network else R.string.error_network_empty
            else -> R.string.error_generic
        }
    }
}
