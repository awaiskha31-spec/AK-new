package com.example.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.dao.GarageDao
import com.example.data.entity.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Database(
    entities = [
        Vehicle::class,
        VehiclePhoto::class,
        OemPart::class,
        Estimate::class,
        EstimateItem::class,
        VehiclePartRequirement::class,
        PartReceivingLog::class,
        Supplier::class,
        PurchaseOrder::class,
        PurchaseOrderItem::class,
        Expense::class,
        CustomerPayment::class,
        PartReturn::class,
        UploadedPartsBatch::class,
        UploadedPartEntry::class,
        InventoryStockItem::class,
        DeletedVehicleRecord::class,
        DeletedPartRecord::class,
        DeletedEstimateRecord::class,
        VehicleDocument::class,
        UsedCarPart::class
    ],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun garageDao(): GarageDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        @Volatile
        private var seedJob: Job? = null

        suspend fun awaitInitialSeed() {
            seedJob?.join()
        }

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `uploaded_parts_batches` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `estimateId` TEXT NOT NULL,
                        `vehicleId` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `fileFormat` TEXT NOT NULL,
                        `itemCount` INTEGER NOT NULL,
                        `uploadedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `uploaded_parts_entries` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `batchId` INTEGER NOT NULL,
                        `estimateId` TEXT NOT NULL,
                        `partName` TEXT NOT NULL,
                        `oemNumber` TEXT NOT NULL,
                        `quantity` INTEGER NOT NULL,
                        `rate` REAL NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_vehicles_isArchived_createdAt` ON `vehicles` (`isArchived`, `createdAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_vehicles_registrationNumber` ON `vehicles` (`registrationNumber`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_vehicle_photos_vehicleId` ON `vehicle_photos` (`vehicleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_oem_parts_partName` ON `oem_parts` (`partName`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_oem_parts_vehicleMake` ON `oem_parts` (`vehicleMake`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimates_vehicleId` ON `estimates` (`vehicleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimates_createdAt` ON `estimates` (`createdAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimate_items_estimateId` ON `estimate_items` (`estimateId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimate_items_vehicleId` ON `estimate_items` (`vehicleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_vehicle_part_requirements_vehicleId` ON `vehicle_part_requirements` (`vehicleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_vehicle_part_requirements_status` ON `vehicle_part_requirements` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_vehicle_part_requirements_estimateNumber` ON `vehicle_part_requirements` (`estimateNumber`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_part_receiving_logs_vehicleId` ON `part_receiving_logs` (`vehicleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_part_receiving_logs_requirementId` ON `part_receiving_logs` (`requirementId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_purchase_order_items_poId` ON `purchase_order_items` (`poId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_purchase_order_items_vehicleId` ON `purchase_order_items` (`vehicleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_vehicleId` ON `expenses` (`vehicleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customer_payments_vehicleId` ON `customer_payments` (`vehicleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_part_returns_vehicleId` ON `part_returns` (`vehicleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_part_returns_requirementId` ON `part_returns` (`requirementId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_uploaded_parts_batches_estimateId` ON `uploaded_parts_batches` (`estimateId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_uploaded_parts_batches_vehicleId` ON `uploaded_parts_batches` (`vehicleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_uploaded_parts_entries_batchId` ON `uploaded_parts_entries` (`batchId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_uploaded_parts_entries_estimateId` ON `uploaded_parts_entries` (`estimateId`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `oem_parts` ADD COLUMN `imageUri` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `oem_parts` ADD COLUMN `stockQuantity` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `oem_parts` ADD COLUMN `rackLocation` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `oem_parts` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_oem_parts_oemPartNumber` ON `oem_parts` (`oemPartNumber`)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `expenses` ADD COLUMN `receiptPhotoUri` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `physical_inventory` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `companyMake` TEXT NOT NULL,
                        `vehicleModel` TEXT NOT NULL,
                        `partName` TEXT NOT NULL,
                        `oemPartNumber` TEXT NOT NULL,
                        `price` REAL NOT NULL,
                        `stockQuantity` INTEGER NOT NULL,
                        `minStockAlert` INTEGER NOT NULL,
                        `location` TEXT NOT NULL,
                        `photoUri` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_physical_inventory_companyMake` ON `physical_inventory` (`companyMake`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_physical_inventory_vehicleModel` ON `physical_inventory` (`vehicleModel`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_physical_inventory_oemPartNumber` ON `physical_inventory` (`oemPartNumber`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `deleted_vehicles` (
                        `archiveId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `vehicleId` TEXT NOT NULL,
                        `registrationNumber` TEXT NOT NULL,
                        `make` TEXT NOT NULL,
                        `model` TEXT NOT NULL,
                        `variant` TEXT NOT NULL,
                        `manufacturingYear` INTEGER NOT NULL,
                        `registrationYear` INTEGER NOT NULL,
                        `fuelType` TEXT NOT NULL,
                        `transmission` TEXT NOT NULL,
                        `ownership` TEXT NOT NULL,
                        `engineNumber` TEXT NOT NULL,
                        `chassisNumber` TEXT NOT NULL,
                        `rcAvailable` INTEGER NOT NULL,
                        `purchaseDate` TEXT NOT NULL,
                        `purchaseAmount` REAL NOT NULL,
                        `sellerName` TEXT NOT NULL,
                        `sellerMobile` TEXT NOT NULL,
                        `vehicleLocation` TEXT NOT NULL,
                        `vehicleCondition` TEXT NOT NULL,
                        `arrivalDate` TEXT NOT NULL,
                        `expectedDeliveryDate` TEXT NOT NULL,
                        `repairStatus` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `mainPhotoUri` TEXT NOT NULL,
                        `deletedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_deleted_vehicles_deletedAt` ON `deleted_vehicles` (`deletedAt`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `deleted_parts` (
                        `archiveId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `companyMake` TEXT NOT NULL,
                        `vehicleModel` TEXT NOT NULL,
                        `vehicleId` TEXT NOT NULL,
                        `registrationNumber` TEXT NOT NULL,
                        `estimateNumber` TEXT NOT NULL,
                        `partName` TEXT NOT NULL,
                        `oemPartNumber` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `quantity` INTEGER NOT NULL,
                        `purchasePrice` REAL NOT NULL,
                        `sellingPrice` REAL NOT NULL,
                        `location` TEXT NOT NULL,
                        `supplier` TEXT NOT NULL,
                        `photoUri` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `deletedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_deleted_parts_deletedAt` ON `deleted_parts` (`deletedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_deleted_parts_sourceType` ON `deleted_parts` (`sourceType`)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vehicle_documents` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `vehicleId` TEXT NOT NULL,
                        `registrationNumber` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `documentNumber` TEXT NOT NULL,
                        `fileUri` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `isWatermarked` INTEGER NOT NULL,
                        `notes` TEXT NOT NULL,
                        `uploadedAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_vehicle_documents_vehicleId` ON `vehicle_documents` (`vehicleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_vehicle_documents_category` ON `vehicle_documents` (`category`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `used_car_parts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `vehicleId` TEXT NOT NULL,
                        `registrationNumber` TEXT NOT NULL,
                        `makeAndModel` TEXT NOT NULL,
                        `partName` TEXT NOT NULL,
                        `partCode` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `conditionGrade` TEXT NOT NULL,
                        `photoUri` TEXT NOT NULL,
                        `vendorName` TEXT NOT NULL,
                        `vendorMobile` TEXT NOT NULL,
                        `agreedPrice` REAL NOT NULL,
                        `estimatedNewPrice` REAL NOT NULL,
                        `receivedDate` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_used_car_parts_vehicleId` ON `used_car_parts` (`vehicleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_used_car_parts_status` ON `used_car_parts` (`status`)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `deleted_estimates` (
                        `archiveId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `estimateId` TEXT NOT NULL,
                        `estimateNumber` TEXT NOT NULL,
                        `vehicleId` TEXT NOT NULL,
                        `registrationNumber` TEXT NOT NULL,
                        `makeAndModel` TEXT NOT NULL,
                        `variant` TEXT NOT NULL,
                        `customerName` TEXT NOT NULL,
                        `customerMobile` TEXT NOT NULL,
                        `estimateDate` TEXT NOT NULL,
                        `estimateStatus` TEXT NOT NULL,
                        `labourCharges` REAL NOT NULL,
                        `dentingCharges` REAL NOT NULL,
                        `paintingCharges` REAL NOT NULL,
                        `mechanicalCharges` REAL NOT NULL,
                        `otherCharges` REAL NOT NULL,
                        `discount` REAL NOT NULL,
                        `internalRemarks` TEXT NOT NULL,
                        `originalCreatedAt` INTEGER NOT NULL,
                        `itemsJson` TEXT NOT NULL,
                        `itemsCount` INTEGER NOT NULL,
                        `grandTotal` REAL NOT NULL,
                        `deletedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_deleted_estimates_deletedAt` ON `deleted_estimates` (`deletedAt`)")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "ak_motors_garage.db"
                )
                    .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .addCallback(DatabaseCallback(context))
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }

    private class DatabaseCallback(
        private val context: Context
    ) : RoomDatabase.Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            super.onCreate(db)
            seedJob = CoroutineScope(Dispatchers.IO).launch {
                val database = getDatabase(context)
                database.withTransaction {
                    populateInitialData(database.garageDao())
                }
            }
        }

        private suspend fun populateInitialData(dao: GarageDao) {
            // Seed Initial Suppliers
            val s1 = Supplier(
                name = "Amravati Auto Spares",
                contactPerson = "Mohsin Khan",
                mobileNumber = "9823411223",
                whatsAppNumber = "9823411223",
                address = "Near Railway Station, Amravati",
                gstNumber = "27AAACA1234A1Z5",
                partsSupplied = "Tata, Maruti Genuine Body Parts"
            )
            val s2 = Supplier(
                name = "Vidarbha OEM Components",
                contactPerson = "Rakesh Agrawal",
                mobileNumber = "9422887711",
                whatsAppNumber = "9422887711",
                address = "MIDC Badnera Road, Amravati",
                gstNumber = "27BBBCB5678B1Z6",
                partsSupplied = "Hyundai, Mahindra & Kia OEM Parts"
            )
            val s3 = Supplier(
                name = "Royal Automotive Depot",
                contactPerson = "Irfan Sheikh",
                mobileNumber = "8788552484",
                whatsAppNumber = "8788552484",
                address = "Navsari Ring Road, Amravati",
                gstNumber = "27CCCC1234C1Z7",
                partsSupplied = "OEM Headlamps, Bumpers, Airbags & Electronics"
            )
            dao.insertAllSuppliers(listOf(s1, s2, s3))

            // Seed Comprehensive OEM Spare Parts Master (Indian Market)
            val oemParts = listOf(
                // Tata Nexon
                OemPart(
                    vehicleMake = "Tata",
                    vehicleModel = "Nexon",
                    variant = "XZ+ / Fearless",
                    partName = "Front Bumper Lower & Upper Assembly",
                    oemPartNumber = "5424541001",
                    category = "Front Bumper",
                    defaultPurchasePrice = 3800.0,
                    defaultSellingPrice = 4900.0,
                    preferredSupplier = "Amravati Auto Spares"
                ),
                OemPart(
                    vehicleMake = "Tata",
                    vehicleModel = "Nexon",
                    variant = "XZ+",
                    partName = "Engine Hood / Bonnet",
                    oemPartNumber = "5424531002",
                    category = "Bonnet",
                    defaultPurchasePrice = 5400.0,
                    defaultSellingPrice = 7200.0,
                    preferredSupplier = "Amravati Auto Spares"
                ),
                OemPart(
                    vehicleMake = "Tata",
                    vehicleModel = "Nexon",
                    variant = "XZ+",
                    partName = "Headlight Assembly LH Projector",
                    oemPartNumber = "5424544015",
                    category = "Headlight",
                    defaultPurchasePrice = 6200.0,
                    defaultSellingPrice = 8100.0,
                    preferredSupplier = "Royal Automotive Depot"
                ),
                OemPart(
                    vehicleMake = "Tata",
                    vehicleModel = "Nexon",
                    variant = "XZ+",
                    partName = "Headlight Assembly RH Projector",
                    oemPartNumber = "5424544016",
                    category = "Headlight",
                    defaultPurchasePrice = 6200.0,
                    defaultSellingPrice = 8100.0,
                    preferredSupplier = "Royal Automotive Depot"
                ),
                OemPart(
                    vehicleMake = "Tata",
                    vehicleModel = "Nexon",
                    variant = "Diesel",
                    partName = "Cooling Radiator Assembly",
                    oemPartNumber = "5424501020",
                    category = "Radiator",
                    defaultPurchasePrice = 4500.0,
                    defaultSellingPrice = 5900.0,
                    preferredSupplier = "Vidarbha OEM Components"
                ),
                OemPart(
                    vehicleMake = "Tata",
                    vehicleModel = "Nexon",
                    variant = "XZ+",
                    partName = "Driver & Co-Driver Airbag Module Kit",
                    oemPartNumber = "5424599088",
                    category = "Airbag Parts",
                    defaultPurchasePrice = 18500.0,
                    defaultSellingPrice = 24000.0,
                    preferredSupplier = "Royal Automotive Depot"
                ),
                OemPart(
                    vehicleMake = "Tata",
                    vehicleModel = "Nexon",
                    variant = "XZ+",
                    partName = "Front Left Fender Panel",
                    oemPartNumber = "5424531050",
                    category = "Fender",
                    defaultPurchasePrice = 2100.0,
                    defaultSellingPrice = 2900.0,
                    preferredSupplier = "Amravati Auto Spares"
                ),

                // Hyundai Creta
                OemPart(
                    vehicleMake = "Hyundai",
                    vehicleModel = "Creta",
                    variant = "SX(O)",
                    partName = "Front Bumper Cover",
                    oemPartNumber = "86511-M1000",
                    category = "Front Bumper",
                    defaultPurchasePrice = 4200.0,
                    defaultSellingPrice = 5600.0,
                    preferredSupplier = "Vidarbha OEM Components"
                ),
                OemPart(
                    vehicleMake = "Hyundai",
                    vehicleModel = "Creta",
                    variant = "SX",
                    partName = "Trio Beam LED Headlamp LH",
                    oemPartNumber = "92101-M1000",
                    category = "Headlight",
                    defaultPurchasePrice = 11500.0,
                    defaultSellingPrice = 14800.0,
                    preferredSupplier = "Royal Automotive Depot"
                ),
                OemPart(
                    vehicleMake = "Hyundai",
                    vehicleModel = "Creta",
                    variant = "SX",
                    partName = "AC Condenser with Receiver Drier",
                    oemPartNumber = "97606-M1000",
                    category = "Condenser",
                    defaultPurchasePrice = 5100.0,
                    defaultSellingPrice = 6700.0,
                    preferredSupplier = "Vidarbha OEM Components"
                ),
                OemPart(
                    vehicleMake = "Hyundai",
                    vehicleModel = "Creta",
                    variant = "SX",
                    partName = "Electric ORVM Mirror Assembly LH",
                    oemPartNumber = "87610-M1000",
                    category = "Mirror / ORVM",
                    defaultPurchasePrice = 3600.0,
                    defaultSellingPrice = 4800.0,
                    preferredSupplier = "Amravati Auto Spares"
                ),

                // Maruti Suzuki Swift & Ertiga
                OemPart(
                    vehicleMake = "Maruti Suzuki",
                    vehicleModel = "Swift",
                    variant = "VXI/ZXI",
                    partName = "Front Bumper Fascia",
                    oemPartNumber = "71711M74L00",
                    category = "Front Bumper",
                    defaultPurchasePrice = 2400.0,
                    defaultSellingPrice = 3300.0,
                    preferredSupplier = "Amravati Auto Spares"
                ),
                OemPart(
                    vehicleMake = "Maruti Suzuki",
                    vehicleModel = "Swift",
                    variant = "ZXI",
                    partName = "Front Fender RH",
                    oemPartNumber = "57611M74L00",
                    category = "Fender",
                    defaultPurchasePrice = 1650.0,
                    defaultSellingPrice = 2250.0,
                    preferredSupplier = "Amravati Auto Spares"
                ),
                OemPart(
                    vehicleMake = "Maruti Suzuki",
                    vehicleModel = "Ertiga",
                    variant = "ZDI/ZXI",
                    partName = "Rear Bumper Assembly",
                    oemPartNumber = "71811M72M00",
                    category = "Rear Bumper",
                    defaultPurchasePrice = 2800.0,
                    defaultSellingPrice = 3800.0,
                    preferredSupplier = "Amravati Auto Spares"
                ),

                // Mahindra Scorpio & XUV700
                OemPart(
                    vehicleMake = "Mahindra",
                    vehicleModel = "Scorpio",
                    variant = "Classic / S11",
                    partName = "Front Grille with Chrome Inserts",
                    oemPartNumber = "0403CA0011N",
                    category = "Front Bumper",
                    defaultPurchasePrice = 3900.0,
                    defaultSellingPrice = 5200.0,
                    preferredSupplier = "Vidarbha OEM Components"
                ),
                OemPart(
                    vehicleMake = "Mahindra",
                    vehicleModel = "Scorpio",
                    variant = "Classic",
                    partName = "Front Suspension Lower Arm LH",
                    oemPartNumber = "0402AA0200N",
                    category = "Suspension Parts",
                    defaultPurchasePrice = 2950.0,
                    defaultSellingPrice = 3950.0,
                    preferredSupplier = "Vidarbha OEM Components"
                )
            )
            dao.insertAllOemParts(oemParts)

            // Seed Realistic Sample Vehicles
            val v1 = Vehicle(
                id = "AKM-V001",
                registrationNumber = "MH27AB1234",
                make = "Tata",
                model = "Nexon",
                variant = "XZ+ Dual Tone",
                manufacturingYear = 2023,
                registrationYear = 2023,
                fuelType = "Diesel",
                transmission = "Manual",
                ownership = "1st Owner",
                purchaseDate = "15 Oct 2026",
                purchaseAmount = 450000.0,
                sellerName = "National Insurance Salvage",
                sellerMobile = "9822334455",
                vehicleLocation = "Navsari Main Workshop",
                vehicleCondition = "Accidental",
                arrivalDate = "16 Oct 2026",
                expectedDeliveryDate = "25 Nov 2026",
                repairStatus = "Parts Pending",
                notes = "Frontal collision impact. Radiator, bumper, bonnet & LH headlamp damaged. Engine block intact."
            )

            val v2 = Vehicle(
                id = "AKM-V002",
                registrationNumber = "MH29CD5678",
                make = "Hyundai",
                model = "Creta",
                variant = "SX Executive",
                manufacturingYear = 2022,
                registrationYear = 2022,
                fuelType = "Petrol",
                transmission = "Manual",
                ownership = "1st Owner",
                purchaseDate = "20 Oct 2026",
                purchaseAmount = 620000.0,
                sellerName = "ICICI Lombard Salvage",
                sellerMobile = "9422114477",
                vehicleLocation = "Bay #2 Repair Shed",
                vehicleCondition = "Accidental",
                arrivalDate = "21 Oct 2026",
                expectedDeliveryDate = "30 Nov 2026",
                repairStatus = "Repair Started",
                notes = "Left front corner damage. Denting completed, awaiting bumper and headlamp installation."
            )

            val v3 = Vehicle(
                id = "AKM-V003",
                registrationNumber = "MH30EF1234",
                make = "Maruti Suzuki",
                model = "Ertiga",
                variant = "ZXI CNG",
                manufacturingYear = 2023,
                registrationYear = 2023,
                fuelType = "CNG",
                transmission = "Manual",
                ownership = "1st Owner",
                purchaseDate = "28 Oct 2026",
                purchaseAmount = 530000.0,
                sellerName = "Shriram General Insurance",
                sellerMobile = "9823998877",
                vehicleLocation = "Inspection Area",
                vehicleCondition = "Repairable",
                arrivalDate = "29 Oct 2026",
                expectedDeliveryDate = "10 Dec 2026",
                repairStatus = "Inspection Pending",
                notes = "Rear impact damage. Tailgate and rear bumper require replacement."
            )

            dao.insertVehicle(v1)
            dao.insertVehicle(v2)
            dao.insertVehicle(v3)

            // Seed Initial Vehicle Requirements for Tata Nexon MH27AB1234
            val req1 = VehiclePartRequirement(
                vehicleId = "AKM-V001",
                registrationNumber = "MH27AB1234",
                makeAndModel = "Tata Nexon",
                estimateNumber = "AKM_EST_MH27AB1234_001",
                partName = "Front Bumper Lower & Upper Assembly",
                oemNumber = "5424541001",
                requiredQuantity = 1,
                orderedQuantity = 1,
                receivedQuantity = 1,
                installedQuantity = 0,
                purchasePrice = 3800.0,
                sellingPrice = 4900.0,
                preferredSupplier = "Amravati Auto Spares",
                priority = "Urgent",
                status = "RECEIVED",
                requirementDate = "17 Oct 2026"
            )
            val req2 = VehiclePartRequirement(
                vehicleId = "AKM-V001",
                registrationNumber = "MH27AB1234",
                makeAndModel = "Tata Nexon",
                estimateNumber = "AKM_EST_MH27AB1234_001",
                partName = "Engine Hood / Bonnet",
                oemNumber = "5424531002",
                requiredQuantity = 1,
                orderedQuantity = 1,
                receivedQuantity = 0,
                installedQuantity = 0,
                purchasePrice = 5400.0,
                sellingPrice = 7200.0,
                preferredSupplier = "Amravati Auto Spares",
                priority = "Urgent",
                status = "ORDERED",
                requirementDate = "17 Oct 2026"
            )
            val req3 = VehiclePartRequirement(
                vehicleId = "AKM-V001",
                registrationNumber = "MH27AB1234",
                makeAndModel = "Tata Nexon",
                estimateNumber = "AKM_EST_MH27AB1234_001",
                partName = "Headlight Assembly LH Projector",
                oemNumber = "5424544015",
                requiredQuantity = 1,
                orderedQuantity = 0,
                receivedQuantity = 0,
                installedQuantity = 0,
                purchasePrice = 6200.0,
                sellingPrice = 8100.0,
                preferredSupplier = "Royal Automotive Depot",
                priority = "High",
                status = "PENDING",
                requirementDate = "17 Oct 2026"
            )
            val reqId1 = dao.insertRequirement(req1)
            dao.insertRequirement(req2)
            dao.insertRequirement(req3)

            // Seed Receiving Log for Bumper received
            dao.insertReceivingLog(
                PartReceivingLog(
                    requirementId = reqId1,
                    vehicleId = "AKM-V001",
                    registrationNumber = "MH27AB1234",
                    partName = "Front Bumper Lower & Upper Assembly",
                    oemNumber = "5424541001",
                    supplier = "Amravati Auto Spares",
                    invoiceNumber = "INV-2026-881",
                    invoiceDate = "22 Oct 2026",
                    actualReceivedDate = "22 Oct 2026",
                    receivedQuantity = 1,
                    purchasePrice = 3800.0,
                    partCondition = "Good",
                    remarks = "Original OEM packaging intact, checked with chassis fitment"
                )
            )

            // Seed Estimate for Tata Nexon
            val est1 = Estimate(
                id = "AKM_EST_MH27AB1234_001",
                estimateNumber = "AKM_EST_MH27AB1234_001",
                vehicleId = "AKM-V001",
                registrationNumber = "MH27AB1234",
                makeAndModel = "Tata Nexon XZ+ Dual Tone",
                variant = "XZ+",
                customerName = "Anand Deshmukh",
                customerMobile = "9822119988",
                estimateDate = "17 Oct 2026",
                estimateStatus = "Finalized",
                labourCharges = 6500.0,
                dentingCharges = 4500.0,
                paintingCharges = 7000.0,
                mechanicalCharges = 3000.0,
                otherCharges = 1200.0,
                discount = 1500.0,
                internalRemarks = "Front accident claim repair. Estimate approved by owner."
            )
            dao.insertEstimate(est1)
            dao.insertEstimateItems(
                listOf(
                    EstimateItem(
                        estimateId = est1.id,
                        vehicleId = "AKM-V001",
                        partName = "Front Bumper Lower & Upper Assembly",
                        oemNumber = "5424541001",
                        quantity = 1,
                        purchasePrice = 3800.0,
                        sellingPrice = 4900.0
                    ),
                    EstimateItem(
                        estimateId = est1.id,
                        vehicleId = "AKM-V001",
                        partName = "Engine Hood / Bonnet",
                        oemNumber = "5424531002",
                        quantity = 1,
                        purchasePrice = 5400.0,
                        sellingPrice = 7200.0
                    ),
                    EstimateItem(
                        estimateId = est1.id,
                        vehicleId = "AKM-V001",
                        partName = "Headlight Assembly LH Projector",
                        oemNumber = "5424544015",
                        quantity = 1,
                        purchasePrice = 6200.0,
                        sellingPrice = 8100.0
                    )
                )
            )

            // Seed Purchase Order
            val po1 = PurchaseOrder(
                id = "AKM/PO/2026/001",
                poNumber = "AKM/PO/2026/001",
                supplierId = 1,
                supplierName = "Amravati Auto Spares",
                orderDate = "18 Oct 2026",
                expectedDeliveryDate = "26 Oct 2026",
                totalAmount = 9200.0,
                status = "Partial",
                invoiceNumber = "INV-2026-881",
                paymentStatus = "Paid",
                notes = "Emergency OEM parts order for Nexon front rebuild"
            )
            dao.insertPurchaseOrder(po1)
            dao.insertPoItems(
                listOf(
                    PurchaseOrderItem(
                        poId = po1.id,
                        vehicleId = "AKM-V001",
                        vehicleNumber = "MH27AB1234",
                        makeAndModel = "Tata Nexon",
                        partName = "Front Bumper Lower & Upper Assembly",
                        oemNumber = "5424541001",
                        quantity = 1,
                        receivedQuantity = 1,
                        purchasePrice = 3800.0
                    ),
                    PurchaseOrderItem(
                        poId = po1.id,
                        vehicleId = "AKM-V001",
                        vehicleNumber = "MH27AB1234",
                        makeAndModel = "Tata Nexon",
                        partName = "Engine Hood / Bonnet",
                        oemNumber = "5424531002",
                        quantity = 1,
                        receivedQuantity = 0,
                        purchasePrice = 5400.0
                    )
                )
            )

            // Seed Initial Expenses
            dao.insertExpense(
                Expense(
                    vehicleId = "AKM-V001",
                    vehicleRegistration = "MH27AB1234",
                    title = "Accident Spot Flatbed Towing to Navsari Workshop",
                    category = "Towing",
                    amount = 3500.0,
                    date = "16 Oct 2026",
                    paymentMode = "UPI",
                    remarks = "Towing from Badnera bypass"
                )
            )
            dao.insertExpense(
                Expense(
                    vehicleId = "AKM-V001",
                    vehicleRegistration = "MH27AB1234",
                    title = "Dupont Primer & Body Putty",
                    category = "Paint & Materials",
                    amount = 2800.0,
                    date = "22 Oct 2026",
                    paymentMode = "Cash",
                    remarks = "Front frame preparation"
                )
            )

            // Seed Customer Payment
            dao.insertCustomerPayment(
                CustomerPayment(
                    vehicleId = "AKM-V001",
                    vehicleRegistration = "MH27AB1234",
                    amount = 15000.0,
                    date = "19 Oct 2026",
                    paymentMode = "UPI",
                    receiptNumber = "RCP-2026-0041",
                    notes = "Advance payment against Estimate 001"
                )
            )

            // Seed Central Physical Inventory (In-Store Stock Company-Wise)
            dao.insertAllInventoryItems(
                listOf(
                    InventoryStockItem(
                        companyMake = "Tata",
                        vehicleModel = "Punch",
                        partName = "Front Bumper Upper & Lower Grille Set",
                        oemPartNumber = "544588510101",
                        price = 4650.0,
                        stockQuantity = 4,
                        minStockAlert = 2,
                        location = "Rack A-1",
                        notes = "Tata Genuine OEM Body Stock"
                    ),
                    InventoryStockItem(
                        companyMake = "Tata",
                        vehicleModel = "Punch",
                        partName = "Headlamp Assembly LH Projector",
                        oemPartNumber = "544554400105",
                        price = 6850.0,
                        stockQuantity = 3,
                        minStockAlert = 2,
                        location = "Rack A-2",
                        notes = "In original Tata box"
                    ),
                    InventoryStockItem(
                        companyMake = "Tata",
                        vehicleModel = "Nexon",
                        partName = "Front Left Fender Panel",
                        oemPartNumber = "5424531050",
                        price = 2900.0,
                        stockQuantity = 2,
                        minStockAlert = 2,
                        location = "Rack A-3",
                        notes = "Ready for paint booth"
                    ),
                    InventoryStockItem(
                        companyMake = "Maruti Suzuki",
                        vehicleModel = "Swift",
                        partName = "Front Bumper Fascia",
                        oemPartNumber = "71711M74L00",
                        price = 3300.0,
                        stockQuantity = 5,
                        minStockAlert = 2,
                        location = "Rack B-1",
                        notes = "MGP Genuine"
                    ),
                    InventoryStockItem(
                        companyMake = "Hyundai",
                        vehicleModel = "Creta",
                        partName = "AC Condenser with Receiver Drier",
                        oemPartNumber = "97606-M1000",
                        price = 6700.0,
                        stockQuantity = 1,
                        minStockAlert = 2,
                        location = "Rack C-2",
                        notes = "Low stock - reorder soon"
                    ),
                    InventoryStockItem(
                        companyMake = "Mahindra",
                        vehicleModel = "Scorpio",
                        partName = "Front Suspension Lower Arm LH",
                        oemPartNumber = "0402AA0200N",
                        price = 3950.0,
                        stockQuantity = 3,
                        minStockAlert = 2,
                        location = "Rack D-1",
                        notes = "Mahindra Genuine"
                    )
                )
            )
        }
    }
}
