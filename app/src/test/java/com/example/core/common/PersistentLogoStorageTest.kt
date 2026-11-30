package com.example.core.common

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Persistencia del logotipo del negocio (1.3.11): la imagen elegida en
 * el selector se copia al almacenamiento privado de la app, así que
 * sobrevive al cerrar y reabrir la app, a diferencia de la URI
 * `content://` temporal del selector.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PersistentLogoStorageTest {

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    File(context.filesDir, "business").deleteRecursively()
  }

  @Test
  fun copiaLaImagenAlAlmacenamientoInterno() = runBlocking {
    val source = File(context.cacheDir, "logo-origen.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
    val saved = PersistentLogoStorage.copyIntoAppStorage(context, Uri.fromFile(source))

    val destination = File(context.filesDir, "business/store_logo.jpg")
    assertTrue(destination.exists())
    assertEquals(listOf<Byte>(1, 2, 3, 4), destination.readBytes().toList())
    assertEquals(Uri.fromFile(destination).toString(), saved)
  }

  @Test
  fun segundaCopiaReemplazaLaAnteriorSinDejarRestos() = runBlocking {
    val first = File(context.cacheDir, "logo-1.jpg").apply { writeBytes(byteArrayOf(1, 1, 1)) }
    val second = File(context.cacheDir, "logo-2.jpg").apply { writeBytes(byteArrayOf(2, 2, 2, 2, 2)) }
    PersistentLogoStorage.copyIntoAppStorage(context, Uri.fromFile(first))
    PersistentLogoStorage.copyIntoAppStorage(context, Uri.fromFile(second))

    val destination = File(context.filesDir, "business/store_logo.jpg")
    assertEquals(listOf<Byte>(2, 2, 2, 2, 2), destination.readBytes().toList())
    val leftovers = File(context.filesDir, "business").listFiles()
      ?.filter { it.name.startsWith("store_logo.") && it != destination } ?: emptyList()
    assertTrue(leftovers.isEmpty())
  }

  @Test
  fun imagenVaciaDaError() = runBlocking {
    val empty = File(context.cacheDir, "logo-vacio.jpg").apply { writeBytes(byteArrayOf()) }
    var failed = false
    try {
      PersistentLogoStorage.copyIntoAppStorage(context, Uri.fromFile(empty))
    } catch (_: IllegalStateException) {
      failed = true
    }
    assertTrue(failed)
  }
}
