package community.flock.wirespec.integration.mcp.extension

import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.ir.IR
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.RawElement
import community.flock.wirespec.compiler.core.ir.File as LanguageFile

/** TypeScript uses the official SDK, `@modelcontextprotocol/server`. */
internal object TypeScriptMcp : McpDialect {

    override fun extend(ir: IR, packageName: PackageName, server: McpServer, tools: List<McpTool>): IR = ir + listOf(
        LanguageFile(Name.of(MCP_DEFINITION), listOf(mcpDefinition(server, tools))),
        LanguageFile(Name.of(MCP_TOOLS), listOf(RawElement(SOURCE + "\n"))),
        typeScriptHandlers(tools),
    )

    private val SOURCE = """
        |import {fromJsonSchema, McpServer, type CallToolResult, type JsonSchemaType, type ServerContext, type Tool} from '@modelcontextprotocol/server'
        |import type {Wirespec} from './Wirespec'
        |import {McpDefinition} from './McpDefinition'
        |
        |/** The headers a call goes along with, such as the credentials of the caller, taken from the context of the MCP request. */
        |export type McpHeaders = (context: ServerContext) => Record<string, string[]>
        |
        |/** A server of the MCP TypeScript SDK with only the endpoints of the contract as its tools. */
        |export function mcpServer(transportation: Wirespec.Transportation, headers: McpHeaders): McpServer {
        |  const {name, version, instructions} = McpDefinition.server()
        |  const server = new McpServer({name, version}, instructions === undefined ? {} : {instructions})
        |  registerMcpTools(server, transportation, headers)
        |  return server
        |}
        |
        |/**
        | * Adds the endpoints of the contract as tools to a server of your own.
        | *
        | * A tool calls its endpoint through the transportation. When that fails, the client is only told that the call failed:
        | * log the cause in the transportation.
        | */
        |export function registerMcpTools(server: McpServer, transportation: Wirespec.Transportation, headers: McpHeaders): void {
        |  for (const tool of McpDefinition.tools()) {
        |    const {name, title, description, inputSchema, annotations} = JSON.parse(tool.definition) as Tool & {inputSchema: JsonSchemaType}
        |    server.registerTool(name, {title, description, inputSchema: fromJsonSchema<Arguments>(inputSchema), annotations}, async (args, context) => call(tool, args, transportation, headers(context)))
        |  }
        |}
        |
        |type Arguments = Record<string, unknown>
        |
        |/** The model gets to see the message, so it can correct the call. */
        |class InvalidArgument extends Error {}
        |
        |async function call(tool: McpDefinition.Tool, args: Arguments, transportation: Wirespec.Transportation, headers: Record<string, string[]>): Promise<CallToolResult> {
        |  try {
        |    return result(tool, await transportation.transport(request(tool, args, headers)))
        |  } catch (error) {
        |    return {content: [text(error instanceof InvalidArgument ? error.message : "The call failed, it may or may not have been carried out")], isError: true}
        |  }
        |}
        |
        |function request(tool: McpDefinition.Tool, given: Arguments, callerHeaders: Record<string, string[]>): Wirespec.RawRequest {
        |  const args = Object.fromEntries(Object.entries(given).filter(([, value]) => value !== null && value !== undefined))
        |  const missing = tool.required.filter((name) => !(name in args))
        |  if (missing.length > 0) throw new InvalidArgument("Missing arguments: " + missing.join(", "))
        |  const unknown = Object.keys(args).filter((name) => !tool.arguments.includes(name))
        |  if (unknown.length > 0) throw new InvalidArgument("Unknown arguments: " + unknown.join(", "))
        |  const boundary = "wirespec-" + Array.from(crypto.getRandomValues(new Uint8Array(16)), (byte) => byte.toString(16).padStart(2, "0")).join("")
        |  const isForm = tool.contentType === "multipart/form-data"
        |  const value = args["body"]
        |  const contentType: Record<string, string[]> = value === undefined || tool.contentType === undefined ? {} : {"Content-Type": [tool.contentType + (isForm ? "; boundary=" + boundary : "")]}
        |  // The name of a header is not case-sensitive, so a header of the caller replaces an argument
        |  const replaced = Object.keys(callerHeaders).map((name) => name.toLowerCase())
        |  const headers = Object.entries({...values(tool.headers, args), ...contentType}).filter(([name]) => !replaced.includes(name.toLowerCase()))
        |  return {
        |    method: tool.method,
        |    path: tool.path.map((segment) => segment.startsWith("{") ? pathSegment(segment.slice(1, -1), args) : segment),
        |    queries: values(tool.queries, args),
        |    headers: {...Object.fromEntries(headers), ...callerHeaders},
        |    body: value === undefined ? undefined : isForm ? form(tool, value, boundary) : bytes(tool.isText ? string(value) : JSON.stringify(value)),
        |  }
        |}
        |
        |/** A blank value, or one that means another folder, would make the path that of another endpoint. */
        |function pathSegment(name: string, args: Arguments): string {
        |  const value = string(args[name])
        |  if (value.trim() === "" || value === "." || value === "..") throw new InvalidArgument(name + " cannot be \"" + value + "\"")
        |  return value
        |}
        |
        |function values(names: string[], args: Arguments): Record<string, string[]> {
        |  return Object.fromEntries(names.filter((name) => name in args).map((name) => [name, list(args[name]).map(string)]))
        |}
        |
        |function list(value: unknown): unknown[] {
        |  return Array.isArray(value) ? value.filter((item) => item !== null) : [value]
        |}
        |
        |function string(value: unknown): string {
        |  return typeof value === "string" ? value : JSON.stringify(value)
        |}
        |
        |function form(tool: McpDefinition.Tool, body: unknown, boundary: string): Uint8Array {
        |  if (!isObject(body)) throw new InvalidArgument("body is no object")
        |  const parts = Object.entries(body).filter(([, value]) => value !== null).flatMap(([name, value]) => tool.files.includes(name)
        |    ? list(value).map((item) => file(name, item))
        |    : [{head: "Content-Disposition: form-data; name=\"" + quoted(name) + "\"\r\n\r\n", content: bytes(string(value))}])
        |  return concat([...parts.flatMap(({head, content}) => [bytes("--" + boundary + "\r\n" + head), content, bytes("\r\n")]), bytes("--" + boundary + "--\r\n")])
        |}
        |
        |function isObject(value: unknown): value is Record<string, unknown> {
        |  return typeof value === "object" && value !== null && !Array.isArray(value)
        |}
        |
        |function file(field: string, value: unknown): {head: string, content: Uint8Array} {
        |  const name = isObject(value) ? value["name"] : undefined
        |  const content = isObject(value) ? value["contentBase64"] : undefined
        |  if (typeof name !== "string" || typeof content !== "string") throw new InvalidArgument(field + " needs a name and contentBase64")
        |  return {
        |    head: "Content-Disposition: form-data; name=\"" + quoted(field) + "\"; filename=\"" + quoted(name) + "\"\r\nContent-Type: application/octet-stream\r\n\r\n",
        |    content: decodeBase64(field, content),
        |  }
        |}
        |
        |function decodeBase64(field: string, content: string): Uint8Array {
        |  try {
        |    return Uint8Array.from(atob(content), (char) => char.charCodeAt(0))
        |  } catch {
        |    throw new InvalidArgument(field + ".contentBase64 is not valid base64")
        |  }
        |}
        |
        |function encodeBase64(content: Uint8Array): string {
        |  return btoa(Array.from(content, (byte) => String.fromCharCode(byte)).join(""))
        |}
        |
        |/** As a browser writes a name between quotes. */
        |function quoted(value: string): string {
        |  return value.replace(/"/g, "%22").replace(/\r/g, "%0D").replace(/\n/g, "%0A")
        |}
        |
        |function concat(parts: Uint8Array[]): Uint8Array {
        |  const all = new Uint8Array(parts.reduce((length, part) => length + part.length, 0))
        |  let offset = 0
        |  for (const part of parts) {
        |    all.set(part, offset)
        |    offset += part.length
        |  }
        |  return all
        |}
        |
        |function bytes(value: string): Uint8Array {
        |  return new TextEncoder().encode(value)
        |}
        |
        |function result(tool: McpDefinition.Tool, response: Wirespec.RawResponse): CallToolResult {
        |  const body = response.body ?? new Uint8Array()
        |  const status = "HTTP " + response.statusCode
        |  if (response.statusCode < 200 || response.statusCode > 299) return {content: [text((status + " " + new TextDecoder().decode(body)).trim())], isError: true}
        |  return {
        |    content: [
        |      body.length === 0 ? text("Done (" + status + ")") : content(tool, body, header(response, "Content-Type")?.[0] ?? "application/json"),
        |      ...tool.responseHeaders.flatMap((name) => header(response, name)?.length ? [text(name + ": " + header(response, name)?.join(", "))] : []),
        |    ],
        |    isError: false,
        |  }
        |}
        |
        |function content(tool: McpDefinition.Tool, body: Uint8Array, contentType: string): CallToolResult["content"][number] {
        |  const mimeType = contentType.replace(/;.*/, "").trim().toLowerCase()
        |  if (mimeType.startsWith("text/") || mimeType === "application/json" || mimeType === "application/xml" || mimeType.endsWith("+json")) return text(new TextDecoder().decode(body))
        |  if (["image/png", "image/jpeg", "image/gif", "image/webp"].includes(mimeType)) return {type: "image", data: encodeBase64(body), mimeType}
        |  return {type: "resource", resource: {uri: "tool://" + tool.name, mimeType, blob: encodeBase64(body)}}
        |}
        |
        |function header(response: Wirespec.RawResponse, name: string): string[] | undefined {
        |  return Object.entries(response.headers).find(([key]) => key.toLowerCase() === name.toLowerCase())?.[1]
        |}
        |
        |function text(text: string): {type: "text", text: string} {
        |  return {type: "text", text}
        |}
    """.trimMargin()
}
