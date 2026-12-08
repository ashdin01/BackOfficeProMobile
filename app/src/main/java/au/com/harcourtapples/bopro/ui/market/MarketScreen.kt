package au.com.harcourtapples.bopro.ui.market

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import au.com.harcourtapples.bopro.api.models.*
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
            repo = repo, invoice = draft, data = data, others = trip.invoices,
            onBack = { editing = false },
            onFinish = { repo.finishDraft(); editing = false; send() },
            onDiscard = { repo.discardDraft(); editing = false }
        )
        return
    }

    var confirmSend by remember { mutableStateOf(false) }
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
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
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

    if (confirmSend) AlertDialog(
        onDismissRequest = { confirmSend = false },
        title = { Text("Finish this trip?") },
        text = { Text("${trip.invoices.size} invoice(s). A PDF of changed sell prices is saved to the PC's Downloads.") },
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

/** Search the saved product list; market items come first. */
@Composable
internal fun ItemPicker(
    products: List<MarketProduct>,
    onPick: (MarketProduct) -> Unit,
    onNew: (String) -> Unit,
    onCancel: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val shown = remember(query, products) {
        val q = query.trim()
        val found = if (q.isEmpty()) products.filter { it.market } else products.filter { matches(it, q) }
        found.sortedByDescending { it.market }.take(80)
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
                    items(shown, key = { it.barcode }) { p ->
                        ListItem(
                            modifier = Modifier.clickable { onPick(p) },
                            headlineContent = { Text(p.description) },
                            supportingContent = { Text("$${MarketPricing.money(p.sellPrice)} / ${p.basis}") }
                        )
                        HorizontalDivider()
                    }
                    if (query.isNotBlank()) item {
                        TextButton(onClick = { onNew(query.trim()) }) { Text("Add \"${query.trim()}\" as a new item") }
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
