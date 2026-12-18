package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.database.AppDatabase
import com.example.data.entity.CustomerPayment
import com.example.data.entity.Estimate
import com.example.data.entity.EstimateItem
import com.example.data.entity.Expense
import com.example.data.entity.InventoryStockItem
import com.example.data.entity.OemPart
import com.example.data.entity.UploadedPartEntry
import com.example.data.entity.Vehicle
import android.app.Application
import com.example.ai.PlaceholderAiRepository
import com.example.cloud.FirestoreMappers
import com.example.cloud.FirestoreSyncManager
import com.example.cloud.SyncIdGenerator
import com.example.viewmodel.GarageViewModel
import com.google.firebase.FirebaseApp
import com.example.data.entity.PurchaseOrder
import com.example.data.entity.Supplier
import com.example.data.entity.UsedCarPart
import com.example.data.entity.VehicleDocument
import com.example.data.entity.VehiclePartRequirement
import com.example.data.repository.GarageRepository
import com.example.pdf.PdfGenerator
import com.example.util.AppLockHelper
import com.example.util.BackupHelper
import com.example.util.BarcodeScannerHelper
import com.example.util.BarcodeWorkflowHelper
import com.example.util.EstimateDraftHelper
import com.example.util.EstimateDraftSnapshot
import com.example.util.EstimateIssueType
import com.example.util.PartsDocumentHelper
import com.example.util.SinglePriceEstimateRow
import com.example.util.SplitPurchaseOrderHelper
import com.example.util.WhatsAppHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("AK Motors Amravati", appName)
  }

  @Test
  fun `uploaded batch save delete and estimate requirement sync work atomically`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    try {
      val dao = db.garageDao()
      val repo = GarageRepository(db, dao)

      val est = Estimate(
        id = "EST_01",
        estimateNumber = "EST_01",
        vehicleId = "AKM-V001",
        registrationNumber = "MH27AB1234",
        makeAndModel = "Tata Nexon",
        estimateDate = "15 Nov 2026"
      )
      val estItems = listOf(
        EstimateItem(estimateId = "EST_01", vehicleId = "AKM-V001", partName = "Front Bumper", oemNumber = "5424541001", quantity = 1, purchasePrice = 4900.0, sellingPrice = 4900.0)
      )

      // Save twice -> should NOT duplicate pending requirement rows
      repo.saveEstimateWithItems(est, estItems, syncRequirements = true)
      repo.saveEstimateWithItems(est, estItems, syncRequirements = true)
      assertEquals(1, dao.getRequirementsForEstimateImmediate("EST_01").size)

      // Save an uploaded batch & delete single entry then batch
      val (batch, entries) = repo.saveUploadedPartsBatch(
        estimateId = "EST_01",
        vehicleId = "AKM-V001",
        fileName = "dealer_quote.xlsx",
        fileFormat = "EXCEL",
        parsedEntries = listOf(
          UploadedPartEntry(batchId = 0, estimateId = "EST_01", partName = "Fender LH", oemNumber = "5424531050", quantity = 1, rate = 3200.0),
          UploadedPartEntry(batchId = 0, estimateId = "EST_01", partName = "Fog Lamp", oemNumber = "5424544099", quantity = 2, rate = 1200.0)
        )
      )
      assertEquals(2, entries.size)
      assertEquals(1, repo.getUploadedBatchesForEstimate("EST_01").first().size)

      repo.deleteUploadedEntry(entries.first().id)
      assertEquals(1, repo.getUploadedEntriesForEstimate("EST_01").first().size)
      assertEquals(1, repo.getUploadedBatchesForEstimate("EST_01").first().first().itemCount)

      repo.deleteUploadedBatch(batch.id)
      assertEquals(0, repo.getUploadedBatchesForEstimate("EST_01").first().size)
      assertEquals(0, repo.getUploadedEntriesForEstimate("EST_01").first().size)
    } finally {
      db.close()
    }
  }

  @Test
  fun `bulk oem upsert adds new parts and updates matching oem numbers`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    try {
      val dao = db.garageDao()
      val repo = GarageRepository(db, dao)

      dao.insertOemPart(
        OemPart(
          vehicleMake = "Tata",
          vehicleModel = "Nexon",
          partName = "Front Bumper",
          oemPartNumber = "5424541001",
          category = "Front Bumper",
          defaultPurchasePrice = 3500.0,
          defaultSellingPrice = 4500.0
        )
      )

      val summary = repo.upsertOemPartsBulk(
        listOf(
          OemPart(
            vehicleMake = "Tata",
            vehicleModel = "Nexon",
            partName = "Front Bumper Assembly Updated",
            oemPartNumber = "5424541001",
            category = "Front Bumper",
            defaultPurchasePrice = 3900.0,
            defaultSellingPrice = 5100.0,
            imageUri = "file:///data/user/0/com.example/files/oem_photos/bumper.jpg"
          ),
          OemPart(
            vehicleMake = "Hyundai",
            vehicleModel = "Creta",
            partName = "LED Headlamp LH",
            oemPartNumber = "92101-M1000",
            category = "Headlight",
            defaultPurchasePrice = 11000.0,
            defaultSellingPrice = 14500.0
          )
        )
      )

      assertEquals(1, summary.addedCount)
      assertEquals(1, summary.updatedCount)

      val allParts = dao.getAllOemPartsImmediate()
      assertEquals(2, allParts.size)
      val updatedBumper = allParts.first { it.oemPartNumber == "5424541001" }
      assertEquals("Front Bumper Assembly Updated", updatedBumper.partName)
      assertEquals(5100.0, updatedBumper.defaultSellingPrice, 0.01)
      assertEquals("file:///data/user/0/com.example/files/oem_photos/bumper.jpg", updatedBumper.imageUri)
    } finally {
      db.close()
    }
  }

  @Test
  fun `migration 2 to 3 preserves oem parts and adds new columns`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val dbFile = context.getDatabasePath("test_migration_2_3.db")
    if (dbFile.exists()) dbFile.delete()

    val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
    try {
      sqlite.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `oem_parts` (
          `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
          `vehicleMake` TEXT NOT NULL,
          `vehicleModel` TEXT NOT NULL,
          `variant` TEXT NOT NULL,
          `partName` TEXT NOT NULL,
          `oemPartNumber` TEXT NOT NULL,
          `alternatePartNumber` TEXT NOT NULL,
          `category` TEXT NOT NULL,
          `defaultPurchasePrice` REAL NOT NULL,
          `defaultSellingPrice` REAL NOT NULL,
          `preferredSupplier` TEXT NOT NULL,
          `remarks` TEXT NOT NULL
        )
        """.trimIndent()
      )
      sqlite.execSQL(
        """
        INSERT INTO `oem_parts` (
          vehicleMake, vehicleModel, variant, partName, oemPartNumber,
          alternatePartNumber, category, defaultPurchasePrice, defaultSellingPrice,
          preferredSupplier, remarks
        ) VALUES (
          'Tata', 'Nexon', 'XZ+', 'Bonnet Assembly', '5424531002',
          '', 'Bonnet', 5400.0, 7200.0, 'Amravati Auto Spares', 'Existing row'
        )
        """.trimIndent()
      )
      sqlite.version = 2
    } finally {
      sqlite.close()
    }

    val helperConfig = androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
      .name(dbFile.absolutePath)
      .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(3) {
        override fun onCreate(db: SupportSQLiteDatabase) {}
        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
          AppDatabase.MIGRATION_2_3.migrate(db)
        }
      })
      .build()
    val helper = FrameworkSQLiteOpenHelperFactory().create(helperConfig)
    try {
      val migratedDb = helper.writableDatabase
      val cursor = migratedDb.query("SELECT partName, oemPartNumber, imageUri, stockQuantity, rackLocation FROM oem_parts")
      assertTrue(cursor.moveToFirst())
      assertEquals("Bonnet Assembly", cursor.getString(0))
      assertEquals("5424531002", cursor.getString(1))
      assertEquals("", cursor.getString(2))
      assertEquals(0, cursor.getInt(3))
      assertEquals("", cursor.getString(4))
      cursor.close()
    } finally {
      helper.close()
      dbFile.delete()
    }
  }

  @Test
  @Config(sdk = [34], shadows = [ShadowTestPdfDocument::class])
  fun `executive pdf generator outputs valid multipage customer estimate`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val est = Estimate(
      id = "AKM_EST_MH27AB1234_001",
      estimateNumber = "AKM_EST_MH27AB1234_001",
      vehicleId = "AKM-V001",
      registrationNumber = "MH27AB1234",
      makeAndModel = "Tata Nexon",
      variant = "XZ+ Dual Tone",
      customerName = "Rameshwar Patil",
      customerMobile = "9823411223",
      estimateDate = "18 Nov 2026",
      estimateStatus = "Finalized",
      labourCharges = 6500.0,
      dentingCharges = 4500.0,
      paintingCharges = 7000.0,
      internalRemarks = "Complete front impact accidental job as per surveyor inspection."
    )
    val manyItems = (1..25).map { idx ->
      EstimateItem(
        estimateId = est.id,
        vehicleId = est.vehicleId,
        partName = "Front Assembly Component Item Description Number $idx With Extended Fitting Kit",
        oemNumber = "54245410${idx.toString().padStart(2, '0')}",
        quantity = if (idx % 3 == 0) 2 else 1,
        purchasePrice = 2500.0 + idx * 100.0,
        sellingPrice = 2500.0 + idx * 100.0
      )
    }

    val pdfFile: File = PdfGenerator.generateCustomerEstimatePdf(context, est, manyItems)
    try {
      assertTrue("Expected non-empty PDF file, got size=${pdfFile.length()}", pdfFile.exists() && pdfFile.length() > 0L)
      val content = pdfFile.readText()
      assertTrue("Expected PDF header, got: $content", content.startsWith("%PDF-1.4"))
      // 25 long-description items + charges + signatory must span multiple pages
      assertTrue("Expected multipage PDF, output was: $content", ShadowTestPdfDocument.lastFinishedPages >= 2)
    } finally {
      pdfFile.delete()
    }
  }

  @Test
  fun `migration 3 to 4 preserves expenses and creates physical inventory and deleted tables`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val dbFile = context.getDatabasePath("test_migration_3_4.db")
    if (dbFile.exists()) dbFile.delete()

    val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
    try {
      sqlite.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `expenses` (
          `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
          `vehicleId` TEXT,
          `vehicleRegistration` TEXT,
          `title` TEXT NOT NULL,
          `category` TEXT NOT NULL,
          `amount` REAL NOT NULL,
          `date` TEXT NOT NULL,
          `paymentMode` TEXT NOT NULL,
          `remarks` TEXT NOT NULL
        )
        """.trimIndent()
      )
      sqlite.execSQL(
        """
        INSERT INTO `expenses` (vehicleId, vehicleRegistration, title, category, amount, date, paymentMode, remarks)
        VALUES ('AKM-V001', 'MH27AB1234', 'Towing Recovery', 'Towing', 2500.0, '15/11/2026', 'Cash', 'Highway recovery')
        """.trimIndent()
      )
      sqlite.version = 3
    } finally {
      sqlite.close()
    }

    val helperConfig = androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
      .name(dbFile.absolutePath)
      .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(4) {
        override fun onCreate(db: SupportSQLiteDatabase) {}
        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
          AppDatabase.MIGRATION_3_4.migrate(db)
        }
      })
      .build()
    val helper = FrameworkSQLiteOpenHelperFactory().create(helperConfig)
    try {
      val migratedDb = helper.writableDatabase
      val cursor = migratedDb.query("SELECT title, amount, receiptPhotoUri FROM expenses")
      assertTrue(cursor.moveToFirst())
      assertEquals("Towing Recovery", cursor.getString(0))
      assertEquals(2500.0, cursor.getDouble(1), 0.01)
      assertEquals("", cursor.getString(2))
      cursor.close()

      // Verify new tables exist and accept inserts
      migratedDb.execSQL(
        """
        INSERT INTO `physical_inventory` (companyMake, vehicleModel, partName, oemPartNumber, price, stockQuantity, minStockAlert, location, photoUri, notes, updatedAt)
        VALUES ('Tata', 'Punch', 'Front Bumper', '544588510101', 4650.0, 4, 2, 'Rack A1', '', '', 1000)
        """.trimIndent()
      )
      val invCursor = migratedDb.query("SELECT companyMake, vehicleModel, location FROM physical_inventory")
      assertTrue(invCursor.moveToFirst())
      assertEquals("Tata", invCursor.getString(0))
      assertEquals("Punch", invCursor.getString(1))
      assertEquals("Rack A1", invCursor.getString(2))
      invCursor.close()
    } finally {
      helper.close()
      dbFile.delete()
    }
  }

  @Test
  fun `recently deleted archives and restores vehicles and parts and bulk inventory upserts cleanly`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    try {
      val dao = db.garageDao()
      val repo = GarageRepository(db, dao)

      val vehicle = Vehicle(
        id = "AKM-V900",
        registrationNumber = "MH10EV7729",
        make = "Tata",
        model = "Punch",
        purchaseAmount = 240000.0
      )
      repo.insertVehicle(vehicle)
      repo.deleteVehicle(vehicle)

      val deletedVehicles = repo.allDeletedVehicles.first()
      assertEquals(1, deletedVehicles.size)
      assertEquals("MH10EV7729", deletedVehicles.first().registrationNumber)
      assertEquals(0, repo.allActiveVehicles.first().size)

      repo.restoreDeletedVehicle(deletedVehicles.first())
      assertEquals(0, repo.allDeletedVehicles.first().size)
      assertEquals(1, repo.allActiveVehicles.first().size)

      // Physical inventory bulk upsert + delete + restore
      val summary1 = repo.upsertInventoryStockBulk(
        listOf(
          InventoryStockItem(companyMake = "Tata", vehicleModel = "Punch", partName = "Front Bumper", oemPartNumber = "544588510101", price = 4500.0, stockQuantity = 3, location = "Rack A1")
        )
      )
      assertEquals(1, summary1.addedCount)
      assertEquals(0, summary1.updatedCount)

      val summary2 = repo.upsertInventoryStockBulk(
        listOf(
          InventoryStockItem(companyMake = "Tata", vehicleModel = "Punch", partName = "Front Bumper Updated", oemPartNumber = "544588510101", price = 4700.0, stockQuantity = 6, location = "Rack A2")
        )
      )
      assertEquals(0, summary2.addedCount)
      assertEquals(1, summary2.updatedCount)

      val stored = repo.allPhysicalInventory.first().first()
      assertEquals("Rack A2", stored.location)
      assertEquals(6, stored.stockQuantity)

      repo.deleteInventoryItem(stored)
      assertEquals(0, repo.allPhysicalInventory.first().size)
      val deletedParts = repo.allDeletedParts.first()
      assertEquals(1, deletedParts.size)
      assertEquals("INVENTORY", deletedParts.first().sourceType)

      repo.restoreDeletedPart(deletedParts.first())
      assertEquals(1, repo.allPhysicalInventory.first().size)
      assertEquals(0, repo.allDeletedParts.first().size)
    } finally {
      db.close()
    }
  }

  @Test
  @Config(sdk = [34], shadows = [ShadowTestPdfDocument::class])
  fun `separate pending parts pdf received parts pdf and physical inventory pdf generate validly`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val reqs = listOf(
      VehiclePartRequirement(
        vehicleId = "V1",
        registrationNumber = "MH10EV7729",
        makeAndModel = "Tata Punch",
        estimateNumber = "AKM_EST_01",
        partName = "WIRING HARNESS ENGINE TO BIW EARTH BRAID",
        oemNumber = "544215610111",
        requiredQuantity = 2,
        orderedQuantity = 1,
        receivedQuantity = 0,
        installedQuantity = 0,
        sellingPrice = 1850.0,
        status = "PENDING"
      ),
      VehiclePartRequirement(
        vehicleId = "V1",
        registrationNumber = "MH10EV7729",
        makeAndModel = "Tata Punch",
        estimateNumber = "AKM_EST_01",
        partName = "LATCH ASSY BONNET",
        oemNumber = "544281110101",
        requiredQuantity = 1,
        orderedQuantity = 1,
        receivedQuantity = 1,
        installedQuantity = 0,
        sellingPrice = 1200.0,
        status = "RECEIVED"
      )
    )

    val pendingPdf = PdfGenerator.generatePartsStatusPdf(
      context = context,
      registrationNumber = "MH10EV7729",
      makeAndModel = "Tata Punch",
      mode = PdfGenerator.PartsPdfMode.PENDING,
      requirements = reqs,
      estimateNumber = "AKM_EST_01"
    )
    val receivedPdf = PdfGenerator.generatePartsStatusPdf(
      context = context,
      registrationNumber = "MH10EV7729",
      makeAndModel = "Tata Punch",
      mode = PdfGenerator.PartsPdfMode.RECEIVED,
      requirements = reqs,
      estimateNumber = "AKM_EST_01"
    )
    val stockPdf = PdfGenerator.generatePhysicalInventoryPdf(
      context = context,
      items = listOf(
        InventoryStockItem(companyMake = "Tata", vehicleModel = "Punch", partName = "Front Bumper", oemPartNumber = "544588510101", price = 4650.0, stockQuantity = 4, location = "Rack A1")
      ),
      companyFilter = "Tata"
    )
    try {
      assertTrue(pendingPdf.exists() && pendingPdf.readText().startsWith("%PDF-1.4"))
      assertTrue(receivedPdf.exists() && receivedPdf.readText().startsWith("%PDF-1.4"))
      assertTrue(stockPdf.exists() && stockPdf.readText().startsWith("%PDF-1.4"))
    } finally {
      pendingPdf.delete()
      receivedPdf.delete()
      stockPdf.delete()
    }
  }

  @Test
  fun `markPartInstalled auto deducts physical inventory and oem stock and triggers low stock alert`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    try {
      val dao = db.garageDao()
      val repo = GarageRepository(db, dao)

      dao.insertInventoryItem(
        InventoryStockItem(
          companyMake = "Tata",
          vehicleModel = "Punch",
          partName = "Front Bumper",
          oemPartNumber = "544588510101",
          price = 4650.0,
          stockQuantity = 3,
          minStockAlert = 2,
          location = "Rack A1"
        )
      )
      dao.insertInventoryItem(
        InventoryStockItem(
          companyMake = "Hyundai",
          vehicleModel = "Creta",
          partName = "Headlight Assembly LH",
          oemPartNumber = "N/A",
          price = 8900.0,
          stockQuantity = 2,
          minStockAlert = 1,
          location = "Rack B2"
        )
      )
      dao.insertOemPart(
        OemPart(
          vehicleMake = "Tata",
          vehicleModel = "Punch",
          partName = "Front Bumper",
          oemPartNumber = "544588510101",
          category = "Front Bumper",
          stockQuantity = 3
        )
      )

      val reqOemId = repo.insertRequirement(
        VehiclePartRequirement(
          vehicleId = "AKM-V001",
          registrationNumber = "MH10EV7729",
          makeAndModel = "Tata Punch",
          partName = "Front Bumper",
          oemNumber = "544588510101",
          requiredQuantity = 2,
          receivedQuantity = 2,
          installedQuantity = 0,
          status = "RECEIVED"
        )
      )
      val reqNameFallbackId = repo.insertRequirement(
        VehiclePartRequirement(
          vehicleId = "AKM-V002",
          registrationNumber = "MH27CD4455",
          makeAndModel = "Hyundai Creta",
          partName = "Headlight Assembly LH",
          oemNumber = "N/A",
          requiredQuantity = 1,
          receivedQuantity = 1,
          installedQuantity = 0,
          status = "RECEIVED"
        )
      )

      val outcome1 = repo.markPartInstalled(reqOemId, 1)!!
      assertEquals(1, outcome1.deductedQty)
      assertEquals(2, outcome1.remainingStockQty)
      assertTrue(outcome1.isLowStockAlert)

      val invAfter1 = dao.getAllPhysicalInventoryImmediate()
      assertEquals(2, invAfter1.first { it.oemPartNumber == "544588510101" }.stockQuantity)
      assertEquals(2, dao.getAllOemPartsImmediate().first { it.oemPartNumber == "544588510101" }.stockQuantity)

      // Name + Make/Model fallback deduction when OEM is N/A
      val outcome2 = repo.markPartInstalled(reqNameFallbackId, 1)!!
      assertEquals(1, outcome2.deductedQty)
      assertEquals(1, outcome2.remainingStockQty)
      assertTrue(outcome2.isLowStockAlert)
      assertEquals(1, dao.getAllPhysicalInventoryImmediate().first { it.partName == "Headlight Assembly LH" }.stockQuantity)
    } finally {
      db.close()
    }
  }

  @Test
  fun `bulkUpdateRequirementsStatus updates pending ordered received with logs and installed with stock deduction`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    try {
      val dao = db.garageDao()
      val repo = GarageRepository(db, dao)

      dao.insertInventoryItem(
        InventoryStockItem(
          companyMake = "Tata",
          vehicleModel = "Nexon",
          partName = "Fender RH",
          oemPartNumber = "5424531060",
          stockQuantity = 5,
          minStockAlert = 3
        )
      )

      val r1 = repo.insertRequirement(
        VehiclePartRequirement(
          vehicleId = "AKM-V010",
          registrationNumber = "MH27AA1111",
          makeAndModel = "Tata Nexon",
          partName = "Fender RH",
          oemNumber = "5424531060",
          requiredQuantity = 2,
          status = "PENDING"
        )
      )
      val r2 = repo.insertRequirement(
        VehiclePartRequirement(
          vehicleId = "AKM-V010",
          registrationNumber = "MH27AA1111",
          makeAndModel = "Tata Nexon",
          partName = "Fog Lamp LH",
          oemNumber = "5424544099",
          requiredQuantity = 1,
          status = "PENDING"
        )
      )

      val ordOutcome = repo.bulkUpdateRequirementsStatus(listOf(r1, r2), "ORDERED", "Mahavir Auto Spares")
      assertEquals(2, ordOutcome.updatedCount)
      assertEquals("ORDERED", dao.getRequirementById(r1)!!.status)
      assertEquals("Mahavir Auto Spares", dao.getRequirementById(r2)!!.preferredSupplier)

      val recOutcome = repo.bulkUpdateRequirementsStatus(listOf(r1, r2), "RECEIVED", "Mahavir Auto Spares")
      assertEquals(2, recOutcome.updatedCount)
      assertEquals("RECEIVED", dao.getRequirementById(r1)!!.status)
      assertEquals(2, dao.getRequirementById(r1)!!.receivedQuantity)
      assertEquals(2, repo.allReceivingLogs.first().size)

      val instOutcome = repo.bulkUpdateRequirementsStatus(listOf(r1, r2), "INSTALLED")
      assertEquals(2, instOutcome.updatedCount)
      assertEquals(2, instOutcome.totalDeductedFromStock)
      assertTrue(instOutcome.lowStockWarnings.isNotEmpty())
      assertEquals("INSTALLED", dao.getRequirementById(r1)!!.status)
      assertEquals(3, dao.getAllPhysicalInventoryImmediate().first().stockQuantity)

      val pendOutcome = repo.bulkUpdateRequirementsStatus(listOf(r2), "PENDING")
      assertEquals(1, pendOutcome.updatedCount)
      assertEquals("PENDING", dao.getRequirementById(r2)!!.status)
      assertEquals(0, dao.getRequirementById(r2)!!.receivedQuantity)
    } finally {
      db.close()
    }
  }

  @Test
  fun `saveNewVehicleSafe avoids active and recently deleted vehicle id collisions`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    try {
      val dao = db.garageDao()
      val repo = GarageRepository(db, dao)

      val v1 = Vehicle(id = "AKM-V001", registrationNumber = "MH27AB0001", make = "Tata", model = "Nexon")
      repo.insertVehicle(v1)
      repo.deleteVehicle(v1) // now AKM-V001 is in deleted_vehicles

      val v2 = Vehicle(id = "AKM-V002", registrationNumber = "MH27AB0002", make = "Maruti", model = "Swift")
      repo.insertVehicle(v2)

      // Incoming vehicle attempting to reuse AKM-V001 must get bumped to AKM-V003 safely
      val saved = repo.saveNewVehicleSafe(
        Vehicle(id = "AKM-V001", registrationNumber = "MH27AB0003", make = "Hyundai", model = "Creta")
      )
      assertEquals("AKM-V003", saved.id)
      val active = repo.allActiveVehicles.first()
      assertEquals(2, active.size)
      assertTrue(active.any { it.registrationNumber == "MH27AB0002" && it.id == "AKM-V002" })
      assertTrue(active.any { it.registrationNumber == "MH27AB0003" && it.id == "AKM-V003" })
    } finally {
      db.close()
    }
  }

  @Test
  fun `app lock helper hashes pin securely verifies and clears`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val prefs = context.getSharedPreferences("test_app_lock_prefs", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()

    assertFalse(AppLockHelper.isLockEnabled(prefs))
    assertFalse(AppLockHelper.hasPinConfigured(prefs))

    AppLockHelper.savePin(prefs, "4826", enableLock = true)
    assertTrue(AppLockHelper.hasPinConfigured(prefs))
    assertTrue(AppLockHelper.isLockEnabled(prefs))
    assertTrue(AppLockHelper.verifyPin(prefs, "4826"))
    assertFalse(AppLockHelper.verifyPin(prefs, "0000"))

    AppLockHelper.clearPinAndDisable(prefs)
    assertFalse(AppLockHelper.isLockEnabled(prefs))
    assertFalse(AppLockHelper.hasPinConfigured(prefs))
    assertFalse(AppLockHelper.verifyPin(prefs, "4826"))
  }

  @Test
  fun `backup helper exports full json parses preview and restores room tables`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db1 = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    val db2 = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    try {
      val repo1 = GarageRepository(db1, db1.garageDao())
      val repo2 = GarageRepository(db2, db2.garageDao())

      repo1.insertVehicle(Vehicle(id = "AKM-V777", registrationNumber = "MH27XY7777", make = "Tata", model = "Harrier", purchaseAmount = 450000.0))
      repo1.insertOemPart(OemPart(vehicleMake = "Tata", vehicleModel = "Harrier", partName = "Front Grille", oemPartNumber = "544988810101", category = "Front Bumper"))
      repo1.upsertInventoryStockBulk(
        listOf(InventoryStockItem(companyMake = "Tata", vehicleModel = "Harrier", partName = "Front Grille", oemPartNumber = "544988810101", stockQuantity = 2))
      )

      val (json, exportPreview) = repo1.exportBackupJson("6.0")
      assertEquals(1, exportPreview.vehiclesCount)
      assertEquals(1, exportPreview.oemPartsCount)
      assertEquals(1, exportPreview.stockItemsCount)

      val parsedPreview = BackupHelper.parsePreview(json)
      assertEquals("AK MOTORS AMRAVATI", parsedPreview.workshopName)
      assertEquals(1, parsedPreview.vehiclesCount)

      val restoredPreview = repo2.restoreBackupJson(json)
      assertEquals(1, restoredPreview.vehiclesCount)
      assertEquals("MH27XY7777", repo2.allActiveVehicles.first().first().registrationNumber)
      assertEquals(1, repo2.allOemParts.first().size)
      assertEquals(1, repo2.allPhysicalInventory.first().size)
    } finally {
      db1.close()
      db2.close()
    }
  }

  @Test
  @Config(sdk = [34], shadows = [ShadowTestPdfDocument::class])
  fun `delivery gate pass internal audit and vehicle dossier pdfs generate validly with hi res canvas`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val vehicle = Vehicle(
      id = "AKM-V055",
      registrationNumber = "MH27GP5555",
      make = "Mahindra",
      model = "Scorpio-N",
      variant = "Z8L",
      sellerName = "Suresh Deshmukh",
      sellerMobile = "9876543210",
      repairStatus = "Ready for Delivery"
    )
    val reqs = listOf(
      VehiclePartRequirement(
        vehicleId = vehicle.id,
        registrationNumber = vehicle.registrationNumber,
        makeAndModel = "Mahindra Scorpio-N",
        partName = "FRONT BUMPER ASSEMBLY",
        oemNumber = "0101AB1234N",
        requiredQuantity = 1,
        receivedQuantity = 1,
        installedQuantity = 1,
        purchasePrice = 6500.0,
        sellingPrice = 8200.0,
        status = "INSTALLED"
      )
    )
    val est = Estimate(
      id = "AKM_EST_MH27GP5555_01",
      estimateNumber = "AKM_EST_MH27GP5555_01",
      vehicleId = vehicle.id,
      registrationNumber = vehicle.registrationNumber,
      makeAndModel = "Mahindra Scorpio-N",
      estimateDate = "28 Nov 2026",
      labourCharges = 4000.0
    )
    val items = listOf(
      EstimateItem(
        estimateId = est.id,
        vehicleId = vehicle.id,
        partName = "FRONT BUMPER ASSEMBLY",
        oemNumber = "0101AB1234N",
        quantity = 1,
        purchasePrice = 6500.0,
        sellingPrice = 8200.0
      )
    )

    val gatePassFile = PdfGenerator.generateDeliveryGatePassPdf(
      context = context,
      vehicle = vehicle,
      requirements = reqs,
      estimates = listOf(est),
      payments = emptyList(),
      totalExpenses = 1500.0,
      gatePassNotes = "Delivered cleanly after test drive"
    )
    val internalFile = PdfGenerator.generateInternalEstimatePdf(context, est, items)
    val dossierFile = PdfGenerator.generateVehicleReportPdf(context, vehicle, 1, 1500.0, 0)
    try {
      assertTrue(gatePassFile.exists() && gatePassFile.readText().startsWith("%PDF-1.4"))
      assertTrue(internalFile.exists() && internalFile.readText().startsWith("%PDF-1.4"))
      assertTrue(dossierFile.exists() && dossierFile.readText().startsWith("%PDF-1.4"))
    } finally {
      gatePassFile.delete()
      internalFile.delete()
      dossierFile.delete()
    }
  }

  @Test
  fun `multi-device sync id generator and firestore mappers produce rule-compliant non-colliding payloads`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    SyncIdGenerator.configureDeviceSalt("phone_1_amravati")
    val id1 = SyncIdGenerator.nextId()
    val id2 = SyncIdGenerator.nextId()
    SyncIdGenerator.configureDeviceSalt("phone_2_workshop")
    val id3 = SyncIdGenerator.nextId()

    assertTrue(id1 > 0L)
    assertTrue(id2 > 0L)
    assertTrue(id3 > 0L)
    assertTrue(id1 != id2)
    assertTrue(id2 != id3)

    val vehicleMap = FirestoreMappers.vehicleToMap(
      context = context,
      v = Vehicle(id = "AKM-V901", registrationNumber = "", make = "", model = ""),
      deviceId = "phone_1",
      uid = "uid_owner",
      isCreate = true
    )
    assertTrue((vehicleMap["registrationNumber"] as String).isNotBlank())
    assertTrue((vehicleMap["make"] as String).isNotBlank())
    assertTrue((vehicleMap["model"] as String).isNotBlank())
    assertTrue(vehicleMap.containsKey("createdAt"))
    assertTrue(vehicleMap.containsKey("updatedAt"))

    val updateVehicleMap = FirestoreMappers.vehicleToMap(
      context = context,
      v = Vehicle(id = "AKM-V901", registrationNumber = "MH27AB1234", make = "Tata", model = "Nexon"),
      deviceId = "phone_2",
      uid = "uid_staff",
      isCreate = false
    )
    assertFalse(updateVehicleMap.containsKey("createdAt"))

    val reqMap = FirestoreMappers.requirementToMap(
      r = VehiclePartRequirement(
        id = id1,
        vehicleId = "",
        registrationNumber = "",
        makeAndModel = "",
        partName = "",
        oemNumber = ""
      ),
      deviceId = "phone_2",
      uid = "uid_staff",
      isCreate = true
    )
    assertTrue((reqMap["vehicleId"] as String).isNotBlank())
    assertTrue((reqMap["registrationNumber"] as String).isNotBlank())
    assertTrue(reqMap.containsKey("makeAndModel"))
    assertTrue((reqMap["partName"] as String).isNotBlank())

    val estMap = FirestoreMappers.estimateToMap(
      e = Estimate(
        id = "AKM_EST_901",
        estimateNumber = "",
        vehicleId = "",
        registrationNumber = "",
        makeAndModel = ""
      ),
      deviceId = "phone_3",
      uid = "uid_staff",
      isCreate = true
    )
    assertTrue((estMap["vehicleId"] as String).isNotBlank())
    assertTrue((estMap["estimateNumber"] as String).isNotBlank())

    val usedPartMap = FirestoreMappers.usedCarPartToMap(
      context = context,
      u = UsedCarPart(
        id = id2,
        vehicleId = "",
        registrationNumber = "",
        makeAndModel = "",
        partName = ""
      ),
      deviceId = "phone_4",
      uid = "uid_staff",
      isCreate = true
    )
    assertTrue((usedPartMap["vehicleId"] as String).isNotBlank())
    assertTrue((usedPartMap["partName"] as String).isNotBlank())

    val docMap = FirestoreMappers.vehicleDocumentToMap(
      context = context,
      d = VehicleDocument(
        id = id3,
        vehicleId = "",
        registrationNumber = "",
        category = "",
        title = "",
        fileUri = ""
      ),
      deviceId = "phone_5",
      uid = "uid_staff",
      isCreate = true
    )
    assertTrue((docMap["vehicleId"] as String).isNotBlank())
    assertTrue((docMap["category"] as String).isNotBlank())
    assertTrue((docMap["title"] as String).isNotBlank())
  }

  @Test
  fun `migration 4 to 5 creates vehicle_documents and used_car_parts while preserving v4 data`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val dbName = "akm_mig_4_5_test.db"
    context.deleteDatabase(dbName)
    try {
      val openHelper = FrameworkSQLiteOpenHelperFactory().create(
        androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
          .name(dbName)
          .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(4) {
            override fun onCreate(db: SupportSQLiteDatabase) {
              db.execSQL("CREATE TABLE IF NOT EXISTS vehicles (id TEXT NOT NULL PRIMARY KEY, registrationNumber TEXT NOT NULL, make TEXT NOT NULL, model TEXT NOT NULL, variant TEXT NOT NULL, manufacturingYear INTEGER NOT NULL, registrationYear INTEGER NOT NULL, fuelType TEXT NOT NULL, transmission TEXT NOT NULL, ownership TEXT NOT NULL, engineNumber TEXT NOT NULL, chassisNumber TEXT NOT NULL, rcAvailable INTEGER NOT NULL, purchaseDate TEXT NOT NULL, purchaseAmount REAL NOT NULL, sellerName TEXT NOT NULL, sellerMobile TEXT NOT NULL, vehicleLocation TEXT NOT NULL, vehicleCondition TEXT NOT NULL, arrivalDate TEXT NOT NULL, expectedDeliveryDate TEXT NOT NULL, repairStatus TEXT NOT NULL, notes TEXT NOT NULL, mainPhotoUri TEXT NOT NULL, isArchived INTEGER NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
              db.execSQL("INSERT INTO vehicles VALUES ('AKM-V010','MH27MIG45','Tata','Nexon','XZ',2023,2023,'Diesel','Manual','1st Owner','','',1,'01 Nov 2026',250000.0,'Test','','Amravati','Accidental','01 Nov 2026','','Purchased','','',0,1000,1000)")
            }
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
          })
          .build()
      )
      val rawDb = openHelper.writableDatabase
      AppDatabase.MIGRATION_4_5.migrate(rawDb)

      rawDb.execSQL("INSERT INTO vehicle_documents (vehicleId, registrationNumber, category, title, documentNumber, fileUri, mimeType, fileName, isWatermarked, notes, uploadedAt, updatedAt) VALUES ('AKM-V010','MH27MIG45','Original RC','RC Copy','MH27MIG45','','application/pdf','rc.pdf',1,'',1000,1000)")
      rawDb.execSQL("INSERT INTO used_car_parts (vehicleId, registrationNumber, makeAndModel, partName, partCode, status, conditionGrade, photoUri, vendorName, vendorMobile, agreedPrice, estimatedNewPrice, receivedDate, notes, createdAt, updatedAt) VALUES ('AKM-V010','MH27MIG45','Tata Nexon','Front Door LH','DOOR-01','RECEIVED','Good Working','','Amravati Salvage','9999988888',4500.0,14500.0,'20 Nov 2026','',1000,1000)")

      val vCur = rawDb.query("SELECT registrationNumber FROM vehicles WHERE id='AKM-V010'")
      assertTrue(vCur.moveToFirst())
      assertEquals("MH27MIG45", vCur.getString(0))
      vCur.close()

      val dCur = rawDb.query("SELECT category FROM vehicle_documents WHERE vehicleId='AKM-V010'")
      assertTrue(dCur.moveToFirst())
      assertEquals("Original RC", dCur.getString(0))
      dCur.close()

      val uCur = rawDb.query("SELECT status FROM used_car_parts WHERE vehicleId='AKM-V010'")
      assertTrue(uCur.moveToFirst())
      assertEquals("RECEIVED", uCur.getString(0))
      uCur.close()
      openHelper.close()
    } finally {
      context.deleteDatabase(dbName)
    }
  }

  @Test
  fun `used car parts remain isolated from parts control and vehicle documents + backup v5 roundtrip`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db1 = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    val db2 = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    try {
      val repo1 = GarageRepository(db1, db1.garageDao())
      val repo2 = GarageRepository(db2, db2.garageDao())

      val veh = Vehicle(id = "AKM-V888", registrationNumber = "MH27UC8888", make = "Hyundai", model = "Creta")
      repo1.insertVehicle(veh)

      repo1.insertVehicleDocument(
        VehicleDocument(vehicleId = veh.id, category = "Aadhaar Card", title = "Owner Aadhaar", documentNumber = "XXXX-1234", fileUri = "", mimeType = "image/jpeg", fileName = "aadhaar.jpg")
      )
      val usedId = repo1.insertUsedCarPart(
        UsedCarPart(vehicleId = veh.id, registrationNumber = veh.registrationNumber, partName = "Used Alloy Wheel", status = "PENDING", agreedPrice = 3200.0, estimatedNewPrice = 9500.0)
      )

      // Strict separation: UsedCarPart must NOT appear in PartsControl / PendingParts requirements
      assertEquals(0, repo1.allRequirements.first().size)
      assertEquals(1, repo1.getUsedPartsForVehicle(veh.id).first().size)
      assertEquals(1, repo1.getDocumentsForVehicle(veh.id).first().size)

      // Backup v5 roundtrip preserves both vehicle_documents & used_car_parts
      val (json, preview) = repo1.exportBackupJson("6.5")
      assertTrue(preview.totalRecords >= 3)
      repo2.restoreBackupJson(json)
      assertEquals(1, repo2.getDocumentsForVehicle(veh.id).first().size)
      assertEquals(1, repo2.getUsedPartsForVehicle(veh.id).first().size)
      assertEquals("Used Alloy Wheel", repo2.getUsedPartsForVehicle(veh.id).first().first().partName)

      // Soft delete UsedCarPart archives as USED_PART and restores cleanly
      val insertedUsed = repo1.getUsedPartsForVehicle(veh.id).first().first { it.id == usedId }
      repo1.deleteUsedCarPart(insertedUsed)
      assertEquals(0, repo1.getUsedPartsForVehicle(veh.id).first().size)
      val deletedUsed = repo1.allDeletedParts.first().first { it.sourceType == "USED_PART" }
      repo1.restoreDeletedPart(deletedUsed)
      assertEquals(1, repo1.getUsedPartsForVehicle(veh.id).first().size)
    } finally {
      db1.close()
      db2.close()
    }
  }

  @Test
  @Config(sdk = [34], shadows = [ShadowTestPdfDocument::class])
  fun `watermarked documents pdf and used car parts pdf generate valid files`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val vehicle = Vehicle(id = "AKM-V901", registrationNumber = "MH27DOC01", make = "Tata", model = "Punch")
    val docs = listOf(
      VehicleDocument(vehicleId = vehicle.id, category = "Original RC", title = "RC Smart Card", documentNumber = "MH27DOC01", fileUri = "", mimeType = "application/pdf", fileName = "rc_smart.pdf"),
      VehicleDocument(vehicleId = vehicle.id, category = "PAN Card", title = "Owner PAN", documentNumber = "ABCDE1234F", fileUri = "", mimeType = "image/jpeg", fileName = "pan.jpg")
    )
    val usedParts = listOf(
      UsedCarPart(vehicleId = vehicle.id, registrationNumber = vehicle.registrationNumber, partName = "Rear Bumper Salvage", partCode = "RB-01", status = "RECEIVED", conditionGrade = "Good Working", vendorName = "Vidarbha Salvage", agreedPrice = 2800.0, estimatedNewPrice = 7500.0)
    )

    val docsPdf = PdfGenerator.generateWatermarkedDocumentsPdf(context, vehicle, docs)
    val usedPdf = PdfGenerator.generateUsedCarPartsPdf(context, vehicle, usedParts)
    try {
      assertTrue(docsPdf.exists() && docsPdf.readText().startsWith("%PDF-1.4"))
      assertTrue(usedPdf.exists() && usedPdf.readText().startsWith("%PDF-1.4"))
    } finally {
      docsPdf.delete()
      usedPdf.delete()
    }
  }

  @Test
  fun `migration 5 to 6 creates deleted_estimates table cleanly`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val dbName = "akm_mig_5_6_test.db"
    context.deleteDatabase(dbName)
    try {
      val openHelper = FrameworkSQLiteOpenHelperFactory().create(
        androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
          .name(dbName)
          .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(5) {
            override fun onCreate(db: SupportSQLiteDatabase) {
              db.execSQL("CREATE TABLE IF NOT EXISTS vehicles (id TEXT NOT NULL PRIMARY KEY, registrationNumber TEXT NOT NULL, make TEXT NOT NULL, model TEXT NOT NULL, variant TEXT NOT NULL, manufacturingYear INTEGER NOT NULL, registrationYear INTEGER NOT NULL, fuelType TEXT NOT NULL, transmission TEXT NOT NULL, ownership TEXT NOT NULL, engineNumber TEXT NOT NULL, chassisNumber TEXT NOT NULL, rcAvailable INTEGER NOT NULL, purchaseDate TEXT NOT NULL, purchaseAmount REAL NOT NULL, sellerName TEXT NOT NULL, sellerMobile TEXT NOT NULL, vehicleLocation TEXT NOT NULL, vehicleCondition TEXT NOT NULL, arrivalDate TEXT NOT NULL, expectedDeliveryDate TEXT NOT NULL, repairStatus TEXT NOT NULL, notes TEXT NOT NULL, mainPhotoUri TEXT NOT NULL, isArchived INTEGER NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
            }
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
          })
          .build()
      )
      val rawDb = openHelper.writableDatabase
      AppDatabase.MIGRATION_5_6.migrate(rawDb)

      rawDb.execSQL(
        "INSERT INTO deleted_estimates (estimateId, estimateNumber, vehicleId, registrationNumber, makeAndModel, variant, customerName, customerMobile, estimateDate, estimateStatus, labourCharges, dentingCharges, paintingCharges, mechanicalCharges, otherCharges, discount, internalRemarks, originalCreatedAt, itemsJson, itemsCount, grandTotal, deletedAt) " +
          "VALUES ('EST_M6', 'EST_M6', 'AKM-V1', 'MH27TR06', 'Tata Nexon', 'XZ', 'Ravi', '9999900000', '01 Dec 2026', 'Draft', 1000.0, 0.0, 0.0, 0.0, 0.0, 0.0, '', 1000, '[]', 0, 1000.0, 2000)"
      )
      val cur = rawDb.query("SELECT estimateNumber, grandTotal FROM deleted_estimates WHERE estimateId='EST_M6'")
      assertTrue(cur.moveToFirst())
      assertEquals("EST_M6", cur.getString(0))
      assertEquals(1000.0, cur.getDouble(1), 0.01)
      cur.close()
      openHelper.close()
    } finally {
      context.deleteDatabase(dbName)
    }
  }

  @Test
  fun `deleted estimate archives restores with items supports backup v6 and bulk deletes requirements`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db1 = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    val db2 = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    try {
      val repo1 = GarageRepository(db1, db1.garageDao())
      val repo2 = GarageRepository(db2, db2.garageDao())

      val veh = Vehicle(id = "AKM-V600", registrationNumber = "MH27EST06", make = "Tata", model = "Altroz")
      repo1.insertVehicle(veh)

      val est = Estimate(
        id = "AKM_EST_006",
        estimateNumber = "AKM_EST_006",
        vehicleId = veh.id,
        registrationNumber = veh.registrationNumber,
        makeAndModel = "Tata Altroz",
        customerName = "Suresh",
        estimateDate = "05 Dec 2026",
        labourCharges = 2000.0
      )
      val estItems = listOf(
        EstimateItem(estimateId = est.id, vehicleId = veh.id, partName = "Front Bumper", oemNumber = "5445001", quantity = 1, purchasePrice = 3000.0, sellingPrice = 4200.0)
      )
      repo1.saveEstimateWithItems(est, estItems, syncRequirements = false)

      // Delete estimate -> must move into deleted_estimates with serialized items
      repo1.deleteEstimate(est)
      assertEquals(0, repo1.allEstimates.first().size)
      val archivedEstimates = repo1.allDeletedEstimates.first()
      assertEquals(1, archivedEstimates.size)
      assertEquals(6200.0, archivedEstimates.first().grandTotal, 0.01)
      assertEquals(1, archivedEstimates.first().itemsCount)

      // Backup & Restore v6 must preserve deleted_estimates
      val (json, preview) = repo1.exportBackupJson("6.0")
      assertEquals(1, preview.deletedEstimatesCount)
      val restorePreview = repo2.restoreBackupJson(json)
      assertEquals(1, restorePreview.deletedEstimatesCount)
      val archivedInDb2 = repo2.allDeletedEstimates.first()
      assertEquals(1, archivedInDb2.size)

      // Restoring from Recently Deleted recreates estimate + items and clears trash record
      repo2.restoreDeletedEstimate(archivedInDb2.first())
      assertEquals(0, repo2.allDeletedEstimates.first().size)
      val restoredEstimates = repo2.allEstimates.first()
      assertEquals(1, restoredEstimates.size)
      assertEquals("AKM_EST_006", restoredEstimates.first().estimateNumber)
      val restoredItems = repo2.getItemsForEstimate(restoredEstimates.first().id).first()
      assertEquals(1, restoredItems.size)
      assertEquals("Front Bumper", restoredItems.first().partName)

      // Bulk delete VOR & Normal requirements -> archives both in deleted_parts
      val r1 = repo1.insertRequirement(
        VehiclePartRequirement(vehicleId = veh.id, registrationNumber = veh.registrationNumber, makeAndModel = "Tata Altroz", partName = "VOR Bumper", oemNumber = "OEM-VOR-1", priority = "VOR", status = "PENDING")
      )
      val r2 = repo1.insertRequirement(
        VehiclePartRequirement(vehicleId = veh.id, registrationNumber = veh.registrationNumber, makeAndModel = "Tata Altroz", partName = "Clip Set", oemNumber = "OEM-NRM-2", priority = "Normal", status = "PENDING")
      )
      val deletedCnt = repo1.bulkDeleteRequirements(listOf(r1, r2))
      assertEquals(2, deletedCnt)
      assertEquals(0, repo1.allRequirements.first().size)
      assertEquals(2, repo1.allDeletedParts.first().size)
    } finally {
      db1.close()
      db2.close()
    }
  }

  @Test
  @Config(sdk = [34], shadows = [ShadowTestPdfDocument::class])
  fun `vor priority syncs with estimate items and renders in estimate and parts status pdfs`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    try {
      val dao = db.garageDao()
      val repo = GarageRepository(db, dao)
      val est = Estimate(
        id = "EST_VOR_1",
        estimateNumber = "EST_VOR_1",
        vehicleId = "AKM-VVOR",
        registrationNumber = "MH27 VOR 2026",
        makeAndModel = "Hyundai Creta",
        estimateDate = "06 Dec 2026",
        labourCharges = 2500.0
      )
      val items = listOf(
        EstimateItem(
          estimateId = est.id,
          vehicleId = est.vehicleId,
          partName = "Front Bumper Assembly (OEM Genuine)",
          oemNumber = "86511-M0000",
          quantity = 1,
          purchasePrice = 9500.0,
          sellingPrice = 9500.0
        ),
        EstimateItem(
          estimateId = est.id,
          vehicleId = est.vehicleId,
          partName = "Headlight LH",
          oemNumber = "92101-M0000",
          quantity = 1,
          purchasePrice = 11000.0,
          sellingPrice = 11000.0
        )
      )

      val vorKeys = PdfGenerator.buildVorPartKeysFromItems(
        listOf("Front Bumper Assembly" to "86511-M0000")
      )
      repo.saveEstimateWithItems(
        estimate = est,
        items = items,
        syncRequirements = true,
        vorPartKeys = vorKeys
      )

      val savedReqs = repo.getRequirementsForVehicleImmediate(est.vehicleId)
      assertEquals(2, savedReqs.size)
      assertEquals("VOR", savedReqs.first { it.oemNumber == "86511-M0000" }.priority)
      assertEquals("Normal", savedReqs.first { it.oemNumber == "92101-M0000" }.priority)

      val derivedVorKeys = PdfGenerator.buildVorPartKeys(savedReqs)
      assertTrue(PdfGenerator.isItemVor("Front Bumper Assembly (OEM Genuine)", "86511-M0000", derivedVorKeys))
      assertFalse(PdfGenerator.isItemVor("Headlight LH", "92101-M0000", derivedVorKeys))

      // Re-save swapping VOR to Headlight LH and clearing Front Bumper
      repo.saveEstimateWithItems(
        estimate = est,
        items = items,
        syncRequirements = true,
        vorPartKeys = PdfGenerator.buildVorPartKeysFromItems(listOf("Headlight LH" to "92101-M0000")),
        clearedVorPartKeys = vorKeys
      )
      val updatedReqs = repo.getRequirementsForVehicleImmediate(est.vehicleId)
      assertEquals("Normal", updatedReqs.first { it.oemNumber == "86511-M0000" }.priority)
      assertEquals("VOR", updatedReqs.first { it.oemNumber == "92101-M0000" }.priority)

      val updatedVorKeys = PdfGenerator.buildVorPartKeys(updatedReqs)
      val custPdf = PdfGenerator.generateCustomerEstimatePdf(context, est, items, updatedVorKeys)
      assertTrue(custPdf.exists() && custPdf.readText().startsWith("%PDF-1.4"))
      val intPdf = PdfGenerator.generateInternalEstimatePdf(context, est, items, updatedVorKeys)
      assertTrue(intPdf.exists() && intPdf.readText().startsWith("%PDF-1.4"))
      val partsPdf = PdfGenerator.generatePartsStatusPdf(
        context = context,
        registrationNumber = est.registrationNumber,
        makeAndModel = est.makeAndModel,
        mode = PdfGenerator.PartsPdfMode.PENDING,
        requirements = updatedReqs,
        estimateNumber = est.estimateNumber
      )
      assertTrue(partsPdf.exists() && partsPdf.readText().startsWith("%PDF-1.4"))

      val waText = WhatsAppHelper.buildCustomerEstimateMessage(est, items, updatedVorKeys)
      assertTrue(waText.contains("*[VOR]*"))
    } finally {
      db.close()
    }
  }

  @Test
  @Config(sdk = [34], shadows = [ShadowTestPdfDocument::class])
  fun `vehicle bill totals combine estimate expenses and used parts and generate pdf`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val vehicle = Vehicle(
      id = "AKM-VBILL",
      registrationNumber = "MH27 BILL 9999",
      make = "Maruti Suzuki",
      model = "Swift",
      variant = "ZXi+",
      sellerName = "Rahul Deshmukh",
      sellerMobile = "9876543210",
      repairStatus = "Ready for Delivery"
    )
    val est = Estimate(
      id = "EST_BILL_1",
      estimateNumber = "EST_BILL_1",
      vehicleId = vehicle.id,
      registrationNumber = vehicle.registrationNumber,
      makeAndModel = "Maruti Suzuki Swift",
      estimateDate = "06 Dec 2026",
      estimateStatus = "Finalized",
      labourCharges = 4000.0,
      dentingCharges = 2500.0,
      paintingCharges = 5000.0,
      discount = 500.0
    )
    val estItems = listOf(
      EstimateItem(
        estimateId = est.id,
        vehicleId = vehicle.id,
        partName = "Front Bumper",
        oemNumber = "71711M74L00",
        quantity = 1,
        purchasePrice = 6000.0,
        sellingPrice = 6000.0
      )
    )
    // Estimate total = 6000 + (4000 + 2500 + 5000) - 500 = 17000.0
    val bundle = PdfGenerator.VehicleBillEstimateBundle(est, estItems)
    val expenses = listOf(
      Expense(
        vehicleId = vehicle.id,
        vehicleRegistration = vehicle.registrationNumber,
        title = "Towing Crane Charge",
        category = "Towing",
        amount = 2200.0,
        date = "05 Dec 2026"
      ),
      Expense(
        vehicleId = vehicle.id,
        vehicleRegistration = vehicle.registrationNumber,
        title = "Wheel Alignment",
        category = "Outside Job",
        amount = 800.0,
        date = "06 Dec 2026"
      )
    )
    val usedParts = listOf(
      UsedCarPart(
        vehicleId = vehicle.id,
        registrationNumber = vehicle.registrationNumber,
        partName = "Used Radiator Fan Motor",
        partCode = "USED-FAN-01",
        vendorName = "Nagpur Auto Yard",
        agreedPrice = 3500.0,
        status = "INSTALLED"
      )
    )
    val payments = listOf(
      CustomerPayment(
        vehicleId = vehicle.id,
        vehicleRegistration = vehicle.registrationNumber,
        amount = 10000.0,
        date = "06 Dec 2026",
        paymentMode = "UPI"
      )
    )

    val totals = PdfGenerator.computeVehicleBillTotals(
      estimateBundles = listOf(bundle),
      expenses = expenses,
      usedParts = usedParts,
      payments = payments
    )
    assertEquals(17000.0, totals.estimateAmount, 0.01)
    assertEquals(3000.0, totals.expensesAmount, 0.01)
    assertEquals(3500.0, totals.usedPartsAmount, 0.01)
    assertEquals(23500.0, totals.grandBillTotal, 0.01)
    assertEquals(10000.0, totals.paymentsReceived, 0.01)
    assertEquals(13500.0, totals.balanceDue, 0.01)

    val billPdf = PdfGenerator.generateVehicleBillPdf(
      context = context,
      vehicle = vehicle,
      estimateBundles = listOf(bundle),
      expenses = expenses,
      usedParts = usedParts,
      payments = payments,
      billNotes = "Delivered after test drive"
    )
    assertTrue(billPdf.exists())
    assertTrue(billPdf.readText().startsWith("%PDF-1.4"))

    val billMsg = WhatsAppHelper.buildVehicleBillMessage(
      vehicle = vehicle,
      totals = totals,
      estimateNumbers = listOf(est.estimateNumber),
      expensesCount = expenses.size,
      usedPartsCount = usedParts.size
    )
    assertTrue(billMsg.contains("FINAL VEHICLE BILL SUMMARY"))
    assertTrue(billMsg.contains("Estimate Amount"))
    assertTrue(billMsg.contains("Direct Expenses"))
    assertTrue(billMsg.contains("Used Car Parts"))
  }

  @Test
  @Config(sdk = [34], shadows = [ShadowTestPdfDocument::class])
  fun `vor requirements sort first and multi vehicle pending parts pdf supports grouped and quote modes`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val v1 = Vehicle(id = "AKM-V001", registrationNumber = "MH27 VOR 1111", make = "Tata", model = "Nexon")
    val v2 = Vehicle(id = "AKM-V002", registrationNumber = "MH27 NOR 2222", make = "Hyundai", model = "Creta")
    val v3 = Vehicle(id = "AKM-V003", registrationNumber = "MH27 IGN 3333", make = "Maruti", model = "Swift")

    val reqs = listOf(
      VehiclePartRequirement(id = 1, vehicleId = v2.id, registrationNumber = v2.registrationNumber, makeAndModel = "Hyundai Creta", partName = "Rear Bumper", oemNumber = "HY-R1", requiredQuantity = 1, receivedQuantity = 0, priority = "Normal", status = "PENDING", sellingPrice = 4200.0),
      VehiclePartRequirement(id = 2, vehicleId = v1.id, registrationNumber = v1.registrationNumber, makeAndModel = "Tata Nexon", partName = "AC Condenser", oemNumber = "TT-C2", requiredQuantity = 1, orderedQuantity = 1, receivedQuantity = 0, priority = "Normal", status = "ORDERED", sellingPrice = 5500.0),
      VehiclePartRequirement(id = 3, vehicleId = v1.id, registrationNumber = v1.registrationNumber, makeAndModel = "Tata Nexon", partName = "Airbag ECU", oemNumber = "TT-V1", requiredQuantity = 1, receivedQuantity = 0, priority = "VOR", status = "PENDING", sellingPrice = 14500.0),
      VehiclePartRequirement(id = 4, vehicleId = v1.id, registrationNumber = v1.registrationNumber, makeAndModel = "Tata Nexon", partName = "Radiator Core", oemNumber = "TT-U3", requiredQuantity = 2, receivedQuantity = 0, priority = "Urgent", status = "PENDING", sellingPrice = 6200.0),
      VehiclePartRequirement(id = 5, vehicleId = v3.id, registrationNumber = v3.registrationNumber, makeAndModel = "Maruti Swift", partName = "Unselected Car Part", oemNumber = "MS-99", requiredQuantity = 1, receivedQuantity = 0, priority = "VOR", status = "PENDING")
    )

    val sortedForV1 = PdfGenerator.sortRequirementsVorFirst(reqs.filter { it.vehicleId == v1.id })
    assertEquals("VOR", sortedForV1[0].priority)
    assertEquals("Urgent", sortedForV1[1].priority)
    assertEquals("Normal", sortedForV1[2].priority)

    val groupsAll = PdfGenerator.buildMultiVehiclePendingGroups(
      vehicles = listOf(v1, v2, v3),
      allRequirements = reqs,
      selectedVehicleIds = setOf(v1.id, v2.id),
      excludeAlreadyOrdered = false
    )
    // v1 has 1 VOR so must rank ahead of v2; v3 was not selected so must be excluded
    assertEquals(2, groupsAll.size)
    assertEquals(v1.id, groupsAll[0].vehicleId)
    assertEquals("VOR", groupsAll[0].requirements.first().priority)
    assertEquals(v2.id, groupsAll[1].vehicleId)

    val groupsUnorderedOnly = PdfGenerator.buildMultiVehiclePendingGroups(
      vehicles = listOf(v1, v2, v3),
      allRequirements = reqs,
      selectedVehicleIds = setOf(v1.id, v2.id),
      excludeAlreadyOrdered = true
    )
    assertEquals(2, groupsUnorderedOnly[0].requirements.size)
    assertFalse(groupsUnorderedOnly[0].requirements.any { it.status == "ORDERED" })

    val groupedPdf = PdfGenerator.generateMultiVehiclePendingPartsPdf(
      context = context,
      groups = groupsAll,
      groupByVehicle = true,
      includeRates = true,
      excludeAlreadyOrdered = false,
      reportNotes = "Dispatch VOR items on priority"
    )
    val flatQuotePdf = PdfGenerator.generateMultiVehiclePendingPartsPdf(
      context = context,
      groups = groupsAll,
      groupByVehicle = false,
      includeRates = false,
      excludeAlreadyOrdered = true
    )
    try {
      assertTrue(groupedPdf.exists() && groupedPdf.readText().startsWith("%PDF-1.4"))
      assertTrue(flatQuotePdf.exists() && flatQuotePdf.readText().startsWith("%PDF-1.4"))
    } finally {
      groupedPdf.delete()
      flatQuotePdf.delete()
    }

    val waWithRates = WhatsAppHelper.buildMultiVehiclePendingPartsMessage(groupsAll, includeRates = true)
    assertTrue(waWithRates.contains("*[VOR]*"))
    assertTrue(waWithRates.contains("MH27 VOR 1111"))
    val waQuoteOnly = WhatsAppHelper.buildMultiVehiclePendingPartsMessage(groupsAll, includeRates = false)
    assertTrue(waQuoteOnly.contains("Please confirm stock & dispatch"))
    assertFalse(waQuoteOnly.contains("Est. Procurement Value"))

    val waFlatPriority = WhatsAppHelper.buildMultiVehiclePendingPartsMessage(
      groups = groupsAll,
      includeRates = false,
      groupByVehicle = false,
      supplierFilter = "Vidarbha Motors",
      reportNotes = "Send on evening bus"
    )
    assertTrue(waFlatPriority.contains("PRIORITY ORDER (VOR FIRST)"))
    assertTrue(waFlatPriority.contains("Supplier: *Vidarbha Motors*"))
    assertTrue(waFlatPriority.contains("(MH27 VOR 1111)"))
    assertTrue(waFlatPriority.contains("Note: Send on evening bus"))
    assertTrue(waFlatPriority.indexOf("Airbag ECU") < waFlatPriority.indexOf("Rear Bumper"))

    val supplierFilteredReqs = reqs.mapIndexed { idx, r ->
      if (idx == 2) r.copy(preferredSupplier = "Vidarbha Motors") else r.copy(preferredSupplier = "Apex Auto")
    }
    val supplierGroups = PdfGenerator.buildMultiVehiclePendingGroups(
      vehicles = listOf(v1, v2, v3),
      allRequirements = supplierFilteredReqs,
      selectedVehicleIds = setOf(v1.id, v2.id),
      supplierFilter = "Vidarbha Motors"
    )
    assertEquals(1, supplierGroups.size)
    assertEquals(1, supplierGroups.first().requirements.size)
    assertEquals("Airbag ECU", supplierGroups.first().requirements.first().partName)
  }

  @Test
  fun `estimate draft helper merges duplicate parts cleanly and supports undo redo history`() {
    val existing = listOf(
      SinglePriceEstimateRow(
        partName = "Front Bumper Assembly (OEM Genuine)",
        oemNumber = "71711M74L00",
        quality = "OEM Genuine",
        quantity = 1,
        rate = "4800",
        isVor = false
      ),
      SinglePriceEstimateRow(
        partName = "",
        oemNumber = "",
        quantity = 1,
        rate = ""
      )
    )

    // Incoming duplicate by OEM + quality variant in name & VOR flag should merge rather than duplicate
    val (afterAdd, stats) = EstimateDraftHelper.addOrMergeRows(
      current = existing,
      incoming = listOf(
        SinglePriceEstimateRow(
          partName = "Front Bumper Assembly",
          oemNumber = "71711M74L00",
          quantity = 2,
          rate = "4500",
          isVor = true,
          vorManuallyEdited = true
        ),
        SinglePriceEstimateRow(
          partName = "Headlight Assembly LH",
          oemNumber = "5424544015",
          quantity = 1,
          rate = "6200"
        )
      )
    )
    assertEquals(3, afterAdd.size) // 1 merged bumper + 1 blank line + 1 new headlight
    assertEquals(1, stats.mergedIntoExistingCount)
    assertEquals(1, stats.addedNewCount)
    val mergedBumper = afterAdd.first { it.oemNumber == "71711M74L00" }
    assertEquals(3, mergedBumper.quantity)
    assertEquals("4800", mergedBumper.rate) // preserves user's existing positive rate
    assertTrue(mergedBumper.isVor)

    // Explicit duplicates created manually can be detected and collapsed in one click
    val withDup = afterAdd + SinglePriceEstimateRow(
      partName = "Headlight Assembly LH",
      oemNumber = "MANUAL",
      quantity = 2,
      rate = "0"
    )
    assertEquals(1, EstimateDraftHelper.countMergeableDuplicateRows(withDup))
    val (collapsed, collapsedCount) = EstimateDraftHelper.mergeExistingDuplicates(withDup)
    assertEquals(1, collapsedCount)
    assertEquals(3, collapsed.size)
    assertEquals(3, collapsed.first { it.partName == "Headlight Assembly LH" }.quantity)
    assertEquals("5424544015", collapsed.first { it.partName == "Headlight Assembly LH" }.oemNumber)

    // Undo / Redo snapshot stack
    val undoStack = mutableListOf<EstimateDraftSnapshot>()
    val redoStack = mutableListOf<EstimateDraftSnapshot>()
    fun snap(label: String, rows: List<SinglePriceEstimateRow>) = EstimateDraftSnapshot(
      items = rows,
      estimateNumber = "AKM_EST_01",
      estimateDate = "09 Dec 2026",
      customerName = label,
      customerMobile = "",
      estimateStatus = "Finalized",
      remarks = "",
      labourCharges = "0",
      dentingCharges = "0",
      paintingCharges = "0",
      mechanicalCharges = "0",
      otherCharges = "0",
      discount = "0"
    )

    val s0 = snap("Initial", existing)
    val s1 = snap("Added Headlight", afterAdd)
    val s2 = snap("Collapsed", collapsed)

    EstimateDraftHelper.pushUndoSnapshot(undoStack, redoStack, s0)
    EstimateDraftHelper.pushUndoSnapshot(undoStack, redoStack, s1)
    assertEquals(2, undoStack.size)

    val undoneTo1 = EstimateDraftHelper.undoSnapshot(s2, undoStack, redoStack)
    assertEquals("Added Headlight", undoneTo1?.customerName)
    assertEquals(1, redoStack.size)

    val redoneTo2 = EstimateDraftHelper.redoSnapshot(undoneTo1!!, undoStack, redoStack)
    assertEquals("Collapsed", redoneTo2?.customerName)
    assertEquals(0, redoStack.size)

    // Pushing a new edit after Undo clears redo stack
    EstimateDraftHelper.undoSnapshot(redoneTo2!!, undoStack, redoStack)
    assertEquals(1, redoStack.size)
    EstimateDraftHelper.pushUndoSnapshot(undoStack, redoStack, snap("New Edit", afterAdd))
    assertEquals(0, redoStack.size)
  }

  @Test
  fun `batch supplier update cumulative install deduction and refreshDatabase work accurately`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    try {
      val dao = db.garageDao()
      val repo = GarageRepository(db, dao)

      dao.insertInventoryItem(
        InventoryStockItem(
          companyMake = "Tata",
          vehicleModel = "Nexon",
          partName = "Front Bumper",
          oemPartNumber = "TT-BMP-01",
          stockQuantity = 5,
          minStockAlert = 2
        )
      )

      val id1 = repo.insertRequirement(
        VehiclePartRequirement(vehicleId = "V1", registrationNumber = "MH27A1", makeAndModel = "Tata Nexon", partName = "Front Bumper", oemNumber = "TT-BMP-01", requiredQuantity = 2, receivedQuantity = 2, status = "RECEIVED")
      )
      val id2 = repo.insertRequirement(
        VehiclePartRequirement(vehicleId = "V2", registrationNumber = "MH27A2", makeAndModel = "Tata Nexon", partName = "Front Bumper", oemNumber = "TT-BMP-01", requiredQuantity = 2, receivedQuantity = 2, status = "RECEIVED")
      )

      repo.updateRequirementsSupplier(listOf(id1, id2), "Amravati Spares Hub")
      assertEquals("Amravati Spares Hub", dao.getRequirementById(id1)!!.preferredSupplier)
      assertEquals("Amravati Spares Hub", dao.getRequirementById(id2)!!.preferredSupplier)

      // Installing both rows referencing the same inventory SKU deducts cumulatively (2 + 2 = 4 -> 1 left)
      val inst = repo.bulkUpdateRequirementsStatus(listOf(id1, id2), "INSTALLED")
      assertEquals(2, inst.updatedCount)
      assertEquals(4, inst.totalDeductedFromStock)
      assertEquals(1, dao.getAllPhysicalInventoryImmediate().first().stockQuantity)

      repo.refreshDatabase()
    } finally {
      db.close()
    }
  }

  @Test
  fun `supplier wise split purchase orders group VOR first reassign cleanly and persist PO batches`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    try {
      val dao = db.garageDao()
      val repo = GarageRepository(db, dao)

      dao.insertSupplier(Supplier(id = 1L, name = "Vidarbha Motors", mobileNumber = "9822001122"))
      dao.insertSupplier(Supplier(id = 2L, name = "Amravati Auto Spares", mobileNumber = "9822003344"))
      dao.insertOemPart(
        OemPart(
          vehicleMake = "Tata",
          vehicleModel = "Nexon",
          partName = "Radiator Fan",
          oemPartNumber = "RAD-NX-01",
          category = "Radiator",
          defaultPurchasePrice = 3200.0,
          preferredSupplier = "Vidarbha Motors"
        )
      )
      dao.insertPurchaseOrder(
        PurchaseOrder(
          id = "AKM/PO/2026/003",
          poNumber = "AKM/PO/2026/003",
          supplierName = "Vidarbha Motors",
          orderDate = "01 Dec 2026",
          totalAmount = 1000.0
        )
      )

      val req1 = repo.insertRequirement(
        VehiclePartRequirement(
          vehicleId = "V1",
          registrationNumber = "MH27AB1111",
          makeAndModel = "Tata Nexon",
          partName = "Radiator Fan",
          oemNumber = "RAD-NX-01",
          requiredQuantity = 2,
          priority = "Normal",
          status = "PENDING"
        )
      )
      val req2 = repo.insertRequirement(
        VehiclePartRequirement(
          vehicleId = "V2",
          registrationNumber = "MH27CD2222",
          makeAndModel = "Maruti Swift",
          partName = "Steering Rack",
          oemNumber = "STR-SW-09",
          requiredQuantity = 1,
          purchasePrice = 7500.0,
          preferredSupplier = "Vidarbha Motors",
          priority = "VOR",
          status = "PENDING"
        )
      )
      val req3 = repo.insertRequirement(
        VehiclePartRequirement(
          vehicleId = "V3",
          registrationNumber = "MH27EF3333",
          makeAndModel = "Hyundai Creta",
          partName = "Tail Lamp LH",
          oemNumber = "TL-CR-02",
          requiredQuantity = 1,
          purchasePrice = 2800.0,
          preferredSupplier = "",
          priority = "Urgent",
          status = "PENDING"
        )
      )

      val reqs = dao.getAllRequirementsImmediate()
      val suppliers = dao.getAllSuppliersImmediate()
      val oems = dao.getAllOemPartsImmediate()

      val initialGroups = SplitPurchaseOrderHelper.buildSupplierGroups(
        requirements = reqs,
        suppliers = suppliers,
        oemParts = oems,
        excludeAlreadyOrdered = true
      )
      assertEquals(2, initialGroups.size)

      val vidarbhaGroup = initialGroups.first { it.supplierName == "Vidarbha Motors" }
      assertEquals(2, vidarbhaGroup.lines.size)
      // VOR line sorted first inside group
      assertEquals(req2, vidarbhaGroup.lines.first().requirementId)
      assertEquals(13900.0, vidarbhaGroup.totalAmount, 0.01)

      val unassignedGroup = initialGroups.first { it.isUnassigned }
      assertEquals(req3, unassignedGroup.lines.first().requirementId)

      // Reassign Unassigned -> Amravati Auto Spares
      val reassignedGroups = SplitPurchaseOrderHelper.reassignSupplierInGroups(
        groups = initialGroups,
        sourceGroupKey = unassignedGroup.groupKey,
        newSupplierName = "Amravati Auto Spares",
        suppliers = suppliers
      )
      assertFalse(reassignedGroups.any { it.isUnassigned })

      val summary = repo.createSplitPurchaseOrders(
        groups = reassignedGroups,
        expectedDeliveryDate = "Tomorrow",
        customNotes = "Urgent Garage Batch",
        markRequirementsOrdered = true
      )
      assertEquals(2, summary.createdPos.size)
      assertEquals(3, summary.updatedRequirementsCount)

      val createdNums = summary.createdPos.map { it.poNumber }
      assertTrue(createdNums.any { it.endsWith("/004") })
      assertTrue(createdNums.any { it.endsWith("/005") })

      val vidPo = summary.createdPos.first { it.supplierName == "Vidarbha Motors" }
      val vidItems = dao.getItemsForPoImmediate(vidPo.id)
      assertEquals(2, vidItems.size)
      assertTrue(vidItems.first().partName.startsWith("[VOR]"))

      assertEquals("ORDERED", dao.getRequirementById(req1)!!.status)
      assertEquals("Vidarbha Motors", dao.getRequirementById(req1)!!.preferredSupplier)
      assertEquals("Amravati Auto Spares", dao.getRequirementById(req3)!!.preferredSupplier)
    } finally {
      db.close()
    }
  }

  @Test
  fun `barcode workflow matches across stock pending receiving and OEM catalogue and batches receives`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    try {
      val dao = db.garageDao()
      val repo = GarageRepository(db, dao)

      assertEquals("71711-M74L00", BarcodeScannerHelper.normalizeScannedOemCode("PART:71711-M74L00|Tata Punch"))

      dao.insertInventoryItem(
        InventoryStockItem(
          companyMake = "Maruti Suzuki",
          vehicleModel = "Swift",
          partName = "Front Bumper",
          oemPartNumber = "71711M74L00",
          price = 4800.0,
          stockQuantity = 2,
          location = "Rack B1"
        )
      )
      dao.insertOemPart(
        OemPart(
          vehicleMake = "Maruti Suzuki",
          vehicleModel = "Swift",
          partName = "Front Bumper",
          oemPartNumber = "71711M74L00",
          category = "Front Bumper",
          defaultSellingPrice = 4900.0
        )
      )
      val rNormal = repo.insertRequirement(
        VehiclePartRequirement(
          vehicleId = "V1",
          registrationNumber = "MH27AA1001",
          makeAndModel = "Maruti Swift",
          partName = "Front Bumper",
          oemNumber = "71711M74L00",
          requiredQuantity = 1,
          priority = "Normal",
          status = "ORDERED"
        )
      )
      val rVor = repo.insertRequirement(
        VehiclePartRequirement(
          vehicleId = "V2",
          registrationNumber = "MH27BB2002",
          makeAndModel = "Maruti Swift",
          partName = "Front Bumper",
          oemNumber = "71711-M74L00",
          requiredQuantity = 2,
          priority = "VOR",
          status = "PENDING"
        )
      )

      val resolution = BarcodeWorkflowHelper.resolveScannedCode(
        code = BarcodeScannerHelper.normalizeScannedOemCode("OEM:71711-M74L00|Box"),
        inventory = dao.getAllPhysicalInventoryImmediate(),
        requirements = dao.getAllRequirementsImmediate(),
        oemParts = dao.getAllOemPartsImmediate()
      )
      assertTrue(resolution.hasAnyMatch)
      assertEquals(1, resolution.matchedStockItems.size)
      assertEquals(2, resolution.pendingRequirements.size)
      // VOR car appears first in pending receive list
      assertEquals(rVor, resolution.pendingRequirements.first().id)

      val prefilled = BarcodeWorkflowHelper.buildPrefilledStockItem("71711-M74L00", resolution)
      assertEquals("Maruti Suzuki", prefilled.companyMake)
      assertEquals("Front Bumper", prefilled.partName)
      assertEquals(4900.0, prefilled.price, 0.01)

      val receivedCount = repo.receiveRequirementsBatch(
        requirementIds = resolution.pendingRequirements.map { it.id },
        invoiceNumber = "INV-889",
        supplierOverride = "Vidarbha Motors"
      )
      assertEquals(2, receivedCount)

      assertEquals("RECEIVED", dao.getRequirementById(rNormal)!!.status)
      assertEquals("RECEIVED", dao.getRequirementById(rVor)!!.status)
      assertEquals(2, dao.getRequirementById(rVor)!!.receivedQuantity)
      assertEquals(2, dao.getAllReceivingLogsImmediate().size)
      assertEquals("INV-889", dao.getAllReceivingLogsImmediate().first().invoiceNumber)
    } finally {
      db.close()
    }
  }

  @Test
  fun `backup helper restores legacy apk11 zip and json with bom nulls nested paths and preferences`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    val prefs = context.getSharedPreferences("test_akm_backup_prefs", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    val tempFiles = mutableListOf<File>()
    try {
      val dao = db.garageDao()

      // 1. Legacy APK-11 style JSON with UTF-8 BOM, JSONObject.NULL fields, missing "id", missing newer tables, old "/files/" media URI, and saved preferences
      val legacyJson = "\uFEFF" + """
        {
          "workshopName": "AK MOTORS AMRAVATI",
          "backupFormatVersion": 1,
          "schemaVersion": 5,
          "appVersion": "6.3",
          "preferences": {
            "theme_mode": "DARK_GLASS",
            "follow_system_dark": true,
            "custom_primary_argb": 4286274775
          },
          "data": {
            "vehicles": [
              {
                "_id": "LEGACY-V1",
                "registrationNumber": "MH27 LEG 1100",
                "make": "Hyundai",
                "model": "i20",
                "mainPhotoUri": "/data/user/0/com.old.akmotors/files/photos/legacy_car.jpg"
              }
            ],
            "expenses": [
              {
                "id": 10,
                "vehicleId": null,
                "vehicleRegistration": null,
                "title": "Workshop Tea & Snacks",
                "category": "Other",
                "amount": 250.0,
                "date": "01 Dec 2025",
                "receiptPhotoUri": null
              }
            ],
            "vehicle_part_requirements": [
              {
                "id": 5,
                "vehicleId": "LEGACY-V1",
                "registrationNumber": "MH27 LEG 1100",
                "makeAndModel": "Hyundai i20",
                "partName": "Headlight LH",
                "oemPartNumber": "HY-92101",
                "requiredQuantity": 1,
                "preferredSupplier": null,
                "priority": "VOR",
                "status": "PENDING"
              }
            ]
          }
        }
      """.trimIndent()

      // Pack into a nested subfolder ZIP like older/manual re-zipped archives
      val legacyZip = File(context.cacheDir, "legacy_apk11_nested.zip")
      tempFiles += legacyZip
      java.util.zip.ZipOutputStream(legacyZip.outputStream()).use { zos ->
        zos.putNextEntry(java.util.zip.ZipEntry("legacy_folder/old_backup.json"))
        zos.write(legacyJson.toByteArray(Charsets.UTF_8))
        zos.closeEntry()

        zos.putNextEntry(java.util.zip.ZipEntry("legacy_folder/photos/legacy_car.jpg"))
        zos.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
        zos.closeEntry()
      }

      val staged = File(context.cacheDir, "staged_restore_test.bin")
      tempFiles += staged
      BackupHelper.stageUriToTempFile(context, android.net.Uri.fromFile(legacyZip), staged)
      val preview = BackupHelper.parseArchivePreviewFromFile(staged)
      assertEquals(1, preview.vehiclesCount)
      assertEquals(1, preview.expensesCount)
      assertEquals(1, preview.requirementsCount)
      assertEquals("ZIP+MEDIA", preview.backupFormatType)

      val restoredPreview = BackupHelper.restoreFromFile(context, db, dao, staged, prefs)
      assertEquals(3, restoredPreview.totalRecords)

      val vehicles = dao.getAllVehiclesImmediate()
      assertEquals(1, vehicles.size)
      assertEquals("LEGACY-V1", vehicles.first().id)
      // Must resolve nested ZIP image into internal filesDir rather than keeping dead old package path
      assertTrue(File(vehicles.first().mainPhotoUri).exists())

      val expenses = dao.getAllExpensesImmediate()
      assertEquals(1, expenses.size)
      // Must not coerce JSON null into literal "null" string!
      assertEquals(null, expenses.first().vehicleId)
      assertEquals("", expenses.first().receiptPhotoUri)

      val reqs = dao.getAllRequirementsImmediate()
      assertEquals("HY-92101", reqs.first().oemNumber)
      assertEquals("", reqs.first().preferredSupplier)

      // Preferences must also restore cleanly
      assertEquals("DARK_GLASS", prefs.getString("theme_mode", ""))
      assertTrue(prefs.getBoolean("follow_system_dark", false))
      assertEquals(4286274775L, prefs.getLong("custom_primary_argb", 0L))

      // 2. Round-trip full ZIP export with restored image + preferences into clean DB
      val roundTripZip = File(context.cacheDir, "roundtrip_v12.zip")
      tempFiles += roundTripZip
      val exportPreview = BackupHelper.exportFullArchiveToFile(context, dao, roundTripZip, "6.7", prefs)
      assertEquals(1, exportPreview.mediaFilesCount)
      assertEquals("ZIP+MEDIA", exportPreview.backupFormatType)
    } finally {
      tempFiles.forEach { runCatching { it.delete() } }
      prefs.edit().clear().commit()
      db.close()
    }
  }

  @Test
  fun `operator mobile normalization validation and preferences profile persistence work cleanly`() {
    assertEquals("9876543210", GarageViewModel.normalizeMobileDigits("+91 98765-43210"))
    assertEquals("9876543210", GarageViewModel.normalizeMobileDigits("09876543210"))
    assertEquals("9876543210", GarageViewModel.normalizeMobileDigits("9876543210"))
    assertEquals("98765", GarageViewModel.normalizeMobileDigits("98765"))
    assertTrue(GarageViewModel.isValidMobileDigits("9876543210"))
    assertFalse(GarageViewModel.isValidMobileDigits("98765"))
    assertFalse(GarageViewModel.isValidMobileDigits("98765432101"))

    val app = ApplicationProvider.getApplicationContext<Application>()
    if (FirebaseApp.getApps(app).isEmpty()) {
      FirebaseApp.initializeApp(app)
    }
    val prefs = app.getSharedPreferences("ak_motors_prefs", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()

    val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    try {
      val syncMgr = FirestoreSyncManager(app, db)
      syncMgr.setOperatorLabel("Aakash Kalmegh", "9876543210")
      assertTrue(syncMgr.syncStatus.value.deviceName.contains("Aakash Kalmegh (9876543210)"))

      val vm = GarageViewModel(app)
      assertEquals(null, vm.operatorProfile.value)
      assertTrue(vm.saveOperatorProfile("A", "9876543210").isFailure)
      assertTrue(vm.saveOperatorProfile("Aakash", "12345").isFailure)

      val saved = vm.saveOperatorProfile("  Aakash   Kalmegh ", "+91 9876543210").getOrThrow()
      assertEquals("Aakash Kalmegh", saved.name)
      assertEquals("9876543210", saved.mobile)
      assertEquals(saved, vm.operatorProfile.value)
      assertEquals("Aakash Kalmegh", prefs.getString("operator_name", ""))
      assertEquals("9876543210", prefs.getString("operator_mobile", ""))
      assertTrue(vm.cloudSyncStatus.value.deviceName.contains("Aakash Kalmegh (9876543210)"))

      vm.signOutOperator()
      assertEquals(null, vm.operatorProfile.value)
      assertFalse(prefs.contains("operator_name"))
      assertFalse(prefs.contains("operator_mobile"))
    } finally {
      prefs.edit().clear().commit()
      db.close()
    }
  }

  @Test
  fun `apk package id and incremented version code support in-place updates`() {
    assertEquals("com.aistudio.akmotors.amrv27", BuildConfig.APPLICATION_ID)
    assertTrue("Expected versionCode >= 16 for smooth updates, got ${BuildConfig.VERSION_CODE}", BuildConfig.VERSION_CODE >= 16)
    assertEquals("7.0", BuildConfig.VERSION_NAME)
  }

  @Test
  fun `estimate audit detects duplicate variants, rate conflicts, car mismatch, and oem mismatches while keeping sides distinct`() {
    val catalog = listOf(
      OemPart(
        id = 1L,
        vehicleMake = "Maruti",
        vehicleModel = "Swift",
        partName = "Front Bumper",
        oemPartNumber = "71711M74L00",
        category = "Front Bumper",
        defaultPurchasePrice = 4200.0,
        defaultSellingPrice = 5000.0
      ),
      OemPart(
        id = 2L,
        vehicleMake = "Hyundai",
        vehicleModel = "Creta",
        partName = "Radiator Condenser",
        oemPartNumber = "97606-M1000",
        category = "Condenser",
        defaultPurchasePrice = 6000.0,
        defaultSellingPrice = 7200.0
      )
    )

    val rowDup1 = SinglePriceEstimateRow(
      rowKey = 101L,
      partName = "Front-Bumper",
      oemNumber = "71711-M74L00",
      quantity = 1,
      rate = "5000"
    )
    val rowDup2 = SinglePriceEstimateRow(
      rowKey = 102L,
      partName = "Front Bumper",
      oemNumber = "71711M74L00",
      quantity = 1,
      rate = "5800"
    )
    val rowLh = SinglePriceEstimateRow(
      rowKey = 103L,
      partName = "Headlamp Assembly LH",
      oemNumber = "35320M74L00",
      quantity = 1,
      rate = "3200"
    )
    val rowRh = SinglePriceEstimateRow(
      rowKey = 104L,
      partName = "Headlamp Assembly RH",
      oemNumber = "35120M74L00",
      quantity = 1,
      rate = "3200"
    )
    val rowCarAndNameMismatch = SinglePriceEstimateRow(
      rowKey = 105L,
      partName = "Tail Lamp Rear",
      oemNumber = "97606M1000",
      quantity = 1,
      rate = "7200"
    )
    val rowCatalogPriceMismatch = SinglePriceEstimateRow(
      rowKey = 106L,
      partName = "Front Grille Hyundai Creta",
      oemNumber = "71711M74L00",
      quantity = 1,
      rate = "9500"
    )

    val audit = EstimateDraftHelper.auditEstimateRows(
      rows = listOf(rowDup1, rowDup2, rowLh, rowRh, rowCarAndNameMismatch, rowCatalogPriceMismatch),
      vehicleMake = "Maruti",
      vehicleModel = "Swift",
      oemParts = catalog
    )

    // Duplicates + conflicting rates flagged on duplicate rows
    assertTrue(rowDup1.rowKey in audit.duplicateRowKeys)
    assertTrue(rowDup2.rowKey in audit.duplicateRowKeys)
    assertTrue(audit.issuesByRowKey[rowDup1.rowKey].orEmpty().any { it.type == EstimateIssueType.RATE_CONFLICT })

    // LH and RH must remain distinct (neither is duplicate nor mismatch)
    assertFalse(rowLh.rowKey in audit.issueRowKeys)
    assertFalse(rowRh.rowKey in audit.issueRowKeys)

    // Row 105: Creta OEM in Swift estimate + Tail Lamp name vs Radiator Condenser catalog entry
    val issues105 = audit.issuesByRowKey[rowCarAndNameMismatch.rowKey].orEmpty()
    assertTrue(issues105.any { it.type == EstimateIssueType.VEHICLE_MISMATCH })
    val oemNameIssue105 = issues105.firstOrNull { it.type == EstimateIssueType.OEM_NAME_MISMATCH }
    assertEquals("Radiator Condenser", oemNameIssue105?.suggestedName)

    // Row 106: Embedded "Hyundai" brand mismatch + catalog price deviation on Swift OEM
    val issues106 = audit.issuesByRowKey[rowCatalogPriceMismatch.rowKey].orEmpty()
    assertTrue(issues106.any { it.type == EstimateIssueType.VEHICLE_MISMATCH })
    val priceIssue106 = issues106.firstOrNull { it.type == EstimateIssueType.CATALOG_PRICE_MISMATCH }
    assertEquals("5000", priceIssue106?.suggestedRate)

    // Live modal preview should flag matching duplicate and vehicle mismatch before user clicks Add
    val modalPreview = EstimateDraftHelper.previewDraftPartIssues(
      partName = "Radiator Condenser",
      oemNumber = "97606-M1000",
      rateStr = "7200",
      existingRows = listOf(rowDup1),
      vehicleMake = "Maruti",
      vehicleModel = "Swift",
      oemParts = catalog
    )
    assertTrue(modalPreview.any { it.type == EstimateIssueType.VEHICLE_MISMATCH })

    val dupPreview = EstimateDraftHelper.previewDraftPartIssues(
      partName = "Front Bumper",
      oemNumber = "71711M74L00",
      rateStr = "5000",
      existingRows = listOf(rowDup1),
      vehicleMake = "Maruti",
      vehicleModel = "Swift",
      oemParts = catalog
    )
    assertTrue(dupPreview.any { it.isDuplicateIssue })
  }

  @Test
  fun `financial totals across deleted archive, excel workbook, and customer pdf clamp over-discounted totals at zero`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val itemsWithPurchaseFallback = listOf(
      EstimateItem(
        estimateId = "EST_TOT_1",
        vehicleId = "VEH_1",
        partName = "Front Fender",
        oemNumber = "OEM-101",
        quantity = 2,
        purchasePrice = 1200.0,
        sellingPrice = 0.0
      )
    )
    val baseEstimate = Estimate(
      id = "EST_TOT_1",
      estimateNumber = "AKM_EST_TOT_01",
      vehicleId = "VEH_1",
      registrationNumber = "MH27AB1234",
      makeAndModel = "Maruti Swift",
      labourCharges = 600.0,
      discount = 0.0
    )

    // Purchase price fallback works when sellingPrice == 0
    val normalDeleted = GarageRepository.buildDeletedEstimateRecord(baseEstimate, itemsWithPurchaseFallback, deletedAt = 1000L)
    assertEquals(3000.0, normalDeleted.grandTotal, 0.01)

    // Discount exceeding subtotal clamps cleanly at 0.0 instead of negative
    val overDiscountEstimate = baseEstimate.copy(discount = 5000.0)
    val clampedDeleted = GarageRepository.buildDeletedEstimateRecord(overDiscountEstimate, itemsWithPurchaseFallback, deletedAt = 2000L)
    assertEquals(0.0, clampedDeleted.grandTotal, 0.01)

    val xlsxFile = File(context.cacheDir, "test_clamped_total.xlsx")
    try {
      PartsDocumentHelper.writeEstimateWorkbook(xlsxFile, overDiscountEstimate, itemsWithPurchaseFallback)
      assertTrue(xlsxFile.exists() && xlsxFile.length() > 0L)
      val sheetXml = ZipFile(xlsxFile).use { zip ->
        zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml")).bufferedReader().readText()
      }
      assertTrue("Expected GRAND ESTIMATE TOTAL row in Excel XML", sheetXml.contains("GRAND ESTIMATE TOTAL"))
      assertFalse("Excel total must never contain negative grand total", sheetXml.contains("<v>-2000.0</v>"))
      assertTrue("Excel grand total should clamp to 0.0", sheetXml.contains("<v>0.0</v>"))
    } finally {
      xlsxFile.delete()
    }
  }

  @Test
  @Config(shadows = [ShadowTestPdfDocument::class])
  fun `customer pdf generates cleanly when discount exceeds total`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val est = Estimate(
      id = "EST_PDF_ZERO",
      estimateNumber = "AKM_EST_ZERO",
      vehicleId = "VEH_1",
      registrationNumber = "MH27AB0001",
      makeAndModel = "Tata Nexon",
      labourCharges = 500.0,
      discount = 2500.0
    )
    val items = listOf(
      EstimateItem(
        estimateId = est.id,
        vehicleId = est.vehicleId,
        partName = "Wiper Blade",
        oemNumber = "WIP-01",
        quantity = 1,
        purchasePrice = 400.0,
        sellingPrice = 400.0
      )
    )
    val pdf = PdfGenerator.generateCustomerEstimatePdf(context, est, items)
    try {
      assertTrue(pdf.exists() && pdf.length() > 0L)
      assertTrue(ShadowTestPdfDocument.lastFinishedPages >= 1)
    } finally {
      pdf.delete()
    }
  }

  @Test
  fun `single table line parser recovers unit rate from line total when rate column is zero`() {
    val parsed = PartsDocumentHelper.parseSingleTableLine("1 Front Fog Lamp 71711M74L00 2 0 3600")
    assertTrue(parsed != null)
    assertEquals(2, parsed!!.quantity)
    assertEquals(1800.0, parsed.rate, 0.01)
  }

  @Implements(PdfDocument::class)
  class ShadowTestPdfDocument {
    private var finishedPages = 0
    private var closed = false

    @Implementation
    fun __constructor__() {
      finishedPages = 0
      closed = false
      lastFinishedPages = 0
    }

    @Implementation
    fun startPage(pageInfo: PdfDocument.PageInfo): PdfDocument.Page {
      check(!closed) { "document is closed!" }
      val bitmap = Bitmap.createBitmap(
        pageInfo.pageWidth.coerceAtLeast(1),
        pageInfo.pageHeight.coerceAtLeast(1),
        Bitmap.Config.ARGB_8888
      )
      val canvas = Canvas(bitmap)
      val ctor = PdfDocument.Page::class.java.getDeclaredConstructor(
        Canvas::class.java,
        PdfDocument.PageInfo::class.java
      )
      ctor.isAccessible = true
      return ctor.newInstance(canvas, pageInfo)
    }

    @Implementation
    fun finishPage(@Suppress("UNUSED_PARAMETER") page: PdfDocument.Page) {
      check(!closed) { "document is closed!" }
      finishedPages += 1
      lastFinishedPages = finishedPages
    }

    @Implementation
    fun writeTo(out: OutputStream) {
      check(!closed) { "document is closed!" }
      val payload = buildString {
        append("%PDF-1.4\n")
        append("% AK Motors Test Shadow Pages=$finishedPages\n")
        append("1 0 obj << /Type /Catalog >> endobj\n")
        append("%%EOF\n")
      }
      out.write(payload.toByteArray())
      out.flush()
    }

    @Implementation
    fun close() {
      closed = true
    }

    companion object {
      var lastFinishedPages: Int = 0
    }
  }
}
