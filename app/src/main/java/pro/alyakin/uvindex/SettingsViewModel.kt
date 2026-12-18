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

/** Общее состояние вкладок настроек: перезагрузка данных и поиск города. Переживает поворот экрана. */
class SettingsViewModel(app: Application) : AndroidViewModel(app) {

    /** Растёт при каждом изменении данных в кеше: вкладки перерисовывают превью, время до ожога и т.п. */
    private val _dataVersion = MutableStateFlow(0)
    val dataVersion: StateFlow<Int> = _dataVersion.asStateFlow()

    data class Search(
        val results: List<City> = emptyList(),
        @StringRes val helper: Int? = null,
        /** Номер ответа: новый список нужно показать выпадающим, старый (после поворота) — нет. */
        val seq: Int = 0,
    )

    private val _search = MutableStateFlow(Search())
    val search: StateFlow<Search> = _search.asStateFlow()

    private var refetchJob: Job? = null
    private var searchJob: Job? = null

    /** Сменилось место или единицы — загрузить заново. Предыдущая загрузка отменяется. */
    fun refetch() {
        refetchJob?.cancel()
        refetchJob = viewModelScope.launch {
            try {
                UvUpdater.refresh(getApplication())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Ошибка уже отмечена в кеше (данные устарели) — виджет и экран это покажут.
            }
            _dataVersion.update { it + 1 }
        }
    }

    /** Данные те же, изменился их разбор (например, «UV при ясном небе») — без сети. */
    fun reparse() {
        UvUpdater.republish(getApplication())
        _dataVersion.update { it + 1 }
    }

    fun searchCity(query: String, countryCode: String?) {
        if (query.isBlank()) return
        searchJob?.cancel()
        _search.update { it.copy(helper = R.string.searching) }
        searchJob = viewModelScope.launch {
            val next = try {
                val list = UvRepository.searchCities(query, countryCode)
                Search(list, if (list.isEmpty()) R.string.city_not_found else R.string.choose_from_list)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Search(helper = if (e is IOException && e !is Http.HttpException) R.string.search_error_network else R.string.search_error)
            }
            _search.update { next.copy(seq = it.seq + 1) }
        }
    }

    fun clearSearch() = _search.update { Search(seq = it.seq) }

    /** Ушли из настроек, не дождавшись загрузки, — пусть её доделает WorkManager, иначе виджет останется со старым городом. */
    override fun onCleared() {
        if (refetchJob?.isActive == true) UvWorker.refreshNow(getApplication())
    }
}
