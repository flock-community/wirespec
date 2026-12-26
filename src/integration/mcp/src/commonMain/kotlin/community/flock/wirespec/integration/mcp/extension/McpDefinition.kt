package community.flock.wirespec.integration.mcp.extension

import community.flock.wirespec.compiler.core.ir.ConstructorStatement
import community.flock.wirespec.compiler.core.ir.Expression
import community.flock.wirespec.compiler.core.ir.Field
import community.flock.wirespec.compiler.core.ir.Function
import community.flock.wirespec.compiler.core.ir.FunctionCall
import community.flock.wirespec.compiler.core.ir.Literal
import community.flock.wirespec.compiler.core.ir.LiteralList
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.Namespace
import community.flock.wirespec.compiler.core.ir.NullableEmpty
import community.flock.wirespec.compiler.core.ir.NullableOf
import community.flock.wirespec.compiler.core.ir.ReturnStatement
import community.flock.wirespec.compiler.core.ir.Struct
import community.flock.wirespec.compiler.core.ir.Type
import community.flock.wirespec.compiler.core.ir.Visibility
import community.flock.wirespec.compiler.core.parse.ast.Endpoint

internal const val MCP_DEFINITION = "McpDefinition"

private const val TOOL = "Tool"

private const val SERVER = "Server"

/**
 * What the contract says of the server and its tools, as data that is the same in every language. The `McpTools` of a
 * language reads it.
 *
 * There is a function per tool, as the JVM limits the size of one function. They refer to each other and to the structs
 * through [qualifier], for a language in which a namespace does not see its own members.
 */
internal fun mcpDefinition(server: McpServer, tools: List<McpTool>, qualifier: Expression? = null): Namespace = Namespace(
    name = Name.of(MCP_DEFINITION),
    elements = listOf(
        struct(SERVER, SERVER_FIELDS),
        struct(TOOL, TOOL_FIELDS),
        function("server", Type.Custom(SERVER), construct(SERVER, SERVER_FIELDS, server, qualifier)),
        function("tools", Type.Array(Type.Custom(TOOL)), LiteralList(tools.indices.map { FunctionCall(receiver = qualifier, name = toolName(it)) }, Type.Custom(TOOL))),
    ) + tools.mapIndexed { index, tool -> function(toolName(index).value(), Type.Custom(TOOL), construct(TOOL, TOOL_FIELDS, tool, qualifier)) },
    visibility = Visibility.INTERNAL,
)

private class Member<T>(val name: String, val type: Type, val value: (T) -> Expression)

private val SERVER_FIELDS: List<Member<McpServer>> = listOf(
    Member("name", Type.String) { it.name.literal() },
    Member("version", Type.String) { it.version.literal() },
    Member("instructions", Type.Nullable(Type.String)) { it.instructions.nullableLiteral() },
)

private val TOOL_FIELDS: List<Member<McpTool>> = listOf(
    Member("name", Type.String) { it.name.literal() },
    Member("definition", Type.String) { it.definition.literal() },
    Member("method", Type.String) { it.method.literal() },
    Member("path", Type.Array(Type.String)) { tool -> tool.path.map { it.template() }.literal() },
    Member("queries", Type.Array(Type.String)) { it.queries.literal() },
    Member("headers", Type.Array(Type.String)) { it.headers.literal() },
    Member("contentType", Type.Nullable(Type.String)) { it.body?.contentType().nullableLiteral() },
    Member("isText", Type.Boolean) { Literal(it.body is McpBody.Text, Type.Boolean) },
    Member("files", Type.Array(Type.String)) { (it.body as? McpBody.Multipart)?.files.orEmpty().literal() },
    Member("arguments", Type.Array(Type.String)) { it.arguments.literal() },
    Member("required", Type.Array(Type.String)) { it.required.literal() },
    Member("responseHeaders", Type.Array(Type.String)) { it.responseHeaders.literal() },
)

private fun <T> struct(name: String, members: List<Member<T>>): Struct = Struct(name = Name.of(name), fields = members.map { Field(Name.of(it.name), it.type) })

private fun <T> construct(name: String, members: List<Member<T>>, source: T, qualifier: Expression?): ConstructorStatement = ConstructorStatement(
    type = Type.Custom(listOfNotNull(qualifier?.let { MCP_DEFINITION }, name).joinToString(".")),
    namedArguments = members.associate { Name.of(it.name) to it.value(source) },
)

private fun function(name: String, type: Type, value: Expression): Function = Function(
    name = Name(name),
    parameters = emptyList(),
    returnType = type,
    body = listOf(ReturnStatement(value)),
    isStatic = true,
)

private fun toolName(index: Int): Name = Name("tool$index")

internal fun Endpoint.Segment.template(): String = when (this) {
    is Endpoint.Segment.Literal -> value
    is Endpoint.Segment.Param -> "{${identifier.value}}"
}

private fun McpBody.contentType(): String = when (this) {
    is McpBody.Json -> "application/json"
    is McpBody.Text -> contentType
    is McpBody.Multipart -> "multipart/form-data"
}

private fun String.literal(): Literal = Literal(this, Type.String)

private fun String?.nullableLiteral(): Expression = this?.let { NullableOf(it.literal()) } ?: NullableEmpty

private fun List<String>.literal(): LiteralList = LiteralList(map { it.literal() }, Type.String)
