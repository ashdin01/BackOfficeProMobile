package au.com.harcourtapples.bopro.ui.market

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import au.com.harcourtapples.bopro.api.models.MarketData
import au.com.harcourtapples.bopro.api.models.MarketTrip
import au.com.harcourtapples.bopro.api.models.MarketWanted
import au.com.harcourtapples.bopro.repository.BuyUnit
import au.com.harcourtapples.bopro.repository.MarketGroups
import au.com.harcourtapples.bopro.repository.MarketList
import au.com.harcourtapples.bopro.repository.MarketOrders
import au.com.harcourtapples.bopro.repository.MarketPricing
import au.com.harcourtapples.bopro.repository.MarketRepository
import java.text.SimpleDateFormat
import java.util.Locale

/** "Past 7 days: 1.23 kg" or "Past 7 days: x26 ea"; empty when not known. */
private fun soldText(barcode: String?, data: MarketData?): String {
    val product = data?.products?.find { it.barcode == barcode } ?: return ""
    val sold = product.sold7d ?: return ""
    val amount = if (product.basis == "kg") "${String.format(Locale.US, "%.2f", sold)} kg"
                 else "x${MarketPricing.qty(sold)} ea"
    return "Past 7 days: $amount"
}

private fun shortDate(iso: String?): String = try {
    SimpleDateFormat("EEE d MMM", Locale.US).format(SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso!!)!!)
} catch (_: Exception) { iso ?: "" }

/** "Sales: Wed 2 Dec to Tue 8 Dec" — the 7 days before the figures were fetched. */
private fun salesPeriod(data: MarketData?): String =
    if (data?.salesTo == null) "" else "Sales: ${shortDate(data.salesFrom)} to ${shortDate(data.salesTo)}"

/** "1 Bin", "3 Trays": named from how the product was last bought. */
internal fun amount(wanted: MarketWanted, count: Double, data: MarketData?): String {
    val unit = data?.products?.find { it.barcode == wanted.barcode }?.buyUnit ?: "Carton"
    return "${MarketPricing.qty(count)} ${BuyUnit.plural(unit, count)}".trimEnd()
}

