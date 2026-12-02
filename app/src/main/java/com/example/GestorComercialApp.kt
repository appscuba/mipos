package com.example

import android.app.Application
import android.content.Context
import com.example.data.backup.AutoBackupScheduler
import com.example.data.local.db.AppDatabase
import com.example.data.license.LicenseRepository
import com.example.data.license.LicenseValidator
import com.example.data.license.NetworkChecker
import com.example.data.license.PlanStatus
import com.example.data.preferences.AppPreferencesDataStore
import com.example.data.rates.RateSyncRepository
import com.example.data.rates.RatesSyncScheduler
import kotlinx.coroutines.flow.first
import com.example.data.repository.BackupRepository
import com.example.data.repository.BusinessRepository
import com.example.data.repository.FinanceRepository
import com.example.data.repository.InventoryRepository
import com.example.data.repository.PurchaseRepository
import com.example.data.repository.ReportsRepository
import com.example.data.repository.SaleRepository
import com.example.data.repository.SecurityRepository

class AppContainer(context: Context) {
  val database: AppDatabase by lazy { AppDatabase.getInstance(context) }
  val preferences: AppPreferencesDataStore by lazy { AppPreferencesDataStore(context) }
  val licenseRepository: LicenseRepository by lazy {
    LicenseRepository(preferences, LicenseValidator(networkChecker = NetworkChecker(context)))
  }
  /**
   * Tasas elTOQUE: la puerta de licencia es el estado del plan de esta
   * rama (licencia activa). Sin licencia no se hace ninguna llamada de red.
   */
  val rateSyncRepository: RateSyncRepository by lazy {
    RateSyncRepository(
      businessRepository = businessRepository,
      preferences = preferences,
      isLicensed = {
        licenseRepository.snapshot.first().plan() == PlanStatus.LICENSED
      },
    )
  }
  val ratesSyncScheduler: RatesSyncScheduler by lazy { RatesSyncScheduler(context) }
  /** (1.3.17) Copia de seguridad cifrada automática diaria. */
  val autoBackupScheduler: AutoBackupScheduler by lazy { AutoBackupScheduler(context) }
  val businessRepository: BusinessRepository by lazy {
    BusinessRepository(db = database, preferences = preferences)
  }
  val inventoryRepository: InventoryRepository by lazy {
    InventoryRepository(
      db = database,
      photosDir = java.io.File(context.filesDir, com.example.core.common.ProductPhotoStorage.DIRECTORY_NAME),
    )
  }
  val purchaseRepository: PurchaseRepository by lazy {
    PurchaseRepository(db = database)
  }
  val saleRepository: SaleRepository by lazy {
    SaleRepository(db = database)
  }
  val financeRepository: FinanceRepository by lazy {
    FinanceRepository(db = database)
  }
  val reportsRepository: ReportsRepository by lazy {
    ReportsRepository(db = database)
  }
  val securityRepository: SecurityRepository by lazy {
    SecurityRepository(db = database, preferences = preferences)
  }
  val backupRepository: BackupRepository by lazy {
    BackupRepository(db = database, preferences = preferences)
  }
}

class GestorComercialApp : Application() {
  lateinit var container: AppContainer
    private set

  override fun onCreate() {
    super.onCreate()
    container = AppContainer(this)
    // (1.3.17) Copia automática diaria: es idempotente (KEEP) y no
    // necesita red; si WorkManager no está listo, no tumba el arranque.
    container.autoBackupScheduler.schedule()
  }
}
