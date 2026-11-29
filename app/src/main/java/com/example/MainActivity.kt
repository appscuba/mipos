package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Icon
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.MainViewModel
import com.example.ui.license.LicenseViewModel
import com.example.ui.security.PinLockOverlay
import com.example.ui.setup.SetupScreen
import com.example.ui.setup.SetupViewModel
import com.example.ui.shell.MainAppShell
import com.example.ui.theme.GestorComercialTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    val container = (application as GestorComercialApp).container

    setContent {
      val mainVm: MainViewModel = viewModel(
        factory = MainViewModel.Factory(
          preferences = container.preferences,
          businessRepository = container.businessRepository,
          securityRepository = container.securityRepository,
        ),
      )
      val appState by mainVm.appState.collectAsStateWithLifecycle()

      // Licencia comercial (LicenseHub): al cargar el estado se
      // revalida en silencio si la última validación tiene > 24 h.
      val licenseVm: LicenseViewModel = viewModel(
        factory = LicenseViewModel.Factory(
          context = applicationContext,
          preferences = container.preferences,
        ),
      )
      LaunchedEffect(appState.isLoaded) {
        if (appState.isLoaded) licenseVm.refreshIfStale()
      }

      GestorComercialTheme(themeMode = appState.preferences.themeMode) {
        Surface(modifier = Modifier.fillMaxSize()) {
          when {
            !appState.isLoaded -> {
              // Carga inicial legible: icono, nombre y texto con los colores
              // del tema (claro y oscuro), no solo el indicador girando.
              Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                // Icono vectorial (no el mipmap del launcher): painterResource
                // con R.mipmap.ic_launcher rompe en Robolectric, porque el
                // mipmap resuelve al XML del icono adaptativo y no a un raster.
                Box(
                  modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                  contentAlignment = Alignment.Center,
                ) {
                  Icon(
                    imageVector = Icons.Filled.Storefront,
                    contentDescription = "Stock+",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(48.dp),
                  )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                  text = "Stock+",
                  style = MaterialTheme.typography.headlineMedium,
                  color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(8.dp))
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text(
                  text = "Cargando…",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            !appState.preferences.isOnboardingCompleted || appState.workspace.business == null -> {
              val setupVm: SetupViewModel = viewModel(
                factory = SetupViewModel.Factory(
                  businessRepository = container.businessRepository,
                  preferences = container.preferences,
                  backupRepository = container.backupRepository,
                ),
              )
              SetupScreen(
                viewModel = setupVm,
                onSetupComplete = {
                  // StateFlow updates automatically when DataStore + Room emit
                },
              )
            }
            appState.activeSession.isPinLocked -> {
              PinLockOverlay(
                businessName = appState.workspace.business?.name ?: "Stock+",
                session = appState.activeSession,
                onUnlock = mainVm::unlockWithPin,
              )
            }
            else -> {
              MainAppShell(
                appState = appState,
                activeBusinessIdFlow = mainVm.activeBusinessId,
                container = container,
                onToggleTheme = mainVm::toggleDarkLight,
              )
            }
          }
        }
      }
    }
  }
}
