package com.example.cloud

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.room.withTransaction
import com.example.BuildConfig
import com.example.R
import com.example.data.database.AppDatabase
import com.example.data.entity.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.firestore.persistentCacheSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class FirestoreSyncManager(
    private val context: Context,
    private val roomDb: AppDatabase
) : CloudSyncBridge {

    private val dao = roomDb.garageDao()
    private val devicePrefs = context.getSharedPreferences("ak_motors_device_prefs", Context.MODE_PRIVATE)
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()
    private val applyMutex = Mutex()
    private val writeQueue = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        syncScope.launch {
            for (op in writeQueue) {
                runCatching { op() }.onFailure { ex ->
                    if (ex is CancellationException) throw ex
                    Log.e(TAG, "Queued Firestore write failed", ex)
                }
            }
        }
    }

    private fun enqueueWrite(block: suspend () -> Unit) {
        writeQueue.trySend(block)
    }

    private val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id)).apply {
            runCatching {
                firestoreSettings = firestoreSettings {
                    setLocalCacheSettings(persistentCacheSettings {})
                }
            }
        }
    }

    private val myDeviceId: String by lazy {
        val existing = devicePrefs.getString(KEY_DEVICE_ID, null)?.trim().orEmpty()
        if (existing.isNotEmpty()) {
            SyncIdGenerator.configureDeviceSalt(existing)
            existing
        } else {
            val generated = "dev_${UUID.randomUUID().toString().replace("-", "").take(20)}"
            devicePrefs.edit().putString(KEY_DEVICE_ID, generated).apply()
            SyncIdGenerator.configureDeviceSalt(generated)
            generated
        }
    }

    private val appPrefs = context.getSharedPreferences("ak_motors_prefs", Context.MODE_PRIVATE)

    @Volatile
    private var operatorName: String = appPrefs.getString("operator_name", "").orEmpty().trim()

    @Volatile
    private var operatorMobile: String = appPrefs.getString("operator_mobile", "").orEmpty().trim()

    private fun computeDeviceName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        val hardware = listOf(manufacturer, model)
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .joinToString(" ")
            .ifBlank { "Android Device" }
        val opName = operatorName.trim()
        val opMobile = operatorMobile.trim()
        val raw = when {
            opName.isNotBlank() && opMobile.isNotBlank() -> "$opName ($opMobile) • $hardware"
            opName.isNotBlank() -> "$opName • $hardware"
            else -> hardware
        }
        return raw.take(100)
    }

    private val myDeviceName: String
        get() = computeDeviceName()

    private val _syncStatus = MutableStateFlow(
        CloudSyncStatus(
            status = SyncStatusKind.OFFLINE_OR_IDLE,
            deviceId = myDeviceId,
            deviceName = computeDeviceName()
        )
    )
    val syncStatus: StateFlow<CloudSyncStatus> = _syncStatus.asStateFlow()

    fun setOperatorLabel(name: String, mobile: String) {
        operatorName = name.trim()
        operatorMobile = mobile.trim()
        val updatedDeviceName = computeDeviceName()
        _syncStatus.value = _syncStatus.value.copy(deviceName = updatedDeviceName)
        val uid = activeUid
        val email = FirebaseAuth.getInstance().currentUser?.email.orEmpty()
        if (!uid.isNullOrBlank()) {
            updateDeviceHeartbeatAsync(uid, email)
        }
    }

    private val _workspaceDevices = MutableStateFlow<List<WorkspaceDeviceUi>>(emptyList())
    val workspaceDevices: StateFlow<List<WorkspaceDeviceUi>> = _workspaceDevices.asStateFlow()

    private val _workspaceInvites = MutableStateFlow<List<WorkspaceInviteUi>>(emptyList())
    val workspaceInvites: StateFlow<List<WorkspaceInviteUi>> = _workspaceInvites.asStateFlow()

    @Volatile
    private var activeUid: String? = null

    @Volatile
    private var connectJob: Job? = null

    private val registrations = mutableListOf<ListenerRegistration>()
    private val cloudKnownKeys = ConcurrentHashMap.newKeySet<String>()

    private fun workspaceRef(workspaceId: String = WORKSPACE_ID): DocumentReference =
        firestore.collection(COL_WORKSPACES).document(workspaceId)

    private fun subCol(name: String, workspaceId: String = WORKSPACE_ID): CollectionReference =
        workspaceRef(workspaceId).collection(name)

    private fun requireUid(): String =
        FirebaseAuth.getInstance().currentUser?.uid
            ?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Google sign-in session required for cloud sync")

    fun connectForUser(user: FirebaseUser) {
        val uid = user.uid.trim()
        if (uid.isEmpty()) return
        if (activeUid == uid && connectJob?.isActive == true) return
        if (activeUid == uid && _syncStatus.value.status == SyncStatusKind.LIVE_SYNCED) {
            updateDeviceHeartbeatAsync(uid, user.email.orEmpty())
            return
        }

        connectJob?.cancel()
        connectJob = syncScope.launch {
            lifecycleMutex.withLock {
                detachListenersLocked()
                activeUid = uid
                _syncStatus.value = _syncStatus.value.copy(
                    status = SyncStatusKind.CONNECTING,
                    workspaceId = WORKSPACE_ID,
                    connectedEmail = user.email.orEmpty(),
                    connectedName = user.displayName.orEmpty().ifBlank { user.email.orEmpty() },
                    deviceId = myDeviceId,
                    deviceName = myDeviceName,
                    pendingError = null
                )
                try {
                    bootstrapAndAttachListeners(user)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, "connect", "workspaces/$WORKSPACE_ID")
                    _syncStatus.value = _syncStatus.value.copy(
                        status = SyncStatusKind.ERROR,
                        pendingError = e.localizedMessage ?: "Cloud sync connection failed."
                    )
                }
            }
        }
    }

    fun syncNow(onComplete: (() -> Unit)? = null) {
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            onComplete?.invoke()
            return
        }
        syncScope.launch {
            lifecycleMutex.withLock {
                try {
                    val statusNow = _syncStatus.value.status
                    if (statusNow != SyncStatusKind.LIVE_SYNCED && statusNow != SyncStatusKind.SYNCING) {
                        bootstrapAndAttachListeners(user)
                    } else {
                        _syncStatus.value = _syncStatus.value.copy(status = SyncStatusKind.SYNCING, pendingError = null)
                        val wsSnap = workspaceRef().get().await()
                        if (wsSnap.exists() && wsSnap.getBoolean("initialized") == true) {
                            reconcileLocalFromCloudSnapshots()
                        } else if (wsSnap.exists()) {
                            uploadFullLocalDatabaseToCloud(markWorkspaceInitialized = true, replaceRemote = false)
                        }
                        upsertCurrentDevice(user, isOwner = _syncStatus.value.isWorkspaceOwner)
                        _syncStatus.value = _syncStatus.value.copy(
                            status = SyncStatusKind.LIVE_SYNCED,
                            lastSyncedAtMs = System.currentTimeMillis(),
                            pendingError = null
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, "syncNow", "workspaces/$WORKSPACE_ID")
                    _syncStatus.value = _syncStatus.value.copy(
                        status = SyncStatusKind.ERROR,
                        pendingError = e.localizedMessage ?: "Sync error"
                    )
                }
            }
            withContext(Dispatchers.Main) {
                onComplete?.invoke()
            }
        }
    }

    suspend fun detachAllListeners() {
        connectJob?.cancel()
        lifecycleMutex.withLock {
            detachListenersLocked()
            activeUid = null
            _workspaceDevices.value = emptyList()
            _workspaceInvites.value = emptyList()
            _syncStatus.value = CloudSyncStatus(
                status = SyncStatusKind.OFFLINE_OR_IDLE,
                deviceId = myDeviceId,
                deviceName = myDeviceName
            )
        }
    }

    private fun detachListenersLocked() {
        registrations.forEach { reg -> runCatching { reg.remove() } }
        registrations.clear()
        cloudKnownKeys.clear()
    }

    private suspend fun bootstrapAndAttachListeners(user: FirebaseUser) {
        val uid = user.uid
        val email = user.email.orEmpty().trim()
        val emailLower = email.lowercase()
        val wsDocument = workspaceRef()

        var wsSnap = try {
            wsDocument.get().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                _syncStatus.value = _syncStatus.value.copy(
                    status = SyncStatusKind.PENDING_APPROVAL,
                    pendingError = "Account ($email) is not yet invited to AK MOTORS workspace."
                )
                return
            }
            throw e
        }

        if (!wsSnap.exists()) {
            val createWs = hashMapOf<String, Any>(
                "name" to "AK MOTORS AMRAVATI",
                "ownerUid" to uid,
                "ownerEmail" to email.take(160),
                "maxDevices" to DEFAULT_MAX_DEVICES,
                "initialized" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            wsDocument.set(createWs).await()
            wsSnap = wsDocument.get().await()
        }

        val ownerUid = wsSnap.getString("ownerUid").orEmpty()
        val workspaceName = wsSnap.getString("name").orEmpty().ifBlank { "AK MOTORS AMRAVATI" }
        val maxDevices = (wsSnap.get("maxDevices") as? Number)?.toInt() ?: DEFAULT_MAX_DEVICES
        val isInitialized = wsSnap.getBoolean("initialized") ?: false
        val isOwner = ownerUid == uid || emailLower == DEFAULT_ADMIN_EMAIL

        // Verify authorization (Owner, Active Member, or Active Invite)
        if (!isOwner) {
            val memberDoc = subCol(COL_MEMBERS).document(uid).get().await()
            val isMemberActive = memberDoc.exists() && memberDoc.getBoolean("active") == true
            if (!isMemberActive) {
                val inviteDoc = if (emailLower.isNotBlank()) {
                    runCatching { subCol(COL_INVITES).document(emailLower).get().await() }.getOrNull()
                } else null
                val inviteActive = inviteDoc != null && inviteDoc.exists() && inviteDoc.getBoolean("active") == true
                if (!inviteActive) {
                    _syncStatus.value = _syncStatus.value.copy(
                        status = SyncStatusKind.PENDING_APPROVAL,
                        workspaceName = workspaceName,
                        maxDevices = maxDevices,
                        isWorkspaceOwner = false,
                        pendingError = "Ask workshop admin ($DEFAULT_ADMIN_EMAIL) to invite $email in Team & 5-Device Sync."
                    )
                    return
                }
                // Claim invite -> create active member doc
                val memberPayload = hashMapOf<String, Any>(
                    "uid" to uid,
                    "email" to email.take(160),
                    "displayName" to (user.displayName.orEmpty().ifBlank { inviteDoc.getString("displayName").orEmpty() }.ifBlank { email }.take(100)),
                    "role" to "STAFF",
                    "active" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                subCol(COL_MEMBERS).document(uid).set(memberPayload).await()
            }
        } else {
            // Ensure owner also has member record for visibility
            val ownerMemberDoc = subCol(COL_MEMBERS).document(uid).get().await()
            if (!ownerMemberDoc.exists()) {
                runCatching {
                    subCol(COL_MEMBERS).document(uid).set(
                        hashMapOf<String, Any>(
                            "uid" to uid,
                            "email" to email.take(160),
                            "displayName" to (user.displayName.orEmpty().ifBlank { "AK Motors Admin" }.take(100)),
                            "role" to "ADMIN",
                            "active" to true,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
        }

        // Check / register current device
        val devSnap = subCol(COL_DEVICES).document(myDeviceId).get().await()
        if (devSnap.exists() && devSnap.getBoolean("authorized") == false) {
            _syncStatus.value = _syncStatus.value.copy(
                status = SyncStatusKind.DEVICE_REVOKED,
                workspaceName = workspaceName,
                maxDevices = maxDevices,
                isWorkspaceOwner = isOwner,
                pendingError = "This mobile device has been revoked by the AK MOTORS admin."
            )
            return
        }

        upsertCurrentDevice(user, isOwner = isOwner)

        _syncStatus.value = _syncStatus.value.copy(
            status = SyncStatusKind.SYNCING,
            workspaceName = workspaceName,
            maxDevices = maxDevices,
            isWorkspaceOwner = isOwner,
            pendingError = null
        )

        val wasRevokedOrDisconnected = _syncStatus.value.status == SyncStatusKind.DEVICE_REVOKED ||
            _syncStatus.value.status == SyncStatusKind.ERROR
        // Seed from Phone 1 if workspace is brand new, otherwise reconcile Phone 2..5 on first join
        if (!isInitialized) {
            uploadFullLocalDatabaseToCloud(markWorkspaceInitialized = true, replaceRemote = false)
            devicePrefs.edit().putBoolean(reconciledKey(), true).apply()
        } else if (!devicePrefs.getBoolean(reconciledKey(), false) || wasRevokedOrDisconnected) {
            reconcileLocalFromCloudSnapshots()
            devicePrefs.edit().putBoolean(reconciledKey(), true).apply()
        }

        attachWorkspaceMetadataListeners()
        attachAllDataListeners()

        _syncStatus.value = _syncStatus.value.copy(
            status = SyncStatusKind.LIVE_SYNCED,
            lastSyncedAtMs = System.currentTimeMillis(),
            pendingError = null
        )
    }

    private suspend fun upsertCurrentDevice(user: FirebaseUser, isOwner: Boolean) {
        val devRef = subCol(COL_DEVICES).document(myDeviceId)
        val snap = runCatching { devRef.get().await() }.getOrNull()
        val versionStr = runCatching { BuildConfig.VERSION_NAME }.getOrDefault("7.0").take(32)
        if (snap == null || !snap.exists()) {
            val data = hashMapOf<String, Any>(
                "deviceId" to myDeviceId,
                "deviceName" to myDeviceName,
                "ownerUid" to user.uid,
                "email" to user.email.orEmpty().take(160),
                "appVersion" to versionStr,
                "authorized" to true,
                "platform" to "Android",
                "lastSeenAt" to FieldValue.serverTimestamp(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            devRef.set(data).await()
        } else {
            val updates = hashMapOf<String, Any>(
                "deviceName" to myDeviceName,
                "ownerUid" to (if (isOwner) user.uid else snap.getString("ownerUid") ?: user.uid),
                "email" to user.email.orEmpty().take(160),
                "appVersion" to versionStr,
                "authorized" to (snap.getBoolean("authorized") ?: true),
                "platform" to "Android",
                "lastSeenAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            devRef.update(updates).await()
        }
    }

    private fun updateDeviceHeartbeatAsync(uid: String, email: String) {
        syncScope.launch {
            runCatching {
                val versionStr = runCatching { BuildConfig.VERSION_NAME }.getOrDefault("7.0").take(32)
                subCol(COL_DEVICES).document(myDeviceId).update(
                    mapOf(
                        "deviceName" to myDeviceName,
                        "email" to email.take(160),
                        "appVersion" to versionStr,
                        "lastSeenAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }
    }

    private fun attachWorkspaceMetadataListeners() {
        // Watch own device document for live revocation
        registrations += subCol(COL_DEVICES).document(myDeviceId)
            .addSnapshotListener(MetadataChanges.EXCLUDE) { snap, error ->
                if (error != null) {
                    handleFirestoreError(error, "listen", "devices/$myDeviceId")
                    return@addSnapshotListener
                }
                if (snap != null && snap.exists() && snap.getBoolean("authorized") == false) {
                    syncScope.launch {
                        lifecycleMutex.withLock {
                            detachListenersLocked()
                            _syncStatus.value = _syncStatus.value.copy(
                                status = SyncStatusKind.DEVICE_REVOKED,
                                pendingError = "This phone was revoked by the AK MOTORS admin."
                            )
                        }
                    }
                }
            }

        // Watch all workspace devices
        registrations += subCol(COL_DEVICES)
            .addSnapshotListener(MetadataChanges.EXCLUDE) { snap, error ->
                if (error != null) {
                    handleFirestoreError(error, "list", "devices")
                    return@addSnapshotListener
                }
                val list = snap?.documents.orEmpty().map { doc ->
                    val ts = doc.getTimestamp("lastSeenAt")?.toDate()?.time
                        ?: doc.getTimestamp("updatedAt")?.toDate()?.time
                        ?: 0L
                    WorkspaceDeviceUi(
                        deviceId = doc.getString("deviceId").orEmpty().ifBlank { doc.id },
                        deviceName = doc.getString("deviceName").orEmpty().ifBlank { "Mobile Device" },
                        email = doc.getString("email").orEmpty(),
                        ownerUid = doc.getString("ownerUid").orEmpty(),
                        appVersion = doc.getString("appVersion").orEmpty(),
                        authorized = doc.getBoolean("authorized") ?: true,
                        lastSeenAtMs = ts,
                        isCurrentDevice = doc.id == myDeviceId
                    )
                }.sortedWith(
                    compareByDescending<WorkspaceDeviceUi> { it.isCurrentDevice }
                        .thenByDescending { it.authorized }
                        .thenByDescending { it.lastSeenAtMs }
                )
                _workspaceDevices.value = list
                _syncStatus.value = _syncStatus.value.copy(
                    activeDevicesCount = list.count { it.authorized }
                )
            }

        // Watch all team invites
        registrations += subCol(COL_INVITES)
            .addSnapshotListener(MetadataChanges.EXCLUDE) { snap, error ->
                if (error != null) {
                    handleFirestoreError(error, "list", "invites")
                    return@addSnapshotListener
                }
                val list = snap?.documents.orEmpty().map { doc ->
                    WorkspaceInviteUi(
                        emailKey = doc.id,
                        email = doc.getString("email").orEmpty().ifBlank { doc.id },
                        displayName = doc.getString("displayName").orEmpty(),
                        role = doc.getString("role").orEmpty().ifBlank { "STAFF" },
                        active = doc.getBoolean("active") ?: true
                    )
                }.sortedBy { it.email.lowercase() }
                _workspaceInvites.value = list
            }
    }

    // --- Admin Controls (Invite Team Google Accounts & Manage Connected Phones) ---

    suspend fun inviteTeamMember(email: String, displayName: String, role: String = "STAFF"): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val uid = requireUid()
                val cleanEmail = email.trim()
                val emailKey = cleanEmail.lowercase()
                if (cleanEmail.length < 4 || !cleanEmail.contains("@")) {
                    return@withContext Result.failure(IllegalArgumentException("Enter a valid Google email address."))
                }
                val cleanName = displayName.trim().ifBlank { cleanEmail.substringBefore("@") }.take(100)
                val normalizedRole = if (role.equals("ADMIN", ignoreCase = true)) "ADMIN" else "STAFF"
                val ref = subCol(COL_INVITES).document(emailKey)
                val existing = ref.get().await()
                if (!existing.exists()) {
                    ref.set(
                        mapOf(
                            "email" to cleanEmail.take(160),
                            "displayName" to cleanName,
                            "role" to normalizedRole,
                            "invitedByUid" to uid,
                            "active" to true,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    ref.update(
                        mapOf(
                            "email" to cleanEmail.take(160),
                            "displayName" to cleanName,
                            "role" to normalizedRole,
                            "active" to true,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, "inviteTeamMember", "invites/${email.trim().lowercase()}")
                Result.failure(e)
            }
        }

    suspend fun removeTeamInvite(emailKey: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                requireUid()
                val cleanKey = emailKey.trim().lowercase()
                subCol(COL_INVITES).document(cleanKey).delete().await()
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, "removeTeamInvite", "invites/$emailKey")
                Result.failure(e)
            }
        }

    suspend fun setDeviceAuthorization(deviceId: String, authorized: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                requireUid()
                subCol(COL_DEVICES).document(deviceId).update(
                    mapOf(
                        "authorized" to authorized,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, "setDeviceAuthorization", "devices/$deviceId")
                Result.failure(e)
            }
        }

    suspend fun removeDevice(deviceId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                requireUid()
                if (deviceId == myDeviceId) {
                    return@withContext Result.failure(IllegalStateException("Cannot delete the currently active device."))
                }
                subCol(COL_DEVICES).document(deviceId).delete().await()
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, "removeDevice", "devices/$deviceId")
                Result.failure(e)
            }
        }

    // --- Initial Reconciliation (Phones 2..5 joining existing workspace) ---

    private suspend fun reconcileLocalFromCloudSnapshots() {
        val snapVehicles = subCol(COL_VEHICLES).get().await()
        val snapPhotos = subCol(COL_VEHICLE_PHOTOS).get().await()
        val snapOem = subCol(COL_OEM_PARTS).get().await()
        val snapEst = subCol(COL_ESTIMATES).get().await()
        val snapEstItems = subCol(COL_ESTIMATE_ITEMS).get().await()
        val snapReqs = subCol(COL_REQUIREMENTS).get().await()
        val snapLogs = subCol(COL_RECEIVING_LOGS).get().await()
        val snapSuppliers = subCol(COL_SUPPLIERS).get().await()
        val snapPos = subCol(COL_PURCHASE_ORDERS).get().await()
        val snapPoItems = subCol(COL_PO_ITEMS).get().await()
        val snapExpenses = subCol(COL_EXPENSES).get().await()
        val snapPayments = subCol(COL_PAYMENTS).get().await()
        val snapReturns = subCol(COL_PART_RETURNS).get().await()
        val snapBatches = subCol(COL_UPLOADED_BATCHES).get().await()
        val snapEntries = subCol(COL_UPLOADED_ENTRIES).get().await()
        val snapInv = subCol(COL_INVENTORY).get().await()
        val snapDelV = subCol(COL_DELETED_VEHICLES).get().await()
        val snapDelP = subCol(COL_DELETED_PARTS).get().await()
        val snapDelE = subCol(COL_DELETED_ESTIMATES).get().await()
        val snapDocs = subCol(COL_VEHICLE_DOCS).get().await()
        val snapUsed = subCol(COL_USED_PARTS).get().await()

        val allCloudEmpty = listOf(
            snapVehicles, snapOem, snapEst, snapReqs, snapSuppliers, snapPos, snapExpenses, snapInv
        ).all { it.isEmpty }
        if (allCloudEmpty) return

        registerKnownKeys(COL_VEHICLES, snapVehicles)
        registerKnownKeys(COL_VEHICLE_PHOTOS, snapPhotos)
        registerKnownKeys(COL_OEM_PARTS, snapOem)
        registerKnownKeys(COL_ESTIMATES, snapEst)
        registerKnownKeys(COL_ESTIMATE_ITEMS, snapEstItems)
        registerKnownKeys(COL_REQUIREMENTS, snapReqs)
        registerKnownKeys(COL_RECEIVING_LOGS, snapLogs)
        registerKnownKeys(COL_SUPPLIERS, snapSuppliers)
        registerKnownKeys(COL_PURCHASE_ORDERS, snapPos)
        registerKnownKeys(COL_PO_ITEMS, snapPoItems)
        registerKnownKeys(COL_EXPENSES, snapExpenses)
        registerKnownKeys(COL_PAYMENTS, snapPayments)
        registerKnownKeys(COL_PART_RETURNS, snapReturns)
        registerKnownKeys(COL_UPLOADED_BATCHES, snapBatches)
        registerKnownKeys(COL_UPLOADED_ENTRIES, snapEntries)
        registerKnownKeys(COL_INVENTORY, snapInv)
        registerKnownKeys(COL_DELETED_VEHICLES, snapDelV)
        registerKnownKeys(COL_DELETED_PARTS, snapDelP)
        registerKnownKeys(COL_DELETED_ESTIMATES, snapDelE)
        registerKnownKeys(COL_VEHICLE_DOCS, snapDocs)
        registerKnownKeys(COL_USED_PARTS, snapUsed)

        // Ensure initial Room onCreate sample seed never races after clearing & applying cloud snapshots
        AppDatabase.awaitInitialSeed()

        applyMutex.withLock {
            roomDb.withTransaction {
                dao.clearVehicles()
                dao.clearVehiclePhotos()
                dao.clearOemParts()
                dao.clearEstimates()
                dao.clearEstimateItems()
                dao.clearRequirements()
                dao.clearReceivingLogs()
                dao.clearSuppliers()
                dao.clearPurchaseOrders()
                dao.clearPoItems()
                dao.clearExpenses()
                dao.clearCustomerPayments()
                dao.clearPartReturns()
                dao.clearUploadedBatches()
                dao.clearUploadedEntries()
                dao.clearPhysicalInventory()
                dao.clearDeletedVehicles()
                dao.clearDeletedParts()
                dao.clearDeletedEstimates()
                dao.clearVehicleDocuments()
                dao.clearUsedCarParts()

                val vList = snapVehicles.documents.map { FirestoreMappers.docToVehicle(context, it, null) }
                if (vList.isNotEmpty()) dao.insertAllVehicles(vList)
                val pList = snapPhotos.documents.mapNotNull { FirestoreMappers.docToVehiclePhoto(context, it) }
                if (pList.isNotEmpty()) dao.insertAllVehiclePhotos(pList)
                val oemList = snapOem.documents.mapNotNull { FirestoreMappers.docToOemPart(context, it) }
                if (oemList.isNotEmpty()) dao.insertAllOemParts(oemList)
                val estList = snapEst.documents.map { FirestoreMappers.docToEstimate(it) }
                if (estList.isNotEmpty()) dao.insertAllEstimates(estList)
                val eiList = snapEstItems.documents.mapNotNull { FirestoreMappers.docToEstimateItem(it) }
                if (eiList.isNotEmpty()) dao.insertEstimateItems(eiList)
                val reqList = snapReqs.documents.mapNotNull { FirestoreMappers.docToRequirement(it) }
                if (reqList.isNotEmpty()) dao.insertRequirements(reqList)
                val logList = snapLogs.documents.mapNotNull { FirestoreMappers.docToReceivingLog(context, it) }
                if (logList.isNotEmpty()) dao.insertAllReceivingLogs(logList)
                val supList = snapSuppliers.documents.mapNotNull { FirestoreMappers.docToSupplier(it) }
                if (supList.isNotEmpty()) dao.insertAllSuppliers(supList)
                val poList = snapPos.documents.map { FirestoreMappers.docToPurchaseOrder(it) }
                if (poList.isNotEmpty()) dao.insertAllPurchaseOrders(poList)
                val poiList = snapPoItems.documents.mapNotNull { FirestoreMappers.docToPoItem(it) }
                if (poiList.isNotEmpty()) dao.insertPoItems(poiList)
                val expList = snapExpenses.documents.mapNotNull { FirestoreMappers.docToExpense(context, it) }
                if (expList.isNotEmpty()) dao.insertAllExpenses(expList)
                val payList = snapPayments.documents.mapNotNull { FirestoreMappers.docToPayment(it) }
                if (payList.isNotEmpty()) dao.insertAllCustomerPayments(payList)
                val retList = snapReturns.documents.mapNotNull { FirestoreMappers.docToPartReturn(it) }
                if (retList.isNotEmpty()) dao.insertAllPartReturns(retList)
                val batchList = snapBatches.documents.mapNotNull { FirestoreMappers.docToUploadedBatch(it) }
                if (batchList.isNotEmpty()) dao.insertAllUploadedBatches(batchList)
                val entryList = snapEntries.documents.mapNotNull { FirestoreMappers.docToUploadedEntry(it) }
                if (entryList.isNotEmpty()) dao.insertUploadedEntries(entryList)
                val invList = snapInv.documents.mapNotNull { FirestoreMappers.docToInventory(context, it) }
                if (invList.isNotEmpty()) dao.insertAllInventoryItems(invList)
                val delVList = snapDelV.documents.mapNotNull { FirestoreMappers.docToDeletedVehicle(context, it) }
                if (delVList.isNotEmpty()) dao.insertAllDeletedVehicles(delVList)
                val delPList = snapDelP.documents.mapNotNull { FirestoreMappers.docToDeletedPart(context, it) }
                if (delPList.isNotEmpty()) dao.insertAllDeletedParts(delPList)
                val delEList = snapDelE.documents.mapNotNull { FirestoreMappers.docToDeletedEstimate(it) }
                if (delEList.isNotEmpty()) dao.insertAllDeletedEstimates(delEList)
                val docList = snapDocs.documents.mapNotNull { FirestoreMappers.docToVehicleDocument(context, it) }
                if (docList.isNotEmpty()) dao.insertAllVehicleDocuments(docList)
                val usedList = snapUsed.documents.mapNotNull { FirestoreMappers.docToUsedCarPart(context, it) }
                if (usedList.isNotEmpty()) dao.insertAllUsedCarParts(usedList)
            }
        }
    }

    private fun registerKnownKeys(colName: String, snap: QuerySnapshot) {
        snap.documents.forEach { doc ->
            cloudKnownKeys.add("$colName/${doc.id}")
        }
    }

    // --- Real-Time Listeners for All 21 ERP Collections ---

    private fun attachAllDataListeners() {
        listenCollection(COL_VEHICLES) { changes -> applyVehicleChanges(changes) }
        listenCollection(COL_VEHICLE_PHOTOS) { changes -> applyPhotoChanges(changes) }
        listenCollection(COL_OEM_PARTS) { changes -> applyOemChanges(changes) }
        listenCollection(COL_ESTIMATES) { changes -> applyEstimateChanges(changes) }
        listenCollection(COL_ESTIMATE_ITEMS) { changes -> applyEstimateItemChanges(changes) }
        listenCollection(COL_REQUIREMENTS) { changes -> applyRequirementChanges(changes) }
        listenCollection(COL_RECEIVING_LOGS) { changes -> applyReceivingLogChanges(changes) }
        listenCollection(COL_SUPPLIERS) { changes -> applySupplierChanges(changes) }
        listenCollection(COL_PURCHASE_ORDERS) { changes -> applyPoChanges(changes) }
        listenCollection(COL_PO_ITEMS) { changes -> applyPoItemChanges(changes) }
        listenCollection(COL_EXPENSES) { changes -> applyExpenseChanges(changes) }
        listenCollection(COL_PAYMENTS) { changes -> applyPaymentChanges(changes) }
        listenCollection(COL_PART_RETURNS) { changes -> applyPartReturnChanges(changes) }
        listenCollection(COL_UPLOADED_BATCHES) { changes -> applyUploadedBatchChanges(changes) }
        listenCollection(COL_UPLOADED_ENTRIES) { changes -> applyUploadedEntryChanges(changes) }
        listenCollection(COL_INVENTORY) { changes -> applyInventoryChanges(changes) }
        listenCollection(COL_DELETED_VEHICLES) { changes -> applyDeletedVehicleChanges(changes) }
        listenCollection(COL_DELETED_PARTS) { changes -> applyDeletedPartChanges(changes) }
        listenCollection(COL_DELETED_ESTIMATES) { changes -> applyDeletedEstimateChanges(changes) }
        listenCollection(COL_VEHICLE_DOCS) { changes -> applyVehicleDocChanges(changes) }
        listenCollection(COL_USED_PARTS) { changes -> applyUsedPartChanges(changes) }
    }

    private fun listenCollection(
        colName: String,
        onChanges: suspend (List<DocumentChange>) -> Unit
    ) {
        var initialSeen = false
        val reg = subCol(colName).addSnapshotListener(MetadataChanges.EXCLUDE) { snap, err ->
            if (err != null) {
                handleFirestoreError(err, "listen", colName)
                return@addSnapshotListener
            }
            if (snap == null) return@addSnapshotListener

            val changes = snap.documentChanges
            if (changes.isEmpty()) {
                initialSeen = true
                if (_syncStatus.value.status == SyncStatusKind.ERROR) {
                    _syncStatus.value = _syncStatus.value.copy(
                        status = SyncStatusKind.LIVE_SYNCED,
                        pendingError = null
                    )
                }
                return@addSnapshotListener
            }

            // Track keys even if updated by self
            changes.forEach { dc ->
                val key = "$colName/${dc.document.id}"
                when (dc.type) {
                    DocumentChange.Type.ADDED, DocumentChange.Type.MODIFIED -> cloudKnownKeys.add(key)
                    DocumentChange.Type.REMOVED -> cloudKnownKeys.remove(key)
                }
            }

            val relevant = changes.filter { dc ->
                if (dc.type == DocumentChange.Type.REMOVED) {
                    true
                } else {
                    val writerDevice = dc.document.getString("updatedByDeviceId")
                    if (!initialSeen) true else writerDevice != myDeviceId
                }
            }
            initialSeen = true

            if (relevant.isNotEmpty()) {
                syncScope.launch {
                    applyMutex.withLock {
                        runCatching {
                            roomDb.withTransaction {
                                onChanges(relevant)
                            }
                            _syncStatus.value = _syncStatus.value.copy(
                                status = SyncStatusKind.LIVE_SYNCED,
                                lastSyncedAtMs = System.currentTimeMillis(),
                                pendingError = null
                            )
                        }.onFailure { ex ->
                            Log.e(TAG, "Failed applying snapshot changes for $colName", ex)
                        }
                    }
                }
            }
        }
        registrations += reg
    }

    private suspend fun applyVehicleChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<Vehicle>()
        for (dc in changes) {
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.getVehicleByIdImmediate(dc.document.id)?.let { dao.deleteVehicle(it) }
            } else {
                val existing = dao.getVehicleByIdImmediate(dc.document.id)
                toUpsert += FirestoreMappers.docToVehicle(context, dc.document, existing)
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllVehicles(toUpsert)
    }

    private suspend fun applyPhotoChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<VehiclePhoto>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deleteVehiclePhoto(VehiclePhoto(id = id, vehicleId = "", category = "", photoUri = ""))
            } else {
                FirestoreMappers.docToVehiclePhoto(context, dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllVehiclePhotos(toUpsert)
    }

    private suspend fun applyOemChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<OemPart>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deleteOemPart(OemPart(id = id, vehicleMake = "", vehicleModel = "", partName = "", oemPartNumber = "", category = ""))
            } else {
                FirestoreMappers.docToOemPart(context, dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllOemParts(toUpsert)
    }

    private suspend fun applyEstimateChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<Estimate>()
        for (dc in changes) {
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.getEstimateByIdImmediate(dc.document.id)?.let { dao.deleteEstimate(it) }
            } else {
                toUpsert += FirestoreMappers.docToEstimate(dc.document)
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllEstimates(toUpsert)
    }

    private suspend fun applyEstimateItemChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<EstimateItem>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deleteEstimateItemById(id)
            } else {
                FirestoreMappers.docToEstimateItem(dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertEstimateItems(toUpsert)
    }

    private suspend fun applyRequirementChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<VehiclePartRequirement>()
        val toDeleteIds = mutableListOf<Long>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                toDeleteIds += id
            } else {
                FirestoreMappers.docToRequirement(dc.document)?.let { toUpsert += it }
            }
        }
        if (toDeleteIds.isNotEmpty()) toDeleteIds.chunked(500).forEach { dao.deleteRequirementsByIds(it) }
        if (toUpsert.isNotEmpty()) dao.insertRequirements(toUpsert)
    }

    private suspend fun applyReceivingLogChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<PartReceivingLog>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deleteReceivingLogById(id)
            } else {
                FirestoreMappers.docToReceivingLog(context, dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllReceivingLogs(toUpsert)
    }

    private suspend fun applySupplierChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<Supplier>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deleteSupplier(Supplier(id = id, name = "", mobileNumber = ""))
            } else {
                FirestoreMappers.docToSupplier(dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllSuppliers(toUpsert)
    }

    private suspend fun applyPoChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<PurchaseOrder>()
        for (dc in changes) {
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deletePurchaseOrder(PurchaseOrder(id = dc.document.id, poNumber = "", supplierName = "", orderDate = ""))
            } else {
                toUpsert += FirestoreMappers.docToPurchaseOrder(dc.document)
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllPurchaseOrders(toUpsert)
    }

    private suspend fun applyPoItemChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<PurchaseOrderItem>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deletePoItemById(id)
            } else {
                FirestoreMappers.docToPoItem(dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertPoItems(toUpsert)
    }

    private suspend fun applyExpenseChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<Expense>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deleteExpense(Expense(id = id, title = "", category = "", date = ""))
            } else {
                FirestoreMappers.docToExpense(context, dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllExpenses(toUpsert)
    }

    private suspend fun applyPaymentChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<CustomerPayment>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deleteCustomerPayment(CustomerPayment(id = id, vehicleId = "", vehicleRegistration = "", date = ""))
            } else {
                FirestoreMappers.docToPayment(dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllCustomerPayments(toUpsert)
    }

    private suspend fun applyPartReturnChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<PartReturn>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deletePartReturnById(id)
            } else {
                FirestoreMappers.docToPartReturn(dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllPartReturns(toUpsert)
    }

    private suspend fun applyUploadedBatchChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<UploadedPartsBatch>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deleteUploadedBatchById(id)
            } else {
                FirestoreMappers.docToUploadedBatch(dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllUploadedBatches(toUpsert)
    }

    private suspend fun applyUploadedEntryChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<UploadedPartEntry>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deleteUploadedEntryById(id)
            } else {
                FirestoreMappers.docToUploadedEntry(dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertUploadedEntries(toUpsert)
    }

    private suspend fun applyInventoryChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<InventoryStockItem>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deleteInventoryItem(InventoryStockItem(id = id, companyMake = "", vehicleModel = "", partName = "", oemPartNumber = ""))
            } else {
                FirestoreMappers.docToInventory(context, dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllInventoryItems(toUpsert)
    }

    private suspend fun applyDeletedVehicleChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<DeletedVehicleRecord>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deleteDeletedVehicleRecord(
                    DeletedVehicleRecord(archiveId = id, vehicleId = "", registrationNumber = "", make = "", model = "")
                )
            } else {
                FirestoreMappers.docToDeletedVehicle(context, dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllDeletedVehicles(toUpsert)
    }

    private suspend fun applyDeletedPartChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<DeletedPartRecord>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deleteDeletedPartRecord(DeletedPartRecord(archiveId = id, sourceType = "", partName = ""))
            } else {
                FirestoreMappers.docToDeletedPart(context, dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllDeletedParts(toUpsert)
    }

    private suspend fun applyDeletedEstimateChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<DeletedEstimateRecord>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deleteDeletedEstimateRecord(
                    DeletedEstimateRecord(archiveId = id, estimateId = "", estimateNumber = "", vehicleId = "", registrationNumber = "", makeAndModel = "")
                )
            } else {
                FirestoreMappers.docToDeletedEstimate(dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllDeletedEstimates(toUpsert)
    }

    private suspend fun applyVehicleDocChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<VehicleDocument>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deleteVehicleDocument(VehicleDocument(id = id, vehicleId = "", category = "", title = "", fileUri = ""))
            } else {
                FirestoreMappers.docToVehicleDocument(context, dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllVehicleDocuments(toUpsert)
    }

    private suspend fun applyUsedPartChanges(changes: List<DocumentChange>) {
        val toUpsert = mutableListOf<UsedCarPart>()
        for (dc in changes) {
            val id = dc.document.id.toLongOrNull() ?: continue
            if (dc.type == DocumentChange.Type.REMOVED) {
                dao.deleteUsedCarPart(UsedCarPart(id = id, vehicleId = "", partName = ""))
            } else {
                FirestoreMappers.docToUsedCarPart(context, dc.document)?.let { toUpsert += it }
            }
        }
        if (toUpsert.isNotEmpty()) dao.insertAllUsedCarParts(toUpsert)
    }

    // --- Safe Document Write Helper Preserving createdAt ---

    private suspend fun writeDocument(
        colName: String,
        docId: String,
        createMap: () -> Map<String, Any>,
        updateMap: () -> Map<String, Any>
    ) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid?.takeIf { it.isNotBlank() } ?: return
        if (_syncStatus.value.status == SyncStatusKind.PENDING_APPROVAL ||
            _syncStatus.value.status == SyncStatusKind.DEVICE_REVOKED
        ) return

        val key = "$colName/$docId"
        val docRef = subCol(colName).document(docId)
        try {
            if (key in cloudKnownKeys) {
                try {
                    docRef.update(updateMap()).await()
                } catch (e: FirebaseFirestoreException) {
                    if (e.code == FirebaseFirestoreException.Code.NOT_FOUND) {
                        docRef.set(createMap()).await()
                        cloudKnownKeys.add(key)
                    } else {
                        throw e
                    }
                }
            } else {
                try {
                    docRef.set(createMap()).await()
                    cloudKnownKeys.add(key)
                } catch (e: FirebaseFirestoreException) {
                    // Doc may already exist on server while local cache didn't know it yet
                    if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        val existing = runCatching { docRef.get().await() }.getOrNull()
                        if (existing != null && existing.exists()) {
                            cloudKnownKeys.add(key)
                            docRef.update(updateMap()).await()
                        } else {
                            throw e
                        }
                    } else {
                        throw e
                    }
                }
            }
            _syncStatus.value = _syncStatus.value.copy(
                lastSyncedAtMs = System.currentTimeMillis(),
                pendingError = null
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, "write($uid)", "$colName/$docId")
        }
    }

    private suspend fun deleteDocument(colName: String, docId: String) {
        if (FirebaseAuth.getInstance().currentUser?.uid.isNullOrBlank()) return
        val key = "$colName/$docId"
        try {
            subCol(colName).document(docId).delete().await()
            cloudKnownKeys.remove(key)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, "delete", key)
        }
    }

    private suspend fun deleteWhereEquals(colName: String, field: String, value: Any) {
        if (FirebaseAuth.getInstance().currentUser?.uid.isNullOrBlank()) return
        try {
            val snap = subCol(colName).whereEqualTo(field, value).get().await()
            if (snap.isEmpty) return
            snap.documents.chunked(350).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { doc ->
                    batch.delete(doc.reference)
                    cloudKnownKeys.remove("$colName/${doc.id}")
                }
                batch.commit().await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, "deleteWhere($field=$value)", colName)
        }
    }

    private suspend fun writeBatchDocuments(
        colName: String,
        items: List<Pair<String, Pair<() -> Map<String, Any>, () -> Map<String, Any>>>>
    ) {
        if (items.isEmpty()) return
        val uid = FirebaseAuth.getInstance().currentUser?.uid?.takeIf { it.isNotBlank() } ?: return
        if (_syncStatus.value.status == SyncStatusKind.PENDING_APPROVAL ||
            _syncStatus.value.status == SyncStatusKind.DEVICE_REVOKED
        ) return

        val results = items.chunked(300)
        for (chunk in results) {
            try {
                val batch = firestore.batch()
                val addedKeys = mutableListOf<String>()
                chunk.forEach { (docId, builders) ->
                    val key = "$colName/$docId"
                    val ref = subCol(colName).document(docId)
                    if (key in cloudKnownKeys) {
                        batch.update(ref, builders.second())
                    } else {
                        batch.set(ref, builders.first())
                        addedKeys += key
                    }
                }
                batch.commit().await()
                cloudKnownKeys.addAll(addedKeys)
                _syncStatus.value = _syncStatus.value.copy(
                    lastSyncedAtMs = System.currentTimeMillis(),
                    pendingError = null
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, "writeBatch($uid)", colName)
                // Fallback doc-by-doc so mixed existing/missing keys always resolve
                chunk.forEach { (docId, builders) ->
                    writeDocument(colName, docId, builders.first, builders.second)
                }
            }
        }
    }

    private suspend fun deleteBatchDocuments(colName: String, docIds: List<String>) {
        if (docIds.isEmpty()) return
        if (FirebaseAuth.getInstance().currentUser?.uid.isNullOrBlank()) return
        docIds.distinct().chunked(350).forEach { chunk ->
            try {
                val batch = firestore.batch()
                chunk.forEach { docId ->
                    batch.delete(subCol(colName).document(docId))
                    cloudKnownKeys.remove("$colName/$docId")
                }
                batch.commit().await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, "deleteBatch", colName)
            }
        }
    }

    // --- Full Database Push (Initial Bootstrap & Full Backup Restore) ---

    private sealed interface BatchOp {
        data class Create(val ref: DocumentReference, val data: Map<String, Any>) : BatchOp
        data class Update(val ref: DocumentReference, val data: Map<String, Any>) : BatchOp
        data class Delete(val ref: DocumentReference) : BatchOp
    }

    suspend fun uploadFullLocalDatabaseToCloud(
        markWorkspaceInitialized: Boolean = false,
        replaceRemote: Boolean = false
    ) {
        val uid = requireUid()
        if (_syncStatus.value.status == SyncStatusKind.PENDING_APPROVAL ||
            _syncStatus.value.status == SyncStatusKind.DEVICE_REVOKED
        ) return

        AppDatabase.awaitInitialSeed()

        val allCols = listOf(
            COL_VEHICLES, COL_VEHICLE_PHOTOS, COL_OEM_PARTS, COL_ESTIMATES, COL_ESTIMATE_ITEMS,
            COL_REQUIREMENTS, COL_RECEIVING_LOGS, COL_SUPPLIERS, COL_PURCHASE_ORDERS, COL_PO_ITEMS,
            COL_EXPENSES, COL_PAYMENTS, COL_PART_RETURNS, COL_UPLOADED_BATCHES, COL_UPLOADED_ENTRIES,
            COL_INVENTORY, COL_DELETED_VEHICLES, COL_DELETED_PARTS, COL_DELETED_ESTIMATES,
            COL_VEHICLE_DOCS, COL_USED_PARTS
        )
        val existingRemoteIds = mutableMapOf<String, MutableSet<String>>()
        allCols.forEach { col ->
            val snap = runCatching { subCol(col).get().await() }.getOrNull()
            val ids = snap?.documents?.mapTo(mutableSetOf()) { it.id } ?: mutableSetOf()
            existingRemoteIds[col] = ids
            ids.forEach { id -> cloudKnownKeys.add("$col/$id") }
        }

        val ops = mutableListOf<BatchOp>()

        fun <T> queueCol(
            colName: String,
            items: List<T>,
            idOf: (T) -> String,
            toMap: (T, Boolean) -> Map<String, Any>
        ) {
            val remoteIds = existingRemoteIds[colName].orEmpty()
            val localIds = HashSet<String>(items.size)
            items.forEach { entity ->
                val id = idOf(entity)
                if (id.isNotBlank()) {
                    localIds += id
                    val ref = subCol(colName).document(id)
                    if (id in remoteIds) {
                        ops += BatchOp.Update(ref, toMap(entity, false))
                    } else {
                        ops += BatchOp.Create(ref, toMap(entity, true))
                    }
                    cloudKnownKeys.add("$colName/$id")
                }
            }
            if (replaceRemote) {
                remoteIds.forEach { oldId ->
                    if (oldId !in localIds) {
                        ops += BatchOp.Delete(subCol(colName).document(oldId))
                        cloudKnownKeys.remove("$colName/$oldId")
                    }
                }
            }
        }

        queueCol(COL_VEHICLES, dao.getAllVehiclesImmediate(), { it.id }) { v, c ->
            FirestoreMappers.vehicleToMap(context, v, myDeviceId, uid, c)
        }
        queueCol(COL_VEHICLE_PHOTOS, dao.getAllVehiclePhotosImmediate(), { it.id.toString() }) { p, c ->
            FirestoreMappers.vehiclePhotoToMap(context, p, myDeviceId, uid, c)
        }
        queueCol(COL_OEM_PARTS, dao.getAllOemPartsImmediate(), { it.id.toString() }) { o, c ->
            FirestoreMappers.oemPartToMap(context, o, myDeviceId, uid, c)
        }
        queueCol(COL_ESTIMATES, dao.getAllEstimatesImmediate(), { it.id }) { e, c ->
            FirestoreMappers.estimateToMap(e, myDeviceId, uid, c)
        }
        queueCol(COL_ESTIMATE_ITEMS, dao.getAllEstimateItemsImmediate(), { it.id.toString() }) { i, c ->
            FirestoreMappers.estimateItemToMap(i, myDeviceId, uid, c)
        }
        queueCol(COL_REQUIREMENTS, dao.getAllRequirementsImmediate(), { it.id.toString() }) { r, c ->
            FirestoreMappers.requirementToMap(r, myDeviceId, uid, c)
        }
        queueCol(COL_RECEIVING_LOGS, dao.getAllReceivingLogsImmediate(), { it.id.toString() }) { l, c ->
            FirestoreMappers.receivingLogToMap(context, l, myDeviceId, uid, c)
        }
        queueCol(COL_SUPPLIERS, dao.getAllSuppliersImmediate(), { it.id.toString() }) { s, c ->
            FirestoreMappers.supplierToMap(s, myDeviceId, uid, c)
        }
        queueCol(COL_PURCHASE_ORDERS, dao.getAllPurchaseOrdersImmediate(), { it.id }) { p, c ->
            FirestoreMappers.purchaseOrderToMap(p, myDeviceId, uid, c)
        }
        queueCol(COL_PO_ITEMS, dao.getAllPoItemsImmediate(), { it.id.toString() }) { i, c ->
            FirestoreMappers.poItemToMap(i, myDeviceId, uid, c)
        }
        queueCol(COL_EXPENSES, dao.getAllExpensesImmediate(), { it.id.toString() }) { e, c ->
            FirestoreMappers.expenseToMap(context, e, myDeviceId, uid, c)
        }
        queueCol(COL_PAYMENTS, dao.getAllCustomerPaymentsImmediate(), { it.id.toString() }) { p, c ->
            FirestoreMappers.paymentToMap(p, myDeviceId, uid, c)
        }
        queueCol(COL_PART_RETURNS, dao.getAllPartReturnsImmediate(), { it.id.toString() }) { r, c ->
            FirestoreMappers.partReturnToMap(r, myDeviceId, uid, c)
        }
        queueCol(COL_UPLOADED_BATCHES, dao.getAllUploadedBatchesImmediate(), { it.id.toString() }) { b, c ->
            FirestoreMappers.uploadedBatchToMap(b, myDeviceId, uid, c)
        }
        queueCol(COL_UPLOADED_ENTRIES, dao.getAllUploadedEntriesImmediate(), { it.id.toString() }) { e, c ->
            FirestoreMappers.uploadedEntryToMap(e, myDeviceId, uid, c)
        }
        queueCol(COL_INVENTORY, dao.getAllPhysicalInventoryImmediate(), { it.id.toString() }) { i, c ->
            FirestoreMappers.inventoryToMap(context, i, myDeviceId, uid, c)
        }
        queueCol(COL_DELETED_VEHICLES, dao.getAllDeletedVehiclesImmediate(), { it.archiveId.toString() }) { r, c ->
            FirestoreMappers.deletedVehicleToMap(context, r, myDeviceId, uid, c)
        }
        queueCol(COL_DELETED_PARTS, dao.getAllDeletedPartsImmediate(), { it.archiveId.toString() }) { r, c ->
            FirestoreMappers.deletedPartToMap(context, r, myDeviceId, uid, c)
        }
        queueCol(COL_DELETED_ESTIMATES, dao.getAllDeletedEstimatesImmediate(), { it.archiveId.toString() }) { r, c ->
            FirestoreMappers.deletedEstimateToMap(r, myDeviceId, uid, c)
        }
        queueCol(COL_VEHICLE_DOCS, dao.getAllVehicleDocumentsImmediate(), { it.id.toString() }) { d, c ->
            FirestoreMappers.vehicleDocumentToMap(context, d, myDeviceId, uid, c)
        }
        queueCol(COL_USED_PARTS, dao.getAllUsedCarPartsImmediate(), { it.id.toString() }) { u, c ->
            FirestoreMappers.usedCarPartToMap(context, u, myDeviceId, uid, c)
        }

        ops.chunked(300).forEach { chunk ->
            val batch = firestore.batch()
            chunk.forEach { op ->
                when (op) {
                    is BatchOp.Create -> batch.set(op.ref, op.data)
                    is BatchOp.Update -> batch.update(op.ref, op.data)
                    is BatchOp.Delete -> batch.delete(op.ref)
                }
            }
            batch.commit().await()
        }

        if (markWorkspaceInitialized) {
            workspaceRef().update(
                mapOf(
                    "initialized" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
        _syncStatus.value = _syncStatus.value.copy(
            lastSyncedAtMs = System.currentTimeMillis(),
            pendingError = null
        )
    }

    // --- CloudSyncBridge Implementation (FIFO-Serialized Real-Time Pushes) ---

    override fun onVehicleUpserted(vehicle: Vehicle) {
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_VEHICLES,
                vehicle.id,
                { FirestoreMappers.vehicleToMap(context, vehicle, myDeviceId, uid, true) },
                { FirestoreMappers.vehicleToMap(context, vehicle, myDeviceId, uid, false) }
            )
        }
    }

    override fun onVehicleDeleted(vehicleId: String) {
        enqueueWrite {
            deleteDocument(COL_VEHICLES, vehicleId)
            deleteWhereEquals(COL_VEHICLE_PHOTOS, "vehicleId", vehicleId)
            deleteWhereEquals(COL_VEHICLE_DOCS, "vehicleId", vehicleId)
            deleteWhereEquals(COL_USED_PARTS, "vehicleId", vehicleId)
            deleteWhereEquals(COL_REQUIREMENTS, "vehicleId", vehicleId)
            deleteWhereEquals(COL_ESTIMATE_ITEMS, "vehicleId", vehicleId)
            deleteWhereEquals(COL_ESTIMATES, "vehicleId", vehicleId)
            deleteWhereEquals(COL_RECEIVING_LOGS, "vehicleId", vehicleId)
            deleteWhereEquals(COL_PO_ITEMS, "vehicleId", vehicleId)
            deleteWhereEquals(COL_PART_RETURNS, "vehicleId", vehicleId)
            deleteWhereEquals(COL_EXPENSES, "vehicleId", vehicleId)
            deleteWhereEquals(COL_PAYMENTS, "vehicleId", vehicleId)
            deleteWhereEquals(COL_UPLOADED_BATCHES, "vehicleId", vehicleId)
        }
    }

    override fun onVehiclePhotoUpserted(photo: VehiclePhoto) {
        if (photo.id <= 0L) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_VEHICLE_PHOTOS,
                photo.id.toString(),
                { FirestoreMappers.vehiclePhotoToMap(context, photo, myDeviceId, uid, true) },
                { FirestoreMappers.vehiclePhotoToMap(context, photo, myDeviceId, uid, false) }
            )
        }
    }

    override fun onVehiclePhotoDeleted(photoId: Long) {
        if (photoId <= 0L) return
        enqueueWrite { deleteDocument(COL_VEHICLE_PHOTOS, photoId.toString()) }
    }

    override fun onOemPartUpserted(part: OemPart) {
        if (part.id <= 0L) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_OEM_PARTS,
                part.id.toString(),
                { FirestoreMappers.oemPartToMap(context, part, myDeviceId, uid, true) },
                { FirestoreMappers.oemPartToMap(context, part, myDeviceId, uid, false) }
            )
        }
    }

    override fun onOemPartsUpserted(parts: List<OemPart>) {
        val valid = parts.filter { it.id > 0L }
        if (valid.isEmpty()) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeBatchDocuments(
                COL_OEM_PARTS,
                valid.map { part ->
                    part.id.toString() to (
                        { FirestoreMappers.oemPartToMap(context, part, myDeviceId, uid, true) } to
                            { FirestoreMappers.oemPartToMap(context, part, myDeviceId, uid, false) }
                        )
                }
            )
        }
    }

    override fun onOemPartDeleted(partId: Long) {
        if (partId <= 0L) return
        enqueueWrite { deleteDocument(COL_OEM_PARTS, partId.toString()) }
    }

    override fun onEstimateUpserted(estimate: Estimate, items: List<EstimateItem>) {
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_ESTIMATES,
                estimate.id,
                { FirestoreMappers.estimateToMap(estimate, myDeviceId, uid, true) },
                { FirestoreMappers.estimateToMap(estimate, myDeviceId, uid, false) }
            )
            val newIds = items.map { it.id.toString() }.toSet()
            val existingRemote = runCatching {
                subCol(COL_ESTIMATE_ITEMS).whereEqualTo("estimateId", estimate.id).get().await()
            }.getOrNull()
            val obsoleteIds = existingRemote?.documents.orEmpty()
                .map { it.id }
                .filter { it !in newIds }
            if (obsoleteIds.isNotEmpty()) {
                deleteBatchDocuments(COL_ESTIMATE_ITEMS, obsoleteIds)
            }
            val validItems = items.filter { it.id > 0L }
            if (validItems.isNotEmpty()) {
                writeBatchDocuments(
                    COL_ESTIMATE_ITEMS,
                    validItems.map { item ->
                        item.id.toString() to (
                            { FirestoreMappers.estimateItemToMap(item, myDeviceId, uid, true) } to
                                { FirestoreMappers.estimateItemToMap(item, myDeviceId, uid, false) }
                            )
                    }
                )
            }
        }
    }

    override fun onEstimateDeleted(estimateId: String) {
        enqueueWrite {
            deleteDocument(COL_ESTIMATES, estimateId)
            deleteWhereEquals(COL_ESTIMATE_ITEMS, "estimateId", estimateId)
            deleteWhereEquals(COL_UPLOADED_ENTRIES, "estimateId", estimateId)
            deleteWhereEquals(COL_UPLOADED_BATCHES, "estimateId", estimateId)
        }
    }

    override fun onRequirementUpserted(req: VehiclePartRequirement) {
        if (req.id <= 0L) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_REQUIREMENTS,
                req.id.toString(),
                { FirestoreMappers.requirementToMap(req, myDeviceId, uid, true) },
                { FirestoreMappers.requirementToMap(req, myDeviceId, uid, false) }
            )
        }
    }

    override fun onRequirementsUpserted(reqs: List<VehiclePartRequirement>) {
        val valid = reqs.filter { it.id > 0L }
        if (valid.isEmpty()) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeBatchDocuments(
                COL_REQUIREMENTS,
                valid.map { req ->
                    req.id.toString() to (
                        { FirestoreMappers.requirementToMap(req, myDeviceId, uid, true) } to
                            { FirestoreMappers.requirementToMap(req, myDeviceId, uid, false) }
                        )
                }
            )
        }
    }

    override fun onRequirementDeleted(reqId: Long) {
        if (reqId <= 0L) return
        enqueueWrite { deleteDocument(COL_REQUIREMENTS, reqId.toString()) }
    }

    override fun onRequirementsDeleted(reqIds: List<Long>) {
        val valid = reqIds.filter { it > 0L }.map { it.toString() }
        if (valid.isEmpty()) return
        enqueueWrite { deleteBatchDocuments(COL_REQUIREMENTS, valid) }
    }

    override fun onReceivingLogUpserted(log: PartReceivingLog) {
        if (log.id <= 0L) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_RECEIVING_LOGS,
                log.id.toString(),
                { FirestoreMappers.receivingLogToMap(context, log, myDeviceId, uid, true) },
                { FirestoreMappers.receivingLogToMap(context, log, myDeviceId, uid, false) }
            )
        }
    }

    override fun onReceivingLogsUpserted(logs: List<PartReceivingLog>) {
        val valid = logs.filter { it.id > 0L }
        if (valid.isEmpty()) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeBatchDocuments(
                COL_RECEIVING_LOGS,
                valid.map { log ->
                    log.id.toString() to (
                        { FirestoreMappers.receivingLogToMap(context, log, myDeviceId, uid, true) } to
                            { FirestoreMappers.receivingLogToMap(context, log, myDeviceId, uid, false) }
                        )
                }
            )
        }
    }

    override fun onSupplierUpserted(supplier: Supplier) {
        if (supplier.id <= 0L) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_SUPPLIERS,
                supplier.id.toString(),
                { FirestoreMappers.supplierToMap(supplier, myDeviceId, uid, true) },
                { FirestoreMappers.supplierToMap(supplier, myDeviceId, uid, false) }
            )
        }
    }

    override fun onSupplierDeleted(supplierId: Long) {
        if (supplierId <= 0L) return
        enqueueWrite { deleteDocument(COL_SUPPLIERS, supplierId.toString()) }
    }

    override fun onPurchaseOrderUpserted(po: PurchaseOrder, items: List<PurchaseOrderItem>) {
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_PURCHASE_ORDERS,
                po.id,
                { FirestoreMappers.purchaseOrderToMap(po, myDeviceId, uid, true) },
                { FirestoreMappers.purchaseOrderToMap(po, myDeviceId, uid, false) }
            )
            val validItems = items.filter { it.id > 0L }
            if (validItems.isNotEmpty()) {
                writeBatchDocuments(
                    COL_PO_ITEMS,
                    validItems.map { item ->
                        item.id.toString() to (
                            { FirestoreMappers.poItemToMap(item, myDeviceId, uid, true) } to
                                { FirestoreMappers.poItemToMap(item, myDeviceId, uid, false) }
                            )
                    }
                )
            }
        }
    }

    override fun onPurchaseOrderDeleted(poId: String) {
        enqueueWrite {
            deleteDocument(COL_PURCHASE_ORDERS, poId)
            deleteWhereEquals(COL_PO_ITEMS, "poId", poId)
        }
    }

    override fun onExpenseUpserted(expense: Expense) {
        if (expense.id <= 0L) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_EXPENSES,
                expense.id.toString(),
                { FirestoreMappers.expenseToMap(context, expense, myDeviceId, uid, true) },
                { FirestoreMappers.expenseToMap(context, expense, myDeviceId, uid, false) }
            )
        }
    }

    override fun onExpenseDeleted(expenseId: Long) {
        if (expenseId <= 0L) return
        enqueueWrite { deleteDocument(COL_EXPENSES, expenseId.toString()) }
    }

    override fun onPaymentUpserted(payment: CustomerPayment) {
        if (payment.id <= 0L) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_PAYMENTS,
                payment.id.toString(),
                { FirestoreMappers.paymentToMap(payment, myDeviceId, uid, true) },
                { FirestoreMappers.paymentToMap(payment, myDeviceId, uid, false) }
            )
        }
    }

    override fun onPaymentDeleted(paymentId: Long) {
        if (paymentId <= 0L) return
        enqueueWrite { deleteDocument(COL_PAYMENTS, paymentId.toString()) }
    }

    override fun onPartReturnUpserted(partReturn: PartReturn) {
        if (partReturn.id <= 0L) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_PART_RETURNS,
                partReturn.id.toString(),
                { FirestoreMappers.partReturnToMap(partReturn, myDeviceId, uid, true) },
                { FirestoreMappers.partReturnToMap(partReturn, myDeviceId, uid, false) }
            )
        }
    }

    override fun onUploadedBatchUpserted(batch: UploadedPartsBatch, entries: List<UploadedPartEntry>) {
        if (batch.id <= 0L) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_UPLOADED_BATCHES,
                batch.id.toString(),
                { FirestoreMappers.uploadedBatchToMap(batch, myDeviceId, uid, true) },
                { FirestoreMappers.uploadedBatchToMap(batch, myDeviceId, uid, false) }
            )
            val validEntries = entries.filter { it.id > 0L }
            if (validEntries.isNotEmpty()) {
                writeBatchDocuments(
                    COL_UPLOADED_ENTRIES,
                    validEntries.map { entry ->
                        entry.id.toString() to (
                            { FirestoreMappers.uploadedEntryToMap(entry, myDeviceId, uid, true) } to
                                { FirestoreMappers.uploadedEntryToMap(entry, myDeviceId, uid, false) }
                            )
                    }
                )
            }
        }
    }

    override fun onUploadedBatchDeleted(batchId: Long) {
        if (batchId <= 0L) return
        enqueueWrite {
            deleteDocument(COL_UPLOADED_BATCHES, batchId.toString())
            deleteWhereEquals(COL_UPLOADED_ENTRIES, "batchId", batchId)
        }
    }

    override fun onUploadedEntryDeleted(entryId: Long) {
        if (entryId <= 0L) return
        enqueueWrite { deleteDocument(COL_UPLOADED_ENTRIES, entryId.toString()) }
    }

    override fun onInventoryUpserted(item: InventoryStockItem) {
        if (item.id <= 0L) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_INVENTORY,
                item.id.toString(),
                { FirestoreMappers.inventoryToMap(context, item, myDeviceId, uid, true) },
                { FirestoreMappers.inventoryToMap(context, item, myDeviceId, uid, false) }
            )
        }
    }

    override fun onInventoryListUpserted(items: List<InventoryStockItem>) {
        val valid = items.filter { it.id > 0L }
        if (valid.isEmpty()) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeBatchDocuments(
                COL_INVENTORY,
                valid.map { item ->
                    item.id.toString() to (
                        { FirestoreMappers.inventoryToMap(context, item, myDeviceId, uid, true) } to
                            { FirestoreMappers.inventoryToMap(context, item, myDeviceId, uid, false) }
                        )
                }
            )
        }
    }

    override fun onInventoryDeleted(itemId: Long) {
        if (itemId <= 0L) return
        enqueueWrite { deleteDocument(COL_INVENTORY, itemId.toString()) }
    }

    override fun onDeletedVehicleUpserted(record: DeletedVehicleRecord) {
        if (record.archiveId <= 0L) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_DELETED_VEHICLES,
                record.archiveId.toString(),
                { FirestoreMappers.deletedVehicleToMap(context, record, myDeviceId, uid, true) },
                { FirestoreMappers.deletedVehicleToMap(context, record, myDeviceId, uid, false) }
            )
        }
    }

    override fun onDeletedVehicleRemoved(archiveId: Long) {
        if (archiveId <= 0L) return
        enqueueWrite { deleteDocument(COL_DELETED_VEHICLES, archiveId.toString()) }
    }

    override fun onDeletedPartUpserted(record: DeletedPartRecord) {
        if (record.archiveId <= 0L) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_DELETED_PARTS,
                record.archiveId.toString(),
                { FirestoreMappers.deletedPartToMap(context, record, myDeviceId, uid, true) },
                { FirestoreMappers.deletedPartToMap(context, record, myDeviceId, uid, false) }
            )
        }
    }

    override fun onDeletedPartsUpserted(records: List<DeletedPartRecord>) {
        val valid = records.filter { it.archiveId > 0L }
        if (valid.isEmpty()) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeBatchDocuments(
                COL_DELETED_PARTS,
                valid.map { record ->
                    record.archiveId.toString() to (
                        { FirestoreMappers.deletedPartToMap(context, record, myDeviceId, uid, true) } to
                            { FirestoreMappers.deletedPartToMap(context, record, myDeviceId, uid, false) }
                        )
                }
            )
        }
    }

    override fun onDeletedPartRemoved(archiveId: Long) {
        if (archiveId <= 0L) return
        enqueueWrite { deleteDocument(COL_DELETED_PARTS, archiveId.toString()) }
    }

    override fun onDeletedEstimateUpserted(record: DeletedEstimateRecord) {
        if (record.archiveId <= 0L) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_DELETED_ESTIMATES,
                record.archiveId.toString(),
                { FirestoreMappers.deletedEstimateToMap(record, myDeviceId, uid, true) },
                { FirestoreMappers.deletedEstimateToMap(record, myDeviceId, uid, false) }
            )
        }
    }

    override fun onDeletedEstimateRemoved(archiveId: Long) {
        if (archiveId <= 0L) return
        enqueueWrite { deleteDocument(COL_DELETED_ESTIMATES, archiveId.toString()) }
    }

    override fun onVehicleDocUpserted(doc: VehicleDocument) {
        if (doc.id <= 0L) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_VEHICLE_DOCS,
                doc.id.toString(),
                { FirestoreMappers.vehicleDocumentToMap(context, doc, myDeviceId, uid, true) },
                { FirestoreMappers.vehicleDocumentToMap(context, doc, myDeviceId, uid, false) }
            )
        }
    }

    override fun onVehicleDocDeleted(docId: Long) {
        if (docId <= 0L) return
        enqueueWrite { deleteDocument(COL_VEHICLE_DOCS, docId.toString()) }
    }

    override fun onUsedPartUpserted(part: UsedCarPart) {
        if (part.id <= 0L) return
        enqueueWrite {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@enqueueWrite
            writeDocument(
                COL_USED_PARTS,
                part.id.toString(),
                { FirestoreMappers.usedCarPartToMap(context, part, myDeviceId, uid, true) },
                { FirestoreMappers.usedCarPartToMap(context, part, myDeviceId, uid, false) }
            )
        }
    }

    override fun onUsedPartDeleted(partId: Long) {
        if (partId <= 0L) return
        enqueueWrite { deleteDocument(COL_USED_PARTS, partId.toString()) }
    }

    override fun onFullRestoreCompleted() {
        enqueueWrite {
            lifecycleMutex.withLock {
                runCatching {
                    _syncStatus.value = _syncStatus.value.copy(status = SyncStatusKind.SYNCING, pendingError = null)
                    uploadFullLocalDatabaseToCloud(markWorkspaceInitialized = true, replaceRemote = true)
                    _syncStatus.value = _syncStatus.value.copy(
                        status = SyncStatusKind.LIVE_SYNCED,
                        lastSyncedAtMs = System.currentTimeMillis(),
                        pendingError = null
                    )
                }.onFailure {
                    handleFirestoreError(it as? Exception ?: RuntimeException(it), "onFullRestoreCompleted", "workspaces/$WORKSPACE_ID")
                    _syncStatus.value = _syncStatus.value.copy(
                        status = SyncStatusKind.ERROR,
                        pendingError = it.localizedMessage ?: "Cloud backup sync failed"
                    )
                }
            }
        }
    }

    override fun onTrashCleared() {
        enqueueWrite {
            clearEntireCollection(COL_DELETED_VEHICLES)
            clearEntireCollection(COL_DELETED_PARTS)
            clearEntireCollection(COL_DELETED_ESTIMATES)
        }
    }

    private suspend fun clearEntireCollection(colName: String) {
        runCatching {
            val snap = subCol(colName).get().await()
            snap.documents.chunked(350).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { d ->
                    batch.delete(d.reference)
                    cloudKnownKeys.remove("$colName/${d.id}")
                }
                batch.commit().await()
            }
        }
    }

    private fun handleFirestoreError(exception: Exception, operationType: String, path: String) {
        if (exception is CancellationException) throw exception
        val auth = FirebaseAuth.getInstance()
        val logJson = JSONObject().apply {
            put("error", exception.message ?: exception.javaClass.simpleName)
            put("operationType", operationType)
            put("path", path)
            put("userId", auth.currentUser?.uid ?: "unauthenticated")
            put("email", auth.currentUser?.email ?: "")
            put("deviceId", myDeviceId)
        }
        Log.e(TAG, "Firestore operation error: $logJson", exception)
    }

    private fun reconciledKey(): String = "reconciled_$WORKSPACE_ID"

    companion object {
        private const val TAG = "AkmFirestoreSync"
        private const val KEY_DEVICE_ID = "akm_device_uuid"
        const val WORKSPACE_ID = "ak_motors_main"
        const val DEFAULT_ADMIN_EMAIL = "awaiskha31@gmail.com"
        const val DEFAULT_MAX_DEVICES = 15

        const val COL_WORKSPACES = "workspaces"
        const val COL_DEVICES = "devices"
        const val COL_INVITES = "invites"
        const val COL_MEMBERS = "members"
        const val COL_VEHICLES = "vehicles"
        const val COL_VEHICLE_PHOTOS = "vehicle_photos"
        const val COL_OEM_PARTS = "oem_parts"
        const val COL_ESTIMATES = "estimates"
        const val COL_ESTIMATE_ITEMS = "estimate_items"
        const val COL_REQUIREMENTS = "vehicle_part_requirements"
        const val COL_RECEIVING_LOGS = "part_receiving_logs"
        const val COL_SUPPLIERS = "suppliers"
        const val COL_PURCHASE_ORDERS = "purchase_orders"
        const val COL_PO_ITEMS = "purchase_order_items"
        const val COL_EXPENSES = "expenses"
        const val COL_PAYMENTS = "customer_payments"
        const val COL_PART_RETURNS = "part_returns"
        const val COL_UPLOADED_BATCHES = "uploaded_parts_batches"
        const val COL_UPLOADED_ENTRIES = "uploaded_parts_entries"
        const val COL_INVENTORY = "physical_inventory"
        const val COL_DELETED_VEHICLES = "deleted_vehicles"
        const val COL_DELETED_PARTS = "deleted_parts"
        const val COL_DELETED_ESTIMATES = "deleted_estimates"
        const val COL_VEHICLE_DOCS = "vehicle_documents"
        const val COL_USED_PARTS = "used_car_parts"
    }
}
