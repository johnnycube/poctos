package io.github.johnnycube.poctos.data.db

import kotlinx.coroutines.test.runTest
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals

class SchemaTest {
    private val db = TestDatabase(EmptyCoroutineContext)

    @Test
    fun `foreign keys and secure delete are on for the connection`() = runTest {
        assertEquals(1, db.pragma("foreign_keys"))
        assertEquals(1, db.pragma("secure_delete"))
    }

    @Test
    fun `the schema has the cluster table, the action log, the list sorts and nothing that holds credentials`() {
        assertEquals(listOf("action_log", "cluster", "list_sort"), db.tables())
        assertEquals(4, PoctosDatabase.Schema.version)
    }

    @Test
    fun `the schema refuses a row without a CA or with a malformed fingerprint`() {
        val ok = "'lab', 'lab', '10.0.0.1', '', '-----BEGIN CERTIFICATE-----x', '${"ab".repeat(32)}', '', NULL, 'ED25519', 0"
        db.exec("INSERT INTO cluster VALUES ($ok)")
        db.assertRejected(
            "INSERT INTO cluster VALUES ('b', 'b', '10.0.0.1', '', 'not a pem', '${"ab".repeat(32)}', '', NULL, 'ED25519', 0)",
        )
        db.assertRejected(
            "INSERT INTO cluster VALUES ('c', 'c', '10.0.0.1', '', '-----BEGIN CERTIFICATE-----', 'AB', '', NULL, 'ED25519', 0)",
        )
        db.assertRejected(
            "INSERT INTO cluster VALUES ('d', 'd', '', '', '-----BEGIN CERTIFICATE-----', '${"ab".repeat(32)}', '', NULL, 'ED25519', 0)",
        )
        db.assertRejected(
            "INSERT INTO cluster VALUES ('e', 'e', 'x', '', '-----BEGIN CERTIFICATE-----', '${"ab".repeat(32)}', '', NULL, 'DSA', 0)",
        )
    }
}
