package com.example.ui.shell

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PointOfSale
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.AppContainer
import com.example.BuildConfig
import com.example.data.license.LicenseSnapshot
import com.example.data.license.PlanStatus
import com.example.data.update.AppUpdateChecker
import com.example.data.update.UPDATE_PAGE_URL
import com.example.data.update.UpdateCheckResult
import com.example.data.update.isNewerVersion
import com.example.ui.license.LicenseActivationScreen
import com.example.ui.license.LicenseRequiredScreen
import com.example.ui.license.PlansScreen
import com.example.ui.license.LicenseViewModel
import com.example.data.repository.AppPermissions
import com.example.ui.MainAppState
import com.example.ui.backups.BackupsScreen
import com.example.ui.backups.BackupsViewModel
import com.example.ui.cash.CashRegisterScreen
import com.example.ui.cash.CashRegisterViewModel
import com.example.ui.currencies.CurrenciesScreen
import com.example.ui.currencies.CurrenciesViewModel
import com.example.ui.customers.CustomersScreen
import com.example.ui.customers.CustomersViewModel
import com.example.ui.finance.FinanceScreen
import com.example.ui.finance.FinanceViewModel
import com.example.ui.history.HistoryScreen
import com.example.ui.history.HistoryViewModel
import com.example.ui.home.HomeScreen
import com.example.ui.inventory.InventoryScreen
import com.example.ui.inventory.InventoryViewModel
import com.example.ui.inventory.ProductDetailScreen
import com.example.ui.inventory.ProductDetailViewModel
import com.example.ui.navigation.AppDestination
import com.example.ui.navigation.BottomNavTab
import com.example.ui.pos.PosScreen
import com.example.ui.pos.PosViewModel
import com.example.ui.purchases.PurchasesScreen
import com.example.ui.purchases.PurchasesViewModel
import com.example.ui.reports.ReportsScreen
import com.example.ui.reports.ReportsViewModel
import com.example.ui.security.UsersAuditScreen
import com.example.ui.security.UsersAuditViewModel
import com.example.ui.settings.BusinessSettingsScreen
import com.example.ui.settings.BusinessSettingsViewModel
import com.example.ui.suppliers.SuppliersScreen
import com.example.ui.suppliers.SuppliersViewModel
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private data class DrawerMenuEntry(
  val label: String,
  val icon: ImageVector,
  val destination: AppDestination,
  val testTag: String,
  val requiredPermission: String? = null,
)

