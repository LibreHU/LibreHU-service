package org.librehu.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** The data files that come with :core (`resources/org/librehu/core`): head units, MCUs, sound boards. */
internal object Resources {
    fun text(path: String): String =
        Resources::class.java
            .getResourceAsStream("/org/librehu/core/$path")
            ?.use { it.readBytes().decodeToString() }
            ?: error("Built-in file $path missing")

    /** Ids listed in `<dir>/index.json`, in their order. */
    fun index(dir: String): List<String> = Json.parseToJsonElement(text("$dir/index.json")).jsonArray.map { it.jsonPrimitive.content }
}
