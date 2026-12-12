package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import java.util.UUID

class BulkHandlingRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun requireVerifiedEmail(): String? {
        val user = auth.currentUser ?: return null
        val email = user.email?.trim()?.lowercase()
        return if (user.isEmailVerified && !email.isNullOrBlank()) email else null
    }

    private fun sanitizeId(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .trim('_')
            .take(80)
        return cleaned.ifBlank { UUID.randomUUID().toString() }
    }

    private fun newDocId(prefix: String): String =
        "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(16)}"

    fun hashPin(pin: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(pin.trim().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    // -------------------------------------------------------------------------
    // OBSERVATION STREAMS
    // -------------------------------------------------------------------------

    fun observeMyWorkspaces(uid: String, email: String?): Flow<List<Workspace>> = flow {
        val sessionUid = requireUserId()
        check(sessionUid == uid) { "Session user changed" }

        val byUidFlow = db.collection("workspaces")
            .whereArrayContains("memberUids", uid)
            .snapshots()
            .map { it.toObjects(Workspace::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            .wrapStreamError(uid, "workspaces")

        val normalizedEmail = email?.trim()?.lowercase()
        val verifiedEmail = requireVerifiedEmail()
        val byEmailFlow = if (!normalizedEmail.isNullOrBlank() && verifiedEmail == normalizedEmail) {
            db.collection("workspaces")
                .whereArrayContains("memberEmails", normalizedEmail)
                .snapshots()
                .map { it.toObjects(Workspace::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .wrapStreamError(uid, "workspaces")
        } else {
            flowOf(emptyList())
        }

        emitAll(
            combine(byUidFlow, byEmailFlow) { listA, listB ->
                (listA + listB)
                    .distinctBy { it.id }
                    .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
            }
        )
    }

    fun observeWorkspace(workspaceId: String): Flow<Workspace?> = flow {
        val uid = requireUserId()
        val path = "workspaces/$workspaceId"
        emitAll(
            db.collection("workspaces").document(workspaceId)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) snap.toObject(Workspace::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    else null
                }
                .wrapStreamError(uid, path)
        )
    }

    private fun <T> Flow<List<T>>.wrapStreamError(uid: String, path: String): Flow<List<T>> =
        catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val exceptionToLog = firestoreError ?: (error as? Exception)
            if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                handleFirestoreError(exceptionToLog, OperationType.LIST, path)
            }
            throw error
        }

    @JvmName("wrapDocStreamError")
    private fun <T> Flow<T>.wrapStreamError(uid: String, path: String): Flow<T> =
        catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val exceptionToLog = firestoreError ?: (error as? Exception)
            if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                handleFirestoreError(exceptionToLog, OperationType.GET, path)
            }
            throw error
        }

    private fun memberScopedQuery(
        workspace: Workspace,
        collectionName: String
    ) = db.collection("workspaces").document(workspace.id).collection(collectionName).let { col ->
        val uid = requireUserId()
        val verifiedEmail = requireVerifiedEmail()
        if (workspace.ownerUid == uid || workspace.memberUids.contains(uid)) {
            col.whereArrayContains("memberUids", uid)
        } else if (verifiedEmail != null && workspace.memberEmails.contains(verifiedEmail)) {
            col.whereArrayContains("memberEmails", verifiedEmail)
        } else {
            col.whereArrayContains("memberUids", uid)
        }
    }

    fun observeLocations(workspace: Workspace): Flow<List<WarehouseLocation>> = flow {
        val uid = requireUserId()
        val path = "workspaces/${workspace.id}/locations"
        emitAll(
            memberScopedQuery(workspace, "locations")
                .snapshots()
                .map { snap ->
                    snap.toObjects(WarehouseLocation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.code }
                }
                .wrapStreamError(uid, path)
        )
    }

    fun observeArrivals(workspace: Workspace): Flow<List<ArrivalBatch>> = flow {
        val uid = requireUserId()
        val path = "workspaces/${workspace.id}/arrivals"
        emitAll(
            memberScopedQuery(workspace, "arrivals")
                .snapshots()
                .map { snap ->
                    snap.toObjects(ArrivalBatch::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.quantity > 0L }
                        .sortedWith(compareBy<ArrivalBatch> { it.partNumber }.thenBy { it.expireDate })
                }
                .wrapStreamError(uid, path)
        )
    }

    fun observeLiveStock(workspace: Workspace): Flow<List<LiveStockItem>> = flow {
        val uid = requireUserId()
        val path = "workspaces/${workspace.id}/live_stock"
        emitAll(
            memberScopedQuery(workspace, "live_stock")
                .snapshots()
                .map { snap ->
                    snap.toObjects(LiveStockItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.quantity > 0L }
                        // Strictly FEFO: earliest expireDate first
                        .sortedWith(compareBy<LiveStockItem> { it.expireDate }.thenBy { it.location })
                }
                .wrapStreamError(uid, path)
        )
    }

    fun observeTransactions(workspace: Workspace): Flow<List<StockTransaction>> = flow {
        val uid = requireUserId()
        val path = "workspaces/${workspace.id}/transactions"
        emitAll(
            memberScopedQuery(workspace, "transactions")
                .snapshots()
                .map { snap ->
                    snap.toObjects(StockTransaction::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .wrapStreamError(uid, path)
        )
    }

    fun observeMembers(workspace: Workspace): Flow<List<WorkspaceMember>> = flow {
        val uid = requireUserId()
        val path = "workspaces/${workspace.id}/members"
        val col = db.collection("workspaces").document(workspace.id).collection("members")
        val verifiedEmail = requireVerifiedEmail()
        val query = when {
            workspace.ownerUid == uid -> col.whereEqualTo("ownerUid", uid)
            verifiedEmail != null -> col.whereEqualTo("email", verifiedEmail)
            else -> col.whereEqualTo("uid", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(WorkspaceMember::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.fullName }
                }
                .wrapStreamError(uid, path)
        )
    }

    fun observeJoinRequests(workspace: Workspace): Flow<List<JoinRequest>> = flow {
        val uid = requireUserId()
        val path = "workspaces/${workspace.id}/join_requests"
        val col = db.collection("workspaces").document(workspace.id).collection("join_requests")
        val query = if (workspace.ownerUid == uid) {
            col.whereEqualTo("ownerUid", uid)
        } else {
            col.whereEqualTo("uid", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(JoinRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.parsedStatus == JoinStatus.PENDING }
                }
                .wrapStreamError(uid, path)
        )
    }

    // -------------------------------------------------------------------------
    // WORKSPACE CREATION, INVITES & TEAM SYNC
    // -------------------------------------------------------------------------

    suspend fun createWorkspace(
        name: String,
        adminId: String,
        adminName: String,
        adminPin: String
    ): Result<Workspace> {
        val trimmedName = name.trim().take(80)
        val trimmedAdminId = adminId.trim().uppercase().take(40)
        val trimmedAdminName = adminName.trim().take(60)
        val trimmedPin = adminPin.trim()
        if (trimmedName.isBlank() || trimmedAdminId.isBlank() || trimmedAdminName.isBlank() || trimmedPin.length < 4) {
            return Result.failure(IllegalArgumentException("Enter warehouse name, Admin ID, Admin Name, and 4+ char PIN."))
        }

        val code = generateWorkspaceCode()
        val wsPath = "workspaces/$code"
        return try {
            val uid = requireUserId()
            val email = auth.currentUser?.email?.trim()?.lowercase().orEmpty()
            val memberEmails = if (email.isNotBlank()) listOf(email) else emptyList()
            val pinHash = hashPin(trimmedPin)

            val wsPayload = mapOf(
                "name" to trimmedName,
                "ownerUid" to uid,
                "adminId" to trimmedAdminId,
                "adminName" to trimmedAdminName,
                "adminPinHash" to pinHash,
                "memberUids" to listOf(uid),
                "memberEmails" to memberEmails,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val invitePayload = mapOf(
                "workspaceId" to code,
                "workspaceName" to trimmedName,
                "ownerUid" to uid,
                "active" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val ownerMemberPayload = mapOf(
                "uid" to uid,
                "email" to (email.ifBlank { "$uid@local" }),
                "operatorId" to trimmedAdminId,
                "fullName" to trimmedAdminName,
                "role" to MemberRole.ADMIN.name,
                "ownerUid" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            val wsRef = db.collection("workspaces").document(code)
            val inviteRef = db.collection("workspace_invites").document(code)
            val memberRef = wsRef.collection("members").document(uid)

            db.runBatch { batch ->
                batch.set(wsRef, wsPayload)
                batch.set(inviteRef, invitePayload)
                batch.set(memberRef, ownerMemberPayload)
            }.await()

            val snap = wsRef.get().await()
            val created = snap.toObject(Workspace::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: Workspace(
                    id = code,
                    name = trimmedName,
                    ownerUid = uid,
                    adminId = trimmedAdminId,
                    adminName = trimmedAdminName,
                    adminPinHash = pinHash,
                    memberUids = listOf(uid),
                    memberEmails = memberEmails
                )
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, wsPath)
            Result.failure(e)
        }
    }

    private fun generateWorkspaceCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return "WH" + (1..4).map { chars.random() }.joinToString("")
    }

    suspend fun joinByInviteCode(rawCode: String, operatorId: String): Result<String> {
        val code = rawCode.trim().uppercase().replace(Regex("[^A-Z0-9_\\-]"), "")
        val trimmedOpId = operatorId.trim().uppercase().take(40)
        if (code.length < 4) {
            return Result.failure(IllegalArgumentException("Enter a valid workspace code."))
        }
        if (trimmedOpId.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter your User ID."))
        }

        val invitePath = "workspace_invites/$code"
        return try {
            val uid = requireUserId()
            val user = auth.currentUser ?: error("Not signed in")
            val email = requireVerifiedEmail()
                ?: return Result.failure(IllegalStateException("Verified Google email is required to join a workspace."))

            val inviteSnap = db.collection("workspace_invites").document(code).get().await()
            if (!inviteSnap.exists()) {
                return Result.failure(IllegalArgumentException("Workspace code \"$code\" not found."))
            }
            val invite = inviteSnap.toObject(WorkspaceInvite::class.java)
                ?: return Result.failure(IllegalArgumentException("Invalid workspace invite."))
            if (!invite.active) {
                return Result.failure(IllegalStateException("This workspace invite is inactive."))
            }

            // First check if user already has access via pre-added email or uid
            val wsRef = db.collection("workspaces").document(invite.workspaceId)
            val existingWs = try {
                wsRef.get().await().toObject(Workspace::class.java)
            } catch (_: Exception) {
                null
            }
            if (existingWs != null &&
                (existingWs.ownerUid == uid || existingWs.memberUids.contains(uid) || existingWs.memberEmails.contains(email))
            ) {
                // Claim own member uid if pre-added by email
                claimPreAddedMemberUid(existingWs.id, uid, email)
                return Result.success("JOINED:${existingWs.id}")
            }

            val reqRef = wsRef.collection("join_requests").document(uid)
            val reqPayload = mapOf(
                "uid" to uid,
                "email" to email,
                "displayName" to (user.displayName?.take(80)?.ifBlank { trimmedOpId } ?: trimmedOpId),
                "operatorId" to trimmedOpId,
                "ownerUid" to invite.ownerUid,
                "status" to JoinStatus.PENDING.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            reqRef.set(reqPayload).await()
            Result.success("PENDING:${invite.workspaceName}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, invitePath)
            Result.failure(e)
        }
    }

    suspend fun claimPreAddedMemberUid(workspaceId: String, uid: String, email: String) {
        val cleanEmail = email.trim().lowercase()
        if (cleanEmail.isBlank()) return
        try {
            val snaps = db.collection("workspaces").document(workspaceId)
                .collection("members")
                .whereEqualTo("email", cleanEmail)
                .get()
                .await()
            for (doc in snaps.documents) {
                val existingUid = doc.getString("uid").orEmpty()
                if (existingUid.isBlank()) {
                    doc.reference.update(
                        mapOf("uid" to uid, "updatedAt" to FieldValue.serverTimestamp())
                    ).await()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Non-fatal if already claimed or not needed
        }
    }

    suspend fun addTeamMemberByEmail(
        workspace: Workspace,
        email: String,
        operatorId: String,
        fullName: String,
        role: MemberRole
    ): Result<Unit> {
        val cleanEmail = email.trim().lowercase()
        val cleanOpId = operatorId.trim().uppercase().take(40)
        val cleanName = fullName.trim().take(60)
        if (!cleanEmail.contains("@") || cleanOpId.isBlank() || cleanName.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter valid Google Email, User ID, and Full Name."))
        }
        if (workspace.memberEmails.size >= 30) {
            return Result.failure(IllegalStateException("Workspace member limit (30) reached."))
        }

        val path = "workspaces/${workspace.id}/members"
        return try {
            requireUserId()
            val memberDocId = newDocId("mem")
            val memberRef = db.collection("workspaces").document(workspace.id)
                .collection("members").document(memberDocId)
            val payload = mapOf(
                "uid" to "",
                "email" to cleanEmail,
                "operatorId" to cleanOpId,
                "fullName" to cleanName,
                "role" to role.name,
                "ownerUid" to workspace.ownerUid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            memberRef.set(payload).await()

            val updatedEmails = (workspace.memberEmails + cleanEmail).distinct().take(30)
            syncWorkspaceMembershipLists(workspace, workspace.memberUids, updatedEmails)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun approveJoinRequest(workspace: Workspace, req: JoinRequest): Result<Unit> {
        val path = "workspaces/${workspace.id}/join_requests/${req.id}"
        return try {
            requireUserId()
            val wsRef = db.collection("workspaces").document(workspace.id)
            val memberRef = wsRef.collection("members").document(req.uid)
            val reqRef = wsRef.collection("join_requests").document(req.uid)

            val memberPayload = mapOf(
                "uid" to req.uid,
                "email" to req.email,
                "operatorId" to req.operatorId,
                "fullName" to req.displayName,
                "role" to MemberRole.USER.name,
                "ownerUid" to workspace.ownerUid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            db.runBatch { batch ->
                batch.set(memberRef, memberPayload)
                batch.update(
                    reqRef,
                    mapOf("status" to JoinStatus.APPROVED.name, "updatedAt" to FieldValue.serverTimestamp())
                )
            }.await()

            val updatedUids = (workspace.memberUids + req.uid).distinct().take(30)
            val updatedEmails = (workspace.memberEmails + req.email).distinct().take(30)
            syncWorkspaceMembershipLists(workspace, updatedUids, updatedEmails)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun rejectJoinRequest(workspace: Workspace, req: JoinRequest): Result<Unit> {
        val path = "workspaces/${workspace.id}/join_requests/${req.id}"
        return try {
            requireUserId()
            db.collection("workspaces").document(workspace.id)
                .collection("join_requests").document(req.uid)
                .update(mapOf("status" to JoinStatus.REJECTED.name, "updatedAt" to FieldValue.serverTimestamp()))
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun removeMember(workspace: Workspace, member: WorkspaceMember): Result<Unit> {
        if (member.uid == workspace.ownerUid) {
            return Result.failure(IllegalArgumentException("Cannot remove workspace owner."))
        }
        val path = "workspaces/${workspace.id}/members/${member.id}"
        return try {
            requireUserId()
            db.collection("workspaces").document(workspace.id)
                .collection("members").document(member.id)
                .delete()
                .await()

            val updatedUids = workspace.memberUids.filter { it != member.uid }
            val updatedEmails = workspace.memberEmails.filter { !it.equals(member.email, ignoreCase = true) }
            syncWorkspaceMembershipLists(workspace, updatedUids, updatedEmails)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private suspend fun syncWorkspaceMembershipLists(
        workspace: Workspace,
        newUids: List<String>,
        newEmails: List<String>
    ) {
        val wsRef = db.collection("workspaces").document(workspace.id)
        val uid = requireUserId()
        val updateMap = mapOf(
            "memberUids" to newUids,
            "memberEmails" to newEmails,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        wsRef.update(updateMap).await()

        val docRefs = mutableListOf<DocumentReference>()
        listOf("locations", "arrivals", "live_stock", "transactions").forEach { colName ->
            val snap = wsRef.collection(colName)
                .whereArrayContains("memberUids", uid)
                .get()
                .await()
            snap.documents.forEach { docRefs.add(it.reference) }
        }
        commitBatchedUpdates(docRefs, updateMap)
    }

    private suspend fun commitBatchedUpdates(
        refs: List<DocumentReference>,
        data: Map<String, Any>
    ) {
        refs.chunked(400).forEach { chunk ->
            db.runBatch { batch ->
                chunk.forEach { ref -> batch.update(ref, data) }
            }.await()
        }
    }

    private suspend fun commitBatchedDeletes(refs: List<DocumentReference>) {
        refs.chunked(400).forEach { chunk ->
            db.runBatch { batch ->
                chunk.forEach { ref -> batch.delete(ref) }
            }.await()
        }
    }

    suspend fun updateAdminPin(workspace: Workspace, newPin: String): Result<Unit> {
        val cleanPin = newPin.trim()
        if (cleanPin.length < 4) {
            return Result.failure(IllegalArgumentException("Admin PIN must be at least 4 characters."))
        }
        val path = "workspaces/${workspace.id}"
        return try {
            requireUserId()
            db.collection("workspaces").document(workspace.id)
                .update(
                    mapOf(
                        "adminPinHash" to hashPin(cleanPin),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // LOCATIONS & ARRIVALS (ADMIN UPLOADS)
    // -------------------------------------------------------------------------

    suspend fun importLocations(
        workspace: Workspace,
        existingCodes: Set<String>,
        codes: List<String>
    ): Result<Int> {
        val uniqueNew = codes.map { it.trim().uppercase().take(40) }
            .filter { it.isNotBlank() && !existingCodes.contains(it) }
            .distinct()
        if (uniqueNew.isEmpty()) {
            return Result.failure(IllegalArgumentException("No new locations found to import."))
        }
        val path = "workspaces/${workspace.id}/locations"
        return try {
            requireUserId()
            val col = db.collection("workspaces").document(workspace.id).collection("locations")
            uniqueNew.chunked(400).forEach { chunk ->
                db.runBatch { batch ->
                    chunk.forEach { code ->
                        val docRef = col.document("loc_${sanitizeId(code)}")
                        batch.set(
                            docRef,
                            mapOf(
                                "code" to code,
                                "ownerUid" to workspace.ownerUid,
                                "memberUids" to workspace.memberUids,
                                "memberEmails" to workspace.memberEmails,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }.await()
            }
            Result.success(uniqueNew.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun importArrivals(workspace: Workspace, rows: List<CsvArrivalRow>): Result<Int> {
        if (rows.isEmpty()) {
            return Result.failure(IllegalArgumentException("No valid arrival rows found."))
        }
        val path = "workspaces/${workspace.id}/arrivals"
        return try {
            requireUserId()
            val col = db.collection("workspaces").document(workspace.id).collection("arrivals")
            rows.chunked(400).forEach { chunk ->
                db.runBatch { batch ->
                    chunk.forEach { row ->
                        val docRef = col.document(newDocId("arr"))
                        batch.set(
                            docRef,
                            mapOf(
                                "partNumber" to row.partNumber.trim().uppercase().take(60),
                                "description" to row.description.trim().take(200),
                                "wdr" to row.wdr.trim().uppercase().take(60),
                                "expireDate" to row.expireDate.trim(),
                                "quantity" to row.quantity,
                                "ownerUid" to workspace.ownerUid,
                                "memberUids" to workspace.memberUids,
                                "memberEmails" to workspace.memberEmails,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }.await()
            }
            Result.success(rows.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun clearArrivals(workspace: Workspace, currentArrivals: List<ArrivalBatch>): Result<Unit> {
        val path = "workspaces/${workspace.id}/arrivals"
        return try {
            requireUserId()
            val col = db.collection("workspaces").document(workspace.id).collection("arrivals")
            val refs = currentArrivals.map { col.document(it.id) }
            commitBatchedDeletes(refs)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // LIVE STOCK, INBOUND PUTAWAY, OUTBOUND PICKING
    // -------------------------------------------------------------------------

    private suspend fun ensureLocationExistsIfMissing(
        workspace: Workspace,
        knownLocations: Set<String>,
        locationCode: String
    ) {
        val upperLoc = locationCode.trim().uppercase().take(40)
        if (upperLoc.isBlank() || knownLocations.contains(upperLoc)) return
        val docRef = db.collection("workspaces").document(workspace.id)
            .collection("locations").document("loc_${sanitizeId(upperLoc)}")
        if (docRef.get().await().exists()) return
        docRef.set(
            mapOf(
                "code" to upperLoc,
                "ownerUid" to workspace.ownerUid,
                "memberUids" to workspace.memberUids,
                "memberEmails" to workspace.memberEmails,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun addOrMergeProductToStock(
        workspace: Workspace,
        existingStock: List<LiveStockItem>,
        knownLocations: Set<String>,
        location: String,
        partNumber: String,
        description: String,
        wdr: String,
        expireDate: String,
        quantity: Long,
        operatorId: String
    ): Result<Unit> {
        val cleanLoc = location.trim().uppercase().take(40)
        val cleanPart = partNumber.trim().uppercase().take(60)
        val cleanDesc = description.trim().take(200)
        val cleanWdr = wdr.trim().uppercase().take(60)
        val cleanExp = expireDate.trim()
        if (cleanLoc.isBlank() || cleanPart.isBlank() || cleanDesc.isBlank() ||
            cleanWdr.isBlank() || !isValidDateFormat(cleanExp) || quantity <= 0L
        ) {
            return Result.failure(IllegalArgumentException("All fields are required with valid YYYY-MM-DD date and Qty > 0."))
        }

        val path = "workspaces/${workspace.id}/live_stock"
        return try {
            val uid = requireUserId()
            ensureLocationExistsIfMissing(workspace, knownLocations, cleanLoc)

            val wsRef = db.collection("workspaces").document(workspace.id)
            val match = existingStock.firstOrNull {
                it.partNumber.equals(cleanPart, ignoreCase = true) &&
                    it.wdr.equals(cleanWdr, ignoreCase = true) &&
                    it.expireDate == cleanExp &&
                    it.location.equals(cleanLoc, ignoreCase = true)
            }

            val txRef = wsRef.collection("transactions").document(newDocId("tx"))
            val txPayload = mapOf(
                "partNumber" to cleanPart,
                "description" to cleanDesc,
                "wdr" to cleanWdr,
                "expireDate" to cleanExp,
                "quantity" to quantity,
                "location" to cleanLoc,
                "txType" to TxType.INBOUND.name,
                "operatorId" to operatorId.ifBlank { "OP" }.take(40),
                "performedByUid" to uid,
                "ownerUid" to workspace.ownerUid,
                "memberUids" to workspace.memberUids,
                "memberEmails" to workspace.memberEmails,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            db.runBatch { batch ->
                if (match != null) {
                    val stkRef = wsRef.collection("live_stock").document(match.id)
                    batch.update(
                        stkRef,
                        mapOf(
                            "quantity" to (match.quantity + quantity),
                            "description" to cleanDesc,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    val stkRef = wsRef.collection("live_stock").document(newDocId("stk"))
                    batch.set(
                        stkRef,
                        mapOf(
                            "location" to cleanLoc,
                            "partNumber" to cleanPart,
                            "description" to cleanDesc,
                            "wdr" to cleanWdr,
                            "expireDate" to cleanExp,
                            "quantity" to quantity,
                            "ownerUid" to workspace.ownerUid,
                            "memberUids" to workspace.memberUids,
                            "memberEmails" to workspace.memberEmails,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                batch.set(txRef, txPayload)
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun confirmInboundPutaway(
        workspace: Workspace,
        batchItem: ArrivalBatch,
        existingStock: List<LiveStockItem>,
        knownLocations: Set<String>,
        editedWdr: String,
        editedExpireDate: String,
        putawayQty: Long,
        toLocation: String,
        operatorId: String
    ): Result<Unit> {
        val cleanWdr = editedWdr.trim().uppercase().take(60)
        val cleanExp = editedExpireDate.trim()
        val cleanLoc = toLocation.trim().uppercase().take(40)
        if (cleanWdr.isBlank() || !isValidDateFormat(cleanExp) || putawayQty <= 0L ||
            putawayQty > batchItem.quantity || cleanLoc.isBlank()
        ) {
            return Result.failure(IllegalArgumentException("Enter valid WDR, YYYY-MM-DD expire date, Qty (1..${batchItem.quantity}), and Location."))
        }

        val path = "workspaces/${workspace.id}/arrivals/${batchItem.id}"
        return try {
            val uid = requireUserId()
            ensureLocationExistsIfMissing(workspace, knownLocations, cleanLoc)

            val wsRef = db.collection("workspaces").document(workspace.id)
            val arrRef = wsRef.collection("arrivals").document(batchItem.id)
            val remainingQty = batchItem.quantity - putawayQty

            val matchingStock = existingStock.firstOrNull {
                it.partNumber.equals(batchItem.partNumber, ignoreCase = true) &&
                    it.wdr.equals(cleanWdr, ignoreCase = true) &&
                    it.expireDate == cleanExp &&
                    it.location.equals(cleanLoc, ignoreCase = true)
            }

            val txRef = wsRef.collection("transactions").document(newDocId("tx"))
            val txPayload = mapOf(
                "partNumber" to batchItem.partNumber,
                "description" to batchItem.description,
                "wdr" to cleanWdr,
                "expireDate" to cleanExp,
                "quantity" to putawayQty,
                "location" to cleanLoc,
                "txType" to TxType.INBOUND.name,
                "operatorId" to operatorId.ifBlank { "OP" }.take(40),
                "performedByUid" to uid,
                "ownerUid" to workspace.ownerUid,
                "memberUids" to workspace.memberUids,
                "memberEmails" to workspace.memberEmails,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            db.runBatch { batch ->
                if (remainingQty <= 0L) {
                    batch.delete(arrRef)
                } else {
                    batch.update(
                        arrRef,
                        mapOf(
                            "quantity" to remainingQty,
                            "wdr" to cleanWdr,
                            "expireDate" to cleanExp,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }

                if (matchingStock != null) {
                    val stkRef = wsRef.collection("live_stock").document(matchingStock.id)
                    batch.update(
                        stkRef,
                        mapOf(
                            "quantity" to (matchingStock.quantity + putawayQty),
                            "description" to batchItem.description,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    val stkRef = wsRef.collection("live_stock").document(newDocId("stk"))
                    batch.set(
                        stkRef,
                        mapOf(
                            "location" to cleanLoc,
                            "partNumber" to batchItem.partNumber,
                            "description" to batchItem.description,
                            "wdr" to cleanWdr,
                            "expireDate" to cleanExp,
                            "quantity" to putawayQty,
                            "ownerUid" to workspace.ownerUid,
                            "memberUids" to workspace.memberUids,
                            "memberEmails" to workspace.memberEmails,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                batch.set(txRef, txPayload)
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun confirmOutboundPick(
        workspace: Workspace,
        stockItem: LiveStockItem,
        outQty: Long,
        operatorId: String
    ): Result<Unit> {
        if (outQty <= 0L || outQty > stockItem.quantity) {
            return Result.failure(IllegalArgumentException("Enter valid outgoing quantity (1..${stockItem.quantity})."))
        }
        val path = "workspaces/${workspace.id}/live_stock/${stockItem.id}"
        return try {
            val uid = requireUserId()
            val wsRef = db.collection("workspaces").document(workspace.id)
            val stkRef = wsRef.collection("live_stock").document(stockItem.id)
            val remaining = stockItem.quantity - outQty

            val txRef = wsRef.collection("transactions").document(newDocId("tx"))
            val txPayload = mapOf(
                "partNumber" to stockItem.partNumber,
                "description" to stockItem.description,
                "wdr" to stockItem.wdr,
                "expireDate" to stockItem.expireDate,
                "quantity" to outQty,
                "location" to stockItem.location,
                "txType" to TxType.OUTBOUND.name,
                "operatorId" to operatorId.ifBlank { "OP" }.take(40),
                "performedByUid" to uid,
                "ownerUid" to workspace.ownerUid,
                "memberUids" to workspace.memberUids,
                "memberEmails" to workspace.memberEmails,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            db.runBatch { batch ->
                if (remaining <= 0L) {
                    batch.delete(stkRef)
                } else {
                    batch.update(
                        stkRef,
                        mapOf(
                            "quantity" to remaining,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                batch.set(txRef, txPayload)
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // ADMIN LIVE STOCK CSV & EDIT / DELETE
    // -------------------------------------------------------------------------

    suspend fun importLiveStockCsv(
        workspace: Workspace,
        existingStock: List<LiveStockItem>,
        knownLocations: Set<String>,
        rows: List<CsvLiveStockRow>,
        operatorId: String
    ): Result<Int> {
        if (rows.isEmpty()) {
            return Result.failure(IllegalArgumentException("No valid Live Stock CSV rows found."))
        }
        val path = "workspaces/${workspace.id}/live_stock"
        return try {
            val uid = requireUserId()
            val wsRef = db.collection("workspaces").document(workspace.id)

            val newLocations = rows.map { it.location.trim().uppercase().take(40) }
                .filter { it.isNotBlank() && !knownLocations.contains(it) }
                .distinct()
            newLocations.chunked(400).forEach { chunk ->
                db.runBatch { batch ->
                    chunk.forEach { loc ->
                        val locRef = wsRef.collection("locations").document("loc_${sanitizeId(loc)}")
                        batch.set(
                            locRef,
                            mapOf(
                                "code" to loc,
                                "ownerUid" to workspace.ownerUid,
                                "memberUids" to workspace.memberUids,
                                "memberEmails" to workspace.memberEmails,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }.await()
            }

            // Track local running balances so duplicate CSV rows merge cleanly
            val runningStock = existingStock.toMutableList()
            rows.chunked(200).forEach { chunk ->
                db.runBatch { batch ->
                    chunk.forEach { row ->
                        val cleanLoc = row.location.trim().uppercase().take(40)
                        val cleanPart = row.partNumber.trim().uppercase().take(60)
                        val cleanDesc = row.description.trim().take(200)
                        val cleanWdr = row.wdr.trim().uppercase().take(60)
                        val cleanExp = row.expireDate.trim()

                        val matchIdx = runningStock.indexOfFirst {
                            it.partNumber.equals(cleanPart, ignoreCase = true) &&
                                it.wdr.equals(cleanWdr, ignoreCase = true) &&
                                it.expireDate == cleanExp &&
                                it.location.equals(cleanLoc, ignoreCase = true)
                        }
                        if (matchIdx != -1) {
                            val match = runningStock[matchIdx]
                            val newQty = match.quantity + row.quantity
                            runningStock[matchIdx] = match.copy(quantity = newQty, description = cleanDesc)
                            batch.update(
                                wsRef.collection("live_stock").document(match.id),
                                mapOf(
                                    "quantity" to newQty,
                                    "description" to cleanDesc,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        } else {
                            val newId = newDocId("stk")
                            runningStock.add(
                                LiveStockItem(
                                    id = newId,
                                    location = cleanLoc,
                                    partNumber = cleanPart,
                                    description = cleanDesc,
                                    wdr = cleanWdr,
                                    expireDate = cleanExp,
                                    quantity = row.quantity,
                                    ownerUid = workspace.ownerUid,
                                    memberUids = workspace.memberUids,
                                    memberEmails = workspace.memberEmails
                                )
                            )
                            batch.set(
                                wsRef.collection("live_stock").document(newId),
                                mapOf(
                                    "location" to cleanLoc,
                                    "partNumber" to cleanPart,
                                    "description" to cleanDesc,
                                    "wdr" to cleanWdr,
                                    "expireDate" to cleanExp,
                                    "quantity" to row.quantity,
                                    "ownerUid" to workspace.ownerUid,
                                    "memberUids" to workspace.memberUids,
                                    "memberEmails" to workspace.memberEmails,
                                    "createdAt" to FieldValue.serverTimestamp(),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }

                        val txRef = wsRef.collection("transactions").document(newDocId("tx"))
                        batch.set(
                            txRef,
                            mapOf(
                                "partNumber" to cleanPart,
                                "description" to cleanDesc,
                                "wdr" to cleanWdr,
                                "expireDate" to cleanExp,
                                "quantity" to row.quantity,
                                "location" to cleanLoc,
                                "txType" to TxType.INBOUND.name,
                                "operatorId" to operatorId.ifBlank { "ADMIN" }.take(40),
                                "performedByUid" to uid,
                                "ownerUid" to workspace.ownerUid,
                                "memberUids" to workspace.memberUids,
                                "memberEmails" to workspace.memberEmails,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }.await()
            }
            Result.success(rows.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateLiveStockItem(
        workspace: Workspace,
        knownLocations: Set<String>,
        stockId: String,
        location: String,
        partNumber: String,
        description: String,
        wdr: String,
        expireDate: String,
        quantity: Long
    ): Result<Unit> {
        val cleanLoc = location.trim().uppercase().take(40)
        val cleanPart = partNumber.trim().uppercase().take(60)
        val cleanDesc = description.trim().take(200)
        val cleanWdr = wdr.trim().uppercase().take(60)
        val cleanExp = expireDate.trim()
        if (cleanLoc.isBlank() || cleanPart.isBlank() || cleanDesc.isBlank() ||
            cleanWdr.isBlank() || !isValidDateFormat(cleanExp) || quantity <= 0L
        ) {
            return Result.failure(IllegalArgumentException("Enter valid stock details with Qty > 0."))
        }
        val path = "workspaces/${workspace.id}/live_stock/$stockId"
        return try {
            requireUserId()
            ensureLocationExistsIfMissing(workspace, knownLocations, cleanLoc)
            db.collection("workspaces").document(workspace.id)
                .collection("live_stock").document(stockId)
                .update(
                    mapOf(
                        "location" to cleanLoc,
                        "partNumber" to cleanPart,
                        "description" to cleanDesc,
                        "wdr" to cleanWdr,
                        "expireDate" to cleanExp,
                        "quantity" to quantity,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteLiveStockItem(workspace: Workspace, stockId: String): Result<Unit> {
        val path = "workspaces/${workspace.id}/live_stock/$stockId"
        return try {
            requireUserId()
            db.collection("workspaces").document(workspace.id)
                .collection("live_stock").document(stockId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // ADMIN REPORTS EDIT / REMOVE WITH LIVE STOCK ADJUSTMENT
    // -------------------------------------------------------------------------

    suspend fun editTransactionWithStockAdjustment(
        workspace: Workspace,
        existingStock: List<LiveStockItem>,
        knownLocations: Set<String>,
        tx: StockTransaction,
        newPartNumber: String,
        newWdr: String,
        newDescription: String,
        newExpireDate: String,
        newQuantity: Long,
        newLocation: String
    ): Result<Unit> {
        val cleanPart = newPartNumber.trim().uppercase().take(60)
        val cleanWdr = newWdr.trim().uppercase().take(60)
        val cleanDesc = newDescription.trim().take(200)
        val cleanExp = newExpireDate.trim()
        val cleanLoc = newLocation.trim().uppercase().take(40)
        if (cleanPart.isBlank() || cleanWdr.isBlank() || cleanDesc.isBlank() ||
            !isValidDateFormat(cleanExp) || newQuantity <= 0L || cleanLoc.isBlank()
        ) {
            return Result.failure(IllegalArgumentException("Enter valid record details with Qty > 0."))
        }

        val path = "workspaces/${workspace.id}/transactions/${tx.id}"
        return try {
            requireUserId()
            ensureLocationExistsIfMissing(workspace, knownLocations, cleanLoc)
            applyStockAdjustmentForTransaction(
                workspace = workspace,
                existingStock = existingStock,
                tx = tx,
                newPart = cleanPart,
                newDesc = cleanDesc,
                newWdr = cleanWdr,
                newExpire = cleanExp,
                newLoc = cleanLoc,
                newQty = newQuantity,
                isRemoval = false
            )
            db.collection("workspaces").document(workspace.id)
                .collection("transactions").document(tx.id)
                .update(
                    mapOf(
                        "partNumber" to cleanPart,
                        "wdr" to cleanWdr,
                        "description" to cleanDesc,
                        "expireDate" to cleanExp,
                        "quantity" to newQuantity,
                        "location" to cleanLoc,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun removeTransactionWithStockReversal(
        workspace: Workspace,
        existingStock: List<LiveStockItem>,
        tx: StockTransaction
    ): Result<Unit> {
        val path = "workspaces/${workspace.id}/transactions/${tx.id}"
        return try {
            requireUserId()
            applyStockAdjustmentForTransaction(
                workspace = workspace,
                existingStock = existingStock,
                tx = tx,
                newPart = tx.partNumber,
                newDesc = tx.description,
                newWdr = tx.wdr,
                newExpire = tx.expireDate,
                newLoc = tx.location,
                newQty = tx.quantity,
                isRemoval = true
            )
            db.collection("workspaces").document(workspace.id)
                .collection("transactions").document(tx.id)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private suspend fun applyStockAdjustmentForTransaction(
        workspace: Workspace,
        existingStock: List<LiveStockItem>,
        tx: StockTransaction,
        newPart: String,
        newDesc: String,
        newWdr: String,
        newExpire: String,
        newLoc: String,
        newQty: Long,
        isRemoval: Boolean
    ) {
        val wsRef = db.collection("workspaces").document(workspace.id)
        val stockCol = wsRef.collection("live_stock")

        val oldQty = tx.quantity
        val oldSign = if (tx.parsedTxType == TxType.INBOUND) 1L else -1L
        val newSign = if (isRemoval) 0L else if (tx.parsedTxType == TxType.INBOUND) 1L else -1L
        val effectiveNewQty = if (isRemoval) 0L else newQty

        val sameBucket = tx.partNumber.equals(newPart, ignoreCase = true) &&
            tx.wdr.equals(newWdr, ignoreCase = true) &&
            tx.expireDate == newExpire &&
            tx.location.equals(newLoc, ignoreCase = true)

        fun findBucket(part: String, wdr: String, exp: String, loc: String): LiveStockItem? =
            existingStock.firstOrNull {
                it.partNumber.equals(part, ignoreCase = true) &&
                    it.wdr.equals(wdr, ignoreCase = true) &&
                    it.expireDate == exp &&
                    it.location.equals(loc, ignoreCase = true)
            }

        if (sameBucket && !isRemoval) {
            val netDelta = (newSign * effectiveNewQty) - (oldSign * oldQty)
            if (netDelta != 0L) {
                val target = findBucket(newPart, newWdr, newExpire, newLoc)
                if (netDelta > 0L) {
                    if (target != null) {
                        stockCol.document(target.id).update(
                            mapOf(
                                "quantity" to (target.quantity + netDelta),
                                "description" to newDesc,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    } else {
                        stockCol.document(newDocId("stk")).set(
                            mapOf(
                                "location" to newLoc,
                                "partNumber" to newPart,
                                "description" to newDesc,
                                "wdr" to newWdr,
                                "expireDate" to newExpire,
                                "quantity" to netDelta,
                                "ownerUid" to workspace.ownerUid,
                                "memberUids" to workspace.memberUids,
                                "memberEmails" to workspace.memberEmails,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                } else if (target != null) {
                    val remaining = (target.quantity + netDelta).coerceAtLeast(0L)
                    if (remaining == 0L) {
                        stockCol.document(target.id).delete().await()
                    } else {
                        stockCol.document(target.id).update(
                            mapOf("quantity" to remaining, "updatedAt" to FieldValue.serverTimestamp())
                        ).await()
                    }
                }
            }
            return
        }

        // 1. Reverse old transaction effect
        val reverseQty = oldSign * oldQty
        if (reverseQty > 0L) {
            val oldTarget = findBucket(tx.partNumber, tx.wdr, tx.expireDate, tx.location)
            if (oldTarget != null) {
                val remaining = (oldTarget.quantity - reverseQty).coerceAtLeast(0L)
                if (remaining == 0L) {
                    stockCol.document(oldTarget.id).delete().await()
                } else {
                    stockCol.document(oldTarget.id).update(
                        mapOf("quantity" to remaining, "updatedAt" to FieldValue.serverTimestamp())
                    ).await()
                }
            }
        } else if (reverseQty < 0L) {
            val addBack = kotlin.math.abs(reverseQty)
            val oldTarget = findBucket(tx.partNumber, tx.wdr, tx.expireDate, tx.location)
            if (oldTarget != null) {
                stockCol.document(oldTarget.id).update(
                    mapOf("quantity" to (oldTarget.quantity + addBack), "updatedAt" to FieldValue.serverTimestamp())
                ).await()
            } else {
                stockCol.document(newDocId("stk")).set(
                    mapOf(
                        "location" to tx.location,
                        "partNumber" to tx.partNumber,
                        "description" to tx.description,
                        "wdr" to tx.wdr,
                        "expireDate" to tx.expireDate,
                        "quantity" to addBack,
                        "ownerUid" to workspace.ownerUid,
                        "memberUids" to workspace.memberUids,
                        "memberEmails" to workspace.memberEmails,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }

        // 2. Apply new transaction effect if editing
        if (!isRemoval) {
            val forwardQty = newSign * effectiveNewQty
            val newTarget = findBucket(newPart, newWdr, newExpire, newLoc)
            if (forwardQty > 0L) {
                if (newTarget != null) {
                    stockCol.document(newTarget.id).update(
                        mapOf(
                            "quantity" to (newTarget.quantity + forwardQty),
                            "description" to newDesc,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    stockCol.document(newDocId("stk")).set(
                        mapOf(
                            "location" to newLoc,
                            "partNumber" to newPart,
                            "description" to newDesc,
                            "wdr" to newWdr,
                            "expireDate" to newExpire,
                            "quantity" to forwardQty,
                            "ownerUid" to workspace.ownerUid,
                            "memberUids" to workspace.memberUids,
                            "memberEmails" to workspace.memberEmails,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            } else if (forwardQty < 0L && newTarget != null) {
                val remaining = (newTarget.quantity - kotlin.math.abs(forwardQty)).coerceAtLeast(0L)
                if (remaining == 0L) {
                    stockCol.document(newTarget.id).delete().await()
                } else {
                    stockCol.document(newTarget.id).update(
                        mapOf("quantity" to remaining, "updatedAt" to FieldValue.serverTimestamp())
                    ).await()
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // RESET ALL OPERATIONAL DATA (PRESERVES WORKSPACE & MEMBERS)
    // -------------------------------------------------------------------------

    suspend fun resetOperationalData(
        workspace: Workspace,
        locations: List<WarehouseLocation>,
        arrivals: List<ArrivalBatch>,
        liveStock: List<LiveStockItem>,
        transactions: List<StockTransaction>
    ): Result<Unit> {
        val path = "workspaces/${workspace.id}"
        return try {
            requireUserId()
            val wsRef = db.collection("workspaces").document(workspace.id)
            val refs = buildList {
                locations.forEach { add(wsRef.collection("locations").document(it.id)) }
                arrivals.forEach { add(wsRef.collection("arrivals").document(it.id)) }
                liveStock.forEach { add(wsRef.collection("live_stock").document(it.id)) }
                transactions.forEach { add(wsRef.collection("transactions").document(it.id)) }
            }
            commitBatchedDeletes(refs)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    companion object {
        private val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")

        fun isValidDateFormat(dateStr: String): Boolean = DATE_REGEX.matches(dateStr.trim())

        fun parseLocationsCsv(rawText: String): List<String> =
            rawText.split(Regex("[\\r\\n,]+"))
                .map { it.trim().uppercase() }
                .filter { it.isNotBlank() }
                .distinct()

        fun parseArrivalsCsv(rawText: String): List<CsvArrivalRow> =
            rawText.split(Regex("\\r?\\n"))
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .mapNotNull { line ->
                    val cols = line.split(",").map { it.trim() }
                    if (cols.size >= 5) {
                        val qty = cols[4].toLongOrNull()
                        if (cols[0].isNotBlank() && cols[1].isNotBlank() &&
                            cols[2].isNotBlank() && isValidDateFormat(cols[3]) &&
                            qty != null && qty > 0L
                        ) {
                            CsvArrivalRow(cols[0].uppercase(), cols[1], cols[2].uppercase(), cols[3], qty)
                        } else null
                    } else null
                }

        fun parseLiveStockCsv(rawText: String): List<CsvLiveStockRow> =
            rawText.split(Regex("\\r?\\n"))
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .mapNotNull { line ->
                    val cols = line.split(",").map { it.trim() }
                    if (cols.size >= 6) {
                        val qty = cols[5].toLongOrNull()
                        if (cols[0].isNotBlank() && cols[1].isNotBlank() &&
                            cols[2].isNotBlank() && cols[3].isNotBlank() &&
                            isValidDateFormat(cols[4]) && qty != null && qty > 0L
                        ) {
                            CsvLiveStockRow(
                                cols[0].uppercase(),
                                cols[1].uppercase(),
                                cols[2],
                                cols[3].uppercase(),
                                cols[4],
                                qty
                            )
                        } else null
                    } else null
                }
    }
}
