package community.flock.wirespec.integration.mcp.extension

import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.RawElement
import community.flock.wirespec.compiler.core.parse.ast.Endpoint
import community.flock.wirespec.compiler.core.ir.File as LanguageFile

internal const val MCP_HANDLERS = "McpHandlers"

private const val DOC = "\"\"\""

/** The endpoint of a tool as `McpHandlers` calls it. The [path] has the parameters as `{name}`. */
private data class HandlerCall(val endpoint: String, val function: String, val module: String, val method: String, val path: String, val binaryStatuses: List<String>)

/**
 * The first call that fits a request is taken, so `/pets/latest` comes before `/pets/{id}`. A literal segment weighs more
 * than a parameter, and an earlier segment more than a later one.
 */
private fun List<McpTool>.toCalls(): List<HandlerCall> = sortedBy { tool ->
    tool.path.joinToString("") {
        when (it) {
            is Endpoint.Segment.Literal -> "0"
            is Endpoint.Segment.Param -> "1"
        }
    }
}.map { tool ->
    HandlerCall(
        endpoint = tool.endpoint.pascalCase(),
        function = tool.endpoint.camelCase(),
        module = tool.endpoint.snakeCase(),
        method = tool.method,
        path = tool.path.joinToString(", ") { "\"${it.template()}\"" },
        binaryStatuses = tool.binaryStatuses,
    )
}

private fun List<HandlerCall>.lines(indent: Int, line: (HandlerCall) -> String): String = joinToString("\n") { line(it).prependIndent(" ".repeat(indent)) }

private fun source(name: String, code: String): LanguageFile = LanguageFile(Name.of(name), listOf(RawElement("$code\n")))

internal fun kotlinHandlers(packageName: PackageName, tools: List<McpTool>): LanguageFile = tools.toCalls().let { calls ->
    source(
        packageName.toDir() + MCP_HANDLERS,
        """
        |package ${packageName.value}
        |
        |import community.flock.wirespec.kotlin.Wirespec
        |${calls.lines(0) { "import ${packageName.value}.endpoint.${it.endpoint}" }}
        |
        |/**
        | * Lets the [McpTools] call the [handlers] of the endpoints in the application itself, without a request over the network.
        | *
        | * It reads the arguments of a tool, and writes what the handler answers, with the [serialization]. An exception of a
        | * handler is thrown as it is: wrap this transportation to answer it with a status, or to log it.
        | */
        |public class McpHandlers(
        |  handlers: List<Wirespec.Handler>,
        |  private val serialization: Wirespec.Serialization,
        |) : Wirespec.Transportation {
        |${calls.lines(2) { "private val ${it.function}: ${it.endpoint}.Handler = handlers.handler()" }}
        |
        |  override suspend fun transport(request: Wirespec.RawRequest): Wirespec.RawResponse = when {
        |${calls.lines(4) { "request.isFor(\"${it.method}\", ${it.path}) -> ${it.function}(request)" }}
        |    else -> Wirespec.RawResponse(404, emptyMap(), null)
        |  }
        |
        |${calls.lines(2) { "private suspend fun ${it.function}(request: Wirespec.RawRequest): Wirespec.RawResponse = ${it.function}.${it.function}(${it.endpoint}.fromRawRequest(serialization, request))\n  .let { response(it.body, ${it.endpoint}.toRawResponse(serialization, it)) }" }}
        |
        |  private fun Wirespec.RawRequest.isFor(method: String, vararg path: String): Boolean = this.method == method &&
        |    this.path.size == path.size &&
        |    path.indices.all { path[it].startsWith("{") || path[it] == this.path[it] }
        |
        |  /** Bytes are the content of a file, not JSON. */
        |  private fun response(body: Any, response: Wirespec.RawResponse): Wirespec.RawResponse = when (body) {
        |    is ByteArray -> Wirespec.RawResponse(
        |      statusCode = response.statusCode,
        |      headers = if (response.headers.keys.any { it.equals("Content-Type", ignoreCase = true) }) response.headers else response.headers + ("Content-Type" to listOf("application/octet-stream")),
        |      body = body,
        |    )
        |    else -> response
        |  }
        |
        |  private inline fun <reified T : Wirespec.Handler> List<Wirespec.Handler>.handler(): T = filterIsInstance<T>().let {
        |    it.singleOrNull() ?: throw IllegalArgumentException("A tool needs one " + T::class.java.canonicalName + ", but there are " + it.size)
        |  }
        |}
        """.trimMargin(),
    )
}

