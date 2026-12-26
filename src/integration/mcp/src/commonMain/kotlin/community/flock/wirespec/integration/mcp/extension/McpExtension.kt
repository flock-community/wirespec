package community.flock.wirespec.integration.mcp.extension

import community.flock.wirespec.compiler.core.emit.FileExtension
import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.ir.IR
import community.flock.wirespec.compiler.core.ir.extension.IrExtension
import community.flock.wirespec.compiler.core.parse.ast.AST

/**
 * Generates the endpoints of the contract as the tools of an [MCP](https://modelcontextprotocol.io) server.
 *
 * An MCP SDK runs the server and speaks the protocol; the generated `McpTools` tells it which tools there are, and calls
 * the endpoint of a tool through a `Wirespec.Transportation`. So unlike other generated code, `McpTools` depends on a
 * library: the official Java SDK for Java, Kotlin and Scala, and the official SDK of the language for TypeScript, Python
 * and Rust. `McpDefinition` holds the tools, with the JSON Schemas of their arguments, which are written when the
 * contract is compiled. `McpHandlers` is a transportation that calls the handlers of the endpoints in the application
 * itself, instead of over the network.
 *
 * Annotations say what the contract itself cannot:
 *
 * - `@spec:McpServer("petstore", version: "1.0.0", instructions: "...")` names the server;
 * - `@Description` on an endpoint, type or field describes a tool or an argument;
 * - `@McpTool("list_pets", title: "List pets", readOnly: true, destructive: false, idempotent: true)` overrules what the
 *   tool gets from its endpoint;
 * - `@McpIgnore` leaves out an endpoint, and `@file:McpIgnore` those of a file;
 * - `@OpenAPIContentType("multipart/form-data")` on an endpoint sends its body as a form, in which `Bytes` are files.
 *
 * For a [language] that is not one of these six the IR is returned unchanged.
 */
public class McpExtension(
    private val packageName: PackageName,
    language: FileExtension,
) : IrExtension {

    private val dialect: McpDialect? = when (language) {
        FileExtension.Java -> JavaMcp
        FileExtension.Kotlin -> KotlinMcp
        FileExtension.Scala -> ScalaMcp
        FileExtension.TypeScript -> TypeScriptMcp
        FileExtension.Python -> PythonMcp
        FileExtension.Rust -> RustMcp
        FileExtension.Wirespec,
        FileExtension.JSON,
        FileExtension.YAML,
        FileExtension.AvroJson,
        FileExtension.AvroIdl,
        FileExtension.GraphQL,
        -> null
    }

    override fun extend(ir: IR, ast: AST): IR = dialect
        ?.let { dialect ->
            ast.mcpTools()
                .takeIf { it.isNotEmpty() }
                ?.let { dialect.extend(ir, packageName, ast.mcpServer(packageName), it) }
        }
        ?: ir
}

internal const val MCP_TOOLS = "McpTools"

/** Writes the tools for the MCP SDK of one language. */
internal interface McpDialect {
    fun extend(ir: IR, packageName: PackageName, server: McpServer, tools: List<McpTool>): IR
}
