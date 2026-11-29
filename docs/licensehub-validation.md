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

## Verificación 2026-11-29 (rama combinada)

Probado desde fuera de la app contra `https://appscuba.vercel.app`:

1. **La aplicación `mipos` SÍ existe en LicenseHub** y el endpoint
   `/api/v1/licenses/validate` está activo: con una clave inexistente
   responde HTTP 404 con JSON firmado
   (`valid: false`, `code: LICENSE_NOT_FOUND`, `application: "mipos"`).
2. **La clave de firma coincide (`kid: lh-2026-01`)**: la firma de esa
   respuesta real verifica con la clave pública incluida en la app
   (comprobado con OpenSSL fuera de la app y fijado en el test
   `Ed25519VerifierTest`). Si LicenseHub rota claves, hay que añadir
   la nueva clave con su `kid` en `Ed25519Verifier.PUBLIC_KEYS`.
3. **Validación real con clave vigente: funciona desde fuera de la
   app.** Comprobación externa con la clave de Pedrito: HTTP 200 en
   1,2 s, `valid: true`, estado activa, plan Mensual, vence
   2026-12-29, firma `kid: lh-2026-01` y `offline_grant` presente.
   (La clave no se registra aquí.)
4. **Causa del error «Sin conexión y sin una licencia vigente» en el
   teléfono**: el APK instalado (rama PR #6) **no tenía el permiso
   INTERNET en el manifiesto** — `main` y PR #6 no lo declaran; solo
   el PR #3 lo añadió para las tasas. Sin ese permiso Android niega
   el socket (`EACCES / Permission denied`) aunque el teléfono tenga
   4G, y la app lo informaba como «sin conexión». La rama combinada
   ya trae el permiso (viene del PR #3) y el comentario del
   manifiesto lo documenta.
5. **Endurecimiento del cliente en esta rama** (`LicenseApiClient`,
   `LicenseManager`): timeouts 20 s / 45 s (el despliegue de Vercel
   tarda ~11 s en arrancar en frío; con 15 s un 4G lento lo
   superaba), `errorStream` nulo y respuestas no JSON ya no se
   confunden con «sin conexión» (eran un NPE / excepción de parseo),
   y el mensaje distingue: sin permiso INTERNET → pide actualizar la
   app; servidor lento → «tardó demasiado»; error HTTP → código;
   respuesta no válida → «no se pudo leer». Si hay una licencia
   usable guardada, esos fallos del servidor no bloquean (sigue
   activa sin conexión).
6. **Pendiente**: validar una clave real *desde la app instalada*
   (el APK combinado) en el teléfono de Pedrito; la comprobación
   externa del punto 3 no sustituye esa prueba en el equipo.
7. Si LicenseHub exigiera en el futuro una API key o credencial para llamar a
   sus endpoints, habría que añadirla: hoy la app no envía ninguna.
