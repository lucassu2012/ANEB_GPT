package com.aneb.probe.ott

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OttResultStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun saveListGetDeleteAndCapAt200() {
        val store = OttResultStore(tempFolder.newFolder("ott"))
        assertTrue(store.list().isEmpty())

        val first = dummyResult("id-1", finishedAtMs = 1_000L)
        val second = dummyResult("id-2", finishedAtMs = 2_000L)
        store.save(first)
        store.save(second)

        val listed = store.list()
        assertEquals(2, listed.size)
        assertEquals("id-2", listed.first().resultId)
        assertEquals("id-1", store.getById("id-1")?.resultId)

        assertTrue(store.delete("id-1"))
        assertNull(store.getById("id-1"))

        for (i in 0 until 210) {
            store.save(dummyResult("cap-$i", finishedAtMs = 10_000L + i))
        }
        val capped = store.list()
        assertEquals(OttResultStore.MAX_RESULTS, capped.size)
        assertEquals("cap-209", capped.first().resultId)
    }

    private fun dummyResult(id: String, finishedAtMs: Long) = OttScenarioResult(
        resultId = id,
        scenarioId = "DEEPSEEK_TEXT",
        app = "DeepSeek",
        task = "文本问答",
        category = OttCategory.AI_CHAT,
        startedAtEpochMs = finishedAtMs - 30_000L,
        finishedAtEpochMs = finishedAtMs,
        nodeLabel = "E-01 阿里云",
        serverBase = "https://example.invalid:8443",
        score = 88.0,
        grade = OttGrade.GOOD,
        headline = "ok",
        edge = EdgeProbeSummary(emptyList(), 3, 3),
        disclaimer = "test",
    )
}
