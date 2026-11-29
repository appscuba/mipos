package com.example.data.local.db

import androidx.room.migration.Migration

object Migrations {
  /**
   * Schema migration registry. The database is at version 1 and this release
   * does not change the schema, so no migration is needed: installing this
   * version over the previous one keeps every sale, product, customer, debt,
   * cash session and user intact.
   *
   * Rules for future updates (installing one version over another must never
   * lose data):
   * - Never use `fallbackToDestructiveMigration()` in AppDatabase: it would
   *   delete the whole database on any schema change.
   * - When the schema changes, bump `version` in AppDatabase AND register a
   *   non-destructive [Migration] here, e.g. adding a column:
   *
   *       val MIGRATION_1_2 = object : Migration(1, 2) {
   *         override fun migrate(db: SupportSQLiteDatabase) {
   *           db.execSQL("ALTER TABLE ProductEntity ADD COLUMN barcode TEXT NOT NULL DEFAULT ''")
   *         }
   *       }
   *       val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2)
   *
   * - Never change the meaning of an existing column, a DataStore key or a
   *   stored format (PIN hash, encrypted backup) without an explicit
   *   migration that converts the old data; old values must keep working
   *   (e.g. legacy PIN hashes verify once and are re-hashed on next login).
   * - Always bump `versionCode`/`versionName` in app/build.gradle.kts so
   *   Android recognises the APK as an update of the installed app.
   */
  val ALL_MIGRATIONS: Array<Migration> = emptyArray()
}
