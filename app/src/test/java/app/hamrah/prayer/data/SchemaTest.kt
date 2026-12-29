// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** An update must never lose a record: later versions of the database only ever add to earlier ones. */
class SchemaTest {
    private fun tables(file: File): Map<String, Map<String, JsonObject>> =
        Json.parseToJsonElement(file.readText()).jsonObject.getValue("database").jsonObject.getValue("entities").jsonArray.map { it.jsonObject }
            .associate { table ->
                table.getValue("tableName").jsonPrimitive.content to table.getValue("fields").jsonArray.map { it.jsonObject }
                    .associateBy { it.getValue("columnName").jsonPrimitive.content }
            }

    @Test
    fun `every version keeps all tables and columns of the one before`() {
        val versions = File("schemas/app.hamrah.prayer.data.HamrahDatabase").listFiles().orEmpty().sortedBy { it.nameWithoutExtension.toInt() }
        assertEquals((1..versions.size).toList(), versions.map { it.nameWithoutExtension.toInt() })
        for ((older, newer) in versions.map(::tables).zipWithNext()) {
            for ((table, columns) in older) {
                val later = newer[table]
                assertTrue("$table is gone", later != null)
                for ((name, column) in columns) assertEquals("$table.$name", column["affinity"], later!![name]?.get("affinity"))
                for ((name, column) in later!! - columns.keys) {
                    val required = column["notNull"]?.jsonPrimitive?.boolean == true
                    assertTrue("$table.$name needs a default for existing rows", !required || column["defaultValue"] != null)
                }
            }
        }
    }

    @Test
    fun `no code wipes the database when an update fails`() {
        val code = File("src/main/java").walk().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        assertTrue("fallbackToDestructiveMigration" !in code)
    }
}