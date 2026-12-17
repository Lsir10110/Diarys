package dev.localdiary.app.feature.trash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.localdiary.app.R
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.model.Entry
import dev.localdiary.app.domain.model.PurgePlan
import dev.localdiary.app.domain.model.TrashItem
import dev.localdiary.app.domain.model.TrashResult
import dev.localdiary.app.domain.model.TrashVersion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class TrashState(
    val rows: List<TrashItem> = emptyList(),
    val more: Boolean = false,
    val preview: Entry? = null,
    val plan: PurgePlan? = null,
    val busy: Boolean = false,
    val failed: Boolean = false,
    val notice: Int? = null,
)

internal class TrashViewModel(private val repository: DiaryRepository) : ViewModel() {
    private val mutable = MutableStateFlow(TrashState())
    val state = mutable.asStateFlow()
    private var limit = EntryRules.PAGE_SIZE

    private fun runAction(action: suspend () -> Unit) {
        if (state.value.busy) return
        mutable.update { it.copy(busy = true, notice = null) }
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutable.update { it.copy(plan = null, failed = true) }
            } finally {
                mutable.update { it.copy(busy = false) }
            }
        }
    }

    private suspend fun reload(message: Int? = null) {
        mutable.update { it.copy(plan = null, preview = null, notice = message) }
        val page = repository.trashed(limit + 1)
        mutable.update { it.copy(rows = page.take(limit), more = page.size > limit, failed = false) }
    }

    fun refresh() {
        runAction {
            val currentPlan = state.value.plan
            if (currentPlan != null) {
                val fresh = repository.planPurge(currentPlan.sourceId)
                if (fresh.versions != currentPlan.versions) {
                    reload(R.string.trash_plan_changed)
                } else {
                    mutable.update { it.copy(plan = fresh) }
                }
            } else {
                val entry = state.value.preview
                if (entry == null) reload() else readPreview(entry.id, entry.revision)
            }
        }
    }

    fun more() = runAction {
        limit += EntryRules.PAGE_SIZE
        reload()
    }

    private suspend fun readPreview(id: String, revision: Long) {
        val entry = repository.trashedEntry(id)
        if (entry == null || entry.revision != revision) reload(R.string.detail_missing_title)
        else mutable.update { it.copy(preview = entry, failed = false) }
    }

    fun open(item: TrashItem) = runAction { readPreview(item.id, item.revision) }

    fun closePreview() = runAction { reload() }

    fun restore(item: TrashItem) = runAction {
        finish(repository.restore(item.id, item.revision), R.string.trash_restored)
    }

    fun requestPurge(item: TrashItem?) = runAction {
        val plan = repository.planPurge(item?.id)
        if (plan.versions.isEmpty() || (item != null &&
                plan.versions.singleOrNull() != TrashVersion(item.id, item.revision))) {
            reload(R.string.detail_missing_title)
        } else {
            mutable.update { it.copy(plan = plan) }
        }
    }

    fun cancelPurge() {
        if (!state.value.busy) mutable.update { it.copy(plan = null) }
    }

    fun confirmPurge() {
        val plan = state.value.plan ?: return
        runAction {
            mutable.update { it.copy(plan = null) }
            finish(repository.purge(plan), R.string.trash_purged)
        }
    }

    private suspend fun finish(result: TrashResult, success: Int) {
        when (result) {
            TrashResult.SUCCESS -> reload(success)
            TrashResult.CHANGED -> reload(R.string.detail_missing_title)
            TrashResult.HAS_DRAFT -> reload(R.string.trash_has_draft)
            TrashResult.FAILED -> mutable.update { it.copy(notice = R.string.trash_failed) }
        }
    }
}
