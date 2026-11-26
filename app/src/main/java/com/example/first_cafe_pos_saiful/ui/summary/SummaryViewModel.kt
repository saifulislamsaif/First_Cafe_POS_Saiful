package com.example.first_cafe_pos_saiful.ui.summary

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.cafepos.core.summary.SalesSummary
import com.example.cafepos.core.time.BusinessDay
import com.example.cafepos.core.time.ServerTimeKeeper
import com.example.first_cafe_pos_saiful.data.repo.CatalogRepository
import com.example.first_cafe_pos_saiful.data.repo.SummaryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SummaryViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val summaries: SummaryRepository,
    private val catalogs: CatalogRepository,
    private val timeKeeper: ServerTimeKeeper,
) : ViewModel() {
    private val _day = MutableStateFlow<String?>(savedState["day"])
    val day: StateFlow<String?> = _day

    val summary: StateFlow<SalesSummary?> = _day.filterNotNull()
        .flatMapLatest { summaries.observe(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        if (_day.value == null) viewModelScope.launch { showToday() }
    }

    /** "Today" is the server's business day in the catalog's time zone - never the device date. */
    suspend fun showToday() {
        val zone = catalogs.catalog.filterNotNull().first().timeZone
        setDay(BusinessDay.key(timeKeeper.nowMillis(), zone))
    }

    fun today() = viewModelScope.launch { showToday() }
    fun shift(days: Long) { _day.value?.let { setDay(LocalDate.parse(it).plusDays(days).toString()) } }
    fun setDay(day: String) { _day.value = day; savedState["day"] = day }
}
