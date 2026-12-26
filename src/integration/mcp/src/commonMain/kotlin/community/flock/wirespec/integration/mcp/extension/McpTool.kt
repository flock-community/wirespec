package community.flock.wirespec.integration.mcp.extension

import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.parse.ast.AST
import community.flock.wirespec.compiler.core.parse.ast.Annotation
import community.flock.wirespec.compiler.core.parse.ast.Endpoint
import community.flock.wirespec.compiler.core.parse.ast.Field
import community.flock.wirespec.compiler.core.parse.ast.HasMetaData
import community.flock.wirespec.compiler.core.parse.ast.Model
import community.flock.wirespec.compiler.core.parse.ast.Reference
import community.flock.wirespec.compiler.core.parse.ast.Type
import community.flock.wirespec.compiler.core.parse.ast.fields

private const val SERVER_ANNOTATION = "McpServer"
private const val TOOL_ANNOTATION = "McpTool"
private const val IGNORE_ANNOTATION = "McpIgnore"
private const val DESCRIPTION_ANNOTATION = "Description"
private const val CONTENT_TYPE_ANNOTATION = "OpenAPIContentType"

private const val BODY = "body"

private const val JSON = "application/json"
private const val MULTIPART = "multipart/form-data"

private val TOOL_NAME = Regex("[A-Za-z0-9_.-]{1,128}")

/** What the caller logs in with is never an argument: the server passes it on from the MCP request. */
private val CREDENTIALS = setOf("authorization", "cookie")

/** What the server says about itself. */
internal data class McpServer(val name: String, val version: String, val instructions: String?)

/** An endpoint as a tool: its [definition] is the JSON that `tools/list` answers with, the rest is what a call needs. */
internal data class McpTool(
    val name: String,
    val endpoint: Name,
    val definition: String,
    val method: String,
    val path: List<Endpoint.Segment>,
    val queries: List<String>,
    val headers: List<String>,
    val body: McpBody?,
    val required: List<String>,
    val responseHeaders: List<String>,
    val binaryStatuses: List<String>,
) {
    val arguments: List<String> = path.filterIsInstance<Endpoint.Segment.Param>().map { it.identifier.value } + queries + headers + listOfNotNull(body?.let { BODY })
}

/** How the `body` argument is sent. */
internal sealed interface McpBody {
    data object Json : McpBody

    /** A String is the text of the body, not JSON. */
    data class Text(val contentType: String) : McpBody

    /** Every field is a part, and each of [files] holds one file or more. */
    data class Multipart(val files: List<String>) : McpBody
}

internal fun AST.mcpServer(packageName: PackageName): McpServer = annotations.map { it.annotation }.find { it.name == SERVER_ANNOTATION }.let {
    McpServer(
        name = it?.string("name") ?: it?.string("default") ?: packageName.value,
        version = it?.string("version") ?: "1.0.0",
        instructions = it?.string("instructions")?.trimIndent()?.trim(),
    )
}

internal fun AST.mcpTools(): List<McpTool> = JsonSchemas(modules.flatMap { it.statements }.filterIsInstance<Model>()).let { schemas ->
    modules
        .filterNot { it.annotations.has(IGNORE_ANNOTATION) }
        .flatMap { it.statements }
        .filterIsInstance<Endpoint>()
        .filterNot { it.annotations.has(IGNORE_ANNOTATION) }
        .map { it.toTool(schemas) }
        .also { tools ->
            tools.groupBy { it.name }.values.find { it.size > 1 }?.let { error("Two endpoints have the MCP tool name ${it.first().name}: name one with @$TOOL_ANNOTATION") }
        }
}

internal fun List<Annotation>.description(): String? = find { it.name == DESCRIPTION_ANNOTATION }?.string("default")

/** As in the OpenAPI emitters, a definition without `@Description` is described by its comment. */
internal fun HasMetaData.description(): String? = annotations.description() ?: comment?.value

internal fun Field.isOptional(): Boolean = reference.isNullable || defaultValue != null

