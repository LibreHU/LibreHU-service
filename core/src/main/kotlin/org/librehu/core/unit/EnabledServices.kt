package org.librehu.core.unit

/**
 * Android's list of enabled accessibility services (`enabled_accessibility_services`): component names separated by
 * `:`, each in the short form (`package/.Class`) or the full one (`package/package.Class`).
 */
object EnabledServices {
    /** True when [component] is in [list], whatever the form of its name. */
    fun contains(
        list: String?,
        component: String,
    ): Boolean = entries(list).any { full(it) == full(component) }

    /** [list] with [component] added at its end, the services already there kept as they are written. */
    fun add(
        list: String?,
        component: String,
    ): String = if (contains(list, component)) entries(list).joinToString(":") else (entries(list) + component).joinToString(":")

    /** Android's `settings get` answers "null" for a list never written. */
    private fun entries(list: String?): List<String> = list.orEmpty().split(':').map { it.trim() }.filter { it.isNotEmpty() && it != "null" }

    private fun full(component: String): String {
        val pkg = component.substringBefore('/')
        val cls = component.substringAfter('/', "")
        return if (cls.startsWith(".")) "$pkg/$pkg$cls" else component
    }
}
