package com.revsic.app.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class AnalysisJobHistoryStoreTest {
    @Test
    fun persistsTerminalStatesAndReloadsThemAfterStoreRecreation() {
        val directory = Files.createTempDirectory("revsic-history").toFile()
        val file = directory.resolve("analysis-history.json")
        val store = AnalysisJobHistoryStore(file)

        listOf(AnalysisJobStatus.COMPLETED, AnalysisJobStatus.FAILED, AnalysisJobStatus.CANCELLED)
            .forEachIndexed { index, status -> store.save(job("job-$index", status), JSONObject()) }

        val restored = AnalysisJobHistoryStore(file).load()
        assertEquals(
            listOf(AnalysisJobStatus.CANCELLED, AnalysisJobStatus.FAILED, AnalysisJobStatus.COMPLETED),
            restored.map { it.status },
        )
        directory.deleteRecursively()
    }

    @Test
    fun persistsSourceUriForPlaybackAfterHistoryReload() {
        val directory = Files.createTempDirectory("revsic-playback-history").toFile()
        val file = directory.resolve("analysis-history.json")
        val store = AnalysisJobHistoryStore(file)
        store.save(job("playback-job", AnalysisJobStatus.COMPLETED).copy(sourceUri = "content://media/audio/42"), JSONObject())

        val restored = AnalysisJobHistoryStore(file).load().single()
        assertEquals("content://media/audio/42", restored.sourceUri)
        directory.deleteRecursively()
    }

    @Test
    fun savingSameJobReplacesItInsteadOfCreatingDuplicates() {
        val directory = Files.createTempDirectory("revsic-history").toFile()
        val store = AnalysisJobHistoryStore(directory.resolve("history.json"))

        store.save(job("job-1", AnalysisJobStatus.FAILED), JSONObject())
        store.save(job("job-1", AnalysisJobStatus.CANCELLED), JSONObject())

        assertEquals(1, store.load().size)
        assertEquals(AnalysisJobStatus.CANCELLED, store.load().single().status)
        directory.deleteRecursively()
    }

    @Test
    fun capsHistoryAndDeletesTerminalJobs() {
        val directory = Files.createTempDirectory("revsic-history").toFile()
        val store = AnalysisJobHistoryStore(directory.resolve("history.json"), maxItems = 2)
        store.save(job("job-1", AnalysisJobStatus.COMPLETED), JSONObject())
        store.save(job("job-2", AnalysisJobStatus.FAILED), JSONObject())
        store.save(job("job-3", AnalysisJobStatus.CANCELLED), JSONObject())

        assertEquals(listOf("job-3", "job-2"), store.load().map { it.id })
        store.delete("job-2")
        assertEquals(listOf("job-3"), store.load().map { it.id })
        assertThrows(IllegalArgumentException::class.java) { store.delete("missing") }
        directory.deleteRecursively()
    }

    @Test
    fun corruptedHistoryDoesNotCrashAndCanBeReplaced() {
        val directory = Files.createTempDirectory("revsic-history").toFile()
        val file = directory.resolve("history.json")
        file.writeText("not-json")
        val store = AnalysisJobHistoryStore(file)

        assertTrue(store.load().isEmpty())
        store.save(job("job-1", AnalysisJobStatus.FAILED), JSONObject())
        assertFalse(store.load().isEmpty())
        directory.deleteRecursively()
    }


    @Test
    fun newestEntriesRespectHistoryLimitAfterRepeatedUpdates() {
        val directory = Files.createTempDirectory("revsic-history-limit").toFile()
        val store = AnalysisJobHistoryStore(directory.resolve("history.json"), maxItems = 2)
        store.save(job("first", AnalysisJobStatus.COMPLETED), JSONObject())
        store.save(job("second", AnalysisJobStatus.FAILED), JSONObject())
        store.save(job("third", AnalysisJobStatus.CANCELLED), JSONObject())
        assertEquals(listOf("third", "second"), store.load().map { it.id })
        directory.deleteRecursively()
    }

    @Test
    fun malformedHistoryCanBeReplacedWithoutLosingTheNextWrite() {
        val directory = Files.createTempDirectory("revsic-history-corrupt").toFile()
        val file = directory.resolve("history.json")
        file.writeText("{not-json")
        val store = AnalysisJobHistoryStore(file)
        assertTrue(store.load().isEmpty())
        store.save(job("recovered", AnalysisJobStatus.COMPLETED), JSONObject())
        assertEquals("recovered", AnalysisJobHistoryStore(file).load().single().id)
        directory.deleteRecursively()
    }

    private fun job(id: String, status: AnalysisJobStatus) = AnalysisJob(
        id = id,
        filename = "test.flac",
        status = status,
        stage = status.name.lowercase(),
        result = null,
        error = if (status == AnalysisJobStatus.FAILED) "Decode failed" else null,
        createdAt = "2026-12-25T00:00:00Z",
        updatedAt = "2026-12-25T00:00:01Z",
    )
}
