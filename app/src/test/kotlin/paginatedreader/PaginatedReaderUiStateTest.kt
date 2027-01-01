package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

class PaginatedReaderUiStateTest {
    @Test
    fun loadingCountAndGenerationComeFromTheCurrentSnapshotWithoutWaitingForCollectors() {
        val loading = mutableStateOf(true)
        val count = mutableIntStateOf(0)
        val generation = mutableIntStateOf(0)
        val paginator = mockk<IPaginator>()
        every { paginator.isLoading } answers { loading.value }
        every { paginator.totalPageCount } answers { count.intValue }
        every { paginator.generation } answers { generation.intValue }

        val opening = Snapshot.takeSnapshot()
        try {
            assertEquals(PaginatedReaderUiState(), PaginatedReaderUiState(paginator))
            Snapshot.withMutableSnapshot {
                loading.value = false
                count.intValue = 123
                generation.intValue = 5
            }
            assertEquals(PaginatedReaderUiState(false, 123, 5), PaginatedReaderUiState(paginator))
            assertEquals(PaginatedReaderUiState(), opening.enter { PaginatedReaderUiState(paginator) })
        } finally {
            opening.dispose()
        }

        generation.intValue++
        assertEquals(PaginatedReaderUiState(false, 123, 6), PaginatedReaderUiState(paginator))
    }
}