internal fun javaHandlers(packageName: PackageName, tools: List<McpTool>): LanguageFile = tools.toCalls().let { calls ->
    source(
        packageName.toDir() + MCP_HANDLERS,
        """
        |package ${packageName.value};
        |
        |import community.flock.wirespec.java.Wirespec;
        |${calls.lines(0) { "import ${packageName.value}.endpoint.${it.endpoint};" }}
        |import java.util.HashMap;
        |import java.util.List;
        |import java.util.Map;
        |import java.util.Optional;
        |import java.util.concurrent.CompletableFuture;
        |
        |/**
        | * Lets the {@link McpTools} call the handlers of the endpoints in the application itself, without a request over the
        | * network.
        | *
        | * <p>It reads the arguments of a tool, and writes what the handler answers, with the serialization. An exception of a
        | * handler is thrown as it is: wrap this transportation to answer it with a status, or to log it.
        | */
        |public class McpHandlers implements Wirespec.Transportation {
        |  private final Wirespec.Serialization serialization;
        |${calls.lines(2) { "private final ${it.endpoint}.Handler ${it.function};" }}
        |
        |  public McpHandlers(List<? extends Wirespec.Handler> handlers, Wirespec.Serialization serialization) {
        |    this.serialization = serialization;
        |${calls.lines(4) { "this.${it.function} = handler(handlers, ${it.endpoint}.Handler.class);" }}
        |  }
        |
        |  @Override
        |  public CompletableFuture<Wirespec.RawResponse> transport(Wirespec.RawRequest request) {
        |${calls.lines(4) { "if (isFor(request, \"${it.method}\", ${it.path})) {\n  return ${it.function}.${it.function}(${it.endpoint}.fromRawRequest(serialization, request)).thenApply(it -> response(it.body(), ${it.endpoint}.toRawResponse(serialization, it)));\n}" }}
        |    return CompletableFuture.completedFuture(new Wirespec.RawResponse(404, Map.of(), Optional.empty()));
        |  }
        |
        |  private static boolean isFor(Wirespec.RawRequest request, String method, String... path) {
        |    if (!request.method().equals(method) || request.path().size() != path.length) return false;
        |    for (int index = 0; index < path.length; index++) {
        |      if (!path[index].startsWith("{") && !path[index].equals(request.path().get(index))) return false;
        |    }
        |    return true;
        |  }
        |
        |  /** Bytes are the content of a file, not JSON. */
        |  private static Wirespec.RawResponse response(Object body, Wirespec.RawResponse response) {
        |    if (!(body instanceof byte[] bytes)) return response;
        |    Map<String, List<String>> headers = new HashMap<>(response.headers());
        |    if (headers.keySet().stream().noneMatch("Content-Type"::equalsIgnoreCase)) headers.put("Content-Type", List.of("application/octet-stream"));
        |    return new Wirespec.RawResponse(response.statusCode(), headers, Optional.of(bytes));
        |  }
        |
        |  private static <T extends Wirespec.Handler> T handler(List<? extends Wirespec.Handler> handlers, Class<T> type) {
        |    List<T> found = handlers.stream().filter(type::isInstance).map(type::cast).toList();
        |    if (found.size() != 1) throw new IllegalArgumentException("A tool needs one " + type.getCanonicalName() + ", but there are " + found.size());
        |    return found.get(0);
        |  }
        |}
        """.trimMargin(),
    )
}

internal fun scalaHandlers(packageName: PackageName, tools: List<McpTool>): LanguageFile = tools.toCalls().let { calls ->
    source(
        packageName.toDir() + MCP_HANDLERS,
        """
        |package ${packageName.value}
        |
        |import community.flock.wirespec.scala.Wirespec
        |${calls.lines(0) { "import ${packageName.value}.endpoint.${it.endpoint}" }}
        |import scala.reflect.ClassTag
        |
        |/**
        | * Lets the McpTools call the handlers of the endpoints in the application itself, without a request over the network.
        | *
        | * All handlers have the same effect `F`, which `run` waits for. It reads the arguments of a tool, and writes what the
        | * handler answers, with the serialization. An exception of a handler is thrown as it is: wrap this transportation to
        | * answer it with a status, or to log it.
        | */
        |class McpHandlers[F[_]](handlers: List[Wirespec.Handler], serialization: Wirespec.Serialization, run: [A] => F[A] => A) extends Wirespec.Transportation {
        |${calls.lines(2) { "private val ${it.function}: ${it.endpoint}.Handler[F] = handler[${it.endpoint}.Handler[F]]" }}
        |
        |  override def transport(request: Wirespec.RawRequest): Wirespec.RawResponse =
        |${calls.lines(4) { "if (isFor(request, \"${it.method}\", ${it.path})) {\n  val answer = run(${it.function}.${it.function}(${it.endpoint}.fromRawRequest(serialization, request)))\n  response(answer.body, ${it.endpoint}.toRawResponse(serialization, answer))\n} else" }}
        |    Wirespec.RawResponse(404, Map.empty, None)
        |
        |  private def isFor(request: Wirespec.RawRequest, method: String, path: String*): Boolean =
        |    request.method == method && request.path.size == path.size && path.zip(request.path).forall { case (part, value) => part.startsWith("{") || part == value }
        |
        |  /** Bytes are the content of a file, not JSON. */
        |  private def response(body: Any, response: Wirespec.RawResponse): Wirespec.RawResponse = body match {
        |    case bytes: Array[Byte] =>
        |      val contentType = if (response.headers.keys.exists(_.equalsIgnoreCase("Content-Type"))) Map.empty else Map("Content-Type" -> List("application/octet-stream"))
        |      Wirespec.RawResponse(response.statusCode, response.headers ++ contentType, Some(bytes))
        |    case _ => response
        |  }
        |
        |  private def handler[T](using tag: ClassTag[T]): T = handlers.collect { case handler: T => handler } match {
        |    case List(handler) => handler
        |    case found => throw new IllegalArgumentException("A tool needs one " + tag.runtimeClass.getName + ", but there are " + found.size)
        |  }
        |}
        """.trimMargin(),
    )
}

