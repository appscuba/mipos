# Stock+ v1.3.23 — bloque UI/RELEASE

## Interfaz con fuente grande
- Finanzas: «Efectivo esperado» va en su propia línea a todo el ancho
  (`MoneyText`, suelo legible de 12sp) y «Ir a Caja» conserva su ancho
  intrínseco en una sola línea; antes compartían fila y el botón se
  partía/cortaba junto al monto.
- Todos los botones con altura fija de 36–56dp pasan a
  `heightIn(min = …)` (mínimo 48dp): crecen con la fuente del sistema
  en vez de recortar el texto. Las etiquetas de chips van en una línea
  con elipsis. Los buscadores quedan como estaban: 56dp, una línea.
- Objetivos táctiles +/− del POS (catálogo y checkout): 48dp.
- Pantalla de PIN desplazable: con fuente grande o teclado abierto el
  botón «Desbloquear» ya no queda fuera de alcance.

## Recordatorio de deuda y stock mínimo
- Ficha del cliente con deuda: botón «Recordar deuda por WhatsApp»
  que abre `wa.me` con el texto listo (sin API; el número no se
  muestra en el botón). Sin teléfono útil, comparte el texto con el
  selector de Android.
- Inicio: tarjeta «Aviso de stock mínimo» cuando hay productos bajo
  su mínimo o agotados, con los conteos ya existentes
  (`lowStockCount` / `outOfStockCount`) y botón a Inventario.

## Release
- `versionName 1.3.23`, `versionCode 30`, mismo paquete
  (`cu.pedritotech.stockplus`) y misma llave de firma (10:DD): el
  release firma con `debugConfig` para instalar encima de la 1.3.22.
- R8 (`isMinifyEnabled`) + `isShrinkResources` + crunch de PNG, con
  keep rules en `app/proguard-rules.pro` para serialización del
  respaldo JSON, Room, WorkManager, navegación type-safe y el escáner
  ZXing. XLSX/PDF son código propio sin reflexión.
- Foto de onboarding: JPG de 558 KB en `drawable/` → WebP de 55 KB en
  `drawable-nodpi/` (misma resolución 1376×768).
- `ui-tooling-preview` pasa a `debugImplementation` (solo IDE).
- CI: tests + `assembleDebug` + `assembleRelease`, verificación de
  que debug y release comparten certificado, y artefactos separados
  (`stockplus-release-apk` principal, `stockplus-debug-apk`,
  `stockplus-release-mapping`).

## Fuera de esta versión: fecha de vencimiento por producto
No existe campo de vencimiento en `ProductEntity` ni en el respaldo,
así que añadirlo exige migración de Room (nueva columna), subir la
versión de la base y ampliar el DTO del respaldo. Para no arriesgar
los datos reales en el mismo salto que el primer release con R8,
queda fuera de la 1.3.23 y se hará como cambio propio con su
migración y tests.
