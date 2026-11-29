package com.example

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import com.example.core.license.LicenseGate
import com.example.core.license.LicenseHubGate
import com.example.core.rates.ElToqueRatesClient
import com.example.data.local.db.AppDatabase
import com.example.data.preferences.AppPreferencesDataStore
import com.example.data.rates.RateSyncRepository
import com.example.data.rates.RatesSyncScheduler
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
  // Puerta de licencia conectada a LicenseHub (PR #6): las tasas
  // elTOQUE solo se actualizan con una licencia validada contra
  // LicenseHub y aún vigente; sin ella quedan bloqueadas (PR #3).
  // La validación la hace LicenseManager al arrancar la app.
  val licenseGate: LicenseGate by lazy { LicenseHubGate(preferences) }
  val elToqueRatesClient: ElToqueRatesClient by lazy { ElToqueRatesClient() }
  val rateSyncRepository: RateSyncRepository by lazy {
    RateSyncRepository(
      businessRepository = businessRepository,
      preferences = preferences,
      client = elToqueRatesClient,
      licenseGate = licenseGate,
    )
  }
  val ratesSyncScheduler: RatesSyncScheduler by lazy {
    RatesSyncScheduler(context.applicationContext)
  }
  val businessRepository: BusinessRepository by lazy {
    BusinessRepository(db = database, preferences = preferences)
  }
  val inventoryRepository: InventoryRepository by lazy {
    InventoryRepository(db = database)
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

class GestorComercialApp : Application(), Configuration.Provider {
  lateinit var container: AppContainer
    private set

  // WorkManager se inicializa bajo demanda con esta configuración.
  // Sin ella, WorkManager.getInstance() falla en los tests de Robolectric
  // (el inicializador de androidx.startup no corre antes de onCreate) y
  // la app se cae al arrancar al programar la sincronización de tasas.
  override val workManagerConfiguration: Configuration
    get() = Configuration.Builder().build()

  override fun onCreate() {
    super.onCreate()
    container = AppContainer(this)
    // La sincronización horaria se programa siempre; el Worker no hace
    // nada (ni llamadas de red) sin negocio activo ni licencia activa.
    container.ratesSyncScheduler.schedule()
  }
}
