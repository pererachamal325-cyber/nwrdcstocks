package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ArrivalBatch
import com.example.data.BulkHandlingRepository
import com.example.data.CsvArrivalRow
import com.example.data.UiState
import com.example.data.WarehouseLocation
import com.example.ui.components.ConfirmDialogPayload
import com.example.ui.components.MonoPillBadge
import com.example.ui.theme.Amber600
import com.example.ui.theme.Emerald600
import com.example.ui.theme.MonoFontFamily

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdminUploadsScreen(
    locationsUi: UiState<List<WarehouseLocation>>,
    arrivalsUi: UiState<List<ArrivalBatch>>,
    onRequestConfirm: (ConfirmDialogPayload) -> Unit,
    onImportLocations: (List<String>, onSuccess: () -> Unit) -> Unit,
    onImportArrivals: (List<CsvArrivalRow>, onSuccess: () -> Unit) -> Unit,
    onClearArrivals: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var locationsCsvText by remember { mutableStateOf("") }
    var arrivalCsvText by remember { mutableStateOf("") }

    val knownLocations = remember(locationsUi) {
        (locationsUi as? UiState.Success)?.data?.map { it.code }.orEmpty()
    }
    val pendingArrivals = remember(arrivalsUi) {
        (arrivalsUi as? UiState.Success)?.data.orEmpty()
    }

    fun readUriText(uri: Uri): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
    }.getOrNull()

    fun triggerLocationImport(raw: String, clearInput: () -> Unit) {
        val knownSet = knownLocations.map { it.uppercase() }.toSet()
        val parsed = BulkHandlingRepository.parseLocationsCsv(raw)
            .filter { !knownSet.contains(it) }
        if (parsed.isEmpty()) {
            onShowMessage("No new locations found")
            return
        }
        onRequestConfirm(
            ConfirmDialogPayload(
                title = "Confirm Location Upload",
                headerColor = Color(0xFF059669),
                message = "Add these locations to Location Master?",
                details = listOf("New Locations" to parsed.size.toString()),
                onConfirm = { onImportLocations(parsed, clearInput) }
            )
        )
    }

    fun triggerArrivalImport(raw: String, clearInput: () -> Unit) {
        val parsed = BulkHandlingRepository.parseArrivalsCsv(raw)
        if (parsed.isEmpty()) {
            onShowMessage("Invalid Arrival CSV format (PartNo, Description, WDR, YYYY-MM-DD, Qty)")
            return
        }
        onRequestConfirm(
            ConfirmDialogPayload(
                title = "Confirm Arrival Upload",
                headerColor = Color(0xFF4F46E5),
                message = "Add these lines to Arrival Report?",
                details = listOf(
                    "Lines" to parsed.size.toString(),
                    "Total Qty" to parsed.sumOf { it.quantity }.toString()
                ),
                onConfirm = { onImportArrivals(parsed, clearInput) }
            )
        )
    }

    val locationFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val text = readUriText(uri)
            if (!text.isNullOrBlank()) {
                triggerLocationImport(text) {}
            } else {
                onShowMessage("Unable to read selected file")
            }
        }
    }

    val arrivalFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val text = readUriText(uri)
            if (!text.isNullOrBlank()) {
                triggerArrivalImport(text) {}
            } else {
                onShowMessage("Unable to read selected file")
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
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
                    Text("Location Master CSV (Headerless)", style = MaterialTheme.typography.titleMedium)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Format: Location (one per line or comma-separated)",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    FilledTonalButton(
                        onClick = { locationFilePicker.launch(arrayOf("text/csv", "text/plain", "*/*")) },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("pick_locations_csv_button")
                    ) {
                        Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Choose CSV / TXT File")
                    }
                    OutlinedTextField(
                        value = locationsCsvText,
                        onValueChange = { locationsCsvText = it },
                        label = { Text("Or Paste Locations") },
                        placeholder = { Text("A-01-01\nA-01-02") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth().testTag("paste_locations_input")
                    )
                    Button(
                        onClick = { triggerLocationImport(locationsCsvText) { locationsCsvText = "" } },
                        enabled = locationsCsvText.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = Emerald600),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("upload_locations_button")
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Upload Locations", color = Color.White)
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Arrival Report CSV (Headerless)", style = MaterialTheme.typography.titleMedium)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "PartNo, Description, WDR, YYYY-MM-DD, Qty",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    FilledTonalButton(
                        onClick = { arrivalFilePicker.launch(arrayOf("text/csv", "text/plain", "*/*")) },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("pick_arrival_csv_button")
                    ) {
                        Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Choose CSV / TXT File")
                    }
                    OutlinedTextField(
                        value = arrivalCsvText,
                        onValueChange = { arrivalCsvText = it },
                        label = { Text("Or Paste Arrival Rows") },
                        placeholder = { Text("P-1001,Product Name,WDR-01,2027-05-01,100") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth().testTag("paste_arrival_input")
                    )
                    Button(
                        onClick = { triggerArrivalImport(arrivalCsvText) { arrivalCsvText = "" } },
                        enabled = arrivalCsvText.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("upload_arrival_button")
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Upload Arrival Report")
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Clear Arrival Transit Report", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Pending Arrival Lines: ${pendingArrivals.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = {
                            onRequestConfirm(
                                ConfirmDialogPayload(
                                    title = "Clear Arrival Report",
                                    headerColor = Amber600,
                                    message = "Clear pending Arrival transit list only? Live Stock and Reports will be kept.",
                                    details = listOf("Pending Arrival Lines" to pendingArrivals.size.toString()),
                                    onConfirm = onClearArrivals
                                )
                            )
                        },
                        enabled = pendingArrivals.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = Amber600),
                        modifier = Modifier.testTag("clear_arrival_button")
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Clear", color = Color.White)
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Uploaded Locations (${knownLocations.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    HorizontalDivider()
                    if (knownLocations.isEmpty()) {
                        Text(
                            text = "No locations uploaded yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            knownLocations.forEach { code ->
                                MonoPillBadge(
                                    text = code,
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
