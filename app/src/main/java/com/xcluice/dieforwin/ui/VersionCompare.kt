package com.xcluice.dieforwin.ui

/** True when [remote] (e.g. "1.2.0") is a strictly newer dotted version than [local]. */
internal fun isNewerVersion(remote: String, local: String): Boolean {
    val r = remote.split(".").mapNotNull { it.trim().toIntOrNull() }
    val l = local.split(".").mapNotNull { it.trim().toIntOrNull() }
    val n = maxOf(r.size, l.size)
    for (i in 0 until n) {
        val rv = r.getOrElse(i) { 0 }
        val lv = l.getOrElse(i) { 0 }
        if (rv > lv) return true
        if (rv < lv) return false
    }
    return false
}
