package com.suhel.llamabro.chat

/** OpenAI's `response_format`, enforced by a grammar. */
public sealed interface ResponseFormat {
    /** Any JSON object. */
    public data object JsonObject : ResponseFormat

    /**
     * Output constrained by a JSON Schema ([schema] is the schema as a string).
     * @property name the schema's name, sent as `json_schema.name`; null leaves it out.
     */
    public data class JsonSchema(public val schema: String, public val name: String? = null) : ResponseFormat
}
