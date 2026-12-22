package com.versa.files

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** One running operation and the values its own block on the progress card shows. */
class RunningTask(val label: String, val progress: TaskProgress?) {
    var fraction by mutableStateOf<Float?>(null)
        private set
    var count by mutableStateOf("")
        private set
    var detail by mutableStateOf("")
        private set

    /** Copies the latest numbers from the background thread. */
    fun refresh() {
        val p = progress ?: return
        val total = p.total
        val itemsTotal = p.itemsTotal
        fraction = if (total > 0) {
            (p.done.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        } else if (itemsTotal > 0) {
            (p.itemsDone.toFloat() / itemsTotal.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
        count = if (itemsTotal > 0) "${minOf(p.itemsDone, itemsTotal)} of $itemsTotal ${p.unit}" else ""
        detail = p.current
    }
}

/** Every running task from every tab. Main thread only. */
object TaskCenter {
    val tasks = mutableStateListOf<RunningTask>()

    /** True while the card is hidden and the notification shows the progress instead. */
    var hidden by mutableStateOf(false)
        private set

    /** A new task always brings the card up. */
    fun add(ctx: Context?, label: String, progress: TaskProgress?): RunningTask {
        val task = RunningTask(label, progress)
        tasks.add(task)
        show(ctx)
        return task
    }

    fun finish(ctx: Context?, task: RunningTask, text: String) {
        tasks.remove(task)
        if (!hidden || ctx == null) return
        if (tasks.isEmpty()) {
            hidden = false
            TaskNotifier.finish(ctx, text)
        } else {
            TaskNotifier.done(ctx, text)
            notify(ctx)
        }
    }

    /** Safety net for a task that ended without finishing, such as its tab being closed. */
    fun drop(ctx: Context?, task: RunningTask) {
        if (tasks.remove(task) && tasks.isEmpty()) show(ctx)
    }

    fun hide(ctx: Context, onCancel: () -> Unit) {
        if (tasks.isEmpty()) return
        hidden = true
        TaskNotifier.cancelHook = onCancel
        TaskNotifier.start(ctx, title())
        notify(ctx)
    }

    fun show(ctx: Context?) {
        if (!hidden) return
        hidden = false
        if (ctx != null) TaskNotifier.stop(ctx)
    }

    fun title(): String = tasks.singleOrNull()?.label ?: "${tasks.size} tasks running"

    /** Average of the tasks that know how far they are; null when none does. */
    fun overall(): Float? {
        val known = tasks.mapNotNull { it.fraction }
        return if (known.isEmpty()) null else known.sum() / known.size
    }

    fun notify(ctx: Context) {
        val single = tasks.singleOrNull()
        val detail = if (single != null) {
            listOf(single.count, single.detail).filter { it.isNotEmpty() }.joinToString(" · ")
        } else {
            tasks.joinToString(", ") { it.label }
        }
        TaskNotifier.update(ctx, title(), overall(), detail, tasks.any { it.progress != null })
    }
}
