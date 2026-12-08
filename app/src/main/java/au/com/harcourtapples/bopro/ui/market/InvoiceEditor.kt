package au.com.harcourtapples.bopro.ui.market

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import au.com.harcourtapples.bopro.api.models.*
import au.com.harcourtapples.bopro.repository.BuyUnit
import au.com.harcourtapples.bopro.repository.MarketList
import au.com.harcourtapples.bopro.repository.MarketOrders
import au.com.harcourtapples.bopro.repository.MarketPricing
import au.com.harcourtapples.bopro.repository.MarketRepository
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InvoiceEditor(
    repo: MarketRepository,
    trip: MarketTrip,
    invoice: MarketInvoice,
    data: MarketData?,
    onBack: () -> Unit,
    onFinish: () -> Unit,
    onDiscard: () -> Unit
) {
    val others = trip.invoices
    var pickingSeller by remember { mutableStateOf(false) }
    var pickingItem by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var discarding by remember { mutableStateOf(false) }

    val entered = MarketPricing.enteredTotal(invoice)
    val differs = MarketPricing.totalsDiffer(invoice)

    fun changeLine(key: String, change: (MarketLine) -> MarketLine) = repo.updateDraft { d ->
        d.copy(lines = d.lines.map { if (it.key == key) change(it) else it })
    }

    fun changeCharge(key: String, change: (MarketCharge) -> MarketCharge) = repo.updateDraft { d ->
        d.copy(charges = d.charges.map { if (it.key == key) change(it) else it })
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Invoice") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                actions = { TextButton(onClick = { discarding = true }) { Text("Discard") } }
            )
        },
        bottomBar = {
            Surface(shadowElevation = 8.dp) {
                Column(Modifier.imePadding().navigationBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Entered $${MarketPricing.money(entered)}   Invoice $${invoice.total.ifBlank { "—" }}   " +
                            if (differs) "✗ Differs" else "✓ Matches",
                        fontWeight = FontWeight.SemiBold,
                        color = if (differs) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                    Button(onClick = { checking = true }, modifier = Modifier.fillMaxWidth()) { Text("Finish invoice") }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickingSeller = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(invoice.sellerName.ifBlank { "Choose seller" })
                    }
                    if (invoice.orderNumber.isNotBlank()) Text(
                        "Filled from ${invoice.orderNumber}. Change what was supplied, remove what " +
                            "wasn't, and enter the prices.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (invoice.isCash) {
                        Field("Seller's name", invoice.vendorName, KeyboardType.Text, Modifier.fillMaxWidth()) { v ->
                            repo.updateDraft { it.copy(vendorName = v) }
                        }
                        val past = data?.vendorNames.orEmpty().filter {
                            it.contains(invoice.vendorName, true) && !it.equals(invoice.vendorName, true)
                        }.take(6)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            past.forEach { name ->
                                AssistChip(onClick = { repo.updateDraft { it.copy(vendorName = name) } }, label = { Text(name) })
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Field("Invoice #", invoice.invoiceNumber, KeyboardType.Text, Modifier.weight(1f)) { v ->
                            repo.updateDraft { it.copy(invoiceNumber = v) }
                        }
                        Field("Invoice total $", invoice.total, KeyboardType.Decimal, Modifier.weight(1f)) { v ->
                            repo.updateDraft { it.copy(total = v) }
                        }
                    }
                }
            }

            items(invoice.lines, key = { it.key }) { line ->
                LineCard(
                    line = line,
                    onChange = { change -> changeLine(line.key, change) },
                    onRemove = { repo.updateDraft { d -> d.copy(lines = d.lines.filter { it.key != line.key }) } }
                )
            }

            items(invoice.charges, key = { it.key }) { charge ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Field("Charge", charge.description, KeyboardType.Text, Modifier.weight(2f)) { v ->
                                changeCharge(charge.key) { it.copy(description = v) }
                            }
                            // Text keyboard: a rounding adjustment needs a minus sign.
                            Field("$", charge.amount, KeyboardType.Text, Modifier.weight(1f)) { v ->
                                changeCharge(charge.key) { it.copy(amount = v) }
                            }
                            RemoveButton { repo.updateDraft { d -> d.copy(charges = d.charges.filter { it.key != charge.key }) } }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = charge.hasGst, onCheckedChange = { on -> changeCharge(charge.key) { it.copy(hasGst = on) } })
                            Text("Amount includes GST")
                        }
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { pickingItem = true }, modifier = Modifier.weight(1f)) { Text(
                        MarketList.toBuyNow(trip).size.let { if (it > 0) "Add item ($it to buy)" else "Add item" }
                    ) }
                    OutlinedButton(
                        onClick = {
                            repo.updateDraft { d ->
                                d.copy(charges = d.charges + MarketCharge(key = UUID.randomUUID().toString(), description = "Crate deposit"))
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Add charge") }
                }
            }
        }
    }

    if (pickingSeller) AlertDialog(
        onDismissRequest = { pickingSeller = false },
        title = { Text("Seller") },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                items(data?.sellers.orEmpty(), key = { it.id }) { s ->
                    val order = MarketOrders.waiting(trip.copy(draft = null), data).firstOrNull { it.supplierId == s.id }
                    val orderText: (@Composable () -> Unit)? =
                        if (order != null) { { Text("Order ${order.poNumber}") } } else null
                    ListItem(
                        modifier = Modifier.clickable {
                            repo.chooseSeller(s)
                            pickingSeller = false
                        },
                        headlineContent = { Text(s.name) },
                        supportingContent = orderText
                    )
                    HorizontalDivider()
                }
                item {
                    Text(
                        "To list a seller here, tick \"Sells at the wholesale market\" on the supplier in BackOfficePro.",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp)
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { pickingSeller = false }) { Text("Close") } }
    )

    if (pickingItem) ItemPicker(
        products = data?.products.orEmpty(),
        toBuy = MarketList.toBuyNow(trip),
        onPick = { p, count ->
            repo.updateDraft { d ->
                d.copy(lines = d.lines + MarketLine(
                    key = UUID.randomUUID().toString(), barcode = p.barcode, description = p.description,
                    basis = p.basis, cartons = count.toString(), buyUnit = p.buyUnit,
                    size = BuyUnit.fixedSize(p.buyUnit)?.toString()
                        ?: if (p.cartonSize > 0) MarketPricing.qty(p.cartonSize) else "",
                    taxRate = p.taxRate, currentSell = p.sellPrice, lastCost = p.costPrice
                ))
            }
            pickingItem = false
        },
        onNew = { name, count ->
            repo.updateDraft { d ->
                d.copy(lines = d.lines + MarketLine(key = UUID.randomUUID().toString(), description = name, cartons = count.toString()))
            }
            pickingItem = false
        },
        onCancel = { pickingItem = false }
    )

    if (checking) {
        val problems = MarketPricing.problems(invoice, others)
        val warnings = MarketPricing.warnings(invoice)
        if (problems.isEmpty() && warnings.isEmpty() && !differs) {
            LaunchedEffect(Unit) { checking = false; onFinish() }
        } else AlertDialog(
            onDismissRequest = { checking = false },
            title = { Text(if (problems.isEmpty()) "Check before finishing" else "Can't finish yet") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    problems.ifEmpty { warnings }.forEach { Text("• $it") }
                    if (problems.isEmpty() && differs) {
                        Text("Items add to $${MarketPricing.money(entered)}, the invoice says $${invoice.total}. " +
                            "Fix it, or give a reason to send it as it is.")
                        Field("Reason", invoice.mismatchReason, KeyboardType.Text, Modifier.fillMaxWidth()) { v ->
                            repo.updateDraft { it.copy(mismatchReason = v) }
                        }
                    }
                }
            },
            confirmButton = {
                if (problems.isEmpty()) TextButton(
                    onClick = { checking = false; onFinish() },
                    enabled = !differs || invoice.mismatchReason.isNotBlank()
                ) { Text("Finish anyway") }
            },
            dismissButton = { TextButton(onClick = { checking = false }) { Text("Go back") } }
        )
    }

    if (discarding) AlertDialog(
        onDismissRequest = { discarding = false },
        title = { Text("Discard this invoice?") },
        text = { Text("Everything typed on it is lost.") },
        confirmButton = { TextButton(onClick = { discarding = false; onDiscard() }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { discarding = false }) { Text("Keep") } }
    )
}

