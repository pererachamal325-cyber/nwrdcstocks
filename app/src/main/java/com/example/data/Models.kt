package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class MemberRole {
    ADMIN,
    USER;

    companion object {
        fun safeParse(raw: String): MemberRole =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: USER
    }
}

enum class TxType {
    INBOUND,
    OUTBOUND;

    companion object {
        fun safeParse(raw: String): TxType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: INBOUND
    }
}

enum class JoinStatus {
    PENDING,
    APPROVED,
    REJECTED;

    companion object {
        fun safeParse(raw: String): JoinStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PENDING
    }
}

@Keep
@IgnoreExtraProperties
data class WorkspaceInvite(
    @DocumentId val id: String = "",
    val workspaceId: String = "",
    val workspaceName: String = "",
    val ownerUid: String = "",
    val active: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Workspace(
    @DocumentId val id: String = "",
    val name: String = "",
    val ownerUid: String = "",
    val adminId: String = "",
    val adminName: String = "",
    val adminPinHash: String = "",
    val memberUids: List<String> = emptyList(),
    val memberEmails: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WorkspaceMember(
    @DocumentId val id: String = "",
    val uid: String = "",
    val email: String = "",
    val operatorId: String = "",
    val fullName: String = "",
    val role: String = MemberRole.USER.name,
    val ownerUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedRole: MemberRole get() = MemberRole.safeParse(role)
}

@Keep
@IgnoreExtraProperties
data class JoinRequest(
    @DocumentId val id: String = "",
    val uid: String = "",
    val email: String = "",
    val displayName: String = "",
    val operatorId: String = "",
    val ownerUid: String = "",
    val status: String = JoinStatus.PENDING.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedStatus: JoinStatus get() = JoinStatus.safeParse(status)
}

@Keep
@IgnoreExtraProperties
data class WarehouseLocation(
    @DocumentId val id: String = "",
    val code: String = "",
    val ownerUid: String = "",
    val memberUids: List<String> = emptyList(),
    val memberEmails: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ArrivalBatch(
    @DocumentId val id: String = "",
    val partNumber: String = "",
    val description: String = "",
    val wdr: String = "",
    val expireDate: String = "",
    val quantity: Long = 0L,
    val ownerUid: String = "",
    val memberUids: List<String> = emptyList(),
    val memberEmails: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LiveStockItem(
    @DocumentId val id: String = "",
    val location: String = "",
    val partNumber: String = "",
    val description: String = "",
    val wdr: String = "",
    val expireDate: String = "",
    val quantity: Long = 0L,
    val ownerUid: String = "",
    val memberUids: List<String> = emptyList(),
    val memberEmails: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StockTransaction(
    @DocumentId val id: String = "",
    val partNumber: String = "",
    val description: String = "",
    val wdr: String = "",
    val expireDate: String = "",
    val quantity: Long = 0L,
    val location: String = "",
    val txType: String = TxType.INBOUND.name,
    val operatorId: String = "",
    val performedByUid: String = "",
    val ownerUid: String = "",
    val memberUids: List<String> = emptyList(),
    val memberEmails: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedTxType: TxType get() = TxType.safeParse(txType)
}

data class QuickPickCatalogItem(
    val partNumber: String,
    val description: String,
    val wdr: String,
    val expireDate: String
)

data class CsvArrivalRow(
    val partNumber: String,
    val description: String,
    val wdr: String,
    val expireDate: String,
    val quantity: Long
)

data class CsvLiveStockRow(
    val location: String,
    val partNumber: String,
    val description: String,
    val wdr: String,
    val expireDate: String,
    val quantity: Long
)
