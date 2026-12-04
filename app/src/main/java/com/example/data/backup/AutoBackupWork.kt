package com.example.data.backup

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.GestorComercialApp
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/**
 * Copia de seguridad cifrada automática diaria (1.3.17).
 *
 * Usa exactamente el mismo cifrado que las copias manuales
 * ([com.example.data.repository.BackupRepository.exportEncryptedBackup])
 * y sin contraseña: el respaldo queda protegido igual que una copia
 * manual sin contraseña. Se guarda en almacenamiento interno
 * (`filesDir/auto_backups/`, las 3 más recientes) y nunca sale del
 * teléfono por sí sola: para sacarla hay que exportarla a mano desde
 * Copias de Seguridad.
 *
 * No necesita red ni licencia: el respaldo es local y 100% offline.
 * Si no hay negocio activo, no hay nada que respaldar y el trabajo
 * termina bien. Si la exportación falla, NO se reporta éxito: se
 * devuelve [Result.retry] para que WorkManager reintente con el
 * backoff exponencial configurado (30 min), y la pantalla de Copias
 * sigue mostrando la fecha de la última copia automática real, así
 * que el fallo queda visible en vez de esconderse detrás de un éxito.
 */
class AutoBackupWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
  override suspend fun doWork(): Result {
    val app = applicationContext as GestorComercialApp
    val prefs = app.container.preferences.preferencesFlow.first()
    val businessId = prefs.activeBusinessId
    if (businessId <= 0L) return Result.success()
    return try {
      val bytes = app.container.backupRepository.exportEncryptedBackup(
        businessId = businessId,
        passphrase = null,
        actorUserId = prefs.activeUserId.takeIf { it > 0L },
        recordAuditAndTimestamp = false,
        context = applicationContext,
      )
      val dir = File(applicationContext.filesDir, "auto_backups").apply { mkdirs() }
      val file = File(dir, "auto_${System.currentTimeMillis()}.gcbk")
      file.writeBytes(bytes)
      pruneOldCopies(dir)
      app.container.preferences.updateLastAutoBackupTimestamp(System.currentTimeMillis())
      Result.success()
    } catch (e: Exception) {
      // (1.3.21, M7) Nunca éxito silencioso: si la copia falla, se
      // reintenta con backoff y la fecha de "última copia automática"
      // no se actualiza, así el fallo queda visible para el usuario.
      android.util.Log.e("AutoBackupWorker", "No se pudo hacer la copia automática; se reintentará", e)
      Result.retry()
    }
  }

  companion object {
    const val MAX_KEPT_COPIES = 3

    fun pruneOldCopies(dir: File) {
      val copies = dir.listFiles()
        ?.filter { it.isFile && it.name.startsWith("auto_") && it.name.endsWith(".gcbk") }
        ?.sortedByDescending { it.lastModified() }
        ?: return
      copies.drop(MAX_KEPT_COPIES).forEach { runCatching { it.delete() } }
    }
  }
}

class AutoBackupScheduler(private val context: Context) {
  companion object {
    const val UNIQUE_WORK_NAME = "stockplus-auto-backup-daily"
  }

  /** Programa la copia diaria; es idempotente (KEEP). */
  fun schedule() {
    try {
      val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(24, TimeUnit.HOURS)
        .setConstraints(
          Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .build(),
        )
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
        .build()
      WorkManager.getInstance(context).enqueueUniquePeriodicWork(
        UNIQUE_WORK_NAME,
        ExistingPeriodicWorkPolicy.KEEP,
        request,
      )
    } catch (e: IllegalStateException) {
      // WorkManager no inicializado (no debe tumbar el arranque de la app).
      android.util.Log.w("AutoBackupScheduler", "No se pudo programar la copia automática", e)
    }
  }

  fun cancel() {
    try {
      WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
    } catch (e: IllegalStateException) {
      android.util.Log.w("AutoBackupScheduler", "No se pudo cancelar la copia automática", e)
    }
  }
}
