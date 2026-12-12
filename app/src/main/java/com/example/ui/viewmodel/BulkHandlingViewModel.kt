package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ArrivalBatch
import com.example.data.BulkHandlingRepository
import com.example.data.CsvArrivalRow
import com.example.data.CsvLiveStockRow
import com.example.data.JoinRequest
import com.example.data.LiveStockItem
import com.example.data.MemberRole
import com.example.data.StockTransaction
import com.example.data.UiState
import com.example.data.WarehouseLocation
import com.example.data.Workspace
import com.example.data.WorkspaceMember
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class UserTab { STOCK, INBOUND, OUTBOUND }
enum class AdminTab { UPLOADS, REPORTS, LIVE_STOCK, USERS }
enum class ReportFilter { ALL, INBOUND, OUTBOUND }

data class ToastEvent(
    val message: String,
    val isError: Boolean = false
)

class WorkspaceLobbyViewModel(
    private val repository: BulkHandlingRepository,
    private val currentUserId: String,
    private val currentUserEmail: String?
) : ViewModel() {

    val workspacesState: StateFlow<UiState<List<Workspace>>> =
        repository.observeMyWorkspaces(currentUserId, currentUserEmail)
            .toUiStateFlow("Failed to load warehouses")

    private val _busy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _events = MutableSharedFlow<ToastEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<ToastEvent> = _events.asSharedFlow()

    fun createWorkspace(
        name: String,
        adminId: String,
        adminName: String,
        adminPin: String,
        onCreated: (Workspace) -> Unit
    ) {
        viewModelScope.launch {
            _busy.value = true
            val result = repository.createWorkspace(name, adminId, adminName, adminPin)
            _busy.value = false
            result.onSuccess { ws ->
                _events.tryEmit(ToastEvent("Created ${ws.name} (${ws.id})"))
                onCreated(ws)
            }.onFailure { err ->
                _events.tryEmit(ToastEvent(err.localizedMessage ?: "Failed to create warehouse", true))
            }
        }
    }

    fun joinByCode(
        code: String,
        operatorId: String,
        onJoinedImmediately: (String) -> Unit
    ) {
        viewModelScope.launch {
            _busy.value = true
            val result = repository.joinByInviteCode(code, operatorId)
            _busy.value = false
            result.onSuccess { status ->
                if (status.startsWith("JOINED:")) {
                    val wsId = status.removePrefix("JOINED:")
                    _events.tryEmit(ToastEvent("Joined warehouse $wsId"))
                    onJoinedImmediately(wsId)
                } else {
                    val wsName = status.removePrefix("PENDING:")
                    _events.tryEmit(ToastEvent("Request sent to $wsName admin"))
                }
            }.onFailure { err ->
                _events.tryEmit(ToastEvent(err.localizedMessage ?: "Unable to join warehouse", true))
            }
        }
    }

    private fun <T> Flow<T>.toUiStateFlow(fallbackError: String): StateFlow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w("LobbyVM", fallbackError, rootError)
                emit(UiState.Error(rootError.localizedMessage ?: fallbackError))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = UiState.Loading
            )
}

