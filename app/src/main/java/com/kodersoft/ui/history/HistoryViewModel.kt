package com.kodersoft.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kodersoft.ar.IdwHeatmapEngine
import com.kodersoft.data.local.PreferencesRepository
import com.kodersoft.data.local.ScanSessionEntity
import com.kodersoft.data.repository.ScanRepository
import com.kodersoft.data.repository.toDomainModel
import com.kodersoft.domain.model.ArSignalPoint
import com.kodersoft.domain.model.HeatmapMesh
import com.kodersoft.domain.model.HudPreferences
import com.kodersoft.domain.model.MAX_SEARCH_QUERY_LENGTH
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ScanDetailUiState(
    val session: ScanSessionEntity,
    val points: List<ArSignalPoint>,
    val heatmapMesh: HeatmapMesh,
    val preferences: HudPreferences
)

class HistoryViewModel(
    private val scanRepository: ScanRepository,
    preferencesRepository: PreferencesRepository
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val preferences: StateFlow<HudPreferences> = preferencesRepository.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = HudPreferences()
        )

    val filteredSessions: StateFlow<List<ScanSessionEntity>> = combine(
        scanRepository.allSessions,
        _searchQuery
    ) { sessions, query ->
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            sessions
        } else {
            sessions.filter {
                it.name.lowercase().contains(q) ||
                    it.ssid.lowercase().contains(q) ||
                    it.originLandmarkNote.lowercase().contains(q)
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _selectedSessionId = MutableStateFlow<Long?>(null)
    val selectedSessionId: StateFlow<Long?> = _selectedSessionId.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val selectedSessionDetail: StateFlow<ScanDetailUiState?> = _selectedSessionId
        .flatMapLatest { id ->
            if (id == null) {
                flowOf(null)
            } else {
                combine(scanRepository.observeSessionDetail(id), preferences) { detail, prefs ->
                    if (detail == null) {
                        null
                    } else {
                        val domainPoints = detail.points.map { it.toDomainModel() }
                        val mesh = IdwHeatmapEngine.buildHeatmapMesh(
                            points = domainPoints,
                            strongThresholdDbm = prefs.strongThresholdDbm,
                            moderateThresholdDbm = prefs.moderateThresholdDbm,
                            elevationOffsetMeters = 0f
                        )
                        ScanDetailUiState(
                            session = detail.session,
                            points = domainPoints,
                            heatmapMesh = mesh,
                            preferences = prefs
                        )
                    }
                }.flowOn(Dispatchers.Default)
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query.take(MAX_SEARCH_QUERY_LENGTH)
    }

    fun selectSession(sessionId: Long?) {
        _selectedSessionId.value = sessionId
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            if (_selectedSessionId.value == sessionId) {
                _selectedSessionId.value = null
            }
            scanRepository.deleteSession(sessionId)
        }
    }

    class Factory(
        private val scanRepository: ScanRepository,
        private val preferencesRepository: PreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HistoryViewModel(scanRepository, preferencesRepository) as T
        }
    }
}
