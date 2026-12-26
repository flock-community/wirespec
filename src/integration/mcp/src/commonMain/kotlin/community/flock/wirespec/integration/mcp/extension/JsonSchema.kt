package community.flock.wirespec.integration.mcp.extension

import community.flock.wirespec.compiler.core.parse.ast.DefaultValue
import community.flock.wirespec.compiler.core.parse.ast.Enum
import community.flock.wirespec.compiler.core.parse.ast.Field
import community.flock.wirespec.compiler.core.parse.ast.Model
import community.flock.wirespec.compiler.core.parse.ast.Reference
import community.flock.wirespec.compiler.core.parse.ast.Refined
import community.flock.wirespec.compiler.core.parse.ast.StringFormat
import community.flock.wirespec.compiler.core.parse.ast.Type
import community.flock.wirespec.compiler.core.parse.ast.Union
import community.flock.wirespec.compiler.core.parse.ast.fields

/** The members of a JSON Schema, each as JSON. */
internal typealias JsonSchema = Map<String, String>

internal fun JsonSchema.toJson(): String = jsonObject(toList())

internal fun JsonSchema.describedAs(description: String?): JsonSchema = description?.let { this + ("description" to it.toJson()) } ?: this

/**
 * Writes the types of a contract as JSON Schema. The types that a schema refers to are written out in it: a client that
 * passes the schema on to a model may not follow a `$ref`.
 */
internal class JsonSchemas(models: List<Model>) {
    private val models: Map<String, Model> = models.associateBy { it.identifier.value }

    fun modelOf(reference: Reference): Model? = (reference as? Reference.Custom)?.let { models[it.value] }

    fun schema(field: Field): JsonSchema = schema(field, emptySet())

    fun schema(reference: Reference): JsonSchema = schema(reference, emptySet())

    fun shape(fields: List<Field>, schema: (Field) -> JsonSchema): JsonSchema = mapOf(
        "type" to "object".toJson(),
        "properties" to jsonObject(fields.map { it.identifier.value to schema(it).toJson() }),
        "required" to fields.filterNot { it.isOptional() }.map { it.identifier.value.toJson() }.toJsonArray(),
    )

    private fun schema(field: Field, parents: Set<String>): JsonSchema = schema(field.reference, parents)
        .describedAs(field.annotations.description())
        .let { schema -> field.defaultValue?.toJson()?.let { schema + ("default" to it) } ?: schema }

    private fun schema(reference: Reference, parents: Set<String>): JsonSchema = when (reference) {
        is Reference.Any, is Reference.Unit -> emptyMap()
        is Reference.Dict -> mapOf("type" to "object".toJson(), "additionalProperties" to element(reference.reference, parents))
        is Reference.Iterable -> mapOf("type" to "array".toJson(), "items" to element(reference.reference, parents))
        is Reference.Primitive -> reference.type.schema()
        // A type that holds itself cannot be written out, so it is left open where it does.
        is Reference.Custom -> models[reference.value]?.takeIf { reference.value !in parents }?.schema(parents + reference.value).orEmpty()
    }

    private fun element(reference: Reference, parents: Set<String>): String = schema(reference, parents).toJson().let {
        if (reference.isNullable) jsonObject("anyOf" to listOf(it, jsonObject("type" to "null".toJson())).toJsonArray()) else it
    }

    private fun Model.schema(parents: Set<String>): JsonSchema = when (this) {
        is Enum -> mapOf("type" to "string".toJson(), "enum" to entries.map { it.toJson() }.toJsonArray())
        is Refined -> reference.type.schema()
        is Type -> shape(shape.fields) { schema(it, parents) }
        is Union -> mapOf("anyOf" to entries.map { schema(it, parents).toJson() }.toJsonArray())
    }.describedAs(description())
}

private fun Reference.Primitive.Type.schema(): JsonSchema = when (this) {
    is Reference.Primitive.Type.String -> mapOf("type" to "string".toJson()) + constraint?.schema().orEmpty()
    is Reference.Primitive.Type.Integer -> mapOf("type" to "integer".toJson()) + constraint?.schema().orEmpty()
    is Reference.Primitive.Type.Number -> mapOf("type" to "number".toJson()) + constraint?.schema().orEmpty()
    is Reference.Primitive.Type.Boolean -> mapOf("type" to "boolean".toJson())
    is Reference.Primitive.Type.Bytes -> mapOf("type" to "string".toJson(), "contentEncoding" to "base64".toJson())
}

private fun Reference.Primitive.Type.Constraint.schema(): JsonSchema = when (this) {
    is Reference.Primitive.Type.Constraint.Bound -> listOfNotNull(min?.let { "minimum" to it }, max?.let { "maximum" to it }).toMap()
    is Reference.Primitive.Type.Constraint.RegExp -> when (val format = StringFormat.of(this)) {
        null -> mapOf("pattern" to pattern().toJson())
        // JSON Schema has one format for every version of a UUID.
        else -> mapOf("format" to (if (format.label.startsWith("uuid")) "uuid" else format.label).toJson())
    }
}

/** The regular expression without the delimiters and flags that Wirespec writes around it. */
private fun Reference.Primitive.Type.Constraint.RegExp.pattern(): String = value
    .substringAfter('/')
    .substringBeforeLast('/')
    .let { pattern -> Regex("\\\\.").replace(pattern) { if (it.value == "\\/") "/" else it.value } }

private fun DefaultValue.toJson(): String? = when (this) {
    is DefaultValue.StringValue -> value.toJson()
    is DefaultValue.EnumValue -> value.toJson()
    is DefaultValue.IntegerValue -> value
    is DefaultValue.NumberValue -> value
    is DefaultValue.BooleanValue -> value.toString()
    is DefaultValue.NullValue -> null
}
