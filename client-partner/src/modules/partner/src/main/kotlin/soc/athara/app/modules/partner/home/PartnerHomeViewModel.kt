package soc.athara.app.modules.partner.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import soc.athara.app.modules.partner.data.PartnerHome
import soc.athara.app.modules.partner.data.PartnerRepository
import soc.athara.app.modules.partner.data.DashboardRange
import soc.athara.app.modules.partner.data.LoadError
import soc.athara.app.modules.partner.data.LoadResult

internal sealed interface HomeUiState {
    data object Loading : HomeUiState

    
    data class Ready(val home: PartnerHome, val refreshing: Boolean = false) : HomeUiState

    data class Failed(val error: LoadError) : HomeUiState
}

internal class PartnerHomeViewModel : ViewModel() {
    private val _state = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private val _range = MutableStateFlow(DashboardRange.Month)
    val range: StateFlow<DashboardRange> = _range.asStateFlow()

    private var job: Job? = null

    
    fun load() {
        job?.cancel()
        _state.value = when (val current = _state.value) {
            is HomeUiState.Ready -> current.copy(refreshing = true)
            else -> HomeUiState.Loading
        }
        val requested = _range.value
        job = viewModelScope.launch {
            _state.value = when (val result = PartnerRepository.load(requested)) {
                is LoadResult.Ok -> HomeUiState.Ready(result.home)
                is LoadResult.Failed -> when (val current = _state.value) {
                    
                    is HomeUiState.Ready -> current.copy(refreshing = false)
                    else -> HomeUiState.Failed(result.error)
                }
            }
        }
    }

    fun selectRange(range: DashboardRange) {
        if (range == _range.value) return
        _range.value = range
        load()
    }
}
