# Validación de licencia contra LicenseHub

Estado: implementado en la rama `fix/icon-lowres-onboarding` (PR abierto contra
`main`, sin fusionar). Código reutilizado de la rama `feature/licensehub-integration`
(PR #1), con los mínimos ajustes para que funcione en esta rama.

## Qué hace

- Tarjeta «Tu plan» en Configuración: muestra el plan derivado de las
  preferencias (Licencia activa / Prueba gratuita de 15 días / Plan gratuito)
  con su fecha de vencimiento cuando la hay.
- Botón «Validar licencia» en la misma tarjeta: llama a
  `LicenseManager.check()` y muestra el estado real — válida, válida sin
  conexión (cuenta regresiva local), sin licencia, vencida, no válida o
  error — con su fecha y un mensaje claro. Sin licencia guardada, indica que
  hay que pulsar «Activar licencia».
- Pantalla de activación (`LicenseScreen`, destino `License`): escribe la
  clave, se activa contra LicenseHub y queda ligada a este dispositivo
  (ID de instalación `STP-XXXX-XXXX-XXXX`).
- Al abrir la app, `MainActivity` revalida en silencio si la última
  validación tiene más de 24 h (`LicenseManager.refreshIfStale()`).

## Cómo valida

- `LicenseApiClient` hace POST a `/api/v1/licenses/activate`, `/validate` y
  `/status` con `application_slug`, `license_key`, `installation_id`,
  `app_version` y `platform: android`. Sin credenciales adicionales: la app
  no envía ninguna API key.
- Cada respuesta se verifica con firma Ed25519 antes de aceptarla
  (`Ed25519Verifier`, clave pública `kid: lh-2026-01` incluida en la app).
  Sin firma válida, la respuesta se rechaza.
- Sin conexión manda la cuenta regresiva local: al validar, el servidor firma
  su hora y el vencimiento; el restante se ancla a los dos relojes del equipo
  y solo baja (inmune a cambios de hora). El grant offline firmado dura 48 h.
- Endpoint por defecto: `https://appscuba.vercel.app` (valor que traía la
  rama de licencias). Se puede cambiar sin tocar el código con la propiedad
  `LICENSEHUB_URL` (`gradle.properties` o `-P LICENSEHUB_URL`).
- Slug de la aplicación: `mipos`.

## Qué NO se portó de la rama de licencias (a propósito)

- El bloqueo de funciones en plan gratuito (`PlanLockedContent` en Monedas,
  Reportes y Respaldos): no se portó. Solo validación, tarjeta del plan y
  flujo de activación.
- El cambio de `applicationId` a `cu.pedritotech.stockplus` ni la lógica de
  `versionCode` por variable de entorno: fuera de alcance. Esta rama mantiene
  el `applicationId` de `main` y sube la versión a `2 / 1.1.0` para instalar
  encima de los APK ya entregados.

## Pendiente de conectar / verificar (sin inventar datos)

1. **La aplicación `mipos` debe existir en LicenseHub** con los endpoints
   `/api/v1/licenses/activate`, `/validate` y `/status` activos en
   `https://appscuba.vercel.app`. Si el despliegue es otro, cambiar
   `LICENSEHUB_URL`.
2. **La clave de firma del servidor debe coincidir** con la pública incluida
   en la app (`kid: lh-2026-01`). Si LicenseHub rota claves, hay que añadir
   la nueva clave con su `kid` en `Ed25519Verifier.PUBLIC_KEYS`.
3. **Validación real de extremo a extremo aún no probada**: no se ha validado
   una clave real contra el servidor desde la app. La primera compilación en
   GitHub Actions de esta rama solo compila el código y corre los tests.
4. Si LicenseHub exigiera en el futuro una API key o credencial para llamar a
   sus endpoints, habría que añadirla: hoy la app no envía ninguna.
