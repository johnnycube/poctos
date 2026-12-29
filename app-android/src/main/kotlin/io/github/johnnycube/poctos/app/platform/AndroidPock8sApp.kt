package io.github.johnnycube.poctos.app.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import io.github.johnnycube.poctos.domain.model.KubernetesServer
import io.github.johnnycube.poctos.domain.model.Pock8sState
import io.github.johnnycube.poctos.domain.port.Pock8sApp
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/**
 * The sender's side of the contract with pock8s (spec, "Open in pock8s"). The manifest's `<queries>` lets poctos see this one
 * package. An app can take the name `io.github.johnnycube.pock8s` where pock8s is not installed, so the signer is checked
 * before every send; the intent names the package and carries the address and nothing else, and no result is asked for.
 */
class AndroidPock8sApp(
    private val context: Context,
    private val ioContext: CoroutineContext,
    /** SHA-256 of each certificate that an installed pock8s may be signed with. */
    private val signers: List<ByteArray> = SIGNERS.map { it.hexToByteArray() },
) : Pock8sApp {
    private val packages: PackageManager get() = context.packageManager

    override suspend fun state(): Pock8sState = withContext(ioContext) { look() }

    override suspend fun open(server: KubernetesServer?): Pock8sState {
        // Back on the caller's thread, the main one, before the send: a lock in between has cancelled the caller by then.
        val state = state()
        val intent = when (state) {
            Pock8sState.READY -> entry().apply { if (server != null) putExtra(EXTRA_SERVERS, arrayOf(server.url)) }
            Pock8sState.WITHOUT_ENTRY -> packages.getLaunchIntentForPackage(PACKAGE) ?: return Pock8sState.NOT_INSTALLED
            Pock8sState.NOT_INSTALLED, Pock8sState.FOREIGN_SIGNER -> return state
        }
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            state
        } catch (_: ActivityNotFoundException) {
            // Removed or switched off since the look above.
            Pock8sState.NOT_INSTALLED
        } catch (_: SecurityException) {
            // An entry behind a permission, or a package replaced since the look above: say what is there now, never READY.
            if (state() == Pock8sState.FOREIGN_SIGNER) Pock8sState.FOREIGN_SIGNER else Pock8sState.NOT_INSTALLED
        }
    }

    private fun look(): Pock8sState {
        val installed = try {
            packages.getApplicationInfo(PACKAGE, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return Pock8sState.NOT_INSTALLED
        }
        return when {
            !isPock8s(installed) -> Pock8sState.FOREIGN_SIGNER
            packages.resolveActivity(entry(), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.exported == true -> Pock8sState.READY
            // Switched off in Android's settings: nothing in it can be started.
            packages.getLaunchIntentForPackage(PACKAGE) == null -> Pock8sState.NOT_INSTALLED
            else -> Pock8sState.WITHOUT_ENTRY
        }
    }

    /**
     * Signed by its developer or, from Google Play, by Google for it; on a development device, where both apps are debuggable, the
     * debug key does. Android says yes for the signer of today and for an earlier one that handed over to it with a signature of its
     * own, and no for an APK with several signers at once, whoever they are.
     */
    private fun isPock8s(installed: ApplicationInfo): Boolean =
        signers.any { packages.hasSigningCertificate(PACKAGE, it, PackageManager.CERT_INPUT_SHA256) } ||
            (context.applicationInfo.isDebuggable && installed.isDebuggable)

    private val ApplicationInfo.isDebuggable: Boolean get() = flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    private fun entry(): Intent = Intent(ACTION_OPEN_CLUSTER).setPackage(PACKAGE)

    companion object {
        const val PACKAGE = "io.github.johnnycube.pock8s"
        const val ACTION_OPEN_CLUSTER = "io.github.johnnycube.pock8s.action.OPEN_CLUSTER"

        /** A string array of `https://host[:port]`; poctos sends one. */
        const val EXTRA_SERVERS = "io.github.johnnycube.pock8s.extra.SERVERS"

        /** pock8s's release key, which signs what is on GitHub. From its docs/RELEASING.md, also on its install page. */
        const val RELEASE_SIGNER = "eaca207a7af7b71d027974807c2c44ac3463b66c8b4d6f983b1b14d5336005e7"

        /**
         * Google signs what Google Play installs with three keys. Android 16 and older see this one alone. The Play Console did not show
         * it; it was read from the APK that Google built (docs/RELEASING.md, "Verify a Play build").
         */
        const val PLAY_SIGNER_ANDROID_16 = "3e25cd34b066ff148fb89516dddae1c01153f9bd6b9135d5485b11fe89c5f343"

        /** The classical key that signs for Android 17 and newer. The Play Console shows it. */
        const val PLAY_SIGNER = "c4d70baba31150f891629685a2dfe73c617ede611f0b1dde6817833b1fe57f43"

        /**
         * The post-quantum key that the Play Console shows beside it. Android 17 reads the signature by both (APK Signature Scheme
         * v3.2) and by its source then takes this certificate as the signer, the other as an earlier one. Not seen on a device yet.
         */
        const val PLAY_SIGNER_PQC = "b67f93dcba32049745e6c4d4cba0f86b80a3b957772c3dededc7aafd245d8012"

        /** These and no other. The key that signs uploads to Google Play is not one: no installed app carries it. */
        val SIGNERS = listOf(RELEASE_SIGNER, PLAY_SIGNER_ANDROID_16, PLAY_SIGNER, PLAY_SIGNER_PQC)
    }
}
