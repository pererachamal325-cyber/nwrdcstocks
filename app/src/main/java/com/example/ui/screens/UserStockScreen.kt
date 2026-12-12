package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Warehouse
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ArrivalBatch
import com.example.data.LiveStockItem
import com.example.data.QuickPickCatalogItem
import com.example.data.UiState
import com.example.data.WarehouseLocation
import com.example.ui.components.ConfirmDialogPayload
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MonoPillBadge
import com.example.ui.components.StockEntryDialog
import com.example.ui.theme.Emerald600

@Composable
fun UserStockScreen(
    locationsUi: UiState<List<WarehouseLocation>>,
    liveStockUi: UiState<List<LiveStockItem>>,
    arrivalsUi: UiState<List<ArrivalBatch>>,
    operatorId: String,
    onRequestConfirm: (ConfirmDialogPayload) -> Unit,
    onAddProduct: (partNumber: String, description: String, wdr: String, expireDate: String, qty: Long, location: String) -> Unit
) {
    var locationQuery by remember { mutableStateOf("") }
    var selectedLocation by remember { mutableStateOf("ALL") }
    var productQuery by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }

    val knownLocations = remember(locationsUi) {
        (locationsUi as? UiState.Success)?.data?.map { it.code }.orEmpty()
    }
    val allStock = remember(liveStockUi) {
        (liveStockUi as? UiState.Success)?.data.orEmpty()
    }
    val allArrivals = remember(arrivalsUi) {
        (arrivalsUi as? UiState.Success)?.data.orEmpty()
    }

    val filteredLocations = remember(knownLocations, locationQuery) {
        val q = locationQuery.trim().uppercase()
        if (q.isBlank()) knownLocations else knownLocations.filter { it.contains(q, ignoreCase = true) }
    }

    val activeLocationFilter = remember(selectedLocation, locationQuery) {
        when {
            selectedLocation != "ALL" -> selectedLocation
            locationQuery.isNotBlank() -> locationQuery.trim().uppercase()
            else -> "ALL"
        }
    }

    val filteredStock = remember(allStock, activeLocationFilter, productQuery) {
        val pq = productQuery.trim().lowercase()
        allStock.filter { item ->
            val matchLoc = activeLocationFilter == "ALL" || item.location.equals(activeLocationFilter, ignoreCase = true)
            val matchProd = pq.isBlank() ||
                item.description.lowercase().contains(pq) ||
                item.partNumber.lowercase().contains(pq) ||
                item.wdr.lowercase().contains(pq)
            matchLoc && matchProd
        }.sortedBy { it.expireDate }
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
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Stock", style = MaterialTheme.typography.titleMedium)
                            MonoPillBadge(
                                text = "FEFO",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        if (activeLocationFilter != "ALL") {
                            Button(
                                onClick = { showAddDialog = true },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("user_add_product_button")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Add New Product", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = locationQuery,
                        onValueChange = {
                            locationQuery = it.uppercase()
                            selectedLocation = if (it.isBlank()) "ALL" else it.trim().uppercase()
                        },
                        label = { Text("Location Filter") },
                        placeholder = { Text("All Locations") },
                        leadingIcon = { Icon(Icons.Rounded.LocationOn, contentDescription = null) },
                        trailingIcon = {
                            if (locationQuery.isNotBlank() || selectedLocation != "ALL") {
                                IconButton(onClick = {
                                    locationQuery = ""
                                    selectedLocation = "ALL"
                                }) {
                                    Icon(Icons.Rounded.Clear, contentDescription = "Clear location")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("stock_location_input")
                    )

                    if (knownLocations.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = activeLocationFilter == "ALL",
                                onClick = {
                                    selectedLocation = "ALL"
                                    locationQuery = ""
                                },
                                label = { Text("All Locations") }
                            )
                            filteredLocations.forEach { loc ->
                                FilterChip(
                                    selected = activeLocationFilter.equals(loc, ignoreCase = true),
                                    onClick = {
                                        selectedLocation = loc
                                        locationQuery = loc
                                    },
                                    label = { Text(loc) }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = productQuery,
                        onValueChange = { productQuery = it },
                        label = { Text("Search Description, Part No, or WDR") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (productQuery.isNotBlank()) {
                                IconButton(onClick = { productQuery = "" }) {
                                    Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("stock_product_search")
                    )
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
                if (filteredStock.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Rounded.Warehouse,
                            title = "No stock items found",
                            subtitle = if (activeLocationFilter != "ALL") {
                                "Location $activeLocationFilter is currently empty."
                            } else {
                                "Complete an Inbound putaway or select a location to add stock."
                            },
                            actionLabel = if (activeLocationFilter != "ALL") "+ Add to $activeLocationFilter" else null,
                            onAction = if (activeLocationFilter != "ALL") { { showAddDialog = true } } else null
                        )
                    }
                } else {
                    itemsIndexed(filteredStock, key = { _, item -> item.id }) { idx, item ->
                        StockFefoCard(item = item, isFirstFefo = idx == 0)
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        StockEntryDialog(
            title = "Add New Product",
            isEdit = false,
            initialLocation = if (activeLocationFilter == "ALL") "" else activeLocationFilter,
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
                            onAddProduct(partNo, desc, wdr, exp, qty, loc)
                            showAddDialog = false
                        }
                    )
                )
            }
        )
    }
}

@Composable
private fun StockFefoCard(
    item: LiveStockItem,
    isFirstFefo: Boolean
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (isFirstFefo) BorderStroke(1.5.dp, Emerald600) else null,
        modifier = Modifier.fillMaxWidth().testTag("stock_card_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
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
                    if (isFirstFefo) {
                        MonoPillBadge(
                            text = "FEFO #1",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
                Text(
                    text = item.description,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "WDR: ${item.wdr}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Expire: ${item.expireDate}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier.padding(start = 12.dp)
            ) {
                Text(
                    text = item.quantity.toString(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = "QTY",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
