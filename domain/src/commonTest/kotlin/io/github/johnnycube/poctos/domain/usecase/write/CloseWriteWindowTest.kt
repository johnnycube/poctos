package io.github.johnnycube.poctos.domain.usecase.write

import kotlin.test.Test
import kotlin.test.assertFalse

class CloseWriteWindowTest {
    @Test
    fun closingNeedsNoProof() {
        val kit = WriteKit()
        kit.openWindow()
        CloseWriteWindow(kit.window)(kit.cluster.id)
        assertFalse(kit.window.isOpen(kit.cluster.id))
    }
}
