package io.github.johnnycube.poctos.domain.usecase.cluster

import io.github.johnnycube.poctos.domain.testing.FakeLocalDatabase
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ObserveClusterListLossTest {
    @Test
    fun saysWhatTheDatabaseFound() {
        assertTrue(ObserveClusterListLoss(FakeLocalDatabase(listLost = true))().value)
        assertFalse(ObserveClusterListLoss(FakeLocalDatabase())().value)
    }
}

class AcknowledgeClusterListLossTest {
    @Test
    fun itIsNotSaidAgain() = runTest {
        val database = FakeLocalDatabase(listLost = true)
        AcknowledgeClusterListLoss(database)()
        assertFalse(ObserveClusterListLoss(database)().value)
    }
}
