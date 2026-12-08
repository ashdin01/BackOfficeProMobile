package au.com.harcourtapples.bopro.ui.market

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import au.com.harcourtapples.bopro.api.models.MarketData
import au.com.harcourtapples.bopro.api.models.MarketTrip
import au.com.harcourtapples.bopro.api.models.MarketWanted
import au.com.harcourtapples.bopro.repository.MarketOrders
import au.com.harcourtapples.bopro.repository.MarketRepository
import kotlinx.coroutines.launch

private const val AT_MARKET = "Buy at market (no order)"

/** The list split by supplier, checked before draft purchase orders are made. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SendOrders(repo: MarketRepository, trip: MarketTrip, data: MarketData?, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var moving by remember { mutableStateOf<MarketWanted?>(null) }
    var sending by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }

    val names = data?.orderSuppliers.orEmpty().associate { it.id to it.name }
    val groups = trip.list.filter { !it.skipped }
        .groupBy { MarketOrders.supplierFor(it, data) }
        .toList()
        .sortedBy { (id, _) -> names[id]?.lowercase() ?: "~" }      // market last

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Send orders") },
                navigationIcon = {
                    IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                }
            )
        },
        bottomBar = {
            Surface(shadowElevation = 8.dp) {
                Column(Modifier.navigationBarsPadding().padding(16.dp)) {
                    Button(
                        onClick = {
                            sending = true
                            scope.launch { result = repo.sendOrders(); sending = false }
                        },
                        enabled = !sending,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (sending) "Sending…" else "Create draft orders") }
                }
            }
        }
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item {
                Text(
                    "Tap an item to order it from someone else today.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp)
                )
            }
            groups.forEach { (supplierId, wantedItems) ->
                item {
                    Text(
                        names[supplierId] ?: AT_MARKET, fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp)
                    )
                }
                items(wantedItems) { w ->
                    ListItem(
                        modifier = Modifier.clickable(enabled = w.barcode != null) { moving = w },
                        headlineContent = { Text(w.description) },
                        trailingContent = { Text(amount(w, w.cartons.toDouble(), data)) }
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    moving?.let { w ->
        AlertDialog(
            onDismissRequest = { moving = null },
            title = { Text(w.description) },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    val choices = listOf(0 to AT_MARKET) + data?.orderSuppliers.orEmpty().map { it.id to it.name }
                    items(choices) { (id, name) ->
                        ListItem(
                            modifier = Modifier.clickable { repo.setOrderSupplier(w, id); moving = null },
                            headlineContent = { Text(name) }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { moving = null }) { Text("Cancel") } }
        )
    }

    if (result.isNotEmpty()) AlertDialog(
        onDismissRequest = { result = "" },
        text = { Text(result) },
        confirmButton = { TextButton(onClick = { result = ""; onDone() }) { Text("OK") } }
    )
}
