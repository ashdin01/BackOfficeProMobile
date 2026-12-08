package au.com.harcourtapples.bopro.ui.market

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import au.com.harcourtapples.bopro.api.models.*
import au.com.harcourtapples.bopro.repository.BuyUnit
import au.com.harcourtapples.bopro.repository.MarketList
import au.com.harcourtapples.bopro.repository.MarketOrders
import au.com.harcourtapples.bopro.repository.MarketPricing
import au.com.harcourtapples.bopro.repository.MarketRepository
import au.com.harcourtapples.bopro.repository.MarketSyncWorker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarketScreen(repo: MarketRepository, onBack: () -> Unit) {
    val trip by repo.trip.collectAsState()
    val data by repo.data.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(trip.draft != null) }
    var notice by remember { mutableStateOf("") }
    var tab by rememberSaveable { mutableIntStateOf(0) }       // 0 list, 1 invoices
    var building by remember { mutableStateOf(false) }
    var ordering by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        notice = repo.refresh() ?: ""
        while (true) {
            repo.sync()
            delay(30_000)
        }
    }

    fun send() {
        MarketSyncWorker.schedule(context.applicationContext)
        scope.launch { repo.sync() }
    }

    val draft = trip.draft
    if (editing && draft != null) {
        BackHandler { editing = false }      // the invoice stays saved
        InvoiceEditor(
            repo = repo, trip = trip, invoice = draft, data = data,
            onBack = { editing = false },
            onFinish = { repo.finishDraft(); editing = false; send() },
            onDiscard = { repo.discardDraft(); editing = false }
        )
        return
    }

    if (building) {
        BackHandler { building = false }
        ListBuilder(repo = repo, trip = trip, data = data, onDone = { building = false })
        return
    }

    if (ordering) {
        BackHandler { ordering = false }
        SendOrders(repo = repo, trip = trip, data = data, onDone = { ordering = false })
        return
    }

    var confirmSend by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<MarketInvoice?>(null) }
    val anyFailed = trip.invoices.any { it.status == MarketStatus.FAILED }
    val reportPending = trip.reportRefs.isNotEmpty()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Market Buying") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                actions = {
                    IconButton(onClick = { scope.launch { notice = repo.refresh() ?: "Prices updated."; repo.sync() } }) {
                        Icon(Icons.Default.Refresh, "Refresh prices")
                    }
                }
            )
        },
        bottomBar = {
            Surface(shadowElevation = 8.dp) {
                Column(Modifier.navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (tab == 0) {
                        Button(
                            onClick = { building = true },
                            enabled = data != null,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (trip.list.isEmpty()) "Make shopping list" else "Edit list") }
                        if (trip.list.isNotEmpty() || data?.openOrders.orEmpty().isNotEmpty()) OutlinedButton(
                            onClick = { ordering = true }, modifier = Modifier.fillMaxWidth()
                        ) { Text("Send orders") }
                        if (trip.list.isNotEmpty()) TextButton(
                            onClick = { clearing = true }, modifier = Modifier.fillMaxWidth()
                        ) { Text("Clear list") }
                    } else {
                        Button(
                            onClick = { repo.startInvoice(); editing = true },
                            enabled = data != null,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (draft != null) "Continue invoice" else "New invoice") }
                        OutlinedButton(
                            onClick = { confirmSend = true },
                            enabled = trip.invoices.isNotEmpty() && draft == null && !anyFailed && !reportPending,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Confirm & send") }
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            val left = MarketList.toBuy(trip).size
            Tab(selected = tab == 0, onClick = { tab = 0 },
                text = { Text(if (left > 0) "Shopping list ($left)" else "Shopping list") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Invoices") })
        }
        if (tab == 0) ShoppingListTab(repo, trip, data, Modifier.fillMaxSize())
        else LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                val asOf = data?.asOf?.replace('T', ' ')
                Text(
                    if (asOf == null) "Connect to the shop Wi-Fi once to download products and sellers."
                    else "Prices as of $asOf",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (notice.isNotBlank()) Text(notice, style = MaterialTheme.typography.bodySmall)
            }
            if (trip.lastReport.isNotBlank()) item {
                Card(Modifier.fillMaxWidth()) { Text(trip.lastReport, Modifier.padding(16.dp)) }
            }
            if (reportPending) item {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        "Waiting to send. The price change PDF is made when the phone reaches the shop PC.",
                        Modifier.padding(16.dp)
                    )
                }
            }
            items(trip.invoices, key = { it.clientRef }) { invoice ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            if (invoice.isCash) "CASH – ${invoice.vendorName}" else invoice.sellerName,
                            fontWeight = FontWeight.Bold
                        )
                        Text("Invoice ${invoice.invoiceNumber.ifBlank { "(none)" }} · $${invoice.total} · ${invoice.lines.size} item(s)")
                        Text(
                            when (invoice.status) {
                                MarketStatus.SENT -> "Sent — ${invoice.poNumber}"
                                MarketStatus.FAILED -> "Not accepted: ${invoice.error}"
                                else -> "Waiting to send"
                            },
                            color = if (invoice.status == MarketStatus.FAILED) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.primary
                        )
                        if (repo.canChange(invoice)) Row {
                            TextButton(onClick = { repo.reopen(invoice.clientRef); editing = true }, enabled = draft == null) {
                                Text("Edit")
                            }
                            TextButton(onClick = { deleting = invoice }) { Text("Delete") }
                        }
                    }
                }
            }
        }
        }
    }

    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false },
        title = { Text("Clear the shopping list?") },
        text = { Text("Invoices are not affected.") },
        confirmButton = { TextButton(onClick = { clearing = false; repo.clearList() }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text("Keep") } }
    )

    if (confirmSend) AlertDialog(
        onDismissRequest = { confirmSend = false },
        title = {
            Text(if (MarketList.toBuy(trip).isEmpty() && MarketOrders.waiting(trip, data).isEmpty()) "Finish this trip?"
                else "Not everything is in")
        },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                val missed = MarketList.toBuy(trip)
                if (missed.isNotEmpty()) {
                    missed.forEach {
                        val left = MarketList.remaining(it, trip)
                        Text("• ${it.description} (${amount(it, left, data)})",
                            color = MaterialTheme.colorScheme.error)
                    }
                    Text("The list is cleared when you finish; these do not carry over.\n")
                }
                val noInvoice = MarketOrders.waiting(trip, data)
                if (noInvoice.isNotEmpty()) {
                    Text("Orders with no invoice entered:")
                    noInvoice.forEach {
                        Text("• ${it.poNumber} ${it.supplierName}", color = MaterialTheme.colorScheme.error)
                    }
                    Text("They stay open on the PC.\n")
                }
                Text("${trip.invoices.size} invoice(s). A PDF of changed sell prices is saved to the PC's Downloads.")
            }
        },
        confirmButton = { TextButton(onClick = { confirmSend = false; repo.confirmTrip(); send() }) { Text("Confirm & send") } },
        dismissButton = { TextButton(onClick = { confirmSend = false }) { Text("Cancel") } }
    )

    deleting?.let { invoice ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete invoice?") },
            text = { Text("It has not been added to BackOfficePro.") },
            confirmButton = { TextButton(onClick = { repo.delete(invoice.clientRef); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep") } }
        )
    }
}

internal fun matches(product: MarketProduct, query: String): Boolean {
    val haystack = "${product.description} ${product.plu} ${product.barcode}".lowercase()
    return query.lowercase().split(' ').all { it in haystack }
}

/** Items still on the shopping list first, then the ticked items; search finds anything. */
@Composable
internal fun ItemPicker(
    products: List<MarketProduct>,
    toBuy: List<Pair<MarketWanted, Int>>,
    onPick: (MarketProduct, Int) -> Unit,
    onNew: (String, Int) -> Unit,
    onCancel: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val shown = remember(query, products) {
        val q = query.trim()
        if (q.isEmpty()) products.filter { it.market }
        else products.filter { matches(it, q) }.sortedByDescending { it.market }.take(80)
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Add item") },
        text = {
            Column {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text("Search name or PLU") }, modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (query.isBlank()) items(toBuy) { (wanted, left) ->
                        ListItem(
                            modifier = Modifier.clickable {
                                val product = products.find { it.barcode == wanted.barcode }
                                if (product != null) onPick(product, left) else onNew(wanted.description, left)
                            },
                            headlineContent = { Text(wanted.description, fontWeight = FontWeight.Bold) },
                            supportingContent = {
                                val unit = products.find { it.barcode == wanted.barcode }?.buyUnit ?: "Carton"
                                Text("On your list: $left ${BuyUnit.plural(unit, left.toDouble())}")
                            }
                        )
                        HorizontalDivider()
                    }
                    items(shown, key = { it.barcode }) { p ->
                        ListItem(
                            modifier = Modifier.clickable {
                                onPick(p, toBuy.find { it.first.barcode == p.barcode }?.second ?: 1)
                            },
                            headlineContent = { Text(p.description) },
                            supportingContent = { Text("$${MarketPricing.money(p.sellPrice)} / ${p.basis}") }
                        )
                        HorizontalDivider()
                    }
                    if (query.isNotBlank()) item {
                        TextButton(onClick = { onNew(query.trim(), 1) }) { Text("Add \"${query.trim()}\" as a new item") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text("Close") } }
    )
}

@Composable
internal fun RemoveButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(Icons.Default.Delete, "Remove") }
}
