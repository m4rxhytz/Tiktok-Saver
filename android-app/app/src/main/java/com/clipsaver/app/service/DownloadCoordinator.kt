package com.clipsaver.app.service

import com.clipsaver.app.data.SettingsStore
import com.clipsaver.app.model.DownloadRequestSpec
import com.clipsaver.app.model.QueueItemStatus
import com.clipsaver.app.model.QueuedDownloadItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DownloadQueueState(
    val items: List<QueuedDownloadItem> = emptyList(),
    val lastEventMessage: String? = null,
    val lastEventError: String? = null,
    val eventVersion: Long = 0L
)

object DownloadCoordinator {
    private val _state = MutableStateFlow(DownloadQueueState())
    val state: StateFlow<DownloadQueueState> = _state.asStateFlow()

    @Volatile
    private var storeRef: SettingsStore? = null

    fun attachStore(store: SettingsStore) {
        storeRef = store
    }

    fun restoreFromStore(store: SettingsStore) {
        storeRef = store
        if (_state.value.items.isNotEmpty()) return
        val pending = store.loadPendingQueue()
        if (pending.isNotEmpty()) {
            _state.update { current ->
                current.copy(
                    items = pending.map { QueuedDownloadItem(spec = it, status = QueueItemStatus.FAILED, errorMessage = "Descarga interrumpida. Pulsa Reintentar.") }
                )
            }
        }
    }

    private fun persistPending(items: List<QueuedDownloadItem>) {
        val store = storeRef ?: return
        val unfinished = items
            .filter { it.status != QueueItemStatus.COMPLETED && it.status != QueueItemStatus.CANCELLED }
            .map { it.spec }
        store.savePendingQueue(unfinished)
    }

    fun enqueue(spec: DownloadRequestSpec) {
        _state.update { current ->
            val filtered = current.items.filterNot { it.spec.id == spec.id }
            val next = listOf(QueuedDownloadItem(spec = spec, status = QueueItemStatus.QUEUED)) + filtered
            persistPending(next)
            current.copy(items = next, lastEventError = null)
        }
    }

    fun updateItem(id: String, transform: (QueuedDownloadItem) -> QueuedDownloadItem) {
        _state.update { current ->
            current.copy(items = current.items.map { if (it.spec.id == id) transform(it) else it })
        }
    }

    fun markCompleted(id: String, message: String) {
        _state.update { current ->
            val next = current.items.map {
                if (it.spec.id == id) {
                    it.copy(
                        status = QueueItemStatus.COMPLETED,
                        progressPercent = 1f,
                        speedText = null,
                        etaSeconds = null,
                        errorMessage = null
                    )
                } else it
            }
            persistPending(next)
            current.copy(
                items = next,
                lastEventMessage = message,
                lastEventError = null,
                eventVersion = current.eventVersion + 1L
            )
        }
    }

    fun markFailed(id: String, error: String) {
        _state.update { current ->
            val next = current.items.map {
                if (it.spec.id == id) {
                    it.copy(
                        status = QueueItemStatus.FAILED,
                        speedText = null,
                        etaSeconds = null,
                        errorMessage = error
                    )
                } else it
            }
            persistPending(next)
            current.copy(
                items = next,
                lastEventError = error,
                lastEventMessage = null,
                eventVersion = current.eventVersion + 1L
            )
        }
    }

    fun markCancelled(id: String) {
        _state.update { current ->
            val next = current.items.map {
                if (it.spec.id == id) {
                    it.copy(
                        status = QueueItemStatus.CANCELLED,
                        speedText = null,
                        etaSeconds = null,
                        errorMessage = null
                    )
                } else it
            }
            persistPending(next)
            current.copy(
                items = next,
                lastEventMessage = "Descarga cancelada.",
                lastEventError = null,
                eventVersion = current.eventVersion + 1L
            )
        }
    }

    fun removeItem(id: String) {
        _state.update { current ->
            val next = current.items.filterNot { it.spec.id == id }
            persistPending(next)
            current.copy(items = next)
        }
    }

    fun clearFinished() {
        _state.update { current ->
            val next = current.items.filter {
                it.status == QueueItemStatus.QUEUED ||
                    it.status == QueueItemStatus.PREPARING ||
                    it.status == QueueItemStatus.DOWNLOADING
            }
            persistPending(next)
            current.copy(items = next)
        }
    }
}
