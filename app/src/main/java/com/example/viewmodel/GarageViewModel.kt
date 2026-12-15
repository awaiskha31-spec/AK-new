package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.ai.AiRepository
import com.example.ai.FirebaseAiRepository
import com.example.cloud.AuthRepository
import com.example.cloud.CloudSyncStatus
import com.example.cloud.FirestoreSyncManager
import com.example.cloud.GoogleSignInResult
import com.example.cloud.WorkspaceDeviceUi
import com.example.cloud.WorkspaceInviteUi
import com.example.data.database.AppDatabase
import com.example.data.entity.*
import com.example.data.repository.GarageRepository
import com.example.pdf.PdfGenerator
import com.google.firebase.auth.FirebaseUser
import com.example.ui.theme.AppAccentPreset
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.ThemeCustomConfig
import com.example.util.AppLockHelper
import com.example.util.BackupDatabaseCounts
import com.example.util.BackupPreview
import com.example.util.PartsDocumentHelper
import com.example.util.RtoAutofillResult
import com.example.util.RtoVehicleAutofillHelper
import com.example.util.WhatsAppHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed class Screen {
    object Dashboard : Screen()
    object VehicleList : Screen()
    data class VehicleDetail(val vehicleId: String, val initialTab: Int = 0) : Screen()
    data class AddEditVehicle(val vehicleId: String? = null) : Screen()
    data class EstimateBuilder(val vehicleId: String? = null, val estimateId: String? = null) : Screen()
    object EstimatesList : Screen()
    object PartsControl : Screen()
    object PendingParts : Screen()
    object MultiCarPendingParts : Screen()
    object OemCatalogue : Screen()
    object Suppliers : Screen()
    object PurchaseOrders : Screen()
    object Expenses : Screen()
    object Inventory : Screen()
    object RecentlyDeleted : Screen()
    object Settings : Screen()
    object Themes : Screen()
    object HelpCenter : Screen()
    data class PdfPreview(val file: File, val title: String) : Screen()
}

data class OperatorProfile(
    val name: String,
    val mobile: String
)

data class DashboardKpiStats(
    val totalVehicles: Int = 0,
    val purchasedVehicles: Int = 0,
    val underRepairVehicles: Int = 0,
    val readyForDeliveryVehicles: Int = 0,
    val deliveredVehicles: Int = 0,
    val totalVehicleInvestment: Double = 0.0,
    val totalEstimatesCount: Int = 0,
    val totalPartsRequired: Int = 0,
    val pendingParts: Int = 0,
    val orderedParts: Int = 0,
    val receivedParts: Int = 0,
    val installedParts: Int = 0,
    val monthlyExpenses: Double = 0.0,
    val totalCustomerRevenue: Double = 0.0,
    val netProfit: Double = 0.0
)

class GarageViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        const val PREF_OPERATOR_NAME = "operator_name"
        const val PREF_OPERATOR_MOBILE = "operator_mobile"

        fun normalizeMobileDigits(raw: String): String {
            val digits = raw.filter(Char::isDigit)
            return when {
                digits.length == 12 && digits.startsWith("91") -> digits.drop(2)
                digits.length == 11 && digits.startsWith("0") -> digits.drop(1)
                else -> digits.take(10)
            }
        }

        fun isValidMobileDigits(digits: String): Boolean {
            return digits.length == 10 && digits.all(Char::isDigit)
        }
    }

    private val repository: GarageRepository
    private val prefs = application.getSharedPreferences("ak_motors_prefs", Context.MODE_PRIVATE)

    // Navigation Stack
    private val _screenStack = MutableStateFlow<List<Screen>>(listOf(Screen.Dashboard))
    val currentScreen: StateFlow<Screen> = _screenStack.map { it.lastOrNull() ?: Screen.Dashboard }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Screen.Dashboard)

    // Theme Mode & Custom UI Colors
    private val _themeMode = MutableStateFlow(
        try {
            AppThemeMode.valueOf(prefs.getString("theme_mode", AppThemeMode.LIGHT_GLASS.name) ?: AppThemeMode.LIGHT_GLASS.name)
        } catch (e: Exception) {
            AppThemeMode.LIGHT_GLASS
        }
    )
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    private fun readOptionalLongPref(key: String): Long? =
        if (prefs.contains(key)) prefs.getLong(key, 0L) else null

    private val _themeCustomConfig = MutableStateFlow(
        ThemeCustomConfig(
            themeMode = _themeMode.value,
            followSystemDarkMode = prefs.getBoolean("follow_system_dark", false),
            useSystemDynamicColor = prefs.getBoolean("use_system_dynamic_color", false),
            customPrimaryArgb = readOptionalLongPref("custom_primary_argb"),
            customAccentArgb = readOptionalLongPref("custom_accent_argb"),
            tintSystemBars = prefs.getBoolean("tint_system_bars", false)
        )
    )
    val themeCustomConfig: StateFlow<ThemeCustomConfig> = _themeCustomConfig.asStateFlow()

    // Global Search Query & Inventory Low-Stock Filter Toggle
    val searchQuery = MutableStateFlow("")
    val inventoryShowLowStockOnly = MutableStateFlow(false)

    // Security & App Lock State
    private val _isAppLockEnabled = MutableStateFlow(AppLockHelper.isLockEnabled(prefs))
    val isAppLockEnabled: StateFlow<Boolean> = _isAppLockEnabled.asStateFlow()

    private val _hasPinConfigured = MutableStateFlow(AppLockHelper.hasPinConfigured(prefs))
    val hasPinConfigured: StateFlow<Boolean> = _hasPinConfigured.asStateFlow()

    private val _isBiometricEnabled = MutableStateFlow(AppLockHelper.isBiometricEnabled(prefs))
    val isBiometricEnabled: StateFlow<Boolean> = _isBiometricEnabled.asStateFlow()

    private val _lockTimeoutMs = MutableStateFlow(AppLockHelper.getLockTimeoutMs(prefs))
    val lockTimeoutMs: StateFlow<Long> = _lockTimeoutMs.asStateFlow()

    private val _isAppLocked = MutableStateFlow(AppLockHelper.isLockEnabled(prefs))
    val isAppLocked: StateFlow<Boolean> = _isAppLocked.asStateFlow()

    private var lastBackgroundTimestampMs: Long = 0L

    // Professional Backup Metadata
    private val _lastBackupTimestamp = MutableStateFlow(prefs.getLong("last_backup_timestamp", 0L))
    val lastBackupTimestamp: StateFlow<Long> = _lastBackupTimestamp.asStateFlow()

    private val _lastBackupSummary = MutableStateFlow(prefs.getString("last_backup_summary", "").orEmpty())
    val lastBackupSummary: StateFlow<String> = _lastBackupSummary.asStateFlow()

    // RTO RC & Text Autofill helper
    private val aiRepository: AiRepository = FirebaseAiRepository(application)

    // 5-Device Cloud Sync & Google Authentication
    private val authRepository = AuthRepository(application)
    private val firestoreSyncManager: FirestoreSyncManager

    val currentUser: StateFlow<FirebaseUser?> = authRepository.observeAuthState()
        .stateIn(viewModelScope, SharingStarted.Eagerly, authRepository.currentUser)

    val cloudSyncStatus: StateFlow<CloudSyncStatus>
    val workspaceDevices: StateFlow<List<WorkspaceDeviceUi>>
    val workspaceInvites: StateFlow<List<WorkspaceInviteUi>>

    private val _isSigningIn = MutableStateFlow(false)
    val isSigningIn: StateFlow<Boolean> = _isSigningIn.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private var autoSignInAttempted = false

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private fun readOperatorProfileFromPrefs(): OperatorProfile? {
        val name = prefs.getString(PREF_OPERATOR_NAME, "").orEmpty().trim()
        val mobile = normalizeMobileDigits(prefs.getString(PREF_OPERATOR_MOBILE, "").orEmpty())
        return if (name.length >= 2 && isValidMobileDigits(mobile)) {
            OperatorProfile(name = name, mobile = mobile)
        } else {
            null
        }
    }

    private val _operatorProfile = MutableStateFlow(readOperatorProfileFromPrefs())
    val operatorProfile: StateFlow<OperatorProfile?> = _operatorProfile.asStateFlow()

    init {
        val db = AppDatabase.getDatabase(application)
        repository = GarageRepository(db, db.garageDao())
        firestoreSyncManager = FirestoreSyncManager(application, db)
        repository.attachSyncBridge(firestoreSyncManager)
        cloudSyncStatus = firestoreSyncManager.syncStatus
        workspaceDevices = firestoreSyncManager.workspaceDevices
        workspaceInvites = firestoreSyncManager.workspaceInvites

        _operatorProfile.value?.let { op ->
            firestoreSyncManager.setOperatorLabel(op.name, op.mobile)
        }

        viewModelScope.launch {
            currentUser.collectLatest { user ->
                if (user != null) {
                    firestoreSyncManager.connectForUser(user)
                } else {
                    firestoreSyncManager.detachAllListeners()
                }
            }
        }
    }

    fun saveOperatorProfile(rawName: String, rawMobile: String): Result<OperatorProfile> {
        val cleanName = rawName.trim().replace(Regex("\\s+"), " ")
        val cleanMobile = normalizeMobileDigits(rawMobile)
        if (cleanName.length < 2) {
            return Result.failure(IllegalArgumentException("Please enter staff / owner full name (min 2 letters)"))
        }
        if (!isValidMobileDigits(cleanMobile)) {
            return Result.failure(IllegalArgumentException("Please enter a valid 10-digit mobile number"))
        }
        prefs.edit()
            .putString(PREF_OPERATOR_NAME, cleanName)
            .putString(PREF_OPERATOR_MOBILE, cleanMobile)
            .apply()
        val profile = OperatorProfile(name = cleanName, mobile = cleanMobile)
        _operatorProfile.value = profile
        firestoreSyncManager.setOperatorLabel(cleanName, cleanMobile)
        return Result.success(profile)
    }

    fun signOutOperator() {
        prefs.edit()
            .remove(PREF_OPERATOR_NAME)
            .remove(PREF_OPERATOR_MOBILE)
            .apply()
        _operatorProfile.value = null
        _screenStack.value = listOf(Screen.Dashboard)
    }

    fun attemptAutoSignIn(activityContext: Context) {
        if (autoSignInAttempted || authRepository.currentUser != null || _isSigningIn.value) return
        autoSignInAttempted = true
        viewModelScope.launch {
            _isSigningIn.value = true
            try {
                val repoWithActivity = AuthRepository(activityContext)
                when (val res = repoWithActivity.attemptSilentSignIn()) {
                    is GoogleSignInResult.Success -> {
                        _authError.value = null
                        firestoreSyncManager.connectForUser(res.user)
                    }
                    is GoogleSignInResult.Error -> Unit
                    GoogleSignInResult.Cancelled -> Unit
                }
            } finally {
                _isSigningIn.value = false
            }
        }
    }

    fun signInWithGoogle(activityContext: Context) {
        if (_isSigningIn.value) return
        viewModelScope.launch {
            _isSigningIn.value = true
            _authError.value = null
            try {
                when (val res = authRepository.signInWithGoogle(activityContext)) {
                    is GoogleSignInResult.Success -> {
                        _authError.value = null
                        firestoreSyncManager.connectForUser(res.user)
                    }
                    is GoogleSignInResult.Cancelled -> Unit
                    is GoogleSignInResult.Error -> {
                        _authError.value = res.message
                    }
                }
            } finally {
                _isSigningIn.value = false
            }
        }
    }

    fun clearAuthError() {
        _authError.value = null
    }

    fun syncNow(onComplete: (() -> Unit)? = null) {
        firestoreSyncManager.syncNow(onComplete)
    }

    fun signOut(onDone: (() -> Unit)? = null) {
        viewModelScope.launch {
            withContext(NonCancellable) {
                authRepository.signOut {
                    firestoreSyncManager.detachAllListeners()
                }
            }
            onDone?.invoke()
        }
    }

    fun inviteTeamMember(
        email: String,
        displayName: String,
        role: String = "STAFF",
        onResult: (Result<Unit>) -> Unit
    ) {
        viewModelScope.launch {
            val res = firestoreSyncManager.inviteTeamMember(email, displayName, role)
            onResult(res)
        }
    }

    fun removeTeamInvite(emailKey: String, onResult: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            val res = firestoreSyncManager.removeTeamInvite(emailKey)
            onResult(res)
        }
    }

    fun setDeviceAuthorization(deviceId: String, authorized: Boolean, onResult: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            val res = firestoreSyncManager.setDeviceAuthorization(deviceId, authorized)
            onResult(res)
        }
    }

    fun removeDevice(deviceId: String, onResult: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            val res = firestoreSyncManager.removeDevice(deviceId)
            onResult(res)
        }
    }

    fun refreshAppData(onComplete: (() -> Unit)? = null) {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                withContext(Dispatchers.IO) {
                    repository.refreshDatabase()
                }
                if (currentUser.value != null) {
                    firestoreSyncManager.syncNow()
                }
                delay(240)
            } finally {
                _isRefreshing.value = false
                onComplete?.invoke()
            }
        }
    }

    // Repository Data Streams
    val vehicles: StateFlow<List<Vehicle>> = repository.allActiveVehicles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val archivedVehicles: StateFlow<List<Vehicle>> = repository.archivedVehicles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val oemParts: StateFlow<List<OemPart>> = repository.allOemParts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val estimates: StateFlow<List<Estimate>> = repository.allEstimates
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val requirements: StateFlow<List<VehiclePartRequirement>> = repository.allRequirements
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val receivingLogs: StateFlow<List<PartReceivingLog>> = repository.allReceivingLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val suppliers: StateFlow<List<Supplier>> = repository.allSuppliers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val purchaseOrders: StateFlow<List<PurchaseOrder>> = repository.allPurchaseOrders
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val expenses: StateFlow<List<Expense>> = repository.allExpenses
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val customerPayments: StateFlow<List<CustomerPayment>> = repository.allCustomerPayments
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val partReturns: StateFlow<List<PartReturn>> = repository.allPartReturns
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val uploadedBatches: StateFlow<List<UploadedPartsBatch>> = repository.allUploadedBatches
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val uploadedEntries: StateFlow<List<UploadedPartEntry>> = repository.allUploadedEntries
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val physicalInventory: StateFlow<List<InventoryStockItem>> = repository.allPhysicalInventory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val lowStockItems: StateFlow<List<InventoryStockItem>> = physicalInventory
        .map { list ->
            list.filter { it.stockQuantity <= it.minStockAlert }
                .sortedBy { it.stockQuantity }
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val deletedVehicles: StateFlow<List<DeletedVehicleRecord>> = repository.allDeletedVehicles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val deletedParts: StateFlow<List<DeletedPartRecord>> = repository.allDeletedParts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val deletedEstimates: StateFlow<List<DeletedEstimateRecord>> = repository.allDeletedEstimates
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allUsedCarParts: StateFlow<List<UsedCarPart>> = repository.allUsedCarParts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Live Dashboard KPI calculation offloaded to Dispatchers.Default for smooth 60fps UI
    val dashboardStats: StateFlow<DashboardKpiStats> = combine(
        vehicles,
        requirements,
        expenses,
        customerPayments,
        estimates
    ) { vList, reqList, expList, payList, estList ->
        val totalVehicles = vList.size
        val purchased = vList.count { it.repairStatus == "Purchased" }
        val underRepair = vList.count {
            it.repairStatus in listOf("Repair Started", "Inspection Pending", "Estimate Pending", "Parts Pending")
        }
        val ready = vList.count { it.repairStatus == "Ready for Delivery" || it.repairStatus == "Repair Completed" }
        val delivered = vList.count { it.repairStatus == "Delivered" }

        val vehiclePurchaseCost = vList.sumOf { it.purchaseAmount }
        val totalExpensesAmount = expList.sumOf { it.amount }
        val totalInvestment = vehiclePurchaseCost + totalExpensesAmount

        val totalReqQty = reqList.sumOf { it.requiredQuantity }
        val pendingQty = reqList.sumOf { (it.requiredQuantity - it.receivedQuantity).coerceAtLeast(0) }
        val orderedQty = reqList.sumOf { it.orderedQuantity }
        val receivedQty = reqList.sumOf { it.receivedQuantity }
        val installedQty = reqList.sumOf { it.installedQuantity }

        val totalRevenue = payList.sumOf { it.amount }
        val netProfit = totalRevenue - totalInvestment

        DashboardKpiStats(
            totalVehicles = totalVehicles,
            purchasedVehicles = purchased,
            underRepairVehicles = underRepair,
            readyForDeliveryVehicles = ready,
            deliveredVehicles = delivered,
            totalVehicleInvestment = totalInvestment,
            totalEstimatesCount = estList.size,
            totalPartsRequired = totalReqQty,
            pendingParts = pendingQty,
            orderedParts = orderedQty,
            receivedParts = receivedQty,
            installedParts = installedQty,
            monthlyExpenses = totalExpensesAmount,
            totalCustomerRevenue = totalRevenue,
            netProfit = netProfit
        )
    }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardKpiStats())

    // Navigation Methods (Prevents unbounded stack growth & lag)
    fun navigateTo(screen: Screen) {
        _screenStack.update { current ->
            if (current.lastOrNull() == screen) current else current + screen
        }
    }

    fun navigateToTab(screen: Screen) {
        _screenStack.update {
            if (screen is Screen.Dashboard) listOf(Screen.Dashboard) else listOf(Screen.Dashboard, screen)
        }
    }

    fun navigateBack(): Boolean {
        if (_screenStack.value.size > 1) {
            _screenStack.update { it.dropLast(1) }
            return true
        }
        return false
    }

    fun setThemeMode(mode: AppThemeMode) {
        _themeMode.value = mode
        _themeCustomConfig.update { it.copy(themeMode = mode) }
        prefs.edit().putString("theme_mode", mode.name).apply()
    }

    fun setFollowSystemDarkMode(enabled: Boolean) {
        _themeCustomConfig.update { it.copy(followSystemDarkMode = enabled) }
        prefs.edit().putBoolean("follow_system_dark", enabled).apply()
    }

    fun setUseSystemDynamicColor(enabled: Boolean) {
        _themeCustomConfig.update { it.copy(useSystemDynamicColor = enabled) }
        prefs.edit().putBoolean("use_system_dynamic_color", enabled).apply()
    }

    fun setCustomPrimaryColor(argb: Long?) {
        _themeCustomConfig.update { it.copy(customPrimaryArgb = argb) }
        prefs.edit().apply {
            if (argb == null) remove("custom_primary_argb") else putLong("custom_primary_argb", argb)
        }.apply()
    }

    fun setCustomAccentColor(argb: Long?) {
        _themeCustomConfig.update { it.copy(customAccentArgb = argb) }
        prefs.edit().apply {
            if (argb == null) remove("custom_accent_argb") else putLong("custom_accent_argb", argb)
        }.apply()
    }

    fun applyAccentPreset(preset: AppAccentPreset) {
        _themeCustomConfig.update {
            it.copy(
                customPrimaryArgb = preset.primaryArgb,
                customAccentArgb = preset.accentArgb
            )
        }
        prefs.edit().apply {
            if (preset.primaryArgb == null) remove("custom_primary_argb") else putLong("custom_primary_argb", preset.primaryArgb)
            if (preset.accentArgb == null) remove("custom_accent_argb") else putLong("custom_accent_argb", preset.accentArgb)
        }.apply()
    }

    fun setTintSystemBars(enabled: Boolean) {
        _themeCustomConfig.update { it.copy(tintSystemBars = enabled) }
        prefs.edit().putBoolean("tint_system_bars", enabled).apply()
    }

    fun resetCustomColorsToDefault() {
        _themeCustomConfig.update {
            it.copy(
                useSystemDynamicColor = false,
                customPrimaryArgb = null,
                customAccentArgb = null,
                tintSystemBars = false
            )
        }
        prefs.edit()
            .putBoolean("use_system_dynamic_color", false)
            .putBoolean("tint_system_bars", false)
            .remove("custom_primary_argb")
            .remove("custom_accent_argb")
            .apply()
    }

    fun reloadPreferencesFromStorage() {
        val restoredMode = try {
            AppThemeMode.valueOf(
                prefs.getString("theme_mode", AppThemeMode.LIGHT_GLASS.name) ?: AppThemeMode.LIGHT_GLASS.name
            )
        } catch (_: Exception) {
            AppThemeMode.LIGHT_GLASS
        }
        _themeMode.value = restoredMode
        _themeCustomConfig.value = ThemeCustomConfig(
            themeMode = restoredMode,
            followSystemDarkMode = prefs.getBoolean("follow_system_dark", false),
            useSystemDynamicColor = prefs.getBoolean("use_system_dynamic_color", false),
            customPrimaryArgb = readOptionalLongPref("custom_primary_argb"),
            customAccentArgb = readOptionalLongPref("custom_accent_argb"),
            tintSystemBars = prefs.getBoolean("tint_system_bars", false)
        )
        _lockTimeoutMs.value = AppLockHelper.getLockTimeoutMs(prefs)
        val restoredOp = readOperatorProfileFromPrefs()
        _operatorProfile.value = restoredOp
        if (restoredOp != null) {
            firestoreSyncManager.setOperatorLabel(restoredOp.name, restoredOp.mobile)
        }
    }

    // Vehicle Specific Queries
    fun getVehicleById(vehicleId: String): Flow<Vehicle?> = repository.getVehicleById(vehicleId)
    fun getPhotosForVehicle(vehicleId: String): Flow<List<VehiclePhoto>> = repository.getPhotosForVehicle(vehicleId)
    fun getRequirementsForVehicle(vehicleId: String): Flow<List<VehiclePartRequirement>> = repository.getRequirementsForVehicle(vehicleId)
    fun getEstimatesForVehicle(vehicleId: String): Flow<List<Estimate>> = repository.getEstimatesForVehicle(vehicleId)
    fun getExpensesForVehicle(vehicleId: String): Flow<List<Expense>> = repository.getExpensesForVehicle(vehicleId)
    fun getPaymentsForVehicle(vehicleId: String): Flow<List<CustomerPayment>> = repository.getPaymentsForVehicle(vehicleId)
    fun getReceivingLogsForVehicle(vehicleId: String): Flow<List<PartReceivingLog>> = repository.getReceivingLogsForVehicle(vehicleId)
    fun getDocumentsForVehicle(vehicleId: String): Flow<List<VehicleDocument>> = repository.getDocumentsForVehicle(vehicleId)
    fun getUsedPartsForVehicle(vehicleId: String): Flow<List<UsedCarPart>> = repository.getUsedPartsForVehicle(vehicleId)
    fun getEstimateItemsForVehicle(vehicleId: String): Flow<List<EstimateItem>> = repository.getEstimateItemsForVehicle(vehicleId)
    suspend fun getRequirementsForVehicleImmediate(vehicleId: String): List<VehiclePartRequirement> =
        repository.getRequirementsForVehicleImmediate(vehicleId)

    // Vehicle Operations
    fun saveVehicle(vehicle: Vehicle, onComplete: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.insertVehicle(vehicle)
            withContext(Dispatchers.Main) { onComplete() }
        }
    }

    fun saveNewVehicle(vehicle: Vehicle, onComplete: (Vehicle) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = repository.saveNewVehicleSafe(vehicle)
            withContext(Dispatchers.Main) { onComplete(saved) }
        }
    }

    suspend fun checkDuplicateRegistration(regNo: String): Vehicle? {
        return repository.getVehicleByRegNo(regNo)
    }

    fun updateVehicleStatus(vehicleId: String, newStatus: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val v = repository.getVehicleByIdImmediate(vehicleId) ?: return@launch
            repository.updateVehicle(v.copy(repairStatus = newStatus, updatedAt = System.currentTimeMillis()))
        }
    }

    fun toggleVehicleArchive(vehicleId: String, archive: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val v = repository.getVehicleByIdImmediate(vehicleId) ?: return@launch
            repository.updateVehicle(v.copy(isArchived = archive))
        }
    }

    fun addVehiclePhoto(vehicleId: String, uri: String, category: String, caption: String = "") {
        viewModelScope.launch(Dispatchers.IO) {
            repository.insertPhoto(
                VehiclePhoto(
                    vehicleId = vehicleId,
                    category = category,
                    photoUri = uri,
                    caption = caption
                )
            )
            // If vehicle has no main photo, set this as main photo
            val v = repository.getVehicleByIdImmediate(vehicleId)
            if (v != null && v.mainPhotoUri.isEmpty()) {
                repository.updateVehicle(v.copy(mainPhotoUri = uri))
            }
        }
    }

    fun setVehicleMainPhoto(vehicleId: String, uri: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val v = repository.getVehicleByIdImmediate(vehicleId) ?: return@launch
            repository.updateVehicle(v.copy(mainPhotoUri = uri))
        }
    }

    fun deleteVehiclePhoto(photo: VehiclePhoto) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deletePhoto(photo)
        }
    }

    fun deleteVehicle(vehicle: Vehicle, onDeleted: (() -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteVehicle(vehicle)
            if (onDeleted != null) {
                viewModelScope.launch(Dispatchers.Main) {
                    onDeleted()
                }
            }
        }
    }

    // Vehicle Documents Vault (RC, Aadhaar, PAN, Insurance)
    fun addVehicleDocument(doc: VehicleDocument, onComplete: (() -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.insertVehicleDocument(doc)
            if (onComplete != null) withContext(Dispatchers.Main) { onComplete() }
        }
    }

    fun updateVehicleDocument(doc: VehicleDocument, onComplete: (() -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateVehicleDocument(doc.copy(updatedAt = System.currentTimeMillis()))
            if (onComplete != null) withContext(Dispatchers.Main) { onComplete() }
        }
    }

    fun deleteVehicleDocument(doc: VehicleDocument, onComplete: (() -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteVehicleDocument(doc)
            if (onComplete != null) withContext(Dispatchers.Main) { onComplete() }
        }
    }

    // Used Car Parts Module (Strictly Isolated from PartsControl / PendingParts)
    fun addUsedCarPart(part: UsedCarPart, onComplete: (() -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.insertUsedCarPart(part)
            if (onComplete != null) withContext(Dispatchers.Main) { onComplete() }
        }
    }

    fun updateUsedCarPart(part: UsedCarPart, onComplete: (() -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateUsedCarPart(part.copy(updatedAt = System.currentTimeMillis()))
            if (onComplete != null) withContext(Dispatchers.Main) { onComplete() }
        }
    }

    fun updateUsedCarPartStatus(part: UsedCarPart, newStatus: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val today = java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.US).format(java.util.Date())
            val recDate = if (newStatus == "RECEIVED" && part.receivedDate.isBlank()) today else part.receivedDate
            repository.updateUsedCarPart(
                part.copy(
                    status = newStatus,
                    receivedDate = recDate,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    fun deleteUsedCarPart(part: UsedCarPart, onComplete: (() -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteUsedCarPart(part)
            if (onComplete != null) withContext(Dispatchers.Main) { onComplete() }
        }
    }

    // Estimate Operations
    fun saveEstimate(
        estimate: Estimate,
        items: List<EstimateItem>,
        syncRequirements: Boolean = true,
        vorPartKeys: Set<String> = emptySet(),
        clearedVorPartKeys: Set<String> = emptySet(),
        onComplete: (Estimate) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveEstimateWithItems(
                estimate = estimate,
                items = items,
                syncRequirements = syncRequirements,
                vorPartKeys = vorPartKeys,
                clearedVorPartKeys = clearedVorPartKeys
            )
            viewModelScope.launch(Dispatchers.Main) { onComplete(estimate) }
        }
    }

    fun deleteEstimate(estimate: Estimate, onDeleted: (() -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteEstimate(estimate)
            if (onDeleted != null) {
                withContext(Dispatchers.Main) { onDeleted() }
            }
        }
    }

    fun getItemsForEstimate(estimateId: String): Flow<List<EstimateItem>> = repository.getItemsForEstimate(estimateId)

    // Parts Receiving (Requirement 15)
    fun receiveParts(
        requirementId: Long,
        vehicleId: String,
        registrationNumber: String,
        partName: String,
        oemNumber: String,
        supplier: String,
        invoiceNumber: String,
        invoiceDate: String,
        actualReceivedDate: String,
        newReceivingQuantity: Int,
        purchasePrice: Double,
        partCondition: String,
        receivedBy: String,
        remarks: String,
        photoUri: String = "",
        onComplete: () -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.receivePart(
                requirementId = requirementId,
                vehicleId = vehicleId,
                registrationNumber = registrationNumber,
                partName = partName,
                oemNumber = oemNumber,
                supplier = supplier,
                invoiceNumber = invoiceNumber,
                invoiceDate = invoiceDate,
                actualReceivedDate = actualReceivedDate,
                newReceivingQuantity = newReceivingQuantity,
                purchasePrice = purchasePrice,
                partCondition = partCondition,
                receivedBy = receivedBy,
                remarks = remarks,
                photoUri = photoUri
            )
            viewModelScope.launch(Dispatchers.Main) { onComplete() }
        }
    }

    fun receiveRequirementsBatch(
        requirementIds: List<Long>,
        invoiceNumber: String = "",
        supplierOverride: String = "",
        remarks: String = "Barcode Scan Receive",
        onComplete: (Int) -> Unit = {}
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val count = repository.receiveRequirementsBatch(
                requirementIds = requirementIds,
                invoiceNumber = invoiceNumber,
                supplierOverride = supplierOverride,
                remarks = remarks
            )
            withContext(Dispatchers.Main) { onComplete(count) }
        }
    }

    // Status Tracking (Requirement 16 + Auto-Deduct Stock Feature #8)
    fun markPartInstalled(
        requirementId: Long,
        quantity: Int = 1,
        onComplete: ((GarageRepository.PartInstallOutcome?) -> Unit)? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val outcome = repository.markPartInstalled(requirementId, quantity)
            if (onComplete != null) {
                withContext(Dispatchers.Main) { onComplete(outcome) }
            }
        }
    }

    fun markPartOrdered(requirementId: Long, quantity: Int, supplier: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.markPartOrdered(requirementId, quantity, supplier)
        }
    }

    fun bulkUpdateRequirementsStatus(
        requirementIds: List<Long>,
        targetStatus: String,
        supplier: String = "",
        onComplete: (GarageRepository.BulkPartsUpdateOutcome) -> Unit = {}
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val outcome = repository.bulkUpdateRequirementsStatus(requirementIds, targetStatus, supplier)
            withContext(Dispatchers.Main) { onComplete(outcome) }
        }
    }

    fun bulkDeleteRequirements(
        requirementIds: List<Long>,
        onComplete: (Int) -> Unit = {}
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val deletedCount = repository.bulkDeleteRequirements(requirementIds)
            withContext(Dispatchers.Main) { onComplete(deletedCount) }
        }
    }

    fun adjustPartStageQuantity(
        requirementId: Long,
        stageField: String,
        delta: Int,
        onComplete: ((GarageRepository.PartInstallOutcome?) -> Unit)? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val outcome = repository.adjustPartStageQuantity(requirementId, stageField, delta)
            if (onComplete != null) {
                withContext(Dispatchers.Main) { onComplete(outcome) }
            }
        }
    }

    fun updateRequirementsSupplier(
        requirementIds: List<Long>,
        supplier: String,
        onComplete: () -> Unit = {}
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateRequirementsSupplier(requirementIds, supplier)
            withContext(Dispatchers.Main) { onComplete() }
        }
    }

    fun recordPartReturn(partReturn: PartReturn) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.recordPartReturn(partReturn)
        }
    }

    // OEM Parts Catalogue
    fun addOemPart(part: OemPart) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.insertOemPart(part)
        }
    }

    fun updateOemPart(part: OemPart) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateOemPart(part)
        }
    }

    fun updateOemPartStock(partId: Long, newStock: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateOemPartStock(partId, newStock)
        }
    }

    fun deleteOemPart(part: OemPart) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteOemPart(part)
        }
    }

    fun parseOemPartsDocument(
        context: Context,
        uri: Uri,
        onResult: (com.example.util.DocumentImportResult) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = PartsDocumentHelper.parsePartsDocumentAsync(context, uri)
            withContext(Dispatchers.Main) {
                onResult(result)
            }
        }
    }

    fun bulkUpsertOemParts(
        parts: List<OemPart>,
        onComplete: (GarageRepository.OemImportSummary) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val summary = repository.upsertOemPartsBulk(parts)
            withContext(Dispatchers.Main) {
                onComplete(summary)
            }
        }
    }

    fun exportOemCatalogueExcel(
        context: Context,
        parts: List<OemPart>,
        onGenerated: (File) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val file = PartsDocumentHelper.generateOemCatalogueExcel(context, parts)
            withContext(Dispatchers.Main) {
                onGenerated(file)
            }
        }
    }

    suspend fun getEstimateByIdImmediate(estimateId: String): Estimate? {
        return repository.getEstimateByIdImmediate(estimateId)
    }

    suspend fun getEstimateItemsImmediate(estimateId: String): List<EstimateItem> {
        return repository.getItemsForEstimateImmediate(estimateId)
    }

    // Suppliers & Purchase Orders
    fun addSupplier(supplier: Supplier) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.insertSupplier(supplier)
        }
    }

    fun updateSupplier(supplier: Supplier) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateSupplier(supplier)
        }
    }

    fun deleteSupplier(supplier: Supplier) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteSupplier(supplier)
        }
    }

    fun createPurchaseOrder(po: PurchaseOrder, items: List<PurchaseOrderItem>, onComplete: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.createPurchaseOrder(po, items)
            withContext(Dispatchers.Main) { onComplete() }
        }
    }

    fun createSplitPurchaseOrders(
        groups: List<com.example.util.SplitPoSupplierGroup>,
        expectedDeliveryDate: String = "",
        customNotes: String = "",
        markRequirementsOrdered: Boolean = true,
        onComplete: (com.example.util.CreatedSplitPoSummary) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val summary = repository.createSplitPurchaseOrders(
                groups = groups,
                expectedDeliveryDate = expectedDeliveryDate,
                customNotes = customNotes,
                markRequirementsOrdered = markRequirementsOrdered
            )
            withContext(Dispatchers.Main) { onComplete(summary) }
        }
    }

    fun updatePurchaseOrder(po: PurchaseOrder) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updatePurchaseOrder(po)
        }
    }

    fun deletePurchaseOrder(po: PurchaseOrder) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deletePurchaseOrder(po)
        }
    }

    fun generatePurchaseOrderPdf(context: Context, po: PurchaseOrder, onGenerated: (File) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val poItems = repository.getItemsForPoImmediate(po.id).ifEmpty {
                listOf(
                    PurchaseOrderItem(
                        poId = po.id,
                        vehicleId = "",
                        vehicleNumber = "Workshop Stock",
                        makeAndModel = po.supplierName,
                        partName = po.notes.ifBlank { "OEM Spare Parts Order" },
                        oemNumber = po.poNumber,
                        quantity = 1,
                        purchasePrice = po.totalAmount
                    )
                )
            }
            val file = PdfGenerator.generatePurchaseOrderPdf(context, po, poItems)
            withContext(Dispatchers.Main) { onGenerated(file) }
        }
    }

    fun shareEstimateOnWhatsApp(
        context: Context,
        estimate: Estimate,
        fallbackItems: List<EstimateItem> = emptyList(),
        extraVorKeys: Set<String> = emptySet()
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val items = repository.getItemsForEstimateImmediate(estimate.id).ifEmpty { fallbackItems }
            val reqs = repository.getRequirementsForVehicleImmediate(estimate.vehicleId)
            val vorKeys = PdfGenerator.buildVorPartKeys(reqs) + extraVorKeys
            val message = WhatsAppHelper.buildCustomerEstimateMessage(estimate, items, vorKeys)
            withContext(Dispatchers.Main) {
                WhatsAppHelper.openWhatsAppMessage(context, estimate.customerMobile, message)
            }
        }
    }

    fun sharePoOnWhatsApp(
        context: Context,
        po: PurchaseOrder,
        supplierPhone: String?
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val poItems = repository.getItemsForPoImmediate(po.id)
            val message = WhatsAppHelper.buildPurchaseOrderMessage(po, poItems)
            withContext(Dispatchers.Main) {
                WhatsAppHelper.openWhatsAppMessage(context, supplierPhone, message)
            }
        }
    }

    fun addRequirement(req: VehiclePartRequirement) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.insertRequirement(req)
        }
    }

    // Central Physical Inventory (In-Store Company-Wise Stock)
    fun addInventoryItem(item: InventoryStockItem) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.insertInventoryItem(item)
        }
    }

    fun updateInventoryItem(item: InventoryStockItem) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateInventoryItem(item)
        }
    }

    fun updateInventoryStockQty(itemId: Long, newQty: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateInventoryStockQty(itemId, newQty)
        }
    }

    fun deleteInventoryItem(item: InventoryStockItem) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteInventoryItem(item)
        }
    }

    fun bulkUpsertInventoryItems(
        items: List<InventoryStockItem>,
        onComplete: (GarageRepository.StockImportSummary) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val summary = repository.upsertInventoryStockBulk(items)
            withContext(Dispatchers.Main) { onComplete(summary) }
        }
    }

    fun exportPhysicalInventoryExcel(
        context: Context,
        items: List<InventoryStockItem>,
        companyFilter: String,
        onGenerated: (File) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val file = PartsDocumentHelper.generatePhysicalInventoryExcel(context, items, companyFilter)
            withContext(Dispatchers.Main) { onGenerated(file) }
        }
    }

    fun generatePhysicalInventoryPdf(
        context: Context,
        items: List<InventoryStockItem>,
        companyFilter: String,
        onGenerated: (File) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val file = PdfGenerator.generatePhysicalInventoryPdf(context, items, companyFilter)
            withContext(Dispatchers.Main) { onGenerated(file) }
        }
    }

    fun generateOemCataloguePdf(
        context: Context,
        parts: List<OemPart>,
        filterLabel: String,
        onGenerated: (File) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val file = PdfGenerator.generateOemCataloguePdf(context, parts, filterLabel)
            withContext(Dispatchers.Main) { onGenerated(file) }
        }
    }

    // Recently Deleted (Restore & Permanent Delete)
    fun restoreDeletedVehicle(record: DeletedVehicleRecord, onRestored: (() -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.restoreDeletedVehicle(record)
            if (onRestored != null) withContext(Dispatchers.Main) { onRestored() }
        }
    }

    fun permanentlyDeleteVehicleRecord(record: DeletedVehicleRecord) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.permanentlyDeleteVehicleRecord(record)
        }
    }

    fun restoreDeletedPart(record: DeletedPartRecord, onRestored: (() -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.restoreDeletedPart(record)
            if (onRestored != null) withContext(Dispatchers.Main) { onRestored() }
        }
    }

    fun permanentlyDeletePartRecord(record: DeletedPartRecord) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.permanentlyDeletePartRecord(record)
        }
    }

    fun restoreDeletedEstimate(record: DeletedEstimateRecord, onRestored: (() -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.restoreDeletedEstimate(record)
            if (onRestored != null) withContext(Dispatchers.Main) { onRestored() }
        }
    }

    fun permanentlyDeleteEstimateRecord(record: DeletedEstimateRecord) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.permanentlyDeleteEstimateRecord(record)
        }
    }

    fun clearAllRecentlyDeleted() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.clearAllRecentlyDeleted()
        }
    }

    // Expenses & Payments
    fun addExpense(expense: Expense) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.insertExpense(expense)
        }
    }

    fun updateExpense(expense: Expense) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateExpense(expense)
        }
    }

    fun deleteExpense(expense: Expense) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteExpense(expense)
        }
    }

    fun updateRequirement(
        req: VehiclePartRequirement,
        onComplete: ((GarageRepository.PartInstallOutcome?) -> Unit)? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val outcome = repository.updateRequirement(req)
            if (onComplete != null) {
                withContext(Dispatchers.Main) { onComplete(outcome) }
            }
        }
    }

    fun deleteRequirement(req: VehiclePartRequirement) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteRequirement(req)
        }
    }

    fun addCustomerPayment(payment: CustomerPayment) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.insertCustomerPayment(payment)
        }
    }

    // Uploaded PDF / Excel Parts List Operations (Automatic DB + Estimate Builder sync)
    fun getUploadedBatchesForEstimate(estimateId: String): Flow<List<UploadedPartsBatch>> =
        repository.getUploadedBatchesForEstimate(estimateId)

    fun getUploadedEntriesForEstimate(estimateId: String): Flow<List<UploadedPartEntry>> =
        repository.getUploadedEntriesForEstimate(estimateId)

    fun importPartsDocument(
        context: Context,
        uri: Uri,
        estimateId: String,
        vehicleId: String,
        onResult: (success: Boolean, message: String, batch: UploadedPartsBatch?, savedEntries: List<UploadedPartEntry>) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val parseResult = PartsDocumentHelper.parsePartsDocumentAsync(context, uri)
            if (parseResult.items.isEmpty()) {
                withContext(Dispatchers.Main) {
                    onResult(false, parseResult.errorMessage ?: "No parts found in ${parseResult.fileName}", null, emptyList())
                }
                return@launch
            }

            val entries = parseResult.items.map { item ->
                val cleanName = if (item.quality.isNotBlank() && !item.partName.contains(item.quality, ignoreCase = true)) {
                    "${item.partName} (${item.quality})"
                } else {
                    item.partName
                }
                UploadedPartEntry(
                    batchId = 0L,
                    estimateId = estimateId,
                    partName = cleanName,
                    oemNumber = item.oemNumber,
                    quantity = item.quantity,
                    rate = item.rate
                )
            }
            val (savedBatch, savedEntries) = repository.saveUploadedPartsBatch(
                estimateId = estimateId,
                vehicleId = vehicleId,
                fileName = parseResult.fileName,
                fileFormat = parseResult.fileFormat,
                parsedEntries = entries
            )

            withContext(Dispatchers.Main) {
                onResult(
                    true,
                    "Imported ${savedEntries.size} parts from ${savedBatch.fileName} (${savedBatch.fileFormat})",
                    savedBatch,
                    savedEntries
                )
            }
        }
    }

    fun deleteUploadedBatch(batchId: Long, onDeleted: (() -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteUploadedBatch(batchId)
            if (onDeleted != null) {
                withContext(Dispatchers.Main) { onDeleted() }
            }
        }
    }

    fun deleteUploadedEntry(entryId: Long, onDeleted: (() -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteUploadedEntry(entryId)
            if (onDeleted != null) {
                withContext(Dispatchers.Main) { onDeleted() }
            }
        }
    }

    fun exportEstimateExcel(
        context: Context,
        estimate: Estimate,
        items: List<EstimateItem>,
        onGenerated: (File) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val file = PartsDocumentHelper.generateEstimateExcel(context, estimate, items)
            withContext(Dispatchers.Main) {
                onGenerated(file)
            }
        }
    }

    // PDF Actions
    fun generateCustomerEstimatePdf(
        context: Context,
        estimate: Estimate,
        extraVorKeys: Set<String> = emptySet(),
        onGenerated: (File) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val items = repository.getItemsForEstimateImmediate(estimate.id)
            val reqs = repository.getRequirementsForVehicleImmediate(estimate.vehicleId)
            val vorKeys = PdfGenerator.buildVorPartKeys(reqs) + extraVorKeys
            val file = PdfGenerator.generateCustomerEstimatePdf(context, estimate, items, vorKeys)
            withContext(Dispatchers.Main) { onGenerated(file) }
        }
    }

    fun generateInternalEstimatePdf(
        context: Context,
        estimate: Estimate,
        extraVorKeys: Set<String> = emptySet(),
        onGenerated: (File) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val items = repository.getItemsForEstimateImmediate(estimate.id)
            val reqs = repository.getRequirementsForVehicleImmediate(estimate.vehicleId)
            val vorKeys = PdfGenerator.buildVorPartKeys(reqs) + extraVorKeys
            val file = PdfGenerator.generateInternalEstimatePdf(context, estimate, items, vorKeys)
            withContext(Dispatchers.Main) { onGenerated(file) }
        }
    }

    fun generateVehicleReportPdf(context: Context, vehicle: Vehicle, onGenerated: (File) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val (estimatesCount, totalExpenses, pendingParts) = repository.getVehicleReportSummary(vehicle.id)
            val file = PdfGenerator.generateVehicleReportPdf(
                context = context,
                vehicle = vehicle,
                estimatesCount = estimatesCount,
                totalExpenses = totalExpenses,
                pendingParts = pendingParts
            )
            withContext(Dispatchers.Main) { onGenerated(file) }
        }
    }

    fun generateVehiclePartsStatusPdf(
        context: Context,
        vehicleId: String?,
        registrationNumber: String,
        makeAndModel: String,
        mode: PdfGenerator.PartsPdfMode,
        estimateNumber: String = "",
        customerName: String = "",
        fallbackEstimateItems: List<EstimateItem> = emptyList(),
        onGenerated: (File) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val rawReqs = if (!vehicleId.isNullOrBlank()) {
                repository.getRequirementsForVehicleImmediate(vehicleId)
            } else {
                requirements.value
            }
            val effectiveReqs = if (rawReqs.isNotEmpty() || fallbackEstimateItems.isEmpty()) {
                rawReqs
            } else {
                fallbackEstimateItems.map { item ->
                    VehiclePartRequirement(
                        vehicleId = vehicleId.orEmpty(),
                        registrationNumber = registrationNumber,
                        makeAndModel = makeAndModel,
                        estimateNumber = estimateNumber,
                        partName = item.partName,
                        oemNumber = item.oemNumber,
                        requiredQuantity = item.quantity,
                        orderedQuantity = 0,
                        receivedQuantity = 0,
                        installedQuantity = 0,
                        purchasePrice = item.purchasePrice,
                        sellingPrice = item.sellingPrice,
                        status = "PENDING"
                    )
                }
            }
            val file = PdfGenerator.generatePartsStatusPdf(
                context = context,
                registrationNumber = registrationNumber,
                makeAndModel = makeAndModel,
                mode = mode,
                requirements = effectiveReqs,
                estimateNumber = estimateNumber,
                customerName = customerName
            )
            withContext(Dispatchers.Main) { onGenerated(file) }
        }
    }

    fun generateCustomPartsPdf(
        context: Context,
        titleLabel: String,
        subLabel: String,
        mode: PdfGenerator.PartsPdfMode,
        customRequirements: List<VehiclePartRequirement>,
        onGenerated: (File) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val file = PdfGenerator.generatePartsStatusPdf(
                context = context,
                registrationNumber = titleLabel,
                makeAndModel = subLabel,
                mode = mode,
                requirements = customRequirements
            )
            withContext(Dispatchers.Main) { onGenerated(file) }
        }
    }

    fun generateMultiVehiclePendingPartsPdf(
        context: Context,
        selectedVehicleIds: Set<String>,
        groupByVehicle: Boolean = true,
        includeRates: Boolean = true,
        excludeAlreadyOrdered: Boolean = false,
        reportNotes: String = "",
        supplierFilter: String = "",
        onGenerated: (File) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val groups = PdfGenerator.buildMultiVehiclePendingGroups(
                vehicles = vehicles.value,
                allRequirements = requirements.value,
                selectedVehicleIds = selectedVehicleIds,
                excludeAlreadyOrdered = excludeAlreadyOrdered,
                supplierFilter = supplierFilter
            )
            val file = PdfGenerator.generateMultiVehiclePendingPartsPdf(
                context = context,
                groups = groups,
                groupByVehicle = groupByVehicle,
                includeRates = includeRates,
                excludeAlreadyOrdered = excludeAlreadyOrdered,
                reportNotes = reportNotes,
                supplierFilter = supplierFilter
            )
            withContext(Dispatchers.Main) { onGenerated(file) }
        }
    }

    fun generateDeliveryGatePassPdf(
        context: Context,
        vehicle: Vehicle,
        gatePassNotes: String = "",
        handoverChecklist: List<Pair<String, Boolean>> = emptyList(),
        onGenerated: (File) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val reqs = repository.getRequirementsForVehicleImmediate(vehicle.id)
            val ests = repository.getEstimatesForVehicleImmediate(vehicle.id)
            val pays = repository.getPaymentsForVehicleImmediate(vehicle.id)
            val (_, totalExp, _) = repository.getVehicleReportSummary(vehicle.id)
            val file = PdfGenerator.generateDeliveryGatePassPdf(
                context = context,
                vehicle = vehicle,
                requirements = reqs,
                estimates = ests,
                payments = pays,
                totalExpenses = totalExp,
                gatePassNotes = gatePassNotes,
                handoverChecklist = handoverChecklist
            )
            withContext(Dispatchers.Main) { onGenerated(file) }
        }
    }

    fun generateVehicleBillPdf(
        context: Context,
        vehicle: Vehicle,
        includedEstimateIds: Set<String>,
        includeExpenses: Boolean = true,
        includeUsedParts: Boolean = true,
        billNotes: String = "",
        onGenerated: (File) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val allEsts = repository.getEstimatesForVehicleImmediate(vehicle.id)
            val selectedEsts = allEsts.filter { it.id in includedEstimateIds }
            val estBundles = selectedEsts.map { est ->
                PdfGenerator.VehicleBillEstimateBundle(
                    estimate = est,
                    items = repository.getItemsForEstimateImmediate(est.id)
                )
            }
            val expenses = if (includeExpenses) repository.getExpensesForVehicleImmediate(vehicle.id) else emptyList()
            val usedParts = if (includeUsedParts) repository.getUsedPartsForVehicleImmediate(vehicle.id) else emptyList()
            val payments = repository.getPaymentsForVehicleImmediate(vehicle.id)
            val reqs = repository.getRequirementsForVehicleImmediate(vehicle.id)
            val vorKeys = PdfGenerator.buildVorPartKeys(reqs)
            val file = PdfGenerator.generateVehicleBillPdf(
                context = context,
                vehicle = vehicle,
                estimateBundles = estBundles,
                expenses = expenses,
                usedParts = usedParts,
                payments = payments,
                vorPartKeys = vorKeys,
                billNotes = billNotes
            )
            withContext(Dispatchers.Main) { onGenerated(file) }
        }
    }

    fun generateWatermarkedVehicleDocumentsPdf(
        context: Context,
        vehicle: Vehicle,
        documents: List<VehicleDocument>,
        onGenerated: (File) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val file = PdfGenerator.generateWatermarkedDocumentsPdf(
                context = context,
                vehicle = vehicle,
                documents = documents
            )
            withContext(Dispatchers.Main) { onGenerated(file) }
        }
    }

    fun generateUsedCarPartsPdf(
        context: Context,
        vehicle: Vehicle,
        parts: List<UsedCarPart>,
        onGenerated: (File) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val file = PdfGenerator.generateUsedCarPartsPdf(
                context = context,
                vehicle = vehicle,
                parts = parts
            )
            withContext(Dispatchers.Main) { onGenerated(file) }
        }
    }

    // --- Security & App Lock Controls ---
    fun verifyAppLockPin(inputPin: String): Boolean {
        val valid = AppLockHelper.verifyPin(prefs, inputPin)
        if (valid) {
            _isAppLocked.value = false
            lastBackgroundTimestampMs = 0L
        }
        return valid
    }

    fun unlockApp() {
        _isAppLocked.value = false
        lastBackgroundTimestampMs = 0L
    }

    fun saveAppLockPin(pin: String, enableLock: Boolean = true) {
        AppLockHelper.savePin(prefs, pin, enableLock)
        _hasPinConfigured.value = AppLockHelper.hasPinConfigured(prefs)
        _isAppLockEnabled.value = AppLockHelper.isLockEnabled(prefs)
    }

    fun setAppLockEnabled(enabled: Boolean): Boolean {
        if (enabled && !AppLockHelper.hasPinConfigured(prefs)) return false
        AppLockHelper.setLockEnabled(prefs, enabled)
        _isAppLockEnabled.value = AppLockHelper.isLockEnabled(prefs)
        if (!enabled) _isAppLocked.value = false
        return true
    }

    fun disableAndClearAppLock() {
        AppLockHelper.clearPinAndDisable(prefs)
        _hasPinConfigured.value = false
        _isAppLockEnabled.value = false
        _isAppLocked.value = false
    }

    fun setBiometricLockEnabled(enabled: Boolean) {
        AppLockHelper.setBiometricEnabled(prefs, enabled)
        _isBiometricEnabled.value = enabled
    }

    fun setAppLockTimeout(timeoutMs: Long) {
        AppLockHelper.setLockTimeoutMs(prefs, timeoutMs)
        _lockTimeoutMs.value = timeoutMs
    }

    fun onAppBackgrounded() {
        if (_isAppLockEnabled.value) {
            lastBackgroundTimestampMs = System.currentTimeMillis()
        }
    }

    fun onAppForegrounded() {
        if (_isAppLockEnabled.value && lastBackgroundTimestampMs > 0L) {
            val elapsed = System.currentTimeMillis() - lastBackgroundTimestampMs
            if (elapsed >= _lockTimeoutMs.value) {
                _isAppLocked.value = true
            }
            lastBackgroundTimestampMs = 0L
        }
    }

    // --- Full JSON Backup & Restore ---
    fun loadDatabaseCounts(onResult: (BackupDatabaseCounts) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val counts = repository.getDatabaseCounts()
            withContext(Dispatchers.Main) { onResult(counts) }
        }
    }

    fun exportBackupJson(onResult: (Result<Pair<String, BackupPreview>>) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                val pair = repository.exportBackupJson(BuildConfig.VERSION_NAME, prefs)
                val (_, preview) = pair
                val summary = "${preview.vehiclesCount} vehicles • ${preview.estimatesCount} est • ${preview.oemPartsCount} OEM • ${preview.stockItemsCount} stock"
                prefs.edit()
                    .putLong("last_backup_timestamp", preview.createdAt)
                    .putString("last_backup_summary", summary)
                    .apply()
                _lastBackupTimestamp.value = preview.createdAt
                _lastBackupSummary.value = summary
                pair
            }
            withContext(Dispatchers.Main) { onResult(res) }
        }
    }

    fun parseBackupPreview(jsonString: String): BackupPreview {
        return com.example.util.BackupHelper.parsePreview(jsonString)
    }

    fun restoreBackupFromJson(
        jsonString: String,
        onResult: (Result<BackupPreview>) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching { repository.restoreBackupJson(jsonString, prefs) }
            withContext(Dispatchers.Main) {
                if (res.isSuccess) reloadPreferencesFromStorage()
                onResult(res)
            }
        }
    }

    fun exportFullBackupToUri(
        context: Context,
        uri: Uri,
        onResult: (Result<BackupPreview>) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                val preview = repository.exportFullBackupArchiveToUri(context, uri, BuildConfig.VERSION_NAME, prefs)
                val summary = "${preview.vehiclesCount} vehicles • ${preview.mediaFilesCount} photos/docs • ${preview.estimatesCount} est"
                prefs.edit()
                    .putLong("last_backup_timestamp", preview.createdAt)
                    .putString("last_backup_summary", summary)
                    .apply()
                _lastBackupTimestamp.value = preview.createdAt
                _lastBackupSummary.value = summary
                preview
            }
            withContext(Dispatchers.Main) { onResult(res) }
        }
    }

    fun exportFullBackupToFile(
        context: Context,
        targetFile: File,
        onResult: (Result<BackupPreview>) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                val preview = repository.exportFullBackupArchiveToFile(context, targetFile, BuildConfig.VERSION_NAME, prefs)
                val summary = "${preview.vehiclesCount} vehicles • ${preview.mediaFilesCount} photos/docs • ${preview.estimatesCount} est"
                prefs.edit()
                    .putLong("last_backup_timestamp", preview.createdAt)
                    .putString("last_backup_summary", summary)
                    .apply()
                _lastBackupTimestamp.value = preview.createdAt
                _lastBackupSummary.value = summary
                preview
            }
            withContext(Dispatchers.Main) { onResult(res) }
        }
    }

    fun parseBackupPreviewFromUri(context: Context, uri: Uri): BackupPreview {
        return com.example.util.BackupHelper.parseArchivePreview(context, uri)
    }

    fun stageAndPreviewBackupFromUri(
        context: Context,
        uri: Uri,
        stagingFile: File
    ): BackupPreview {
        val staged = com.example.util.BackupHelper.stageUriToTempFile(context, uri, stagingFile)
        return com.example.util.BackupHelper.parseArchivePreviewFromFile(staged)
    }

    fun restoreBackupFromUri(
        context: Context,
        uri: Uri,
        onResult: (Result<BackupPreview>) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching { repository.restoreFullBackupFromUri(context, uri, prefs) }
            withContext(Dispatchers.Main) {
                if (res.isSuccess) reloadPreferencesFromStorage()
                onResult(res)
            }
        }
    }

    fun restoreBackupFromFile(
        context: Context,
        file: File,
        deleteAfter: Boolean = true,
        onResult: (Result<BackupPreview>) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching { repository.restoreFullBackupFromFile(context, file, prefs) }
            if (deleteAfter) runCatching { file.delete() }
            withContext(Dispatchers.Main) {
                if (res.isSuccess) reloadPreferencesFromStorage()
                onResult(res)
            }
        }
    }

    // --- RTO / RC Smart Vehicle Autofill ---

    fun autoFillVehicleWithAi(
        registrationNumber: String,
        chassisNumber: String,
        engineNumber: String,
        dateOrYear: String,
        onResult: (RtoAutofillResult?) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val localDecoded = RtoVehicleAutofillHelper.decodeVehicleIdentifiersLocally(
                regNo = registrationNumber,
                chassisNo = chassisNumber,
                engineNo = engineNumber,
                dateOrYear = dateOrYear
            )
            val aiParsed = runCatching {
                aiRepository.identifyVehicleByIdentifiers(
                    registrationNumber = registrationNumber,
                    chassisNumber = chassisNumber,
                    engineNumber = engineNumber,
                    dateOrYear = dateOrYear
                )
            }.getOrNull()

            val merged = mergeAutofillResults(aiParsed, localDecoded)
            withContext(Dispatchers.Main) {
                onResult(merged?.takeIf { it.hasUsefulData() })
            }
        }
    }

    fun extractVehicleFromRcUri(uri: Uri, onResult: (RtoAutofillResult?) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>()
            val (bitmap, ocrText) = RtoVehicleAutofillHelper.extractBitmapAndTextFromRcUri(context, uri)
            val ocrParsed = RtoVehicleAutofillHelper.parseRtoOrRcText(ocrText, sourceLabel = "RC Photo / PDF")

            val aiParsed = if (bitmap != null) {
                try {
                    aiRepository.extractVehicleFromRcImage(bitmap)
                } finally {
                    bitmap.recycle()
                }
            } else null

            val merged = mergeAutofillResults(aiParsed, ocrParsed)
                ?: if (ocrText.isNotBlank()) aiRepository.extractVehicleFromRtoText(ocrText) else null

            withContext(Dispatchers.Main) {
                onResult(merged?.takeIf { it.hasUsefulData() })
            }
        }
    }

    fun extractVehicleFromRtoText(
        rawText: String,
        sourceLabel: String = "RTO Page",
        onResult: (RtoAutofillResult?) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val localParsed = RtoVehicleAutofillHelper.parseRtoOrRcText(rawText, sourceLabel)
            val needsAiBoost = !localParsed.hasUsefulData() ||
                localParsed.make.isBlank() ||
                localParsed.model.isBlank()
            val aiParsed = if (needsAiBoost && rawText.trim().length >= 12) {
                runCatching { aiRepository.extractVehicleFromRtoText(rawText) }.getOrNull()
            } else null

            val merged = mergeAutofillResults(aiParsed, localParsed)
            withContext(Dispatchers.Main) {
                onResult(merged?.takeIf { it.hasUsefulData() })
            }
        }
    }

    private fun mergeAutofillResults(
        primary: RtoAutofillResult?,
        fallback: RtoAutofillResult?
    ): RtoAutofillResult? {
        if (primary == null && fallback == null) return null
        val p = primary ?: fallback!!
        val f = fallback ?: p
        return RtoAutofillResult(
            registrationNumber = p.registrationNumber.ifBlank { f.registrationNumber },
            make = p.make.ifBlank { f.make },
            model = p.model.ifBlank { f.model },
            variant = p.variant.ifBlank { f.variant },
            manufacturingYear = p.manufacturingYear ?: f.manufacturingYear,
            registrationYear = p.registrationYear ?: f.registrationYear,
            fuelType = p.fuelType.ifBlank { f.fuelType },
            transmission = p.transmission.ifBlank { f.transmission },
            ownership = p.ownership.ifBlank { f.ownership },
            engineNumber = p.engineNumber.ifBlank { f.engineNumber },
            chassisNumber = p.chassisNumber.ifBlank { f.chassisNumber },
            ownerOrSellerName = p.ownerOrSellerName.ifBlank { f.ownerOrSellerName },
            rtoOffice = p.rtoOffice.ifBlank { f.rtoOffice },
            sourceLabel = p.sourceLabel.ifBlank { f.sourceLabel }
        )
    }
}