internal fun typeScriptHandlers(tools: List<McpTool>): LanguageFile = tools.toCalls().let { calls ->
    source(
        MCP_HANDLERS,
        """
        |import type {Wirespec} from './Wirespec'
        |${calls.lines(0) { "import {${it.endpoint}} from './endpoint/${it.endpoint}'" }}
        |
        |/** The handlers of every endpoint that is a tool. */
        |export type McpHandlers = ${calls.joinToString(" & ") { "${it.endpoint}.Handler" }}
        |
        |/**
        | * Lets the tools call the handlers of the endpoints in the application itself, without a request over the network.
        | *
        | * It reads the arguments of a tool, and writes what the handler answers, with the serialization. An error of a handler is
        | * thrown as it is: wrap this transportation to answer it with a status, or to log it.
        | */
        |export function mcpHandlers(handlers: McpHandlers, serialization: Wirespec.Serialization): Wirespec.Transportation {
        |  return {
        |    transport: async (request) => {
        |${calls.lines(6) { "if (isFor(request, \"${it.method}\", ${it.path})) {\n  const answer = await handlers.${it.function}(${it.endpoint}.fromRawRequest(serialization, request))\n  return response(answer.body, ${it.endpoint}.toRawResponse(serialization, answer))\n}" }}
        |      return {statusCode: 404, headers: {}, body: undefined}
        |    },
        |  }
        |}
        |
        |function isFor(request: Wirespec.RawRequest, method: string, ...path: string[]): boolean {
        |  return request.method === method && request.path.length === path.length && path.every((part, index) => part.startsWith("{") || part === request.path[index])
        |}
        |
        |/** Bytes are the content of a file, not JSON. */
        |function response(body: unknown, response: Wirespec.RawResponse): Wirespec.RawResponse {
        |  if (!(body instanceof Uint8Array)) return response
        |  const hasContentType = Object.keys(response.headers).some((name) => name.toLowerCase() === "content-type")
        |  return {
        |    statusCode: response.statusCode,
        |    headers: hasContentType ? response.headers : {...response.headers, "Content-Type": ["application/octet-stream"]},
        |    body,
        |  }
        |}
        """.trimMargin(),
    )
}

