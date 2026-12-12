package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.LiveStockItem
import com.example.data.UiState
import com.example.ui.components.ConfirmDialogPayload
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MonoPillBadge
import com.example.ui.theme.Amber600
import com.example.ui.theme.Rose600

private data class OutboundProductGroup(
    val partNumber: String,
    val description: String,
    val totalQty: Long,
    val fefoBatches: List<LiveStockItem>
)

@Composable
fun UserOutboundScreen(
    liveStockUi: UiState<List<LiveStockItem>>,
    operatorId: String,
    onRequestConfirm: (ConfirmDialogPayload) -> Unit,
    onConfirmOutbound: (stockItem: LiveStockItem, outQty: Long) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var expandedPart by remember { mutableStateOf<String?>(null) }
    var selectedStockId by remember { mutableStateOf<String?>(null) }

    val allStock = remember(liveStockUi) {
        (liveStockUi as? UiState.Success)?.data.orEmpty()
    }

    val groupedProducts = remember(allStock, searchQuery) {
        val q = searchQuery.trim().lowercase()
        allStock
            .filter { it.quantity > 0L }
            .groupBy { it.partNumber }
            .map { (part, list) ->
                OutboundProductGroup(
                    partNumber = part,
                    description = list.first().description,
                    totalQty = list.sumOf { it.quantity },
                    fefoBatches = list.sortedBy { it.expireDate }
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
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Outbound", style = MaterialTheme.typography.titleMedium)
                        MonoPillBadge(
                            text = "FEFO",
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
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
                        modifier = Modifier.fillMaxWidth().testTag("outbound_search_input")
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
                if (groupedProducts.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Rounded.ArrowUpward,
                            title = "No stock items available for outbound",
                            subtitle = "Add stock via Inbound putaway or Stock tab first."
                        )
                    }
                } else {
                    items(groupedProducts, key = { it.partNumber }) { group ->
                        val isExpanded = expandedPart == group.partNumber
                        OutboundGroupCard(
                            group = group,
                            isExpanded = isExpanded,
                            selectedStockId = selectedStockId,
                            operatorId = operatorId,
                            onToggleExpand = {
                                if (isExpanded) {
                                    expandedPart = null
                                    selectedStockId = null
                                } else {
                                    expandedPart = group.partNumber
                                    selectedStockId = group.fefoBatches.firstOrNull()?.id
                                }
                            },
                            onSelectStock = { id ->
                                selectedStockId = if (selectedStockId == id) null else id
                            },
                            onRequestConfirm = onRequestConfirm,
                            onConfirmOutbound = onConfirmOutbound
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OutboundGroupCard(
    group: OutboundProductGroup,
    isExpanded: Boolean,
    selectedStockId: String?,
    operatorId: String,
    onToggleExpand: () -> Unit,
    onSelectStock: (String) -> Unit,
    onRequestConfirm: (ConfirmDialogPayload) -> Unit,
    onConfirmOutbound: (LiveStockItem, Long) -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (isExpanded) BorderStroke(1.5.dp, Rose600) else null,
        modifier = Modifier.fillMaxWidth().testTag("outbound_group_${group.partNumber}")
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
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = "${group.fefoBatches.size} batch${if (group.fefoBatches.size > 1) "es" else ""}",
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
                        fontWeight = FontWeight.ExtraBold
                    )
                    Icon(
                        imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (isExpanded) "Collapse" else "Expand",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column {
                    HorizontalDivider()
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        group.fefoBatches.forEachIndexed { idx, item ->
                            val isPicked = selectedStockId == item.id
                            var outQtyText by remember(item.id, item.quantity) { mutableStateOf("") }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                border = when {
                                    isPicked -> BorderStroke(1.5.dp, Rose600)
                                    idx == 0 -> BorderStroke(1.2.dp, Amber600)
                                    else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                }
                            ) {
                                Column {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onSelectStock(item.id) }
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                MonoPillBadge(
                                                    text = item.location,
                                                    containerColor = MaterialTheme.colorScheme.onSurface,
                                                    contentColor = MaterialTheme.colorScheme.surface
                                                )
                                                MonoPillBadge(
                                                    text = item.wdr,
                                                    containerColor = MaterialTheme.colorScheme.surface,
                                                    contentColor = MaterialTheme.colorScheme.onSurface
                                                )
                                                if (idx == 0) {
                                                    MonoPillBadge(
                                                        text = "FEFO #1",
                                                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "Expire: ${item.expireDate}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        Text(
                                            text = item.quantity.toString(),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }

                                    AnimatedVisibility(visible = isPicked) {
                                        Column {
                                            HorizontalDivider()
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                OutlinedTextField(
                                                    value = outQtyText,
                                                    onValueChange = { outQtyText = it.filter { c -> c.isDigit() } },
                                                    label = { Text("Out Qty (Max ${item.quantity})") },
                                                    singleLine = true,
                                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                    modifier = Modifier.weight(1f).testTag("outbound_qty_input_${item.id}")
                                                )
                                                val parsedOut = outQtyText.toLongOrNull() ?: 0L
                                                Button(
                                                    onClick = {
                                                        onRequestConfirm(
                                                            ConfirmDialogPayload(
                                                                title = "Confirm Outbound",
                                                                headerColor = Color(0xFFE11D48),
                                                                message = "Deduct quantity from Live Stock?",
                                                                details = listOf(
                                                                    "Location" to item.location,
                                                                    "Part No" to item.partNumber,
                                                                    "Description" to item.description,
                                                                    "WDR" to item.wdr,
                                                                    "Expire Date" to item.expireDate,
                                                                    "Out Qty" to parsedOut.toString(),
                                                                    "User ID" to operatorId
                                                                ),
                                                                onConfirm = {
                                                                    onConfirmOutbound(item, parsedOut)
                                                                    outQtyText = ""
                                                                }
                                                            )
                                                        )
                                                    },
                                                    enabled = parsedOut in 1..item.quantity,
                                                    colors = ButtonDefaults.buttonColors(containerColor = Rose600),
                                                    modifier = Modifier
                                                        .height(52.dp)
                                                        .testTag("confirm_outbound_button_${item.id}")
                                                ) {
                                                    Text("Confirm Out", color = Color.White)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
