package io.github.johnnycube.poctos.app

import app.cash.sqldelight.Query
import app.cash.sqldelight.Transacter
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import io.github.johnnycube.poctos.data.vault.KeySecurityLevel
import io.github.johnnycube.poctos.data.vault.StorageUnavailableException
import io.github.johnnycube.poctos.data.vault.WrappingKey
import io.github.johnnycube.poctos.data.vault.WrappingKeyInvalidatedException
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The Keystore key of the database, in software. Each of [errors] is thrown once. */
class SoftwareDatabaseKey : WrappingKey {
    private var key: SecretKey? = null
    val errors = ArrayDeque<GeneralSecurityException>()
    var failingCreates = 0

    override fun createCipher(): Cipher {
        if (failingCreates-- > 0) throw StorageUnavailableException("no answer")
        key = SecretKeySpec(ByteArray(32).also(SecureRandom()::nextBytes), "AES")
        return encryptCipher()
    }

    override fun encryptCipher(): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, current()) }

    override fun decryptCipher(iv: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, current(), GCMParameterSpec(128, iv)) }

    private fun current(): SecretKey {
        errors.removeFirstOrNull()?.let { throw it }
        return key ?: throw WrappingKeyInvalidatedException("gone")
    }

    override fun securityLevel(): KeySecurityLevel? = null

    override fun delete() {
        key = null
    }
}

/** A database that opens and holds nothing. */
object EmptySqlDriver : SqlDriver {
    override fun <R> executeQuery(
        identifier: Int?,
        sql: String,
        mapper: (SqlCursor) -> QueryResult<R>,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<R> = mapper(NoRows)

    override fun execute(
        identifier: Int?,
        sql: String,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<Long> = QueryResult.Value(0L)

    override fun newTransaction(): QueryResult<Transacter.Transaction> = error("no transactions here")

    override fun currentTransaction(): Transacter.Transaction? = null

    override fun addListener(vararg queryKeys: String, listener: Query.Listener) = Unit

    override fun removeListener(vararg queryKeys: String, listener: Query.Listener) = Unit

    override fun notifyListeners(vararg queryKeys: String) = Unit

    override fun close() = Unit

    private object NoRows : SqlCursor {
        override fun next(): QueryResult<Boolean> = QueryResult.Value(false)

        override fun getString(index: Int): String? = null

        override fun getLong(index: Int): Long? = null

        override fun getBytes(index: Int): ByteArray? = null

        override fun getDouble(index: Int): Double? = null

        override fun getBoolean(index: Int): Boolean? = null
    }
}
