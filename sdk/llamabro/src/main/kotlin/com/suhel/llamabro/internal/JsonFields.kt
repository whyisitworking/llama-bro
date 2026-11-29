package com.suhel.llamabro.internal

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** The field [key] when it is a JSON string; a number, `null`, an object or an absent field read as null. */
internal fun JsonObject.stringOrNull(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

/** The field [key] as an Int when kotlinx reads it as one (a number, or a string of digits), else null. */
internal fun JsonObject.intOrNull(key: String): Int? = (get(key) as? JsonPrimitive)?.intOrNull