private fun Endpoint.toTool(schemas: JsonSchemas): McpTool {
    val annotation = annotations.find { it.name == TOOL_ANNOTATION }
    val name = annotation?.string("name") ?: annotation?.string("default") ?: identifier.value
    val title = annotation?.string("title") ?: identifier.value.toTitle()
    val content = requests.first().content?.takeUnless { it is Reference.Unit }
    val body = content?.let { bodyOf(it, schemas) }
    val requestHeaders = headers.fields.filterNot { it.identifier.value.lowercase() in CREDENTIALS }
    val parameters = path.filterIsInstance<Endpoint.Segment.Param>().map { Argument(it.identifier.value, schemas.schema(it.reference), isRequired = true) } +
        (queries.fields + requestHeaders).map { Argument(it.identifier.value, schemas.schema(it), isRequired = !it.isOptional()) }
    val arguments = parameters + listOfNotNull(content?.let { Argument(BODY, schemas.bodySchema(it, body), isRequired = !it.isNullable) })
    val required = arguments.filter { it.isRequired }.map { it.name }
    require(TOOL_NAME.matches(name)) { "The MCP tool name $name of endpoint ${identifier.value} may only have letters, digits, _, - and ., and at most 128 of them" }
    arguments.groupBy { it.name }.values.find { it.size > 1 }?.let {
        error("Endpoint ${identifier.value} has two arguments named ${it.first().name}, which an MCP tool cannot tell apart: rename one, or leave the endpoint out with @$IGNORE_ANNOTATION")
    }
    return McpTool(
        name = name,
        endpoint = Name.of(identifier.value),
        definition = jsonObject(
            "name" to name.toJson(),
            "title" to title.toJson(),
            "description" to describe(title).toJson(),
            "inputSchema" to jsonObject(
                "type" to "object".toJson(),
                "properties" to jsonObject(arguments.map { it.name to it.schema.toJson() }),
                "required" to required.map { it.toJson() }.toJsonArray(),
                "additionalProperties" to "false",
            ),
            "annotations" to jsonObject(
                "title" to title.toJson(),
                "readOnlyHint" to annotation.hint("readOnly", default = method.isReadOnly()),
                "destructiveHint" to annotation.hint("destructive", default = method.isDestructive()),
                "idempotentHint" to annotation.hint("idempotent", default = method.isIdempotent()),
                "openWorldHint" to "false",
            ),
        ),
        method = method.name,
        path = path,
        queries = queries.fields.map { it.identifier.value },
        headers = requestHeaders.map { it.identifier.value },
        body = body,
        required = required,
        responseHeaders = responses.flatMap { it.headers.fields }.map { it.identifier.value }.filterNot { it.equals("Content-Type", ignoreCase = true) }.distinct(),
        binaryStatuses = responses.filter { it.content?.isBytes() ?: false }.map { it.status },
    )
}

private data class Argument(val name: String, val schema: JsonSchema, val isRequired: Boolean)

private fun Endpoint.bodyOf(content: Reference, schemas: JsonSchemas): McpBody = annotations.contentTypes().let { contentTypes ->
    when {
        content.isString() -> McpBody.Text(contentTypes.firstOrNull() ?: JSON)
        contentTypes.isEmpty() || JSON in contentTypes -> McpBody.Json
        MULTIPART in contentTypes -> (schemas.modelOf(content) as? Type)
            ?.let { type -> McpBody.Multipart(files = type.shape.fields.filter { it.reference.isFile() }.map { it.identifier.value }) }
        else -> null
    } ?: error("An MCP tool cannot send the body of endpoint ${identifier.value} as ${contentTypes.joinToString()}: leave the endpoint out with @$IGNORE_ANNOTATION")
}

private fun JsonSchemas.bodySchema(content: Reference, body: McpBody?): JsonSchema = when (body) {
    is McpBody.Multipart -> shape((modelOf(content) as Type).shape.fields) { field ->
        when {
            !field.reference.isFile() -> schema(field)
            field.reference is Reference.Iterable -> mapOf("type" to "array".toJson(), "items" to FILE_SCHEMA.toJson()).describedAs(field.annotations.description())
            else -> FILE_SCHEMA.describedAs(field.annotations.description())
        }
    }.describedAs(modelOf(content)?.description())

    is McpBody.Json, is McpBody.Text, null -> schema(content)
}

