package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ArrivalBatch
import com.example.data.BulkHandlingRepository
import com.example.data.CsvLiveStockRow
import com.example.data.LiveStockItem
import com.example.data.QuickPickCatalogItem
import com.example.data.UiState
import com.example.data.WarehouseLocation
import com.example.ui.components.ConfirmDialogPayload
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MonoPillBadge
import com.example.ui.components.StockEntryDialog
import com.example.ui.theme.MonoFontFamily

@Composable
fun AdminLiveStockScreen(
    liveStockUi: UiState<List<LiveStockItem>>,
    locationsUi: UiState<List<WarehouseLocation>>,
    arrivalsUi: UiState<List<ArrivalBatch>>,
    operatorId: String,
    onRequestConfirm: (ConfirmDialogPayload) -> Unit,
    onImportLiveStockCsv: (List<CsvLiveStockRow>, onSuccess: () -> Unit) -> Unit,
    onAddStock: (partNumber: String, description: String, wdr: String, expireDate: String, qty: Long, location: String) -> Unit,
    onEditStock: (stockId: String, location: String, partNumber: String, description: String, wdr: String, expireDate: String, qty: Long) -> Unit,
    onDeleteStock: (String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var csvText by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingStock by remember { mutableStateOf<LiveStockItem?>(null) }

    val knownLocations = remember(locationsUi) {
        (locationsUi as? UiState.Success)?.data?.map { it.code }.orEmpty()
    }
    val allStock = remember(liveStockUi) {
        (liveStockUi as? UiState.Success)?.data.orEmpty()
    }
    val allArrivals = remember(arrivalsUi) {
        (arrivalsUi as? UiState.Success)?.data.orEmpty()
    }

    val quickPickCatalog = remember(allArrivals, allStock) {
        val seen = HashSet<String>()
        buildList {
            allArrivals.forEach { b ->
                val key = "${b.partNumber}|${b.wdr}|${b.expireDate}"
                if (seen.add(key)) add(QuickPickCatalogItem(b.partNumber, b.description, b.wdr, b.expireDate))
            }
            allStock.forEach { s ->
                val key = "${s.partNumber}|${s.wdr}|${s.expireDate}"
                if (seen.add(key)) add(QuickPickCatalogItem(s.partNumber, s.description, s.wdr, s.expireDate))
            }
        }
    }

    fun triggerCsvImport(raw: String, clearInput: () -> Unit) {
        val rows = BulkHandlingRepository.parseLiveStockCsv(raw)
        if (rows.isEmpty()) {
            onShowMessage("Invalid Live Stock CSV (Location, PartNo, Description, WDR, YYYY-MM-DD, Qty)")
            return
        }
        onRequestConfirm(
            ConfirmDialogPayload(
                title = "Confirm Live Stock CSV",
                headerColor = Color(0xFF4F46E5),
                message = "Import these rows into Live Stock?",
                details = listOf(
                    "Rows" to rows.size.toString(),
                    "Total Qty" to rows.sumOf { it.quantity }.toString()
                ),
                onConfirm = { onImportLiveStockCsv(rows, clearInput) }
            )
        )
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (!text.isNullOrBlank()) {
                triggerCsvImport(text) {}
            } else {
                onShowMessage("Unable to read selected file")
            }
        }
    }

    val filtered = remember(allStock, searchQuery) {
        val q = searchQuery.trim().lowercase()
        allStock.filter { s ->
            q.isBlank() ||
                s.location.lowercase().contains(q) ||
                s.partNumber.lowercase().contains(q) ||
                s.description.lowercase().contains(q) ||
                s.wdr.lowercase().contains(q)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Live Stock CSV (Headerless)", style = MaterialTheme.typography.titleMedium)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Location, PartNo, Description, WDR, YYYY-MM-DD, Qty",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    FilledTonalButton(
                        onClick = { filePicker.launch(arrayOf("text/csv", "text/plain", "*/*")) },
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Choose CSV / TXT File")
                    }
                    OutlinedTextField(
                        value = csvText,
                        onValueChange = { csvText = it },
                        label = { Text("Or Paste Live Stock Rows") },
                        placeholder = { Text("A-01-01,P-1001,Product Name,WDR-01,2027-05-01,100") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { triggerCsvImport(csvText) { csvText = "" } },
                        enabled = csvText.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Upload Live Stock")
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Search Live Stock") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { showAddDialog = true },
                    modifier = Modifier.height(54.dp).testTag("admin_add_stock_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add")
                }
            }
        }

        when (liveStockUi) {
            is UiState.Loading -> {
                item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }

            is UiState.Error -> {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Text(
                            text = liveStockUi.message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            is UiState.Success -> {
                if (filtered.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Rounded.Layers,
                            title = "No live stock items",
                            subtitle = "Import a Live Stock CSV or tap Add to create an entry."
                        )
                    }
                } else {
                    items(filtered, key = { it.id }) { item ->
                        AdminStockCard(
                            item = item,
                            onEdit = { editingStock = item },
                            onDelete = {
                                onRequestConfirm(
                                    ConfirmDialogPayload(
                                        title = "Remove Live Stock",
                                        headerColor = Color(0xFFE11D48),
                                        message = "Remove this stock entry?",
                                        details = listOf(
                                            "Location" to item.location,
                                            "Part No" to item.partNumber,
                                            "WDR" to item.wdr,
                                            "Quantity" to item.quantity.toString()
                                        ),
                                        onConfirm = { onDeleteStock(item.id) }
                                    )
                                )
                            }
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        StockEntryDialog(
            title = "Add New Product",
            isEdit = false,
            initialLocation = "",
            knownLocations = knownLocations,
            quickPickItems = quickPickCatalog,
            onDismiss = { showAddDialog = false },
            onSubmit = { partNo, desc, wdr, exp, qty, loc ->
                onRequestConfirm(
                    ConfirmDialogPayload(
                        title = "Confirm Add New Product",
                        headerColor = Color(0xFF4F46E5),
                        message = "Add this product to Live Stock?",
                        details = listOf(
                            "Location" to loc,
                            "Part No" to partNo,
                            "Description" to desc,
                            "WDR" to wdr,
                            "Expire Date" to exp,
                            "Quantity" to qty.toString(),
                            "User ID" to operatorId
                        ),
                        onConfirm = {
                            onAddStock(partNo, desc, wdr, exp, qty, loc)
                            showAddDialog = false
                        }
                    )
                )
            }
        )
    }

    editingStock?.let { target ->
        StockEntryDialog(
            title = "Edit Live Stock",
            isEdit = true,
            initialLocation = target.location,
            initialPartNumber = target.partNumber,
            initialDescription = target.description,
            initialWdr = target.wdr,
            initialExpireDate = target.expireDate,
            initialQuantity = target.quantity.toString(),
            knownLocations = knownLocations,
            quickPickItems = emptyList(),
            onDismiss = { editingStock = null },
            onSubmit = { partNo, desc, wdr, exp, qty, loc ->
                onRequestConfirm(
                    ConfirmDialogPayload(
                        title = "Confirm Stock Edit",
                        headerColor = Color(0xFF4F46E5),
                        message = "Save changes to this Live Stock item?",
                        details = listOf(
                            "Location" to loc,
                            "Part No" to partNo,
                            "Description" to desc,
                            "WDR" to wdr,
                            "Expire Date" to exp,
                            "Quantity" to qty.toString(),
                            "User ID" to operatorId
                        ),
                        onConfirm = {
                            onEditStock(target.id, loc, partNo, desc, wdr, exp, qty)
                            editingStock = null
                        }
                    )
                )
            }
        )
    }
}

@Composable
private fun AdminStockCard(
    item: LiveStockItem,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MonoPillBadge(
                        text = item.location,
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                    MonoPillBadge(
                        text = item.partNumber,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = item.quantity.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            Text(
                text = item.description,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "WDR: ${item.wdr} • Expire: ${item.expireDate}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                FilledTonalButton(
                    onClick = onEdit,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Edit", style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onDelete,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Delete", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
