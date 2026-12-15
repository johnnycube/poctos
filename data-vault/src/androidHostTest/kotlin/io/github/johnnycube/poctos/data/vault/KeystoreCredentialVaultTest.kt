package io.github.johnnycube.poctos.data.vault

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultRef
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.model.VaultState
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.SecureRandom
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class KeystoreCredentialVaultTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val key = SoftwareWrappingKey()
    private val authenticator = FakeAuthenticator()
    private val file get() = folder.root.resolve("vault/credentials.bin")
    private val prompt = AuthPrompt("Unlock poctos")

    private fun vault() = KeystoreCredentialVault(VaultFileStore(file), key, authenticator, prompt, EmptyCoroutineContext, SecureRandom())

    private val lab = VaultRef.forCluster(ClusterId("lab"))
    private val identity = VaultSecret.TalosIdentity(
        "-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----\n",
        SecretValue("-----BEGIN ED25519 PRIVATE KEY-----\nMC4CAQAwBQYDK2VwBCIEI\n-----END ED25519 PRIVATE KEY-----\n"),
    )

    @Test
    fun `nothing is stored or read while locked`() = runTest {
        val vault = vault()
        assertEquals(VaultState.Locked, vault.state.value)
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), vault.put(lab, identity))
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), vault.get(lab))
        assertTrue(authenticator.prompts.isEmpty())
    }

    @Test
    fun `the first unlock creates the key through the prompt and every later one unwraps it`() = runTest {
        val first = vault()
        assertEquals(Outcome.Success(Unit), first.unlock())
        assertEquals(VaultState.Unlocked, first.state.value)
        assertEquals(KeySecurityLevel.TRUSTED_ENVIRONMENT, first.securityLevel.value)
        assertEquals(Outcome.Success(Unit), first.put(lab, identity))

        val second = vault()
        assertEquals(Outcome.Success(Unit), second.unlock())
        assertEquals(1, key.created)
        assertEquals(listOf(prompt, prompt), authenticator.prompts)
        val read = second.get(lab).getOrNull() as VaultSecret.TalosIdentity
        assertEquals(identity.certificatePem, read.certificatePem)
        assertEquals(identity.privateKeyPem.reveal(), read.privateKeyPem.reveal())
        assertIs<TalosFailure.NotFound>(second.get(VaultRef.forCluster(ClusterId("other"))).failureOrNull())
    }

    @Test
    fun `the private key is never in the file in the clear`() = runTest {
        val vault = vault()
        vault.unlock()
        vault.put(lab, identity)
        val bytes = file.readBytes().decodeToString(throwOnInvalidSequence = false)
        assertFalse("PRIVATE KEY" in bytes)
        assertFalse("CERTIFICATE" in bytes)
    }

    @Test
    fun `the entries are named while locked, without a prompt, and a damaged file names none`() = runTest {
        val vault = vault()
        assertEquals(emptySet(), vault.refs())
        vault.unlock()
        vault.put(lab, identity)
        vault.lock()
        val prompts = authenticator.prompts.size
        assertEquals(setOf(lab), vault.refs())
        assertEquals(prompts, authenticator.prompts.size)
        file.writeBytes(byteArrayOf(1, 2, 3))
        assertEquals(emptySet(), vault.refs())
    }

    @Test
    fun `lock forgets the content key, so reading needs a new prompt`() = runTest {
        val vault = vault()
        vault.unlock()
        vault.put(lab, identity)
        vault.lock()
        assertEquals(VaultState.Locked, vault.state.value)
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), vault.get(lab))
        vault.unlock()
        assertIs<Outcome.Success<VaultSecret>>(vault.get(lab))
        assertEquals(2, authenticator.prompts.size)
    }

    @Test
    fun `a cancelled or failed prompt leaves the vault locked`() = runTest {
        val vault = vault()
        authenticator.answer = { AuthResult.Cancelled }
        assertEquals(Outcome.Failure(TalosFailure.AuthenticationCancelled), vault.unlock())
        authenticator.answer = { AuthResult.Failed("Too many attempts") }
        assertEquals(Outcome.Failure(TalosFailure.Unexpected("Too many attempts")), vault.unlock())
        authenticator.answer = { AuthResult.Unavailable("no screen") }
        assertEquals(Outcome.Failure(TalosFailure.Unexpected("no screen")), vault.unlock())
        assertEquals(VaultState.Locked, vault.state.value)
        assertFalse(file.exists())
    }

    @Test
    fun `an invalidated key is reported and a reset starts an empty vault`() = runTest {
        val vault = vault()
        vault.unlock()
        vault.put(lab, identity)
        vault.lock()
        key.invalidate()

        assertEquals(Outcome.Failure(TalosFailure.VaultKeyInvalidated), vault.unlock())
        assertEquals(1, authenticator.prompts.size, "no prompt for a key that cannot work")

        vault.reset()
        assertFalse(file.exists())
        assertEquals(Outcome.Success(Unit), vault.unlock())
        assertIs<TalosFailure.NotFound>(vault.get(lab).failureOrNull())
    }

    @Test
    fun `an entry copied under another ref does not decrypt`() = runTest {
        val vault = vault()
        vault.unlock()
        vault.put(lab, identity)
        val store = VaultFileStore(file)
        val document = store.read()
        val other = VaultRef.forCluster(ClusterId("evil"))
        store.write(document.with(other.value, document.entries.getValue(lab.value)))
        assertEquals(Outcome.Failure(TalosFailure.Unexpected("a vault entry failed authentication")), vault.get(other))
    }

    @Test
    fun `delete works while locked and is idempotent`() = runTest {
        val vault = vault()
        vault.unlock()
        vault.put(lab, identity)
        vault.lock()
        vault.delete(lab)
        vault.delete(lab)
        vault.unlock()
        assertIs<TalosFailure.NotFound>(vault.get(lab).failureOrNull())
    }
}