private val DRAWER_ENTRIES = listOf(
  DrawerMenuEntry("Compras y Entradas", Icons.Filled.ShoppingBag, AppDestination.Purchases, "drawer_purchases", AppPermissions.PURCHASES_MANAGE),
  DrawerMenuEntry("Proveedores", Icons.Filled.LocalShipping, AppDestination.Suppliers, "drawer_suppliers", AppPermissions.PURCHASES_MANAGE),
  DrawerMenuEntry("Clientes y Deudas", Icons.Filled.Groups, AppDestination.Customers, "drawer_customers", AppPermissions.POS_SELL),
  DrawerMenuEntry("Caja y Cierre Diario", Icons.AutoMirrored.Filled.ReceiptLong, AppDestination.CashRegister, "drawer_cash_register", AppPermissions.CASH_CLOSE),
  DrawerMenuEntry("Monedas y Tasas", Icons.Filled.CurrencyExchange, AppDestination.Currencies, "drawer_currencies", AppPermissions.SETTINGS_MANAGE),
  DrawerMenuEntry("Reportes y Ganancias", Icons.Filled.Assessment, AppDestination.Reports, "drawer_reports", AppPermissions.REPORTS_COST_PROFIT),
  DrawerMenuEntry("Usuarios y Auditoría", Icons.Filled.AdminPanelSettings, AppDestination.UsersAudit, "drawer_users_audit"),
  DrawerMenuEntry("Planes y licencias", Icons.Filled.Star, AppDestination.Plans, "drawer_plans"),
  DrawerMenuEntry("Configuración", Icons.Filled.Settings, AppDestination.BusinessSettings, "drawer_settings", AppPermissions.SETTINGS_MANAGE),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppShell(
  appState: MainAppState,
  activeBusinessIdFlow: StateFlow<Long>,
  container: AppContainer,
  onToggleTheme: () -> Unit,
) {
  val navController = rememberNavController()
  val navBackStackEntry by navController.currentBackStackEntryAsState()
  val currentDestination = navBackStackEntry?.destination
  val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
  val scope = rememberCoroutineScope()
  val context = LocalContext.current
  // (1.3.9) Aviso de nueva versión: la app comprueba sola al arrancar
  // si pedritotech.cu publicó una versión más nueva (como mucho una
  // vez cada 24 h, en segundo plano y sin bloquear el inicio). Sin
  // internet o si la página no se lee, silencio total.
  val updateChecker = remember { AppUpdateChecker(container.preferences) }
  // (1.3.12) La versión disponible se lee del valor persistido en
  // DataStore (flujo en vivo de appState.preferences), no de un estado
  // en memoria: la tarjeta de Inicio sobrevive a recrear la pantalla,
  // a cerrar y reabrir la app, y a un fallo transitorio de red. Solo
  // desaparece cuando la instalada ya es la publicada (el valor
  // guardado se limpia al comprobar que no hay nada más nuevo).
  val availableUpdate = appState.preferences.availableUpdateVersion
    ?.takeIf { isNewerVersion(it, BuildConfig.VERSION_NAME) }
  var checkingForUpdates by remember { mutableStateOf(false) }
  // (1.3.10) Resultado de la última búsqueda manual: la automática
  // solo avisa cuando hay versión nueva; la manual muestra siempre el
  // resultado (nueva / al día / no se pudo comprobar).
  var manualUpdateResult by remember { mutableStateOf<UpdateCheckResult?>(null) }
  LaunchedEffect(Unit) {
    // Solo dispara la comprobación; el resultado llega por el flujo.
    updateChecker.checkIfDue()
    // (1.3.13) Migra el logotipo guardado antes de la 1.3.11: una URI
    // content:// vieja se intenta copiar al almacenamiento privado y,
    // si ya no se puede leer, se limpia para que Inicio no muestre el
    // círculo vacío. Silencio total si no hay negocio o no hay logo.
    runCatching { container.businessRepository.migrateStaleBusinessLogo(context) }
  }
  fun openUpdatePage() {
    runCatching {
      context.startActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse(UPDATE_PAGE_URL)).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
      )
    }
  }
  val currentUserIdProvider: () -> Long? = { appState.activeSession.user?.id }
  val activeSession = appState.activeSession

  fun navigateToTab(dest: AppDestination) {
    navController.navigate(dest) {
      // (1.3.16) El cambio entre módulos conservaba nada: cada módulo
      // se recreaba y volvía a cargar todos sus datos de Room. Con
      // saveState/restoreState el ViewModel sobrevive al cambio y el
      // módulo vuelve al instante con sus datos ya cargados.
      popUpTo(navController.graph.findStartDestination().id) {
        saveState = true
      }
      launchSingleTop = true
      restoreState = true
    }
  }

  fun navigateFromDrawer(dest: AppDestination) {
    scope.launch { drawerState.close() }
    navController.navigate(dest) {
      popUpTo(navController.graph.findStartDestination().id) {
        saveState = true
      }
      launchSingleTop = true
      restoreState = true
    }
  }

  val screenTitle = when {
    currentDestination?.hasRoute<AppDestination.Home>() == true -> appState.workspace.business?.name ?: "Inicio"
    currentDestination?.hasRoute<AppDestination.History>() == true -> "Historial"
    currentDestination?.hasRoute<AppDestination.Pos>() == true -> "Tienda / POS"
    currentDestination?.hasRoute<AppDestination.Inventory>() == true -> "Inventario"
    currentDestination?.hasRoute<AppDestination.ProductDetail>() == true -> "Detalle de Producto"
    currentDestination?.hasRoute<AppDestination.Finance>() == true -> "Finanzas"
    currentDestination?.hasRoute<AppDestination.Purchases>() == true -> "Compras y Entradas"
    currentDestination?.hasRoute<AppDestination.Suppliers>() == true -> "Proveedores"
    currentDestination?.hasRoute<AppDestination.Customers>() == true -> "Clientes y Deudas"
    currentDestination?.hasRoute<AppDestination.CashRegister>() == true -> "Caja y Cierre Diario"
    currentDestination?.hasRoute<AppDestination.Currencies>() == true -> "Monedas y Tasas"
    currentDestination?.hasRoute<AppDestination.Reports>() == true -> "Reportes y Ganancias"
    currentDestination?.hasRoute<AppDestination.UsersAudit>() == true -> "Usuarios y Auditoría"
    currentDestination?.hasRoute<AppDestination.Backups>() == true -> "Respaldos"
    currentDestination?.hasRoute<AppDestination.BusinessSettings>() == true -> "Configuración"
    currentDestination?.hasRoute<AppDestination.LicenseActivation>() == true -> "Activar licencia"
    currentDestination?.hasRoute<AppDestination.Plans>() == true -> "Planes de Stock+"
    else -> "Stock+"
  }

  ModalNavigationDrawer(
    drawerState = drawerState,
    drawerContent = {
      ModalDrawerSheet(modifier = Modifier.width(300.dp)) {
        Column(
          modifier = Modifier
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp),
        ) {
          Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text(
              text = appState.workspace.business?.name ?: "Stock+",
              style = MaterialTheme.typography.titleLarge,
            )
            Text(
              text = "${appState.workspace.business?.primaryCurrency ?: "CUP"} • ${activeSession.user?.fullName ?: "Propietario"} (${activeSession.role?.name ?: "Propietario"})",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
          DRAWER_ENTRIES.filter { entry ->
            entry.requiredPermission == null || activeSession.hasPermission(entry.requiredPermission)
          }.forEach { entry ->
            NavigationDrawerItem(
              label = { Text(entry.label) },
              selected = when (entry.destination) {
                AppDestination.Purchases -> currentDestination?.hasRoute<AppDestination.Purchases>() == true
                AppDestination.Suppliers -> currentDestination?.hasRoute<AppDestination.Suppliers>() == true
                AppDestination.Customers -> currentDestination?.hasRoute<AppDestination.Customers>() == true
                AppDestination.CashRegister -> currentDestination?.hasRoute<AppDestination.CashRegister>() == true
                AppDestination.Currencies -> currentDestination?.hasRoute<AppDestination.Currencies>() == true
                AppDestination.Reports -> currentDestination?.hasRoute<AppDestination.Reports>() == true
                AppDestination.UsersAudit -> currentDestination?.hasRoute<AppDestination.UsersAudit>() == true
                AppDestination.Backups -> currentDestination?.hasRoute<AppDestination.Backups>() == true
                AppDestination.BusinessSettings -> currentDestination?.hasRoute<AppDestination.BusinessSettings>() == true
                AppDestination.Plans -> currentDestination?.hasRoute<AppDestination.Plans>() == true
                else -> false
              },
              onClick = { navigateFromDrawer(entry.destination) },
              icon = { Icon(entry.icon, contentDescription = null) },
              modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 2.dp)
                .testTag(entry.testTag),
            )
          }
          Spacer(Modifier.height(12.dp))
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
          Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(
              text = "Soporte: PedritoTech.cu",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
            )
            Text(
              text = "appscuba@gmail.com • @pedritotech • +5353274074",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
              text = "© Pedro Martínez Figueredo",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    },
  ) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
      val isWideLayout = maxWidth >= 600.dp

      Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
          TopAppBar(
            title = { Text(screenTitle, maxLines = 1) },
            colors = TopAppBarDefaults.topAppBarColors(
              containerColor = MaterialTheme.colorScheme.surface,
              titleContentColor = MaterialTheme.colorScheme.onSurface,
            ),
            navigationIcon = {
              IconButton(
                onClick = { scope.launch { drawerState.open() } },
                modifier = Modifier.testTag("top_bar_menu_button"),
              ) {
                Icon(Icons.Filled.Menu, contentDescription = "Abrir menú lateral")
              }
            },
            actions = {
              val isDark = appState.preferences.themeMode == ThemeMode.DARK
              IconButton(
                onClick = onToggleTheme,
                modifier = Modifier.testTag("top_bar_theme_toggle"),
              ) {
                Icon(
                  imageVector = if (isDark) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                  contentDescription = if (isDark) "Cambiar a tema claro" else "Cambiar a tema oscuro",
                )
              }
            },
          )
        },
        bottomBar = {
          if (!isWideLayout) {
            NavigationBar(
              windowInsets = WindowInsets.navigationBars,
              containerColor = MaterialTheme.colorScheme.surface,
            ) {
              BottomNavTab.entries.forEach { tab ->
                val selected = isTabSelected(tab, currentDestination)
                NavigationBarItem(
                  selected = selected,
                  onClick = { navigateToTab(tab.route) },
                  icon = {
                    Icon(
                      imageVector = iconForTab(tab, selected),
                      contentDescription = tab.label,
                    )
                  },
                  label = {
                    Text(
                      text = tab.label,
                      style = MaterialTheme.typography.labelSmall,
                      maxLines = 1,
                      softWrap = false,
                      overflow = TextOverflow.Ellipsis,
                    )
                  },
                  alwaysShowLabel = true,
                  modifier = Modifier.testTag(tab.testTag),
                )
              }
            }
          }
        },
      ) { innerPadding ->
        Row(
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
        ) {
          if (isWideLayout) {
            NavigationRail(
              containerColor = MaterialTheme.colorScheme.surface,
            ) {
              Spacer(Modifier.height(8.dp))
              BottomNavTab.entries.forEach { tab ->
                val selected = isTabSelected(tab, currentDestination)
                NavigationRailItem(
                  selected = selected,
                  onClick = { navigateToTab(tab.route) },
                  icon = {
                    Icon(
                      imageVector = iconForTab(tab, selected),
                      contentDescription = tab.label,
                    )
                  },
                  label = {
                    Text(
                      text = tab.label,
                      style = MaterialTheme.typography.labelSmall,
                      maxLines = 1,
                      softWrap = false,
                      overflow = TextOverflow.Ellipsis,
                    )
                  },
                  alwaysShowLabel = true,
                  modifier = Modifier.testTag(tab.testTag),
                )
              }
            }
          }

          NavHost(
            navController = navController,
            startDestination = AppDestination.Home,
            modifier = Modifier.weight(1f).fillMaxSize(),
            // (1.3.10) Transiciones suaves entre módulos: deslizamiento
            // de un cuarto de ancho + fundido, 280 ms, como en la PR #6.
            // Antes el NavHost no tenía transiciones explícitas y el
            // cambio entre módulos era instantáneo/brusco.
            enterTransition = {
              slideInHorizontally(
                initialOffsetX = { it / 4 },
                animationSpec = tween(280),
              ) + fadeIn(animationSpec = tween(280))
            },
            exitTransition = {
              slideOutHorizontally(
                targetOffsetX = { -it / 4 },
                animationSpec = tween(280),
              ) + fadeOut(animationSpec = tween(280))
            },
            popEnterTransition = {
              slideInHorizontally(
                initialOffsetX = { -it / 4 },
                animationSpec = tween(280),
              ) + fadeIn(animationSpec = tween(280))
            },
            popExitTransition = {
              slideOutHorizontally(
                targetOffsetX = { it / 4 },
                animationSpec = tween(280),
              ) + fadeOut(animationSpec = tween(280))
            },
          ) {
            composable<AppDestination.Home> {
              HomeScreen(
                workspace = appState.workspace,
                onOpenSettings = { navigateFromDrawer(AppDestination.BusinessSettings) },
                updateAvailable = availableUpdate,
                onOpenUpdatePage = { openUpdatePage() },
              )
            }
            composable<AppDestination.History> {
              val historyVm: HistoryViewModel = viewModel(
                factory = HistoryViewModel.Factory(
                  businessIdFlow = activeBusinessIdFlow,
                  saleRepository = container.saleRepository,
                  businessRepository = container.businessRepository,
                ),
              )
              HistoryScreen(viewModel = historyVm)
            }
            composable<AppDestination.Pos> {
              val posVm: PosViewModel = viewModel(
                factory = PosViewModel.Factory(
                  businessIdFlow = activeBusinessIdFlow,
                  saleRepository = container.saleRepository,
                  inventoryRepository = container.inventoryRepository,
                  businessRepository = container.businessRepository,
                ),
              )
              PosScreen(viewModel = posVm)
            }
            composable<AppDestination.Inventory> {
              val inventoryVm: InventoryViewModel = viewModel(
                factory = InventoryViewModel.Factory(
                  businessIdFlow = activeBusinessIdFlow,
                  inventoryRepository = container.inventoryRepository,
                  licenseRepository = container.licenseRepository,
                  businessRepository = container.businessRepository,
                ),
              )
              InventoryScreen(
                viewModel = inventoryVm,
                onOpenProductDetail = { productId ->
                  navController.navigate(AppDestination.ProductDetail(productId))
                },
              )
            }
            composable<AppDestination.ProductDetail> { backStackEntry ->
              val route = backStackEntry.toRoute<AppDestination.ProductDetail>()
              val inventoryVm: InventoryViewModel = viewModel(
                factory = InventoryViewModel.Factory(
                  businessIdFlow = activeBusinessIdFlow,
                  inventoryRepository = container.inventoryRepository,
                  businessRepository = container.businessRepository,
                ),
              )
              val invState by inventoryVm.uiState.collectAsStateWithLifecycle()
              val detailVm: ProductDetailViewModel = viewModel(
                key = "product_detail_${route.productId}",
                factory = ProductDetailViewModel.Factory(
                  productId = route.productId,
                  inventoryRepository = container.inventoryRepository,
                  businessRepository = container.businessRepository,
                ),
              )
              ProductDetailScreen(
                viewModel = detailVm,
                categories = invState.categories,
                onNavigateBack = { navController.popBackStack() },
              )
            }
            composable<AppDestination.Finance> {
              if (!activeSession.hasPermission(AppPermissions.FINANCE_VIEW)) {
                ModuleRoadmapScreen(
                  title = "Acceso Restringido",
                  phaseLabel = "Rol: ${activeSession.role?.name ?: "Dependiente"}",
                  description = "El módulo financiero completo requiere perfil Propietario. Puedes operar ventas, caja y cobros.",
                  icon = Icons.Filled.AccountBalanceWallet,
                  onNavigateHome = { navigateToTab(AppDestination.Pos) },
                  onNavigateSettings = { navigateFromDrawer(AppDestination.CashRegister) },
                  primaryButtonLabel = "Ir al POS",
                  secondaryButtonLabel = "Ir a Caja",
                )
              } else {
                val financeVm: FinanceViewModel = viewModel(
                  factory = FinanceViewModel.Factory(
                    businessIdFlow = activeBusinessIdFlow,
                    financeRepository = container.financeRepository,
                    currentUserIdProvider = currentUserIdProvider,
                  ),
                )
                FinanceScreen(
                  viewModel = financeVm,
                  onOpenCashRegister = { navigateFromDrawer(AppDestination.CashRegister) },
                  onOpenCustomers = { navigateFromDrawer(AppDestination.Customers) },
                )
              }
            }
            composable<AppDestination.Purchases> {
              val purchasesVm: PurchasesViewModel = viewModel(
                factory = PurchasesViewModel.Factory(
                  businessIdFlow = activeBusinessIdFlow,
                  purchaseRepository = container.purchaseRepository,
                  inventoryRepository = container.inventoryRepository,
                ),
              )
              PurchasesScreen(viewModel = purchasesVm)
            }
            composable<AppDestination.Suppliers> {
              val suppliersVm: SuppliersViewModel = viewModel(
                factory = SuppliersViewModel.Factory(
                  businessIdFlow = activeBusinessIdFlow,
                  purchaseRepository = container.purchaseRepository,
                  businessRepository = container.businessRepository,
                ),
              )
              SuppliersScreen(viewModel = suppliersVm)
            }
            composable<AppDestination.Customers> {
              val customersVm: CustomersViewModel = viewModel(
                factory = CustomersViewModel.Factory(
                  businessIdFlow = activeBusinessIdFlow,
                  financeRepository = container.financeRepository,
                  businessRepository = container.businessRepository,
                  currentUserIdProvider = currentUserIdProvider,
                  licenseRepository = container.licenseRepository,
                ),
              )
              CustomersScreen(viewModel = customersVm)
            }
            composable<AppDestination.CashRegister> {
              val cashVm: CashRegisterViewModel = viewModel(
                factory = CashRegisterViewModel.Factory(
                  businessIdFlow = activeBusinessIdFlow,
                  financeRepository = container.financeRepository,
                  businessRepository = container.businessRepository,
                  currentUserIdProvider = currentUserIdProvider,
                ),
              )
              CashRegisterScreen(viewModel = cashVm)
            }
            composable<AppDestination.Currencies> {
              val prefs = appState.preferences
              val isFree = LicenseSnapshot(prefs.installationId, prefs.licenseKey, prefs.licenseStatus, prefs.licenseExpiresAt, prefs.lastLicenseValidation, prefs.firstLaunchAt).plan() == PlanStatus.FREE
              if (isFree) {
                LicenseRequiredScreen("Monedas y tasas", onActivate = { navController.navigate(AppDestination.LicenseActivation) })
              } else {
              val currenciesVm: CurrenciesViewModel = viewModel(
                factory = CurrenciesViewModel.Factory(
                  businessIdFlow = activeBusinessIdFlow,
                  businessRepository = container.businessRepository,
                  currentUserIdProvider = currentUserIdProvider,
                  preferences = container.preferences,
                  rateSyncRepository = container.rateSyncRepository,
                  licenseActiveFlow = container.licenseRepository.snapshot.map {
                    it.plan() == PlanStatus.LICENSED
                  },
                  ratesSyncScheduler = container.ratesSyncScheduler,
                ),
              )
              CurrenciesScreen(viewModel = currenciesVm)
              }
            }
            composable<AppDestination.Reports> {
              val prefs = appState.preferences
              val isFree = LicenseSnapshot(prefs.installationId, prefs.licenseKey, prefs.licenseStatus, prefs.licenseExpiresAt, prefs.lastLicenseValidation, prefs.firstLaunchAt).plan() == PlanStatus.FREE
              if (isFree) {
                LicenseRequiredScreen("Reportes", onActivate = { navController.navigate(AppDestination.LicenseActivation) })
              } else {
              if (!activeSession.hasPermission(AppPermissions.REPORTS_COST_PROFIT)) {
                ModuleRoadmapScreen(
                  title = "Reportes Restringidos",
                  phaseLabel = "Rol: ${activeSession.role?.name ?: "Dependiente"}",
                  description = "Los reportes de costos y ganancias netas están reservados para el perfil Propietario.",
                  icon = Icons.Filled.Assessment,
                  onNavigateHome = { navigateToTab(AppDestination.Home) },
                  onNavigateSettings = { navigateFromDrawer(AppDestination.UsersAudit) },
                )
              } else {
                val reportsVm: ReportsViewModel = viewModel(
                  factory = ReportsViewModel.Factory(
                    businessIdFlow = activeBusinessIdFlow,
                    reportsRepository = container.reportsRepository,
                    businessRepository = container.businessRepository,
                  ),
                )
                ReportsScreen(viewModel = reportsVm)
              }
              }
            }
            composable<AppDestination.UsersAudit> {
              val usersVm: UsersAuditViewModel = viewModel(
                factory = UsersAuditViewModel.Factory(
                  businessIdFlow = activeBusinessIdFlow,
                  securityRepository = container.securityRepository,
                ),
              )
              UsersAuditScreen(viewModel = usersVm)
            }
            composable<AppDestination.Backups> {
              val prefs = appState.preferences
              val isFree = LicenseSnapshot(prefs.installationId, prefs.licenseKey, prefs.licenseStatus, prefs.licenseExpiresAt, prefs.lastLicenseValidation, prefs.firstLaunchAt).plan() == PlanStatus.FREE
              if (isFree) {
                LicenseRequiredScreen("Respaldos", onActivate = { navController.navigate(AppDestination.LicenseActivation) })
              } else {
              val backupsVm: BackupsViewModel = viewModel(
                factory = BackupsViewModel.Factory(
                  businessIdFlow = activeBusinessIdFlow,
                  backupRepository = container.backupRepository,
                  businessRepository = container.businessRepository,
                  preferences = container.preferences,
                  currentUserIdProvider = currentUserIdProvider,
                ),
              )
              BackupsScreen(viewModel = backupsVm)
              }
            }
            composable<AppDestination.BusinessSettings> {
              val settingsVm: BusinessSettingsViewModel = viewModel(
                factory = BusinessSettingsViewModel.Factory(
                  businessRepository = container.businessRepository,
                  preferences = container.preferences,
                ),
              )
              val prefs = appState.preferences
              val licenseSnapshot = LicenseSnapshot(
                prefs.installationId, prefs.licenseKey, prefs.licenseStatus,
                prefs.licenseExpiresAt, prefs.lastLicenseValidation, prefs.firstLaunchAt,
                prefs.licenseActivatedAt,
              )
              val planSummary = com.example.data.license.planSummary(licenseSnapshot)
              BusinessSettingsScreen(
                viewModel = settingsVm,
                onNavigateToBackups = { navController.navigate(AppDestination.Backups) },
                onActivateLicense = { navController.navigate(AppDestination.LicenseActivation) },
                planSummary = planSummary,
                availableUpdateVersion = availableUpdate,
                checkingForUpdates = checkingForUpdates,
                onCheckForUpdates = {
                  scope.launch {
                    checkingForUpdates = true
                    manualUpdateResult = null
                    // checkNowDetailed ya guarda el resultado en DataStore;
                    // la tarjeta se actualiza sola por el flujo.
                    val result = updateChecker.checkNowDetailed()
                    manualUpdateResult = result
                    checkingForUpdates = false
                  }
                },
                manualUpdateResult = manualUpdateResult,
              )
            }
            composable<AppDestination.Plans> {
              val prefs = appState.preferences
              val licenseSnapshot = LicenseSnapshot(
                prefs.installationId, prefs.licenseKey, prefs.licenseStatus,
                prefs.licenseExpiresAt, prefs.lastLicenseValidation, prefs.firstLaunchAt,
                prefs.licenseActivatedAt,
              )
              PlansScreen(
                snapshot = licenseSnapshot,
                onActivate = { navController.navigate(AppDestination.LicenseActivation) },
                modifier = Modifier.fillMaxSize(),
              )
            }
            composable<AppDestination.LicenseActivation> {
              val licenseVm: LicenseViewModel = viewModel(
                factory = LicenseViewModel.Factory(container.licenseRepository),
              )
              val licenseState by licenseVm.snapshot.collectAsStateWithLifecycle()
              androidx.compose.runtime.LaunchedEffect(Unit) { licenseVm.initialize() }
              LicenseActivationScreen(
                repository = container.licenseRepository,
                deviceId = licenseState.deviceId,
                savedKey = appState.preferences.licenseKey,
                licenseProgress = com.example.data.license.licenseProgress(licenseState),
                onActivated = { navController.popBackStack() },
                modifier = Modifier.fillMaxSize(),
              )
            }
          }
        }
      }
    }
  }
}

