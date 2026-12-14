package com.jegly.offlineLLM.di

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class DatabaseMigrationContractTest {
    private fun recordingDatabase(statements: MutableList<String>): SupportSQLiteDatabase {
        return Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            when (method.name) {
                "execSQL" -> {
                    statements += args?.get(0) as String
                    null
                }
                else -> throw UnsupportedOperationException("Unexpected database call: " + method.name)
            }
        } as SupportSQLiteDatabase
    }

    @Test
    fun migrationOneToTwoAddsAttachmentColumnWithSafeDefault() {
        val statements = mutableListOf<String>()

        DatabaseModule.MIGRATION_1_2.migrate(recordingDatabase(statements))

        assertEquals(1, statements.size)
        assertEquals(
            "ALTER TABLE messages ADD COLUMN attachmentsJson TEXT NOT NULL DEFAULT '[]'",
            statements.single()
        )
        assertEquals(1, DatabaseModule.MIGRATION_1_2.startVersion)
        assertEquals(2, DatabaseModule.MIGRATION_1_2.endVersion)
    }

    @Test
    fun migrationTwoToThreeAddsAllModelMetadataColumnsInStableOrder() {
        val statements = mutableListOf<String>()

        DatabaseModule.MIGRATION_2_3.migrate(recordingDatabase(statements))

        assertEquals(
            listOf(
                "ALTER TABLE models ADD COLUMN architecture TEXT NOT NULL DEFAULT ''",
                "ALTER TABLE models ADD COLUMN tensorCount INTEGER NOT NULL DEFAULT 0",
                "ALTER TABLE models ADD COLUMN sha256 TEXT NOT NULL DEFAULT ''"
            ),
            statements
        )
        assertEquals(2, DatabaseModule.MIGRATION_2_3.startVersion)
        assertEquals(3, DatabaseModule.MIGRATION_2_3.endVersion)
    }

    @Test
    fun upgradePathIsContiguousAndNeverSkipsAMigration() {
        val migrations = listOf(DatabaseModule.MIGRATION_1_2, DatabaseModule.MIGRATION_2_3)
        assertEquals(listOf(1, 2), migrations.map { it.startVersion })
        assertEquals(listOf(2, 3), migrations.map { it.endVersion })
        assertTrue(migrations.zipWithNext().all { (left, right) -> left.endVersion == right.startVersion })
    }
}
