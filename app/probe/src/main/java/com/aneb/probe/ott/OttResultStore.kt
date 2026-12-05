package com.aneb.probe.ott

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * OTT 实测结果本地持久化仓库（JSON 文件原子落盘：`filesDir/ott/results.json`）。
 *
 * 设计约束：
 * - 不修改 Room v15 schema，避免旧记录迁移风险；
 * - 写入采用同目录临时文件 + `renameTo`（失败时兜底覆盖写），防止进程中断损坏历史文件；
 * - 最多保留最近 [MAX_RESULTS] 条记录（按完成时间倒序）；
 * - 不存储 API Key、经纬度或第三方登录凭据。
 */
internal class OttResultStore(
    private val rootDir: File,
) {
    constructor(context: Context) : this(File(context.filesDir, "ott"))

    private val lock = Any()
    private val storeFile = File(rootDir, FILE_NAME)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    fun list(): List<OttScenarioResult> = synchronized(lock) {
        readAllLocked()
    }

    fun getById(resultId: String): OttScenarioResult? = synchronized(lock) {
        readAllLocked().firstOrNull { it.resultId == resultId }
    }

    fun save(result: OttScenarioResult) = synchronized(lock) {
        val current = readAllLocked().filterNot { it.resultId == result.resultId }.toMutableList()
        current.add(0, result)
        val trimmed = current
            .sortedByDescending { it.finishedAtEpochMs }
            .take(MAX_RESULTS)
        writeAllLocked(trimmed)
    }

    fun delete(resultId: String): Boolean = synchronized(lock) {
        val current = readAllLocked()
        val updated = current.filterNot { it.resultId == resultId }
        if (updated.size == current.size) return false
        writeAllLocked(updated)
        true
    }

    fun clear() = synchronized(lock) {
        if (storeFile.exists()) storeFile.delete()
    }

    private fun readAllLocked(): List<OttScenarioResult> {
        if (!storeFile.exists()) return emptyList()
        return try {
            val raw = storeFile.readText(Charsets.UTF_8).trim()
            if (raw.isEmpty()) emptyList()
            else json.decodeFromString<List<OttScenarioResult>>(raw)
                .sortedByDescending { it.finishedAtEpochMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeAllLocked(items: List<OttScenarioResult>) {
        if (!rootDir.exists()) rootDir.mkdirs()
        val payload = json.encodeToString(items)
        val tmp = File(rootDir, "$FILE_NAME.tmp.${System.nanoTime()}")
        tmp.writeText(payload, Charsets.UTF_8)
        if (!tmp.renameTo(storeFile)) {
            if (storeFile.exists()) storeFile.delete()
            if (!tmp.renameTo(storeFile)) {
                storeFile.writeText(payload, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    companion object {
        const val FILE_NAME = "results.json"
        const val MAX_RESULTS = 200
    }
}