private fun isTabSelected(
  tab: BottomNavTab,
  currentDestination: androidx.navigation.NavDestination?,
): Boolean = when (tab) {
  BottomNavTab.HOME -> currentDestination?.hasRoute<AppDestination.Home>() == true
  BottomNavTab.HISTORY -> currentDestination?.hasRoute<AppDestination.History>() == true
  BottomNavTab.POS -> currentDestination?.hasRoute<AppDestination.Pos>() == true
  BottomNavTab.INVENTORY -> currentDestination?.hasRoute<AppDestination.Inventory>() == true
  BottomNavTab.FINANCE -> currentDestination?.hasRoute<AppDestination.Finance>() == true
}

private fun iconForTab(tab: BottomNavTab, selected: Boolean): ImageVector = when (tab) {
  BottomNavTab.HOME -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
  BottomNavTab.HISTORY -> if (selected) Icons.Filled.History else Icons.Outlined.History
  BottomNavTab.POS -> if (selected) Icons.Filled.PointOfSale else Icons.Outlined.PointOfSale
  BottomNavTab.INVENTORY -> if (selected) Icons.Filled.Inventory2 else Icons.Outlined.Inventory2
  BottomNavTab.FINANCE -> if (selected) Icons.Filled.AccountBalanceWallet else Icons.Outlined.AccountBalanceWallet
}
