package com.hios16.ultimate.data

data class AppEntry(
    val packageName: String,
    val activityName: String,
    val label: String,
    val category: AppCategory,
    val sortKey: String = label.lowercase()
) {
    val componentKey: String get() = "$packageName/$activityName"
}
