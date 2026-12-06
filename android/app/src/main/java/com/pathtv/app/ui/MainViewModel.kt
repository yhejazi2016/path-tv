package com.pathtv.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pathtv.app.data.Channel
import com.pathtv.app.data.Country
import com.pathtv.app.data.Library
import com.pathtv.app.data.Repository
import com.pathtv.app.data.SearchHit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val repo = Repository(app)
    val library = Library.get(app)

    private val _countries = MutableStateFlow<Load<List<Country>>>(Load.Loading)
    val countries: StateFlow<Load<List<Country>>> = _countries.asStateFlow()

    private val _search = MutableStateFlow<Load<List<SearchHit>>>(Load.Loading)
    val searchIndex: StateFlow<Load<List<SearchHit>>> = _search.asStateFlow()

    init {
        loadCountries()
    }

    fun loadCountries() {
        _countries.value = Load.Loading
        viewModelScope.launch {
            _countries.value = runCatching { Load.Ready(repo.countries()) }
                .getOrElse { Load.Failed(it.message ?: "خطأ في الاتصال") }
        }
    }

    fun loadSearch() {
        if (_search.value is Load.Ready) return
        _search.value = Load.Loading
        viewModelScope.launch {
            _search.value = runCatching { Load.Ready(repo.search()) }
                .getOrElse { Load.Failed(it.message ?: "خطأ في الاتصال") }
        }
    }

    suspend fun channels(code: String): List<Channel> = repo.channels(code)

    suspend fun channel(hit: SearchHit): Channel? = repo.channels(hit.country).find { it.id == hit.id }
}
