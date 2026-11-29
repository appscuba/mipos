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
   La decisión se toma con la clave y el estado guardados ANTES de
   escribir la clave nueva (leer-antes-de-escribir): solo se valida
   cuando es la misma clave y el estado guardado es "active". En
   cualquier otro caso (clave distinta, estado de prueba, sin estado)
   se activa. Al cambiar de clave se resetea el estado guardado, así
   que una clave nueva nunca hereda el "active" residual de la
   anterior (bug de la 1.3.1, corregido en la 1.3.2).
4. Si `/validate` responde `DEVICE_MISMATCH` (una licencia "pendiente"
   nunca se activa por /validate), la app reintenta automáticamente
   con `/activate`, que la vincula a este equipo. Si `/activate`
   también responde `DEVICE_MISMATCH`, la clave está atada a otro
   equipo: la pantalla muestra que hay que desvincularla desde el
   panel de LicenseHub o generar una nueva con el ID de este equipo,
   y el botón «Activar en este equipo» no aparece (pulsar de nuevo
   daría lo mismo). Si `/validate` da `DEVICE_MISMATCH` sin haber
   intentado activar, la pantalla dice «Licencia aún no activada en
   este equipo» y sí ofrece el botón.
5. `LICENSE_NOT_FOUND` tiene mensaje propio: «La licencia no existe.
   Verifica la clave escrita e inténtalo de nuevo.»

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

## ID de instalación estable (desde 1.3.2)

El ID (`STP-XXXX-XXXX-XXXX`) se genera UNA sola vez y se guarda en
DataStore; `initialize()` lee primero el guardado y solo genera uno
nuevo si no hay ninguno. Es determinista para el mismo fingerprint
(SHA-256 de `packageName:ANDROID_ID`), así que sobrevive a
reinstalaciones mientras la firma de la app no cambie.

Ojo: `ANDROID_ID` depende de la clave de firma. El workflow de CI
regeneraba `debug.keystore` en cada run, así que cada build firmaba
con una clave distinta: cambiaban la firma, el `ANDROID_ID` y el ID
de instalación, y además instalar encima fallaba por firma distinta
y obligaba a desinstalar (borrando el DataStore y el ID). Por eso el
`debug.keystore` está commiteado a propósito (credenciales públicas
estándar de depuración, NO es la clave de release) y el workflow
solo lo genera si falta: todos los builds firman igual, se instala
encima sin perder datos y el ID no cambia. `allowBackup=true`
también restaura el DataStore (y el ID) al reinstalar cuando el
respaldo está activo.

Si el ID cambia de todos modos (desinstalación + otra firma), las
licencias atadas al ID viejo responden `DEVICE_MISMATCH`: hay que
desvincularlas desde el panel de LicenseHub o generar otra con el
ID nuevo.

## Nota

Las respuestas de LicenseHub vienen firmadas (Ed25519, kid
`lh-2026-01`), pero esta rama todavía no verifica la firma en la
app (el PR #6 sí lo hacía con `Ed25519Verifier`). Queda como
mejora pendiente; mientras tanto el servidor es la autoridad y la
comunicación va por HTTPS.