@Composable
private fun LineCard(line: MarketLine, onChange: ((MarketLine) -> MarketLine) -> Unit, onRemove: () -> Unit) {
    val cost = MarketPricing.unitCost(line)
    val sell = MarketPricing.sellPrice(line)
    val markup = if (cost != null && sell != null) MarketPricing.markup(sell, cost, line.taxRate) else null
    val currentMarkup = if (cost != null) MarketPricing.markup(line.currentSell, cost, line.taxRate) else null

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(line.description, fontWeight = FontWeight.Bold)
                    Text("Line $${MarketPricing.money(MarketPricing.lineEx(line))}" + if (line.taxRate > 0) " + GST" else "")
                }
                RemoveButton(onRemove)
            }
            if (line.barcode == null) {
                Text("New item: create it at the shop to add its stock and price.",
                    style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("kg", "ea").forEach { basis ->
                        FilterChip(selected = line.basis == basis, onClick = { onChange { it.copy(basis = basis) } },
                            label = { Text(basis) })
                    }
                }
            }
            // What this seller sells it as; the stock still counts in kg or each.
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BuyUnit.ALL.forEach { name ->
                    FilterChip(
                        selected = line.buyUnit == name,
                        onClick = {
                            onChange {
                                it.copy(buyUnit = name, size = BuyUnit.fixedSize(name)?.toString() ?: it.size)
                            }
                        },
                        label = { Text(BuyUnit.label(name)) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Field(BuyUnit.plural(line.buyUnit, 2.0).ifEmpty { "Qty" }, line.cartons, KeyboardType.Decimal, Modifier.weight(1f)) { v ->
                    onChange { it.copy(cartons = v) }
                }
                Field("Size ${line.basis}", line.size, KeyboardType.Decimal, Modifier.weight(1f)) { v ->
                    // A dec is always ten: typing over it changes nothing.
                    onChange { if (BuyUnit.fixedSize(it.buyUnit) == null) it.copy(size = v) else it }
                }
                Field("${BuyUnit.word(line.buyUnit)} $" + if (line.taxRate > 0) " ex" else "", line.price,
                    KeyboardType.Decimal, Modifier.weight(1.2f)) { v -> onChange { it.copy(price = v) } }
            }
            if (cost != null) Text(
                "Cost $${MarketPricing.money(cost)}/${line.basis}" +
                    if (line.lastCost > 0) "   (last $${MarketPricing.money(line.lastCost)})" else ""
            )
            if (line.barcode != null) {
                Text(
                    "Current $${MarketPricing.money(line.currentSell)}/${line.basis}" +
                        (currentMarkup?.let {
                            "   ${Math.round(it)}% on new cost" + if (MarketPricing.outsideRange(it)) " ⚠" else ""
                        } ?: "")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Field("New sell $", line.sell ?: MarketPricing.money(line.currentSell), KeyboardType.Decimal,
                        Modifier.weight(1f)) { v -> onChange { it.copy(sell = v) } }
                    val warn = markup != null && MarketPricing.outsideRange(markup)
                    Field(if (warn) "Mark-up % ⚠" else "Mark-up %", markup?.let { Math.round(it).toString() } ?: "",
                        KeyboardType.Decimal, Modifier.weight(1f)) { v ->
                        val wanted = MarketPricing.num(v)
                        if (wanted != null && cost != null && cost > 0) onChange {
                            it.copy(sell = MarketPricing.money(MarketPricing.sellFor(wanted, cost, it.taxRate)))
                        }
                    }
                }
                if (cost != null) Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MarketPricing.suggestions(cost, line.taxRate).forEach { price ->
                        AssistChip(onClick = { onChange { it.copy(sell = MarketPricing.money(price)) } },
                            label = { Text("$${MarketPricing.money(price)}") })
                    }
                }
            }
        }
    }
}

/**
 * Text field that keeps its own copy while focused, so the cursor doesn't jump as the saved
 * value flows back, and a derived value (mark-up) isn't rewritten mid-typing.
 */
@Composable
private fun Field(
    label: String,
    value: String,
    keyboard: KeyboardType,
    modifier: Modifier,
    onChange: (String) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(value) }
    LaunchedEffect(value, focused) { if (!focused) text = value }
    OutlinedTextField(
        value = if (focused) text else value,
        onValueChange = { text = it; onChange(it) },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = modifier.onFocusChanged {
            if (it.isFocused && !focused) text = value
            focused = it.isFocused
        }
    )
}
