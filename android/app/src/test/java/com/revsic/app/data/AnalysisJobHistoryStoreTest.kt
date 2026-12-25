package com.revsic.app.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AnalysisJobHistoryStoreTest {
    @Test
    fun savesAndRestoresTerminalJobsAcrossStoreInstances() {
        withTempDirectory("revsic-history") { directory ->
            val file = File(directory, "analysis-history.json")
            AnalysisJobHistoryStore(file).save(job("completed", AnalysisJobStatus.COMPLETED), JSONObject())
            val restored = AnalysisJobHistoryStore(file).load()
            assertEquals(1, restored.size)
            assertEquals("completed", restored.single().id)
            assertEquals(AnalysisJobStatus.COMPLETED, restored.single().status)
        }
    }

    @Test
    fun keepsNewestEntriesWithinConfiguredHistoryLimit() {
        withTempDirectory("revsic-history-limit") { directory ->
            val store = AnalysisJobHistoryStore(File(directory, "history.json"), maxItems = 2)
            store.save(job("first", AnalysisJobStatus.COMPLETED), JSONObject())
            store.save(job("second", AnalysisJobStatus.FAILED), JSONObject())
            store.save(job("third", AnalysisJobStatus.CANCELLED), JSONObject())
            assertEquals(listOf("third", "second"), store.load().map { it.id })
        }
    }

    @Test
    fun replacingAnExistingJobDoesNotCreateDuplicateHistoryEntries() {
        withTempDirectory("revsic-history-replace") { directory ->
            val store = AnalysisJobHistoryStore(File(directory, "history.json"))
            store.save(job("same-id", AnalysisJobStatus.FAILED), JSONObject())
            store.save(job("same-id", AnalysisJobStatus.COMPLETED), JSONObject())
            assertEquals(1, store.load().size)
            assertEquals(AnalysisJobStatus.COMPLETED, store.load().single().status)
        }
    }

    @Test
    fun deletingAnEntryRemovesItFromPersistedHistory() {
        withTempDirectory("revsic-history-delete") { directory ->
            val file = File(directory, "history.json")
            val store = AnalysisJobHistoryStore(file)
            store.save(job("remove", AnalysisJobStatus.COMPLETED), JSONObject())
            store.save(job("keep", AnalysisJobStatus.FAILED), JSONObject())
            store.delete("remove")
            assertEquals(listOf("keep"), AnalysisJobHistoryStore(file).load().map { it.id })
            assertTrue(file.exists())
        }
    }

    @Test
    fun malformedHistoryDoesNotCrashLoadingAndCanBeReplaced() {
        withTempDirectory("revsic-history-corrupt") { directory ->
            val file = File(directory, "history.json")
            file.writeText("{not-json")
            val store = AnalysisJobHistoryStore(file)
            assertTrue(store.load().isEmpty())
            store.save(job("recovered", AnalysisJobStatus.COMPLETED), JSONObject())
            assertEquals("recovered", AnalysisJobHistoryStore(file).load().single().id)
        }
    }

    @Test
    fun rejectsDeletingAnUnknownJob() {
        withTempDirectory("revsic-history-missing") { directory ->
            val store = AnalysisJobHistoryStore(File(directory, "history.json"))
            assertThrows(IllegalArgumentException::class.java) { store.delete("missing") }
        }
    }

    private fun withTempDirectory(prefix: String, block: (File) -> Unit) {
        val directory = Files.createTempDirectory(prefix).toFile()
        try { block(directory) } finally { directory.deleteRecursively() }
    }

    private fun job(id: String, status: AnalysisJobStatus) = AnalysisJob(
        id = id, filename = "$id.flac", status = status, stage = status.name.lowercase(),
        result = null, error = null,
        createdAt = "2026-12-25T00:00:00Z", updatedAt = "2026-12-25T00:00:01Z",
    )
}
