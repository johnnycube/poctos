package io.github.johnnycube.poctos.data.vault

import java.security.AlgorithmParameters
import java.security.Key
import java.security.Provider
import java.security.SecureRandom
import java.security.spec.AlgorithmParameterSpec
import javax.crypto.Cipher
import javax.crypto.CipherSpi
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * A software stand-in for the Keystore key. It cannot enforce user authentication, which only a device can; the
 * instrumented tests prove that part. [invalidate] plays a removed screen lock, [lose] a key that is gone, and [errors] are
 * thrown by the next uses of the key, one each.
 */
class SoftwareWrappingKey : WrappingKey {
    private var key: SecretKey? = null
    private var invalidated = false
    var created: Int = 0
        private set
    val errors = ArrayDeque<Exception>()

    fun invalidate() {
        invalidated = true
    }

    fun lose() {
        key = null
    }

    private fun throwNext() {
        errors.removeFirstOrNull()?.let { throw it }
    }

    override fun createCipher(): Cipher {
        throwNext()
        invalidated = false
        key = SecretKeySpec(ByteArray(32).also(SecureRandom()::nextBytes), "AES")
        created++
        return encryptCipher()
    }

    override fun encryptCipher(): Cipher {
        throwNext()
        val current = key
        if (invalidated || current == null) throw WrappingKeyInvalidatedException("invalidated")
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, current) }
    }

    override fun decryptCipher(iv: ByteArray): Cipher {
        throwNext()
        val current = key
        if (invalidated || current == null) throw WrappingKeyInvalidatedException("invalidated")
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, current, GCMParameterSpec(128, iv)) }
    }

    override fun securityLevel(): KeySecurityLevel? = key?.let { KeySecurityLevel.TRUSTED_ENVIRONMENT }

    var failingDelete = false

    override fun delete() {
        if (failingDelete) throw StorageUnavailableException("the service is down")
        key = null
        invalidated = false
    }
}

/** A cipher whose every use throws [error], as the Keystore's do when its service is gone or the prompt did not count. */
class ThrowingCipher private constructor(private val error: Exception) : CipherSpi() {
    override fun engineUpdateAAD(src: ByteArray?, offset: Int, len: Int) = Unit

    override fun engineDoFinal(input: ByteArray?, inputOffset: Int, inputLen: Int): ByteArray = throw error

    override fun engineDoFinal(input: ByteArray?, inputOffset: Int, inputLen: Int, output: ByteArray?, outputOffset: Int): Int = throw error

    override fun engineUpdate(input: ByteArray?, inputOffset: Int, inputLen: Int): ByteArray = throw error

    override fun engineUpdate(input: ByteArray?, inputOffset: Int, inputLen: Int, output: ByteArray?, outputOffset: Int): Int = throw error

    override fun engineSetMode(mode: String?) = Unit

    override fun engineSetPadding(padding: String?) = Unit

    override fun engineGetBlockSize(): Int = 16

    override fun engineGetOutputSize(inputLen: Int): Int = inputLen + 16

    override fun engineGetIV(): ByteArray = ByteArray(12)

    override fun engineGetParameters(): AlgorithmParameters? = null

    override fun engineInit(opmode: Int, key: Key?, random: SecureRandom?) = Unit

    override fun engineInit(opmode: Int, key: Key?, params: AlgorithmParameterSpec?, random: SecureRandom?) = Unit

    override fun engineInit(opmode: Int, key: Key?, params: AlgorithmParameters?, random: SecureRandom?) = Unit

    companion object {
        private const val NAME = "Throwing"

        fun of(error: Exception): Cipher {
            val provider = object : Provider("poctos-test", 1.0, "a cipher that throws") {
                init {
                    putService(
                        object : Service(this, "Cipher", NAME, ThrowingCipher::class.java.name, null, null) {
                            override fun newInstance(constructorParameter: Any?): Any = ThrowingCipher(error)

                            override fun supportsParameter(parameter: Any?): Boolean = true
                        },
                    )
                }
            }
            return Cipher.getInstance(NAME, provider).apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(ByteArray(32), "AES")) }
        }
    }
}

/** Scripted prompt: authenticates by default, records what it was asked. */
class FakeAuthenticator : UserAuthenticator {
    var answer: (Cipher) -> AuthResult = { AuthResult.Authenticated(it) }
    val prompts: MutableList<AuthPrompt> = mutableListOf()

    override suspend fun authenticate(prompt: AuthPrompt, cipher: Cipher): AuthResult {
        prompts += prompt
        return answer(cipher)
    }
}
