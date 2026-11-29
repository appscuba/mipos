# Tasas automáticas desde elTOQUE (con licencia) + MoneyText

## Tasas elTOQUE

- **Manual:** botón «Actualizar ahora» en Monedas y Tasas. Descarga las tasas
  informales de elTOQUE y actualiza USD y EUR (y MLC si está publicada y
  existe en el negocio).
- **Automática:** cada 1 hora con WorkManager (`RatesSyncWorker`), solo con
  red conectada y solo con licencia activa. Sin licencia o sin internet, el
  Worker no hace nada. El interruptor está en la misma tarjeta.
- **Sin licencia:** el botón y el interruptor aparecen bloqueados con el
  motivo. Las tasas manuales siguen funcionando exactamente igual que antes.
- **Origen visible:** la pantalla muestra «Actualizado hace X · Fuente:
  elTOQUE (manual/automática)» y la última sincronización queda guardada en
  DataStore (`rates_last_sync_*`).

## Fuente

- URL: `https://eltoque.com/tasas-de-cambio-cuba` (sección «Mercado Informal
  de Divisas en Cuba (Tiempo Real)»).
- **elTOQUE no tiene API pública** (verificado 2026-11-28). La página es un
  sitio Astro con la tabla renderizada en el HTML, así que el cliente
  descarga la página con `HttpURLConnection` (timeout 10 s, 3 intentos) y el
  parser (`ElToqueRatesParser`) extrae la primera ocurrencia de cada código
  («USD … 980.00 CUP»). Cada valor se valida (10–10.000 CUP) y la UI siempre
  muestra fuente y fecha.
- Las tasas son de REFERENCIA (mediana de ofertas del mercado informal),
  no la tasa oficial. No se aplica ninguna tasa si la descarga o el parseo
  fallan, y nunca se aplica una tasa parcial inventada.

## Licencia

- La puerta de licencia es el estado del plan de esta rama:
  `LicenseRepository.snapshot` → `plan() == PlanStatus.LICENSED`
  (validación WordPress con ID de dispositivo + teléfono registrado).
  `RateSyncRepository` recibe `isLicensed: suspend () -> Boolean` y no hace
  ninguna llamada de red sin licencia activa.

## MoneyText (grandes sumas)

- `ui/components/MoneyText.kt`: cifras con JetBrains Mono (tabulares) que se
  encogen automáticamente hasta 11 sp para caber en una sola línea; elipsis
  solo como último recurso. Las cifras nunca se montan sobre el texto vecino.
- Aplicado en Finanzas (Resumen Financiero: Ganancia neta / Por cobrar-Por
  pagar en dos filas si el ancho es < 420 dp, y `FinanceMetricBox` con
  Ganancia bruta / Gastos operativos), Historial (Ventas Netas / Ganancia
  Bruta) y Reportes (`ReportLine` y Ganancia neta, cada cifra con su peso).

## Archivos

- Nuevos: `core/rates/ElToqueRates.kt`, `data/rates/RateSyncRepository.kt`,
  `data/rates/RatesSyncWork.kt`, `ui/components/MoneyText.kt`,
  `Phase9ElToqueRatesTest.kt`, este documento.
- Icono: letra S (opción 1 del PR #6, S al 60% en la zona segura) en
  `drawable-xxxhdpi/ic_stockplus_fg.png` + `mipmap-*/ic_launcher*.png`.
- Editados: `AppPreferencesDataStore.kt` (metadatos de sync),
  `BusinessRepository.kt` (`getBusinessPrimaryCurrency`, `getExchangeRate`,
  tasa del setup con escala 4), `GestorComercialApp.kt` (contenedor),
  `CurrenciesViewModel.kt` / `CurrenciesScreen.kt` (tarjeta elTOQUE),
  `MainAppShell.kt` (cableado), `AndroidManifest.xml`
  (ACCESS_NETWORK_STATE), `gradle/libs.versions.toml` +
  `app/build.gradle.kts` (WorkManager 2.10.0), `FinanceScreen.kt`,
  `HistoryScreen.kt`, `ReportsScreen.kt` (MoneyText).
