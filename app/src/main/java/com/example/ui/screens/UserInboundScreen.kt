package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.ArrivalBatch
import com.example.data.BulkHandlingRepository
import com.example.data.UiState
import com.example.data.WarehouseLocation
import com.example.ui.components.ConfirmDialogPayload
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ExpiryDateField
import com.example.ui.components.MonoPillBadge
import com.example.ui.theme.Emerald600

private data class InboundProductGroup(
    val partNumber: String,
    val description: String,
    val totalQty: Long,
    val batches: List<ArrivalBatch>
)

@Composable
fun UserInboundScreen(
    arrivalsUi: UiState<List<ArrivalBatch>>,
    locationsUi: UiState<List<WarehouseLocation>>,
    operatorId: String,
    onRequestConfirm: (ConfirmDialogPayload) -> Unit,
    onConfirmPutaway: (batch: ArrivalBatch, editedWdr: String, editedExpire: String, qty: Long, toLocation: String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var expandedPart by remember { mutableStateOf<String?>(null) }
    var selectedBatchId by remember { mutableStateOf<String?>(null) }

    val knownLocations = remember(locationsUi) {
        (locationsUi as? UiState.Success)?.data?.map { it.code }.orEmpty()
    }
    val allArrivals = remember(arrivalsUi) {
        (arrivalsUi as? UiState.Success)?.data.orEmpty()
    }
    val totalPendingUnits = remember(allArrivals) {
        allArrivals.sumOf { it.quantity }
    }

    val groupedProducts = remember(allArrivals, searchQuery) {
        val q = searchQuery.trim().lowercase()
        allArrivals
            .groupBy { it.partNumber }
            .map { (part, list) ->
                InboundProductGroup(
                    partNumber = part,
                    description = list.first().description,
                    totalQty = list.sumOf { it.quantity },
                    batches = list.sortedBy { it.expireDate }
                )
            }
            .filter { grp ->
                q.isBlank() ||
                    grp.description.lowercase().contains(q) ||
                    grp.partNumber.lowercase().contains(q)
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
                        Text("Inbound Putaway", style = MaterialTheme.typography.titleMedium)
                        MonoPillBadge(
                            text = "$totalPendingUnits Pending",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Search Description or Part No") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotBlank()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("inbound_search_input")
                    )
                }
            }
        }

        when (arrivalsUi) {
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
                            text = arrivalsUi.message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            is UiState.Success -> {
                if (groupedProducts.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Rounded.ArrowDownward,
                            title = if (allArrivals.isEmpty()) "No pending arrival items" else "No matching arrival items",
                            subtitle = "Admin can upload an Arrival Report CSV from the Uploads tab."
                        )
                    }
                } else {
                    items(groupedProducts, key = { it.partNumber }) { group ->
                        val isExpanded = expandedPart == group.partNumber
                        val activeBatch = if (isExpanded) {
                            group.batches.firstOrNull { it.id == selectedBatchId } ?: group.batches.firstOrNull()
                        } else null

                        InboundGroupCard(
                            group = group,
                            isExpanded = isExpanded,
                            activeBatch = activeBatch,
                            knownLocations = knownLocations,
                            operatorId = operatorId,
                            onToggleExpand = {
                                if (isExpanded) {
                                    expandedPart = null
                                    selectedBatchId = null
                                } else {
                                    expandedPart = group.partNumber
                                    selectedBatchId = group.batches.firstOrNull()?.id
                                }
                            },
                            onSelectBatch = { selectedBatchId = it.id },
                            onRequestConfirm = onRequestConfirm,
                            onConfirmPutaway = onConfirmPutaway
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InboundGroupCard(
    group: InboundProductGroup,
    isExpanded: Boolean,
    activeBatch: ArrivalBatch?,
    knownLocations: List<String>,
    operatorId: String,
    onToggleExpand: () -> Unit,
    onSelectBatch: (ArrivalBatch) -> Unit,
    onRequestConfirm: (ConfirmDialogPayload) -> Unit,
    onConfirmPutaway: (ArrivalBatch, String, String, Long, String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (isExpanded) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth().testTag("inbound_group_${group.partNumber}")
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MonoPillBadge(
                            text = group.partNumber,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "${group.batches.size} batch${if (group.batches.size > 1) "es" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = group.description,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = group.totalQty.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (isExpanded) "Collapse" else "Expand",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(visible = isExpanded && activeBatch != null) {
                if (activeBatch != null) {
                    var editedWdr by remember(activeBatch.id) { mutableStateOf(activeBatch.wdr) }
                    var editedExpire by remember(activeBatch.id) { mutableStateOf(activeBatch.expireDate) }
                    var qtyText by remember(activeBatch.id, activeBatch.quantity) { mutableStateOf(activeBatch.quantity.toString()) }
                    var toLocation by remember(activeBatch.id) { mutableStateOf("") }

                    LaunchedEffect(activeBatch.id) {
                        editedWdr = activeBatch.wdr
                        editedExpire = activeBatch.expireDate
                        qtyText = activeBatch.quantity.toString()
                    }

                    val matchingLocations = remember(toLocation, knownLocations) {
                        val q = toLocation.trim().uppercase()
                        knownLocations.filter { q.isBlank() || it.contains(q, ignoreCase = true) }.take(8)
                    }

                    Column {
                        HorizontalDivider()
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                group.batches.forEach { batch ->
                                    val selected = batch.id == activeBatch.id
                                    Surface(
                                        onClick = { onSelectBatch(batch) },
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                        border = if (!selected) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null
                                    ) {
                                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                            Text(
                                                text = batch.wdr,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "${batch.expireDate} • Qty: ${batch.quantity}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = editedWdr,
                                    onValueChange = { editedWdr = it.uppercase() },
                                    label = { Text("WDR") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                    modifier = Modifier.weight(1f)
                                )
                                ExpiryDateField(
                                    value = editedExpire,
                                    onValueChange = { editedExpire = it },
                                    modifier = Modifier.weight(1.2f)
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = qtyText,
                                    onValueChange = { qtyText = it.filter { c -> c.isDigit() } },
                                    label = { Text("Qty (Max ${activeBatch.quantity})") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = toLocation,
                                    onValueChange = { toLocation = it.uppercase() },
                                    label = { Text("To Location") },
                                    placeholder = { Text("A-01-01") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            if (matchingLocations.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    matchingLocations.forEach { loc ->
                                        FilterChip(
                                            selected = toLocation.equals(loc, ignoreCase = true),
                                            onClick = { toLocation = loc },
                                            label = { Text(loc, style = MaterialTheme.typography.labelSmall) }
                                        )
                                    }
                                }
                            }

                            val parsedQty = qtyText.toLongOrNull() ?: 0L
                            val canSubmit = editedWdr.isNotBlank() &&
                                BulkHandlingRepository.isValidDateFormat(editedExpire) &&
                                parsedQty in 1..activeBatch.quantity &&
                                toLocation.isNotBlank()

                            Button(
                                onClick = {
                                    val cleanWdr = editedWdr.trim().uppercase()
                                    val cleanExp = editedExpire.trim()
                                    val cleanLoc = toLocation.trim().uppercase()
                                    onRequestConfirm(
                                        ConfirmDialogPayload(
                                            title = "Confirm Inbound",
                                            headerColor = Color(0xFF059669),
                                            message = "Move quantity from Arrival to Live Stock?",
                                            details = listOf(
                                                "Part No" to activeBatch.partNumber,
                                                "Description" to activeBatch.description,
                                                "WDR" to cleanWdr,
                                                "Expire Date" to cleanExp,
                                                "Quantity" to parsedQty.toString(),
                                                "Location" to cleanLoc,
                                                "User ID" to operatorId
                                            ),
                                            onConfirm = {
                                                onConfirmPutaway(activeBatch, cleanWdr, cleanExp, parsedQty, cleanLoc)
                                            }
                                        )
                                    )
                                },
                                enabled = canSubmit,
                                colors = ButtonDefaults.buttonColors(containerColor = Emerald600),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("confirm_inbound_button_${activeBatch.id}")
                            ) {
                                Text("Confirm Inbound", color = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}
