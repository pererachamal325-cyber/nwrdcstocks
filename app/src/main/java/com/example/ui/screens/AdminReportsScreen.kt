package com.example.ui.screens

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.example.data.StockTransaction
import com.example.data.TxType
import com.example.data.UiState
import com.example.data.WarehouseLocation
import com.example.ui.components.ConfirmDialogPayload
import com.example.ui.components.EditTransactionDialog
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MonoPillBadge
import com.example.ui.viewmodel.ReportFilter
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun AdminReportsScreen(
    transactionsUi: UiState<List<StockTransaction>>,
    locationsUi: UiState<List<WarehouseLocation>>,
    onRequestConfirm: (ConfirmDialogPayload) -> Unit,
    onEditTransaction: (tx: StockTransaction, part: String, wdr: String, desc: String, exp: String, qty: Long, loc: String) -> Unit,
    onRemoveTransaction: (StockTransaction) -> Unit
) {
    var filter by remember { mutableStateOf(ReportFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var editingTx by remember { mutableStateOf<StockTransaction?>(null) }

    val knownLocations = remember(locationsUi) {
        (locationsUi as? UiState.Success)?.data?.map { it.code }.orEmpty()
    }
    val allTransactions = remember(transactionsUi) {
        (transactionsUi as? UiState.Success)?.data.orEmpty()
    }

    val filtered = remember(allTransactions, filter, searchQuery) {
        val q = searchQuery.trim().lowercase()
        allTransactions.filter { tx ->
            val matchType = when (filter) {
                ReportFilter.ALL -> true
                ReportFilter.INBOUND -> tx.parsedTxType == TxType.INBOUND
                ReportFilter.OUTBOUND -> tx.parsedTxType == TxType.OUTBOUND
            }
            val matchSearch = q.isBlank() ||
                tx.partNumber.lowercase().contains(q) ||
                tx.description.lowercase().contains(q) ||
                tx.wdr.lowercase().contains(q) ||
                tx.location.lowercase().contains(q) ||
                tx.operatorId.lowercase().contains(q)
            matchType && matchSearch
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReportFilter.entries.forEach { option ->
                            FilterChip(
                                selected = filter == option,
                                onClick = { filter = option },
                                label = {
                                    Text(
                                        when (option) {
                                            ReportFilter.ALL -> "All"
                                            ReportFilter.INBOUND -> "Inbound"
                                            ReportFilter.OUTBOUND -> "Outbound"
                                        }
                                    )
                                },
                                modifier = Modifier.testTag("report_filter_${option.name}")
                            )
                        }
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Search Part, Description, WDR, Location, User") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotBlank()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("report_search_input")
                    )
                }
            }
        }

        when (transactionsUi) {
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
                            text = transactionsUi.message,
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
                            icon = Icons.Rounded.Description,
                            title = "No transaction records",
                            subtitle = "Inbound and Outbound actions appear here in real time."
                        )
                    }
                } else {
                    items(filtered, key = { it.id }) { tx ->
                        TransactionReportCard(
                            tx = tx,
                            onEdit = { editingTx = tx },
                            onRemove = {
                                onRequestConfirm(
                                    ConfirmDialogPayload(
                                        title = "Remove Transaction Record",
                                        headerColor = Color(0xFFE11D48),
                                        message = "Remove this transaction record and reverse its Live Stock effect?",
                                        details = listOf(
                                            "Type" to tx.txType,
                                            "Part No" to tx.partNumber,
                                            "WDR" to tx.wdr,
                                            "Quantity" to tx.quantity.toString(),
                                            "Location" to tx.location,
                                            "User ID" to tx.operatorId
                                        ),
                                        onConfirm = { onRemoveTransaction(tx) }
                                    )
                                )
                            }
                        )
                    }
                }
            }
        }
    }

    editingTx?.let { tx ->
        EditTransactionDialog(
            tx = tx,
            knownLocations = knownLocations,
            onDismiss = { editingTx = null },
            onSubmit = { part, wdr, desc, exp, qty, loc ->
                onRequestConfirm(
                    ConfirmDialogPayload(
                        title = "Confirm Report Edit",
                        headerColor = Color(0xFF4F46E5),
                        message = "Update transaction record and adjust Live Stock?",
                        details = listOf(
                            "Type" to tx.txType,
                            "Part No" to part,
                            "WDR" to wdr,
                            "Expire Date" to exp,
                            "Quantity" to qty.toString(),
                            "Location" to loc
                        ),
                        onConfirm = {
                            onEditTransaction(tx, part, wdr, desc, exp, qty, loc)
                            editingTx = null
                        }
                    )
                )
            }
        )
    }
}

@Composable
private fun TransactionReportCard(
    tx: StockTransaction,
    onEdit: () -> Unit,
    onRemove: () -> Unit
) {
    val isInbound = tx.parsedTxType == TxType.INBOUND
    val formattedTs = remember(tx.createdAt) {
        val ts = tx.createdAt ?: Timestamp.now()
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(ts.toDate())
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth().testTag("report_card_${tx.id}")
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
                        text = tx.txType,
                        containerColor = if (isInbound) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
                        contentColor = if (isInbound) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onErrorContainer
                    )
                    MonoPillBadge(
                        text = tx.location,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    MonoPillBadge(
                        text = tx.partNumber,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = tx.quantity.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            Text(
                text = tx.description,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "WDR: ${tx.wdr} • Expire: ${tx.expireDate} • User: ${tx.operatorId} • $formattedTs",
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
                    onClick = onRemove,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Remove", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
