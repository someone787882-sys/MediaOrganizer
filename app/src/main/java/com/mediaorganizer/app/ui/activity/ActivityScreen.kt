package com.mediaorganizer.app.ui.activity

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mediaorganizer.app.di.AppContainer
import com.mediaorganizer.app.domain.models.ActivityFilter
import com.mediaorganizer.app.ui.components.ActivityRow
import com.mediaorganizer.app.ui.components.EmptyState

private val ActivityFilter.label: String
    get() = when (this) {
        ActivityFilter.ALL -> "All"
        ActivityFilter.IMAGES -> "Images"
        ActivityFilter.VIDEOS -> "Videos"
        ActivityFilter.SUCCESS -> "Successful"
        ActivityFilter.FAILED -> "Failed"
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(container: AppContainer) {
    val vm: ActivityViewModel = viewModel { ActivityViewModel(container) }
    val filter by vm.filter.collectAsStateWithLifecycle()
    val entries by vm.entries.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column {
                    Text("Activity", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        if (entries.size == 1) "1 operation" else "${entries.size} operations",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ActivityFilter.entries.forEach { option ->
                        FilterChip(
                            selected = filter == option,
                            onClick = { vm.setFilter(option) },
                            label = { Text(option.label) },
                        )
                    }
                }
            }
            if (entries.isEmpty()) {
                item {
                    EmptyState(
                        if (filter == ActivityFilter.ALL) "No activity yet" else "Nothing matches this filter",
                        "Every file the app moves or copies is listed here with where it went.",
                    )
                }
            } else {
                items(entries, key = { it.id }) { entry -> ActivityRow(entry, detailed = true) }
            }
        }
    }
}