/** The list tab: still to buy, bought, and not buying today. */
@Composable
internal fun ShoppingListTab(repo: MarketRepository, trip: MarketTrip, data: MarketData?, modifier: Modifier) {
    val toBuy = MarketList.toBuy(trip)
    val bought = trip.list.filter { !it.skipped && MarketList.remaining(it, trip) <= 0 }
    val skipped = trip.list.filter { it.skipped }

    LazyColumn(modifier, contentPadding = PaddingValues(bottom = 16.dp)) {
        if (data?.salesTo != null) item {
            Text(
                salesPeriod(data), style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp)
            )
        }
        if (trip.list.isEmpty()) item {
            Text("Nothing on the list yet. Make it in the shop before you leave.", Modifier.padding(16.dp))
        }
        if (toBuy.isNotEmpty()) item { Heading("STILL TO BUY (${toBuy.size})") }
        MarketGroups.grouped(toBuy, data, { it.barcode }, { it.description }).forEach { (group, wantedItems) ->
        item { GroupHeading(group) }
        items(wantedItems) { w ->
            val done = MarketList.bought(w, trip)
            ListItem(
                headlineContent = { Text(w.description, fontWeight = FontWeight.Medium) },
                supportingContent = {
                    val from = MarketOrders.orderedFrom(w.barcode, data)
                    val sold = soldText(w.barcode, data)
                    Text(
                        amount(w, MarketList.remaining(w, trip), data) +
                            (if (done > 0) "  (${MarketPricing.qty(done)} of ${w.cartons} bought)" else "") +
                            (if (from.isNotEmpty()) "\nOrdered: $from" else "") +
                            (if (sold.isNotEmpty()) "\n$sold" else "")
                    )
                },
                trailingContent = { TextButton(onClick = { repo.setSkipped(w, true) }) { Text("Not buying") } }
            )
            HorizontalDivider()
        }
        }
        if (bought.isNotEmpty()) item { Heading("BOUGHT (${bought.size})") }
        items(bought) { w -> DoneRow(w, "✓ " + amount(w, MarketList.bought(w, trip), data)) }
        if (skipped.isNotEmpty()) item { Heading("NOT BUYING (${skipped.size})") }
        items(skipped) { w ->
            DoneRow(w, amount(w, w.cartons.toDouble(), data)) {
                TextButton(onClick = { repo.setSkipped(w, false) }) { Text("Put back") }
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(
        text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun GroupHeading(name: String) {
    Text(
        name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 2.dp)
    )
}

@Composable
private fun DoneRow(wanted: MarketWanted, detail: String, action: @Composable () -> Unit = {}) {
    ListItem(
        headlineContent = {
            Text(
                wanted.description, textDecoration = TextDecoration.LineThrough,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        supportingContent = { Text(detail) },
        trailingContent = action
    )
    HorizontalDivider()
}

/** Every item ticked for ordering, with a counter. Search finds any other product. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ListBuilder(repo: MarketRepository, trip: MarketTrip, data: MarketData?, onDone: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val products = data?.products.orEmpty()
    val q = query.trim()
    val shown = remember(q, products) {
        if (q.isEmpty()) products.filter { it.market }
        else products.filter { matches(it, q) }.sortedByDescending { it.market }.take(80)
    }
    // Typed-in items have no product, so they sit with the ungrouped ones at the end.
    val typedIn = if (q.isEmpty()) trip.list.filter { it.barcode == null } else emptyList()
    val rows = shown.map { Triple<String?, String, String>(it.barcode, it.description, it.buyUnit) } +
        typedIn.map { Triple<String?, String, String>(null, it.description, "-") }
    val sections = MarketGroups.grouped(rows, data, { it.first }, { it.second })

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Shopping list") },
                navigationIcon = {
                    IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                }
            )
        },
        bottomBar = {
            Surface(shadowElevation = 8.dp) {
                Column(Modifier.imePadding().navigationBarsPadding().padding(12.dp)) {
                    Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
                        Text("Done — ${trip.list.size} item(s)")
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                label = { Text("Search") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
            )
            if (data?.salesTo != null) Text(
                salesPeriod(data), style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            LazyColumn {
                sections.forEach { (group, members) ->
                    item { GroupHeading(group) }
                    items(members) { (barcode, description, buyUnit) ->
                        val count = if (barcode != null) trip.list.find { it.barcode == barcode }?.cartons ?: 0
                                    else typedIn.find { it.description == description }?.cartons ?: 0
                        CounterRow(
                            if (buyUnit == "-") description else "$description  ($buyUnit)",
                            count, soldText(barcode, data)
                        ) { repo.setWanted(barcode, description, it) }
                    }
                }
                if (q.isNotEmpty()) item {
                    TextButton(onClick = { repo.setWanted(null, q, 1); query = "" }) {
                        Text("Add \"$q\" to the list as a new item")
                    }
                }
            }
        }
    }
}

@Composable
private fun CounterRow(name: String, count: Int, detail: String, onChange: (Int) -> Unit) {
    val detailText: (@Composable () -> Unit)? = if (detail.isNotEmpty()) { { Text(detail) } } else null
    ListItem(
        supportingContent = detailText,
        headlineContent = { Text(name, fontWeight = if (count > 0) FontWeight.Bold else FontWeight.Normal) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onChange(count - 1) }, enabled = count > 0) {
                    Icon(Icons.Default.Remove, "One less")
                }
                Text(
                    if (count > 0) count.toString() else "–", textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleLarge, modifier = Modifier.width(36.dp)
                )
                IconButton(onClick = { onChange(count + 1) }) { Icon(Icons.Default.Add, "One more") }
            }
        }
    )
    HorizontalDivider()
}
