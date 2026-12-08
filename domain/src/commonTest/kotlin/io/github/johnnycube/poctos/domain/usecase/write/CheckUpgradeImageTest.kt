package io.github.johnnycube.poctos.domain.usecase.write

import kotlin.test.Test
import kotlin.test.assertEquals

class CheckUpgradeImageTest {
    private val check = CheckUpgradeImage()

    @Test
    fun theNextPatchOrMinorIsFine() {
        assertEquals(emptyList(), check("ghcr.io/siderolabs/installer:v1.14.8", "v1.14.7"))
        assertEquals(emptyList(), check("ghcr.io/siderolabs/installer:v1.15.0", "v1.14.7"))
    }

    @Test
    fun anImageFactoryImageWithADigestIsRead() {
        val image = "factory.talos.dev/installer/376567988ad370138ad8b2698212367b8edcb69b5fd68c80be1f2ec7d603b4ba:v1.13.0@sha256:" + "ab".repeat(32)
        assertEquals(listOf(ImageNote.Downgrade("v1.14.7", "v1.13.0")), check(image, "v1.14.7"))
    }

    @Test
    fun aDowngradeIsWarnedAbout() {
        assertEquals(listOf(ImageNote.Downgrade("v1.14.7", "v1.14.6")), check("ghcr.io/siderolabs/installer:v1.14.6", "v1.14.7"))
        assertEquals(
            listOf(ImageNote.OtherRegistry("installer"), ImageNote.Downgrade("v1.14.0", "v1.14.0-beta.1")),
            check("installer:v1.14.0-beta.1", "v1.14.0"),
        )
    }

    @Test
    fun aSkippedMinorIsWarnedAbout() {
        assertEquals(listOf(ImageNote.SkipsMinor("v1.13.4", "v1.15.0")), check("ghcr.io/siderolabs/installer:v1.15.0", "v1.13.4"))
        assertEquals(listOf(ImageNote.SkipsMinor("v1.14.7", "v2.0.0")), check("ghcr.io/siderolabs/installer:v2.0.0", "v1.14.7"))
    }

    @Test
    fun theSameReleaseIsSaid() {
        assertEquals(listOf(ImageNote.SameRelease("v1.14.7")), check("ghcr.io/siderolabs/installer:v1.14.7", "v1.14.7"))
    }

    @Test
    fun anImageWithoutAReadableVersionIsWarnedAbout() {
        assertEquals(listOf(ImageNote.NoVersion), check("ghcr.io/siderolabs/installer", "v1.14.7"))
        assertEquals(listOf(ImageNote.NoVersion), check("ghcr.io/siderolabs/installer:latest", "v1.14.7"))
        assertEquals(listOf(ImageNote.OtherRegistry("registry.lan:5000/installer"), ImageNote.NoVersion), check("registry.lan:5000/installer", "v1.14.7"))
        assertEquals(listOf(ImageNote.NoVersion), check("ghcr.io/siderolabs/installer@sha256:" + "cd".repeat(32), "v1.14.7"))
    }

    @Test
    fun aRegistryPortIsNoTag() {
        assertEquals(listOf(ImageNote.OtherRegistry("registry.lan:5000/siderolabs/installer")), check("registry.lan:5000/siderolabs/installer:v1.14.8", "v1.14.7"))
    }

    @Test
    fun anUnknownRunningReleaseAddsNothingAndABlankImageNothing() {
        assertEquals(emptyList(), check("ghcr.io/siderolabs/installer:v1.14.8", null))
        assertEquals(emptyList(), check("ghcr.io/siderolabs/installer:v1.14.8", "unknown"))
        assertEquals(emptyList(), check("  ", "v1.14.7"))
    }

    /** Review L3: an image from anywhere but Sidero Labs or the Image Factory is named, a lookalike host too. */
    @Test
    fun anImageFromAnotherRegistryIsNamed() {
        assertEquals(emptyList(), check("factory.talos.dev/metal-installer/376567988ad370138ad8b2698212367b8edcb69b5fd68c80be1f2ec7d603b4ba:v1.14.8", "v1.14.7"))
        assertEquals(
            listOf(ImageNote.OtherRegistry("ghcr.io.example.com/siderolabs/installer")),
            check("ghcr.io.example.com/siderolabs/installer:v1.14.8", "v1.14.7"),
        )
        assertEquals(listOf(ImageNote.OtherRegistry("ghcr.io/sidero1abs/installer")), check("ghcr.io/sidero1abs/installer:v1.14.8@sha256:" + "ab".repeat(32), "v1.14.7"))
    }
}
