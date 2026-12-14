package com.versa.files

import java.util.concurrent.CancellationException

/**
 * Shared between a background file task and the UI so every operation can show the same four
 * things: percent, "x of y" count, hide and cancel.
 */
class TaskProgress {
    @Volatile var total: Long = 0L
    @Volatile var done: Long = 0L
    @Volatile var current: String = ""
    @Volatile var cancelled: Boolean = false

    /** How many things have been handled out of how many, and what to call them. */
    @Volatile var itemsTotal: Int = 0
    @Volatile var itemsDone: Int = 0
    @Volatile var unit: String = "files"

    fun add(n: Long) {
        done += n
    }

    fun items(n: Int) {
        itemsDone += n
    }

    fun itemDone() {
        itemsDone += 1
    }

    fun check() {
        if (cancelled) throw CancellationException("Cancelled")
    }
}
