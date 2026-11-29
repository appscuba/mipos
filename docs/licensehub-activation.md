# Activación de licencia con LicenseHub (desde 1.3.1)

## Flujo

La app ya no activa por teléfono contra WordPress. Ahora usa la
clave de licencia de LicenseHub:

1. El usuario ve su ID único de instalación (`STP-XXXX-XXXX-XXXX`,
   derivado del ANDROID_ID) y lo comparte con PedritoTech.
2. PedritoTech registra la compra y envía la clave (`LH-XXXX-XXXX-XXXX`).
3. El usuario escribe la clave en «Activación de Stock+». La primera
   vez se llama a `POST /api/v1/licenses/activate` (vincula la clave
   a este equipo); después, a `POST /api/v1/licenses/validate`.
4. Si la clave está vinculada a otro equipo, la API responde
   `DEVICE_MISMATCH` y la pantalla ofrece «Activar en este equipo»,
   que vuelve a llamar a `/activate` para re-vincularla.

## Servidor

- Base: `https://appscuba.vercel.app` (ver `PlanLimits.LICENSEHUB_URL`)
- Slug de la app: `mipos` (ver `PlanLimits.APPLICATION_SLUG`)
- Cliente: `data/license/LicenseApiClient.kt` (reutilizado del PR #6)
- Respuestas: `data/license/LicenseModels.kt`

## Errores (mensajes distintos, no un solo «comprueba tu conexión»)

- Sin internet en el teléfono: `NetworkChecker` (ConnectivityManager +
  `NET_CAPABILITY_VALIDATED`) lo detecta antes de llamar → «Sin
  internet en el teléfono. Conéctate a Wi-Fi o datos móviles e
  inténtalo de nuevo.»
- El servidor no responde (timeout, 5xx, error de red): «El servidor
  de licencias no responde. Inténtalo de nuevo en unos minutos.»
- Clave no válida, vencida o revocada: mensaje propio de cada caso,
  tomado de la respuesta del servidor cuando viene.

Los estados `unavailable` y `no_internet` nunca sobreescriben el
estado guardado: una licencia activa sigue vigente hasta la próxima
revalidación (cada 24 h, solo con licencia activa).

## Nota

Las respuestas de LicenseHub vienen firmadas (Ed25519, kid
`lh-2026-01`), pero esta rama todavía no verifica la firma en la
app (el PR #6 sí lo hacía con `Ed25519Verifier`). Queda como
mejora pendiente; mientras tanto el servidor es la autoridad y la
comunicación va por HTTPS.
