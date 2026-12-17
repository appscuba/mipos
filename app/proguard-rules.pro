# Reglas R8 de Stock+ (1.3.23).
#
# El release se minifica (código + recursos) para bajar el APK de
# ~22 MB a un tamaño razonable sin quitar funciones. Estas reglas
# protegen solo lo que se resuelve por nombre/reflexión en tiempo de
# ejecución; el resto del código se ofusca y se recorta con normalidad.
# XLSX/PDF son escritores propios en Kotlin puro (sin reflexión), así
# que no necesitan reglas: R8 los trata como código normal.

# Trazas legibles sin revelar nombres originales.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# --- kotlinx.serialization (respaldo JSON cifrado y rutas de navegación) ---
# Reglas oficiales de la librería: los serializadores generados se
# buscan por nombre (clase$$serializer y método serializer()).
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.**$$serializer { *; }
-keepclassmembers class com.example.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.** {
    kotlinx.serialization.KSerializer serializer(...);
}
# Destinos de navegación type-safe: Nav Compose resuelve su
# serializador al construir el grafo.
-keep class com.example.ui.navigation.AppDestination { *; }
-keep class com.example.ui.navigation.AppDestination$* { *; }

# --- Room ---
# Room instancia la implementación generada (AppDatabase_Impl) por
# nombre; las entidades/DAO se usan desde código generado y pueden
# ofuscarse, pero la clase de la base y su _Impl deben conservarse.
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class com.example.data.local.db.**_Impl { *; }
-dontwarn androidx.room.paging.**

# --- WorkManager ---
# Los workers se reinstancian por nombre de clase guardado en la base
# de WorkManager (copia automática y sincronización de tasas).
-keep class * extends androidx.work.ListenableWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters);
}

# --- Escáner de códigos de barras (ZXing embebido) ---
# La vista decorada y el decodificador se montan por código y usan
# recursos de la librería; se conserva la API pública del escáner.
-keep class com.journeyapps.barcodescanner.** { *; }
-keep class com.google.zxing.BarcodeFormat { *; }
-dontwarn com.google.zxing.**

# --- Enums resueltos por nombre (valueOf) ---
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# --- Kotlin / coroutines / Compose / Coil ---
# Traen sus propias consumer rules; solo se silencian avisos conocidos
# de clases opcionales que no están en el classpath.
-dontwarn kotlinx.coroutines.**
-dontwarn org.jetbrains.annotations.**