internal fun pythonHandlers(packageName: PackageName, tools: List<McpTool>): LanguageFile = tools.toCalls().let { calls ->
    source(
        packageName.toDir() + MCP_HANDLERS,
        """
        |from __future__ import annotations
        |from typing import Any, Sequence
        |${calls.lines(0) { "from .endpoint.${it.endpoint} import ${it.endpoint}" }}
        |from .wirespec import Wirespec
        |
        |
        |class McpHandlers(Wirespec.Transportation):
        |    ${DOC}Lets the McpTools call the handlers of the endpoints in the application itself, without a request over the network.
        |
        |    It reads the arguments of a tool, and writes what the handler answers, with the serialization. An exception of a handler
        |    is raised as it is: wrap this transportation to answer it with a status, or to log it.
        |    $DOC
        |
        |    def __init__(self, handlers: Sequence[Wirespec.Handler], serialization: Wirespec.Serialization):
        |        self._serialization = serialization
        |${calls.lines(8) { "self._${it.module}: ${it.endpoint}.Handler = _handler(handlers, ${it.endpoint}.Handler)" }}
        |
        |    async def transport(self, request: Wirespec.RawRequest) -> Wirespec.RawResponse:
        |        answer: Any
        |${calls.lines(8) { "if _is_for(request, \"${it.method}\", ${it.path}):\n    answer = await self._${it.module}.${it.module}(${it.endpoint}.fromRawRequest(self._serialization, request))\n    return _response(answer.body, ${it.endpoint}.toRawResponse(self._serialization, answer))" }}
        |        return Wirespec.RawResponse(statusCode=404, headers={}, body=None)
        |
        |
        |def _is_for(request: Wirespec.RawRequest, method: str, *path: str) -> bool:
        |    return request.method == method and len(request.path) == len(path) and all(part.startswith("{") or part == value for part, value in zip(path, request.path))
        |
        |
        |def _response(body: Any, response: Wirespec.RawResponse) -> Wirespec.RawResponse:
        |    ${DOC}Bytes are the content of a file, not JSON.$DOC
        |    if not isinstance(body, bytes):
        |        return response
        |    has_content_type = any(name.lower() == "content-type" for name in response.headers)
        |    headers = response.headers if has_content_type else {**response.headers, "Content-Type": ["application/octet-stream"]}
        |    return Wirespec.RawResponse(statusCode=response.statusCode, headers=headers, body=body)
        |
        |
        |def _handler(handlers: Sequence[Wirespec.Handler], handler: Any) -> Any:
        |    found = [it for it in handlers if isinstance(it, handler)]
        |    if len(found) != 1:
        |        raise ValueError("A tool needs one " + handler.__qualname__ + ", but there are " + str(len(found)))
        |    return found[0]
        """.trimMargin(),
    )
}

/** An endpoint in Rust is a module, with the enum of its responses next to it. */
internal fun rustHandlers(packageName: PackageName, tools: List<McpTool>): LanguageFile = tools.toCalls().let { calls ->
    source(
        packageName.toDir() + "mcp_handlers",
        """
        |use std::collections::HashMap;
        |
        |use super::endpoint;
        |use super::wirespec::{Deserializer, RawRequest, RawResponse, Serializer, Transportation, WirespecError};
        |
        |/// Lets the `McpTools` call the handlers of the endpoints in the application itself, without a request over the network.
        |///
        |/// It reads the arguments of a tool, and writes what the handler answers, with the serialization. Wrap this transportation
        |/// to log the calls.
        |#[derive(Clone)]
        |pub struct McpHandlers<H, S> {
        |    pub handlers: H,
        |    pub serialization: S,
        |}
        |
        |impl<H, S> Transportation for McpHandlers<H, S>
        |where
        |    H: ${calls.joinToString("\n        + ") { "${it.rustEndpoint()}::Handler" }}
        |        + Sync,
        |    S: Serializer + Deserializer + Sync,
        |{
        |    async fn transport(&self, request: &RawRequest) -> Result<RawResponse, WirespecError> {
        |${calls.lines(8) { "if is_for(request, \"${it.method}\", &[${it.path}]) {\n    let answer = self.handlers.${it.module}(${it.rustEndpoint()}::from_raw_request(&self.serialization, request.clone())?).await;\n${it.rustResponse()}\n}" }}
        |        Ok(RawResponse { status_code: 404, headers: HashMap::new(), body: None })
        |    }
        |}
        |
        |fn is_for(request: &RawRequest, method: &str, path: &[&str]) -> bool {
        |    request.method == method && request.path.len() == path.len() && path.iter().zip(&request.path).all(|(part, value)| part.starts_with('{') || part == value)
        |}
        |${if (calls.any { it.binaryStatuses.isNotEmpty() }) RUST_WITH_BYTES else ""}
        """.trimMargin().trimEnd(),
    )
}

private fun HandlerCall.rustEndpoint(): String = "endpoint::$module::$endpoint"

private fun HandlerCall.rustResponse(): String = when {
    binaryStatuses.isEmpty() -> "    return Ok(${rustEndpoint()}::to_raw_response(&self.serialization, answer));"
    else -> """
        |    #[allow(unreachable_patterns)]
        |    let bytes = match &answer {
        |${binaryStatuses.joinToString("\n") { "        endpoint::$module::Response::Response$it(response) => Some(response.body.clone())," }}
        |        _ => None,
        |    };
        |    return Ok(with_bytes(bytes, ${rustEndpoint()}::to_raw_response(&self.serialization, answer)));
    """.trimMargin()
}

private val RUST_WITH_BYTES = """
    |
    |/// Bytes are the content of a file, not JSON.
    |fn with_bytes(bytes: Option<Vec<u8>>, mut response: RawResponse) -> RawResponse {
    |    if bytes.is_some() {
    |        if !response.headers.keys().any(|name| name.eq_ignore_ascii_case("Content-Type")) {
    |            response.headers.insert("Content-Type".to_string(), vec!["application/octet-stream".to_string()]);
    |        }
    |        response.body = bytes;
    |    }
    |    response
    |}
""".trimMargin()