private val FILE_SCHEMA: JsonSchema = mapOf(
    "type" to "object".toJson(),
    "properties" to jsonObject(
        "name" to jsonObject("type" to "string".toJson(), "description" to "The file name with its extension".toJson()),
        "contentBase64" to jsonObject("type" to "string".toJson(), "description" to "The content of the file, base64 encoded".toJson()),
    ),
    "required" to listOf("name".toJson(), "contentBase64".toJson()).toJsonArray(),
)

private fun Reference.isFile(): Boolean = when (this) {
    is Reference.Primitive -> type is Reference.Primitive.Type.Bytes
    is Reference.Iterable -> (reference as? Reference.Primitive)?.isFile() ?: false
    is Reference.Any, is Reference.Custom, is Reference.Dict, is Reference.Unit -> false
}

private fun Reference.isBytes(): Boolean = this is Reference.Primitive && type is Reference.Primitive.Type.Bytes && !isNullable

private fun Reference.isString(): Boolean = this is Reference.Primitive && type is Reference.Primitive.Type.String

private fun Endpoint.describe(title: String): String = listOfNotNull(
    (description() ?: title).trim().let { if (it.last() in ".!?") it else "$it." },
    "Calls $method ${path.toTemplate()}.",
    responses.firstOrNull { it.status.startsWith("2") }?.content?.typeName()?.let { "Returns $it." },
).joinToString(" ")

private fun List<Endpoint.Segment>.toTemplate(): String = joinToString("/", prefix = "/") {
    when (it) {
        is Endpoint.Segment.Literal -> it.value
        is Endpoint.Segment.Param -> "{${it.identifier.value}}"
    }
}

private fun Reference.typeName(): String? = when (this) {
    is Reference.Unit -> null
    is Reference.Any -> value
    is Reference.Custom -> value
    is Reference.Primitive -> type.name
    is Reference.Iterable -> reference.typeName()?.let { "$it[]" }
    is Reference.Dict -> reference.typeName()?.let { "{$it}" }
}

/** `GetPetById` as `Get pet by id`. */
private fun String.toTitle(): String = replace(Regex("([a-z0-9])([A-Z])"), "$1 $2")
    .replace('_', ' ')
    .lowercase()
    .replaceFirstChar { it.uppercase() }

private fun Endpoint.Method.isReadOnly(): Boolean = when (this) {
    Endpoint.Method.GET, Endpoint.Method.HEAD, Endpoint.Method.OPTIONS, Endpoint.Method.TRACE -> true
    Endpoint.Method.POST, Endpoint.Method.PUT, Endpoint.Method.PATCH, Endpoint.Method.DELETE -> false
}

/** Everything but adding something changes or deletes what is there. */
private fun Endpoint.Method.isDestructive(): Boolean = !isReadOnly() && this != Endpoint.Method.POST

private fun Endpoint.Method.isIdempotent(): Boolean = this != Endpoint.Method.POST && this != Endpoint.Method.PATCH

private fun Annotation?.hint(name: String, default: Boolean): String = (this?.string(name)?.toBooleanStrictOrNull() ?: default).toString()

private fun List<Annotation>.has(name: String): Boolean = any { it.name == name }

private fun List<Annotation>.contentTypes(): List<String> = find { it.name == CONTENT_TYPE_ANNOTATION }
    ?.parameters?.find { it.name == "default" }
    ?.value
    ?.let {
        when (it) {
            is Annotation.Value.Single -> listOf(it.value)
            is Annotation.Value.Array -> it.value.map { single -> single.value }
            is Annotation.Value.Dict -> null
        }
    }
    .orEmpty()

private fun Annotation.string(name: String): String? = parameters.find { it.name == name }?.value?.let { it as? Annotation.Value.Single }?.value
