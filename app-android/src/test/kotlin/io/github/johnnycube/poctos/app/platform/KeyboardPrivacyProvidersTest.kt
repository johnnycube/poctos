package io.github.johnnycube.poctos.app.platform

import io.github.johnnycube.poctos.domain.testing.ShippedSources
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals

/**
 * Nothing below the app's root may provide another keyboard privacy or implement one (pock8s's A4 security review L2):
 * a provider in a feature module or in `ui-kit` would put a typed confirmation back on a keyboard that nobody
 * asked not to learn, and every screen test would still pass on its own marking provider.
 *
 * The scan reads the main code of every module of the repository as the architecture scans do ([ShippedSources]):
 * every Kotlin file outside the build output, the tooling folders and the test source sets. A file may name
 * `KeyboardPrivacy` or `LocalKeyboardPrivacy` only in [HOMES]; comments count too, so a mention elsewhere is refused
 * rather than read. The root build file declares the repository's Kotlin files as inputs of the app's unit tests.
 */
class KeyboardPrivacyProvidersTest {
    @get:Rule
    val planted = TemporaryFolder()

    @Test
    fun onlyTheAppsProviderTheDefaultAndTheTestMarkerNameTheKeyboardPrivacy() {
        val repository = File("..").canonicalFile
        val names = privacyNames(repository)
        assertEquals(HOMES, names.toSet(), "the files of the repository's main code that name the keyboard privacy")
    }

    /** The planted shapes: what the scan must find in a feature module and in `ui-kit`, and what it must skip. */
    @Test
    fun theScanSeesAProviderOrAnImplementationInAFeatureModuleOrTheUiKit() {
        val root = planted.root
        val feature = "feature-x/src/commonMain/kotlin/x/Sneaky.kt"
        val aliased = "feature-y/src/androidMain/kotlin/y/Aliased.kt"
        val kit = "ui-kit/src/commonMain/kotlin/k/Learning.kt"
        val debug = "app-android/src/debug/kotlin/d/Demo.kt"
        plant(root, feature, "fun Screen() { CompositionLocalProvider(LocalKeyboardPrivacy provides Learning) { Editor() } }")
        plant(root, aliased, "import io.github.johnnycube.poctos.ui.input.LocalKeyboardPrivacy as Keys\nval k = Keys")
        plant(root, kit, "object Learning : KeyboardPrivacy { override fun Private(content: () -> Unit) = content() }")
        plant(root, debug, "val demo: KeyboardPrivacy = KeyboardPrivacy.None")
        plant(root, "feature-x/src/desktopTest/kotlin/x/ScreenTest.kt", "val p = LocalKeyboardPrivacy provides Learning")
        plant(root, "feature-x/build/generated/x/Gen.kt", "val p = LocalKeyboardPrivacy provides Learning")
        plant(root, "feature-x/build.gradle.kts", "")
        plant(root, "feature-x/src/commonMain/kotlin/x/Editor.kt", "fun Editor() = PrivateKeyboard { ProvideKeyboardPrivacy { } }")

        assertEquals(setOf(feature, aliased, kit, debug), privacyNames(root).toSet())
    }

    private fun plant(root: File, path: String, text: String) {
        root.resolve(path).apply { parentFile.mkdirs() }.writeText(text)
    }

    /** The main Kotlin files under [repository] that name the interface or its composition local, by relative path. */
    private fun privacyNames(repository: File): List<String> = ShippedSources.files(repository)
        .filter { NAMES.containsMatchIn(it.readText()) }
        .map { it.relativeTo(repository).invariantSeparatorsPath }
        .toList()

    private companion object {
        /** The bare names; `PrivateKeyboard`, `ProvideKeyboardPrivacy` and the like are other words. */
        val NAMES = Regex("""\b(Local)?KeyboardPrivacy\b""")

        /** The interface with its default and local, the app's provider, and the test marker (test configurations only). */
        val HOMES = setOf(
            "ui-kit/src/commonMain/kotlin/io/github/johnnycube/poctos/ui/input/KeyboardPrivacy.kt",
            "app-android/src/main/kotlin/io/github/johnnycube/poctos/app/platform/AndroidKeyboardPrivacy.kt",
            "ui-testing/src/desktopMain/kotlin/io/github/johnnycube/poctos/ui/testing/MarkingKeyboardPrivacy.kt",
        )
    }
}
