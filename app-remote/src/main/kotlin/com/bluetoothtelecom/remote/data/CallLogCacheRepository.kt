package com.bluetoothtelecom.remote.data

import android.content.Context
import com.bluetoothtelecom.protocol.CallLogItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Local JSON cache for call history synced from Host (App A) so the user can still view
 * call logs while Bluetooth is temporarily disconnected.
 */
class CallLogCacheRepository(context: Context) {

    private val cacheFile = File(context.filesDir, "remote_call_log_cache.json")
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _items = MutableStateFlow<List<CallLogItem>>(emptyList())
    val items: StateFlow<List<CallLogItem>> = _items.asStateFlow()

    suspend fun loadInitial() {
        withContext(Dispatchers.IO) {
            val loaded = mutex.withLock {
                readFromDiskLocked()
            }
            _items.value = loaded
        }
    }

    suspend fun replaceAll(newItems: List<CallLogItem>) {
        val sorted = newItems.sortedByDescending { it.timestamp }
        _items.value = sorted
        withContext(Dispatchers.IO) {
            mutex.withLock {
                writeToDiskLocked(sorted)
            }
        }
    }

    private fun readFromDiskLocked(): List<CallLogItem> {
        if (!cacheFile.exists()) return emptyList()
        return runCatching {
            val content = cacheFile.readText(Charsets.UTF_8)
            if (content.isBlank()) {
                emptyList()
            } else {
                json.decodeFromString(ListSerializer(CallLogItem.serializer()), content)
                    .sortedByDescending { it.timestamp }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeToDiskLocked(items: List<CallLogItem>) {
        runCatching {
            val tempFile = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
            tempFile.writeText(
                json.encodeToString(ListSerializer(CallLogItem.serializer()), items),
                Charsets.UTF_8
            )
            if (!tempFile.renameTo(cacheFile)) {
                cacheFile.writeText(tempFile.readText(Charsets.UTF_8), Charsets.UTF_8)
                tempFile.delete()
            }
        }
    }
}
