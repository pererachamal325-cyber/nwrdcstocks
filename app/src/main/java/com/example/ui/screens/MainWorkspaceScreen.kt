package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Warehouse
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.MemberRole
import com.example.data.UiState
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.ConfirmDialogPayload
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MonoPillBadge
import com.example.ui.components.ResetDataPinDialog
import com.example.ui.viewmodel.AdminTab
import com.example.ui.viewmodel.BulkHandlingViewModel
import com.example.ui.viewmodel.UserTab
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainWorkspaceScreen(
    viewModel: BulkHandlingViewModel,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onSwitchWorkspace: () -> Unit,
    onSignOut: () -> Unit
) {
    val workspaceUi by viewModel.workspaceState.collectAsStateWithLifecycle()
    val locationsUi by viewModel.locationsState.collectAsStateWithLifecycle()
    val arrivalsUi by viewModel.arrivalsState.collectAsStateWithLifecycle()
    val liveStockUi by viewModel.liveStockState.collectAsStateWithLifecycle()
    val transactionsUi by viewModel.transactionsState.collectAsStateWithLifecycle()
    val membersUi by viewModel.membersState.collectAsStateWithLifecycle()
    val joinRequestsUi by viewModel.joinRequestsState.collectAsStateWithLifecycle()

    val effectiveRole by viewModel.effectiveRole.collectAsStateWithLifecycle()
    val canSwitchToAdmin by viewModel.canSwitchToAdmin.collectAsStateWithLifecycle()
    val operatorId by viewModel.currentOperatorId.collectAsStateWithLifecycle()
    val userTab by viewModel.userTab.collectAsStateWithLifecycle()
    val adminTab by viewModel.adminTab.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var pendingConfirm by remember { mutableStateOf<ConfirmDialogPayload?>(null) }
    var showResetPinDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    val pendingArrivalsCount = (arrivalsUi as? UiState.Success)?.data?.size ?: 0
    val pendingJoinCount = (joinRequestsUi as? UiState.Success)?.data?.size ?: 0

    LaunchedEffect(Unit) {
        viewModel.events.collect { ev ->
            snackbarHostState.showSnackbar(ev.message)
        }
    }

    // Back handling for secondary tabs or open dialogs
    BackHandler(enabled = pendingConfirm != null || showResetPinDialog || (effectiveRole == MemberRole.USER && userTab != UserTab.STOCK) || (effectiveRole == MemberRole.ADMIN && adminTab != AdminTab.UPLOADS)) {
        when {
            pendingConfirm != null -> pendingConfirm = null
            showResetPinDialog -> showResetPinDialog = false
            effectiveRole == MemberRole.USER && userTab != UserTab.STOCK -> viewModel.selectUserTab(UserTab.STOCK)
            effectiveRole == MemberRole.ADMIN && adminTab != AdminTab.UPLOADS -> viewModel.selectAdminTab(AdminTab.UPLOADS)
        }
    }

    val activeWorkspace = (workspaceUi as? UiState.Success)?.data

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_launcher_foreground_art_1797041599387),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(9.dp))
                        )
                        Column(modifier = Modifier.weight(1f, fill = false)) {
                            Text(
                                text = activeWorkspace?.name ?: "Bulk Handling",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(
                                    color = if (effectiveRole == MemberRole.ADMIN) {
                                        MaterialTheme.colorScheme.tertiaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.primaryContainer
                                    },
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = if (canSwitchToAdmin) {
                                        Modifier.clickable {
                                            val next = if (effectiveRole == MemberRole.ADMIN) MemberRole.USER else MemberRole.ADMIN
                                            viewModel.setRoleMode(next)
                                        }
                                    } else Modifier
                                ) {
                                    Text(
                                        text = if (canSwitchToAdmin) "${effectiveRole.name} ⇄" else effectiveRole.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (effectiveRole == MemberRole.ADMIN) {
                                            MaterialTheme.colorScheme.onTertiaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        },
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                if (activeWorkspace != null) {
                                    MonoPillBadge(
                                        text = activeWorkspace.id,
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onToggleTheme, modifier = Modifier.testTag("main_theme_toggle")) {
                        Icon(
                            imageVector = if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = "Toggle Dark or Light Mode"
                        )
                    }
                    if (canSwitchToAdmin) {
                        IconButton(
                            onClick = { showResetPinDialog = true },
                            modifier = Modifier.testTag("main_reset_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = "Reset Operational Data"
                            )
                        }
                    }
                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.testTag("main_more_menu")
                        ) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Workspace Options")
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            if (canSwitchToAdmin) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (effectiveRole == MemberRole.ADMIN) "Switch to User View" else "Switch to Admin View"
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.SwapHoriz, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        val next = if (effectiveRole == MemberRole.ADMIN) MemberRole.USER else MemberRole.ADMIN
                                        viewModel.setRoleMode(next)
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Switch Warehouse") },
                                leadingIcon = { Icon(Icons.Rounded.Warehouse, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    onSwitchWorkspace()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Sign Out", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.Logout,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onSignOut()
                                }
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            // Compact screens use Bottom NavigationBar; Expanded uses NavigationRail inside body
            BoxWithConstraints {
                if (maxWidth < 600.dp) {
                    if (effectiveRole == MemberRole.USER) {
                        NavigationBar(windowInsets = WindowInsets.navigationBars) {
                            NavigationBarItem(
                                selected = userTab == UserTab.STOCK,
                                onClick = { viewModel.selectUserTab(UserTab.STOCK) },
                                icon = { Icon(Icons.Rounded.Warehouse, contentDescription = null) },
                                label = { Text("Stock") },
                                modifier = Modifier.testTag("nav_user_stock")
                            )
                            NavigationBarItem(
                                selected = userTab == UserTab.INBOUND,
                                onClick = { viewModel.selectUserTab(UserTab.INBOUND) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (pendingArrivalsCount > 0) {
                                                Badge { Text(pendingArrivalsCount.toString()) }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Rounded.ArrowDownward, contentDescription = null)
                                    }
                                },
                                label = { Text("Inbound") },
                                modifier = Modifier.testTag("nav_user_inbound")
                            )
                            NavigationBarItem(
                                selected = userTab == UserTab.OUTBOUND,
                                onClick = { viewModel.selectUserTab(UserTab.OUTBOUND) },
                                icon = { Icon(Icons.Rounded.ArrowUpward, contentDescription = null) },
                                label = { Text("Outbound") },
                                modifier = Modifier.testTag("nav_user_outbound")
                            )
                        }
                    } else {
                        NavigationBar(windowInsets = WindowInsets.navigationBars) {
                            NavigationBarItem(
                                selected = adminTab == AdminTab.UPLOADS,
                                onClick = { viewModel.selectAdminTab(AdminTab.UPLOADS) },
                                icon = { Icon(Icons.Rounded.CloudUpload, contentDescription = null) },
                                label = { Text("Uploads") },
                                modifier = Modifier.testTag("nav_admin_uploads")
                            )
                            NavigationBarItem(
                                selected = adminTab == AdminTab.REPORTS,
                                onClick = { viewModel.selectAdminTab(AdminTab.REPORTS) },
                                icon = { Icon(Icons.Rounded.Description, contentDescription = null) },
                                label = { Text("Reports") },
                                modifier = Modifier.testTag("nav_admin_reports")
                            )
                            NavigationBarItem(
                                selected = adminTab == AdminTab.LIVE_STOCK,
                                onClick = { viewModel.selectAdminTab(AdminTab.LIVE_STOCK) },
                                icon = { Icon(Icons.Rounded.Layers, contentDescription = null) },
                                label = { Text("Live Stock") },
                                modifier = Modifier.testTag("nav_admin_livestock")
                            )
                            NavigationBarItem(
                                selected = adminTab == AdminTab.USERS,
                                onClick = { viewModel.selectAdminTab(AdminTab.USERS) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (pendingJoinCount > 0) {
                                                Badge { Text(pendingJoinCount.toString()) }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Rounded.Group, contentDescription = null)
                                    }
                                },
                                label = { Text("Users") },
                                modifier = Modifier.testTag("nav_admin_users")
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isWide = maxWidth >= 600.dp

            Row(modifier = Modifier.fillMaxSize()) {
                if (isWide) {
                    NavigationRail {
                        if (effectiveRole == MemberRole.USER) {
                            NavigationRailItem(
                                selected = userTab == UserTab.STOCK,
                                onClick = { viewModel.selectUserTab(UserTab.STOCK) },
                                icon = { Icon(Icons.Rounded.Warehouse, contentDescription = null) },
                                label = { Text("Stock") }
                            )
                            NavigationRailItem(
                                selected = userTab == UserTab.INBOUND,
                                onClick = { viewModel.selectUserTab(UserTab.INBOUND) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (pendingArrivalsCount > 0) {
                                                Badge { Text(pendingArrivalsCount.toString()) }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Rounded.ArrowDownward, contentDescription = null)
                                    }
                                },
                                label = { Text("Inbound") }
                            )
                            NavigationRailItem(
                                selected = userTab == UserTab.OUTBOUND,
                                onClick = { viewModel.selectUserTab(UserTab.OUTBOUND) },
                                icon = { Icon(Icons.Rounded.ArrowUpward, contentDescription = null) },
                                label = { Text("Outbound") }
                            )
                        } else {
                            NavigationRailItem(
                                selected = adminTab == AdminTab.UPLOADS,
                                onClick = { viewModel.selectAdminTab(AdminTab.UPLOADS) },
                                icon = { Icon(Icons.Rounded.CloudUpload, contentDescription = null) },
                                label = { Text("Uploads") }
                            )
                            NavigationRailItem(
                                selected = adminTab == AdminTab.REPORTS,
                                onClick = { viewModel.selectAdminTab(AdminTab.REPORTS) },
                                icon = { Icon(Icons.Rounded.Description, contentDescription = null) },
                                label = { Text("Reports") }
                            )
                            NavigationRailItem(
                                selected = adminTab == AdminTab.LIVE_STOCK,
                                onClick = { viewModel.selectAdminTab(AdminTab.LIVE_STOCK) },
                                icon = { Icon(Icons.Rounded.Layers, contentDescription = null) },
                                label = { Text("Live Stock") }
                            )
                            NavigationRailItem(
                                selected = adminTab == AdminTab.USERS,
                                onClick = { viewModel.selectAdminTab(AdminTab.USERS) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (pendingJoinCount > 0) {
                                                Badge { Text(pendingJoinCount.toString()) }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Rounded.Group, contentDescription = null)
                                    }
                                },
                                label = { Text("Users") }
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.weight(1f).fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(modifier = Modifier.fillMaxSize().widthIn(max = 760.dp)) {
                        if (isBusy) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(3.dp))
                        }

                        when (val wsState = workspaceUi) {
                            is UiState.Loading -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            }

                            is UiState.Error -> {
                                Box(Modifier.padding(16.dp)) {
                                    EmptyStateCard(
                                        icon = Icons.Rounded.Warehouse,
                                        title = "Unable to access warehouse",
                                        subtitle = wsState.message,
                                        actionLabel = "Switch Warehouse",
                                        onAction = onSwitchWorkspace
                                    )
                                }
                            }

                            is UiState.Success -> {
                                val ws = wsState.data
                                if (ws == null) {
                                    Box(Modifier.padding(16.dp)) {
                                        EmptyStateCard(
                                            icon = Icons.Rounded.Warehouse,
                                            title = "Warehouse not found",
                                            subtitle = "Return to workspace list to select or create a warehouse.",
                                            actionLabel = "Back to Warehouses",
                                            onAction = onSwitchWorkspace
                                        )
                                    }
                                } else {
                                    if (effectiveRole == MemberRole.USER) {
                                        when (userTab) {
                                            UserTab.STOCK -> UserStockScreen(
                                                locationsUi = locationsUi,
                                                liveStockUi = liveStockUi,
                                                arrivalsUi = arrivalsUi,
                                                operatorId = operatorId,
                                                onRequestConfirm = { pendingConfirm = it },
                                                onAddProduct = { part, desc, wdr, exp, qty, loc ->
                                                    viewModel.addOrMergeProduct(loc, part, desc, wdr, exp, qty)
                                                }
                                            )

                                            UserTab.INBOUND -> UserInboundScreen(
                                                arrivalsUi = arrivalsUi,
                                                locationsUi = locationsUi,
                                                operatorId = operatorId,
                                                onRequestConfirm = { pendingConfirm = it },
                                                onConfirmPutaway = { batch, wdr, exp, qty, loc ->
                                                    viewModel.confirmInboundPutaway(batch, wdr, exp, qty, loc)
                                                }
                                            )

                                            UserTab.OUTBOUND -> UserOutboundScreen(
                                                liveStockUi = liveStockUi,
                                                operatorId = operatorId,
                                                onRequestConfirm = { pendingConfirm = it },
                                                onConfirmOutbound = { stockItem, outQty ->
                                                    viewModel.confirmOutboundPick(stockItem, outQty)
                                                }
                                            )
                                        }
                                    } else {
                                        when (adminTab) {
                                            AdminTab.UPLOADS -> AdminUploadsScreen(
                                                locationsUi = locationsUi,
                                                arrivalsUi = arrivalsUi,
                                                onRequestConfirm = { pendingConfirm = it },
                                                onImportLocations = { codes, clear -> viewModel.importLocations(codes, clear) },
                                                onImportArrivals = { rows, clear -> viewModel.importArrivals(rows, clear) },
                                                onClearArrivals = { viewModel.clearArrivals() },
                                                onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                                            )

                                            AdminTab.REPORTS -> AdminReportsScreen(
                                                transactionsUi = transactionsUi,
                                                locationsUi = locationsUi,
                                                onRequestConfirm = { pendingConfirm = it },
                                                onEditTransaction = { tx, part, wdr, desc, exp, qty, loc ->
                                                    viewModel.editTransaction(tx, part, wdr, desc, exp, qty, loc)
                                                },
                                                onRemoveTransaction = { tx -> viewModel.removeTransaction(tx) }
                                            )

                                            AdminTab.LIVE_STOCK -> AdminLiveStockScreen(
                                                liveStockUi = liveStockUi,
                                                locationsUi = locationsUi,
                                                arrivalsUi = arrivalsUi,
                                                operatorId = operatorId,
                                                onRequestConfirm = { pendingConfirm = it },
                                                onImportLiveStockCsv = { rows, clear -> viewModel.importLiveStockCsv(rows, clear) },
                                                onAddStock = { part, desc, wdr, exp, qty, loc ->
                                                    viewModel.addOrMergeProduct(loc, part, desc, wdr, exp, qty)
                                                },
                                                onEditStock = { id, loc, part, desc, wdr, exp, qty ->
                                                    viewModel.updateLiveStock(id, loc, part, desc, wdr, exp, qty)
                                                },
                                                onDeleteStock = { id -> viewModel.deleteLiveStock(id) },
                                                onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                                            )

                                            AdminTab.USERS -> AdminUsersScreen(
                                                workspace = ws,
                                                membersUi = membersUi,
                                                joinRequestsUi = joinRequestsUi,
                                                onRequestConfirm = { pendingConfirm = it },
                                                onAddMember = { email, opId, fullName, role, onDone ->
                                                    viewModel.addTeamMember(email, opId, fullName, role, onDone)
                                                },
                                                onApproveRequest = { req -> viewModel.approveJoinRequest(req) },
                                                onRejectRequest = { req -> viewModel.rejectJoinRequest(req) },
                                                onRemoveMember = { m -> viewModel.removeMember(m) },
                                                onUpdateAdminPin = { pin, onDone -> viewModel.updateAdminPin(pin, onDone) },
                                                onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                                            )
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

    pendingConfirm?.let { payload ->
        ConfirmActionDialog(
            payload = payload,
            onDismiss = { pendingConfirm = null }
        )
    }

    if (showResetPinDialog) {
        ResetDataPinDialog(
            verifyPin = { viewModel.verifyAdminPin(it) },
            onDismiss = { showResetPinDialog = false },
            onVerified = {
                val locsCount = (locationsUi as? UiState.Success)?.data?.size ?: 0
                val arrsCount = (arrivalsUi as? UiState.Success)?.data?.size ?: 0
                val stkCount = (liveStockUi as? UiState.Success)?.data?.size ?: 0
                val txCount = (transactionsUi as? UiState.Success)?.data?.size ?: 0
                pendingConfirm = ConfirmDialogPayload(
                    title = "Confirm Reset Data",
                    headerColor = Color(0xFFE11D48),
                    message = "Clear all locations, arrival items, live stock, and transaction history?",
                    details = listOf(
                        "Locations" to locsCount.toString(),
                        "Arrival Lines" to arrsCount.toString(),
                        "Live Stock Rows" to stkCount.toString(),
                        "Transactions" to txCount.toString()
                    ),
                    onConfirm = { viewModel.resetOperationalData() }
                )
            }
        )
    }
}
