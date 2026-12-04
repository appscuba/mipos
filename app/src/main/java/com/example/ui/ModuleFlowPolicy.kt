package com.example.ui

/**
 * (1.3.21) Fluidez entre módulos: cuánto tiempo sigue vivo el flujo
 * de un módulo después de salir de él.
 *
 * Con 30 s, volver a un módulo visitado hace un rato volvía a
 * suscribir todos sus flujos de Room y a recalcular sus totales desde
 * cero, justo durante la animación de cambio. Con 5 minutos los
 * módulos visitados hace poco vuelven al instante con sus datos ya
 * cargados (el `StateFlow` conserva el último valor y el flujo sigue
 * suscrito). Coste: las suscripciones a Room de esos módulos siguen
 * activas ese rato y se recalculan en segundo plano si cambia algún
 * dato; no se retiene nada más que el último estado ya visible.
 */
internal const val MODULE_UI_STATE_KEEP_ALIVE_MS = 300_000L
