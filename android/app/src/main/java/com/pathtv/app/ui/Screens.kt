package com.pathtv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.pathtv.app.data.Channel
import com.pathtv.app.data.Country
import com.pathtv.app.data.categoryAr
import com.pathtv.app.data.countryNameAr
import com.pathtv.app.data.flagUrl
import kotlinx.coroutines.launch

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        placeholder = { Text(hint) },
        singleLine = true,
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = {
            if (value.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Filled.Close, "مسح") }
        },
        shape = RoundedCornerShape(24.dp),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
            unfocusedContainerColor = Color.White.copy(alpha = 0.04f),
            focusedContainerColor = Color.White.copy(alpha = 0.04f),
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun Flag(code: String, modifier: Modifier = Modifier) {
    AsyncImage(
        model = flagUrl(code),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.size(width = 30.dp, height = 20.dp).clip(RoundedCornerShape(3.dp)),
    )
}

// ---- Countries -----------------------------------------------------------

@Composable
fun CountriesScreen(vm: MainViewModel, onOpen: (Country) -> Unit) {
    val state by vm.countries.collectAsState()
    var filter by rememberSaveable { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Path",
                color = Color.Black,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 20.sp,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Emerald).padding(horizontal = 8.dp, vertical = 2.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text("TV", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
        }
        SearchField(filter, { filter = it }, "ابحث عن دولة…", Modifier.padding(horizontal = 16.dp))

        when (val s = state) {
            Load.Loading -> LoadingView()
            is Load.Failed -> ErrorView(s.message, vm::loadCountries)
            is Load.Ready -> {
                val q = filter.trim().lowercase()
                val list = if (q.isEmpty()) s.value else s.value.filter {
                    it.name.lowercase().contains(q) || countryNameAr(it.code, it.name).contains(q)
                }
                // Last opened country first, for quick access.
                val last = vm.library.lastCountry
                val ordered = if (q.isEmpty() && last != null) {
                    list.sortedByDescending { it.code == last }
                } else list
                LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(ordered, key = { it.code }) { c ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onOpen(c) }
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Flag(c.code)
                            Spacer(Modifier.width(14.dp))
                            Text(countryNameAr(c.code, c.name), modifier = Modifier.weight(1f), fontSize = 16.sp)
                            Text("${c.count}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

// ---- Channels of one country ----------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelsScreen(vm: MainViewModel, code: String, onBack: () -> Unit, onPlay: (Channel) -> Unit) {
    var state by remember(code) { mutableStateOf<Load<List<Channel>>>(Load.Loading) }
    var attempt by remember { mutableStateOf(0) }
    var category by rememberSaveable(code) { mutableStateOf<String?>(null) }

    LaunchedEffect(code, attempt) {
        state = Load.Loading
        state = runCatching { Load.Ready(vm.channels(code)) }.getOrElse { Load.Failed(it.message ?: "") }
        vm.library.lastCountry = code
    }

    val countryName = (vm.countries.collectAsState().value as? Load.Ready)?.value
        ?.find { it.code == code }?.let { countryNameAr(it.code, it.name) } ?: countryNameAr(code)

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Flag(code)
                    Spacer(Modifier.width(10.dp))
                    Text(countryName, fontWeight = FontWeight.Bold)
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg),
        )
        when (val s = state) {
            Load.Loading -> LoadingView()
            is Load.Failed -> ErrorView(s.message) { attempt++ }
            is Load.Ready -> {
                val cats = remember(s.value) {
                    s.value.flatMap { it.categories }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
                }
                val shown = category?.let { c -> s.value.filter { c in it.categories } } ?: s.value
                if (cats.size > 1) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item { Chip("الكل (${s.value.size})", category == null) { category = null } }
                        items(cats, key = { it.key }) { (id, n) ->
                            Chip("${categoryAr(id)} ($n)", category == id) { category = id }
                        }
                    }
                }
                if (shown.isEmpty()) EmptyView("لا توجد قنوات.")
                else ChannelGrid(shown, vm.library, onPlay)
            }
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = Emerald,
            selectedLabelColor = Color.Black,
        ),
    )
}

// ---- Favorites / recent ----------------------------------------------------

@Composable
fun SavedScreen(title: String, channels: List<Channel>, empty: String, vm: MainViewModel, onPlay: (Channel) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(16.dp))
        if (channels.isEmpty()) EmptyView(empty) else ChannelGrid(channels, vm.library, onPlay)
    }
}

// ---- Search ------------------------------------------------------------------

@Composable
fun SearchScreen(vm: MainViewModel, onPlay: (Channel) -> Unit) {
    val index by vm.searchIndex.collectAsState()
    var q by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        vm.loadSearch()
        focus.requestFocus()
    }

    Column(Modifier.fillMaxSize()) {
        SearchField(q, { q = it }, "ابحث عن قناة…", Modifier.padding(16.dp).focusRequester(focus))
        when (val s = index) {
            Load.Loading -> LoadingView()
            is Load.Failed -> ErrorView(s.message) { vm.loadSearch() }
            is Load.Ready -> {
                val term = q.trim().lowercase()
                val results = remember(term, s.value) {
                    if (term.length < 2) emptyList() else {
                        val (starts, rest) = s.value.filter { it.name.lowercase().contains(term) }
                            .partition { it.name.lowercase().startsWith(term) }
                        (starts + rest).take(60)
                    }
                }
                when {
                    term.length < 2 -> EmptyView("اكتب حرفين على الأقل للبحث في ${s.value.size} قناة")
                    results.isEmpty() -> EmptyView("لا توجد نتائج")
                    else -> LazyColumn {
                        items(results, key = { it.id }) { hit ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { scope.launch { vm.channel(hit)?.let(onPlay) } }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ChannelLogo(hit.logo, hit.name, Modifier.size(width = 52.dp, height = 36.dp))
                                Spacer(Modifier.width(12.dp))
                                Text(hit.name, modifier = Modifier.weight(1f), maxLines = 1)
                                Spacer(Modifier.width(8.dp))
                                Flag(hit.country, Modifier.height(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