@OptIn(ExperimentalCoroutinesApi::class)
class BulkHandlingViewModel(
    private val repository: BulkHandlingRepository,
    private val workspaceId: String,
    private val currentUserId: String,
    private val currentUserEmail: String?
) : ViewModel() {

    val workspaceState: StateFlow<UiState<Workspace?>> =
        repository.observeWorkspace(workspaceId)
            .toUiStateFlow("Failed to load warehouse")

    private val activeWorkspaceFlow: Flow<Workspace?> = workspaceState.map {
        (it as? UiState.Success)?.data
    }

    val locationsState: StateFlow<UiState<List<WarehouseLocation>>> =
        activeWorkspaceFlow.flatMapLatest { ws ->
            if (ws == null) flowOf(emptyList()) else repository.observeLocations(ws)
        }.toUiStateFlow("Failed to load locations")

    val arrivalsState: StateFlow<UiState<List<ArrivalBatch>>> =
        activeWorkspaceFlow.flatMapLatest { ws ->
            if (ws == null) flowOf(emptyList()) else repository.observeArrivals(ws)
        }.toUiStateFlow("Failed to load arrival transit")

    val liveStockState: StateFlow<UiState<List<LiveStockItem>>> =
        activeWorkspaceFlow.flatMapLatest { ws ->
            if (ws == null) flowOf(emptyList()) else repository.observeLiveStock(ws)
        }.toUiStateFlow("Failed to load live stock")

    val transactionsState: StateFlow<UiState<List<StockTransaction>>> =
        activeWorkspaceFlow.flatMapLatest { ws ->
            if (ws == null) flowOf(emptyList()) else repository.observeTransactions(ws)
        }.toUiStateFlow("Failed to load reports")

    val membersState: StateFlow<UiState<List<WorkspaceMember>>> =
        activeWorkspaceFlow.flatMapLatest { ws ->
            if (ws == null) flowOf(emptyList()) else repository.observeMembers(ws)
        }.toUiStateFlow("Failed to load team members")

    val joinRequestsState: StateFlow<UiState<List<JoinRequest>>> =
        activeWorkspaceFlow.flatMapLatest { ws ->
            if (ws == null) flowOf(emptyList()) else repository.observeJoinRequests(ws)
        }.toUiStateFlow("Failed to load join requests")

    // Role & Navigation UI State
    private val _selectedRole = MutableStateFlow<MemberRole?>(null)
    val effectiveRole: StateFlow<MemberRole> = combine(
        workspaceState,
        membersState,
        _selectedRole
    ) { wsUi, memUi, overrideRole ->
        val ws = (wsUi as? UiState.Success)?.data
        val members = (memUi as? UiState.Success)?.data.orEmpty()
        val isOwnerOrAdminMember = ws?.ownerUid == currentUserId ||
            members.any {
                (it.uid == currentUserId || (!currentUserEmail.isNullOrBlank() && it.email.equals(currentUserEmail, true))) &&
                    it.parsedRole == MemberRole.ADMIN
            }
        if (isOwnerOrAdminMember) {
            overrideRole ?: MemberRole.ADMIN
        } else {
            MemberRole.USER
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), MemberRole.USER)

    val canSwitchToAdmin: StateFlow<Boolean> = combine(workspaceState, membersState) { wsUi, memUi ->
        val ws = (wsUi as? UiState.Success)?.data
        val members = (memUi as? UiState.Success)?.data.orEmpty()
        ws?.ownerUid == currentUserId ||
            members.any {
                (it.uid == currentUserId || (!currentUserEmail.isNullOrBlank() && it.email.equals(currentUserEmail, true))) &&
                    it.parsedRole == MemberRole.ADMIN
            }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), false)

    val currentOperatorId: StateFlow<String> = combine(workspaceState, membersState) { wsUi, memUi ->
        val ws = (wsUi as? UiState.Success)?.data
        val members = (memUi as? UiState.Success)?.data.orEmpty()
        val matchingMember = members.firstOrNull {
            it.uid == currentUserId || (!currentUserEmail.isNullOrBlank() && it.email.equals(currentUserEmail, true))
        }
        matchingMember?.operatorId?.takeIf { it.isNotBlank() }
            ?: ws?.adminId?.takeIf { ws.ownerUid == currentUserId && it.isNotBlank() }
            ?: currentUserEmail?.substringBefore("@")?.uppercase()
            ?: "OP"
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), "OP")

    private val _userTab = MutableStateFlow(UserTab.STOCK)
    val userTab: StateFlow<UserTab> = _userTab.asStateFlow()

    private val _adminTab = MutableStateFlow(AdminTab.UPLOADS)
    val adminTab: StateFlow<AdminTab> = _adminTab.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _events = MutableSharedFlow<ToastEvent>(extraBufferCapacity = 12)
    val events: SharedFlow<ToastEvent> = _events.asSharedFlow()

    // Claim UID automatically if pre-added by email
    init {
        viewModelScope.launch {
            if (!currentUserEmail.isNullOrBlank()) {
                repository.claimPreAddedMemberUid(workspaceId, currentUserId, currentUserEmail)
            }
        }
    }

    fun setRoleMode(role: MemberRole) {
        _selectedRole.value = role
    }

    fun selectUserTab(tab: UserTab) {
        _userTab.value = tab
    }

    fun selectAdminTab(tab: AdminTab) {
        _adminTab.value = tab
    }

    private fun currentWorkspace(): Workspace? = (workspaceState.value as? UiState.Success)?.data
    private fun currentLocations(): Set<String> =
        ((locationsState.value as? UiState.Success)?.data.orEmpty()).map { it.code.uppercase() }.toSet()
    private fun currentStock(): List<LiveStockItem> =
        (liveStockState.value as? UiState.Success)?.data.orEmpty()

    fun addOrMergeProduct(
        location: String,
        partNumber: String,
        description: String,
        wdr: String,
        expireDate: String,
        quantity: Long,
        onSuccess: () -> Unit = {}
    ) {
        val ws = currentWorkspace() ?: return
        viewModelScope.launch {
            _busy.value = true
            val res = repository.addOrMergeProductToStock(
                workspace = ws,
                existingStock = currentStock(),
                knownLocations = currentLocations(),
                location = location,
                partNumber = partNumber,
                description = description,
                wdr = wdr,
                expireDate = expireDate,
                quantity = quantity,
                operatorId = currentOperatorId.value
            )
            _busy.value = false
            res.onSuccess {
                _events.tryEmit(ToastEvent("Added $quantity to ${location.uppercase()}"))
                onSuccess()
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Failed to save stock", true))
            }
        }
    }

    fun updateLiveStock(
        stockId: String,
        location: String,
        partNumber: String,
        description: String,
        wdr: String,
        expireDate: String,
        quantity: Long,
        onSuccess: () -> Unit = {}
    ) {
        val ws = currentWorkspace() ?: return
        viewModelScope.launch {
            _busy.value = true
            val res = repository.updateLiveStockItem(
                workspace = ws,
                knownLocations = currentLocations(),
                stockId = stockId,
                location = location,
                partNumber = partNumber,
                description = description,
                wdr = wdr,
                expireDate = expireDate,
                quantity = quantity
            )
            _busy.value = false
            res.onSuccess {
                _events.tryEmit(ToastEvent("Live Stock updated"))
                onSuccess()
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Update failed", true))
            }
        }
    }

    fun deleteLiveStock(stockId: String) {
        val ws = currentWorkspace() ?: return
        viewModelScope.launch {
            _busy.value = true
            val res = repository.deleteLiveStockItem(ws, stockId)
            _busy.value = false
            res.onSuccess {
                _events.tryEmit(ToastEvent("Stock item removed"))
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Delete failed", true))
            }
        }
    }

    fun confirmInboundPutaway(
        batch: ArrivalBatch,
        editedWdr: String,
        editedExpireDate: String,
        putawayQty: Long,
        toLocation: String
    ) {
        val ws = currentWorkspace() ?: return
        viewModelScope.launch {
            _busy.value = true
            val res = repository.confirmInboundPutaway(
                workspace = ws,
                batchItem = batch,
                existingStock = currentStock(),
                knownLocations = currentLocations(),
                editedWdr = editedWdr,
                editedExpireDate = editedExpireDate,
                putawayQty = putawayQty,
                toLocation = toLocation,
                operatorId = currentOperatorId.value
            )
            _busy.value = false
            res.onSuccess {
                _events.tryEmit(ToastEvent("Inbound $putawayQty -> ${toLocation.uppercase()}"))
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Inbound failed", true))
            }
        }
    }

    fun confirmOutboundPick(stockItem: LiveStockItem, outQty: Long) {
        val ws = currentWorkspace() ?: return
        viewModelScope.launch {
            _busy.value = true
            val res = repository.confirmOutboundPick(
                workspace = ws,
                stockItem = stockItem,
                outQty = outQty,
                operatorId = currentOperatorId.value
            )
            _busy.value = false
            res.onSuccess {
                _events.tryEmit(ToastEvent("Outbound $outQty from ${stockItem.location}"))
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Outbound failed", true))
            }
        }
    }

    fun importLocations(codes: List<String>, onSuccess: () -> Unit = {}) {
        val ws = currentWorkspace() ?: return
        viewModelScope.launch {
            _busy.value = true
            val res = repository.importLocations(ws, currentLocations(), codes)
            _busy.value = false
            res.onSuccess { count ->
                _events.tryEmit(ToastEvent("Added $count locations"))
                onSuccess()
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Location upload failed", true))
            }
        }
    }

    fun importArrivals(rows: List<CsvArrivalRow>, onSuccess: () -> Unit = {}) {
        val ws = currentWorkspace() ?: return
        viewModelScope.launch {
            _busy.value = true
            val res = repository.importArrivals(ws, rows)
            _busy.value = false
            res.onSuccess { count ->
                _events.tryEmit(ToastEvent("Uploaded $count arrival lines"))
                onSuccess()
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Arrival upload failed", true))
            }
        }
    }

    fun clearArrivals() {
        val ws = currentWorkspace() ?: return
        val arrivals = (arrivalsState.value as? UiState.Success)?.data.orEmpty()
        viewModelScope.launch {
            _busy.value = true
            val res = repository.clearArrivals(ws, arrivals)
            _busy.value = false
            res.onSuccess {
                _events.tryEmit(ToastEvent("Arrival transit cleared"))
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Failed to clear arrivals", true))
            }
        }
    }

    fun importLiveStockCsv(rows: List<CsvLiveStockRow>, onSuccess: () -> Unit = {}) {
        val ws = currentWorkspace() ?: return
        viewModelScope.launch {
            _busy.value = true
            val res = repository.importLiveStockCsv(
                workspace = ws,
                existingStock = currentStock(),
                knownLocations = currentLocations(),
                rows = rows,
                operatorId = currentOperatorId.value
            )
            _busy.value = false
            res.onSuccess { count ->
                _events.tryEmit(ToastEvent("Imported $count stock rows"))
                onSuccess()
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Live Stock import failed", true))
            }
        }
    }

    fun editTransaction(
        tx: StockTransaction,
        newPartNumber: String,
        newWdr: String,
        newDescription: String,
        newExpireDate: String,
        newQuantity: Long,
        newLocation: String,
        onSuccess: () -> Unit = {}
    ) {
        val ws = currentWorkspace() ?: return
        viewModelScope.launch {
            _busy.value = true
            val res = repository.editTransactionWithStockAdjustment(
                workspace = ws,
                existingStock = currentStock(),
                knownLocations = currentLocations(),
                tx = tx,
                newPartNumber = newPartNumber,
                newWdr = newWdr,
                newDescription = newDescription,
                newExpireDate = newExpireDate,
                newQuantity = newQuantity,
                newLocation = newLocation
            )
            _busy.value = false
            res.onSuccess {
                _events.tryEmit(ToastEvent("Report updated"))
                onSuccess()
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Report update failed", true))
            }
        }
    }

    fun removeTransaction(tx: StockTransaction) {
        val ws = currentWorkspace() ?: return
        viewModelScope.launch {
            _busy.value = true
            val res = repository.removeTransactionWithStockReversal(ws, currentStock(), tx)
            _busy.value = false
            res.onSuccess {
                _events.tryEmit(ToastEvent("Transaction removed"))
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Failed to remove transaction", true))
            }
        }
    }

    fun addTeamMember(
        email: String,
        operatorId: String,
        fullName: String,
        role: MemberRole,
        onSuccess: () -> Unit = {}
    ) {
        val ws = currentWorkspace() ?: return
        viewModelScope.launch {
            _busy.value = true
            val res = repository.addTeamMemberByEmail(ws, email, operatorId, fullName, role)
            _busy.value = false
            res.onSuccess {
                _events.tryEmit(ToastEvent("Invited $fullName ($email)"))
                onSuccess()
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Failed to add user", true))
            }
        }
    }

    fun approveJoinRequest(req: JoinRequest) {
        val ws = currentWorkspace() ?: return
        viewModelScope.launch {
            _busy.value = true
            val res = repository.approveJoinRequest(ws, req)
            _busy.value = false
            res.onSuccess {
                _events.tryEmit(ToastEvent("Approved ${req.displayName}"))
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Approval failed", true))
            }
        }
    }

    fun rejectJoinRequest(req: JoinRequest) {
        val ws = currentWorkspace() ?: return
        viewModelScope.launch {
            _busy.value = true
            val res = repository.rejectJoinRequest(ws, req)
            _busy.value = false
            res.onSuccess {
                _events.tryEmit(ToastEvent("Rejected ${req.displayName}"))
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Reject failed", true))
            }
        }
    }

    fun removeMember(member: WorkspaceMember) {
        val ws = currentWorkspace() ?: return
        viewModelScope.launch {
            _busy.value = true
            val res = repository.removeMember(ws, member)
            _busy.value = false
            res.onSuccess {
                _events.tryEmit(ToastEvent("User removed"))
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Remove failed", true))
            }
        }
    }

    fun updateAdminPin(newPin: String, onSuccess: () -> Unit = {}) {
        val ws = currentWorkspace() ?: return
        viewModelScope.launch {
            _busy.value = true
            val res = repository.updateAdminPin(ws, newPin)
            _busy.value = false
            res.onSuccess {
                _events.tryEmit(ToastEvent("Admin PIN updated"))
                onSuccess()
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Update PIN failed", true))
            }
        }
    }

    fun verifyAdminPin(pin: String): Boolean {
        val ws = currentWorkspace() ?: return false
        return repository.hashPin(pin) == ws.adminPinHash
    }

    fun resetOperationalData() {
        val ws = currentWorkspace() ?: return
        val locs = (locationsState.value as? UiState.Success)?.data.orEmpty()
        val arrs = (arrivalsState.value as? UiState.Success)?.data.orEmpty()
        val stks = (liveStockState.value as? UiState.Success)?.data.orEmpty()
        val txs = (transactionsState.value as? UiState.Success)?.data.orEmpty()
        viewModelScope.launch {
            _busy.value = true
            val res = repository.resetOperationalData(ws, locs, arrs, stks, txs)
            _busy.value = false
            res.onSuccess {
                _events.tryEmit(ToastEvent("All operational data cleared"))
            }.onFailure {
                _events.tryEmit(ToastEvent(it.localizedMessage ?: "Reset failed", true))
            }
        }
    }

    private fun <T> Flow<T>.toUiStateFlow(fallbackError: String): StateFlow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w("BulkHandlingVM", fallbackError, rootError)
                emit(UiState.Error(rootError.localizedMessage ?: fallbackError))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = UiState.Loading
            )
}
