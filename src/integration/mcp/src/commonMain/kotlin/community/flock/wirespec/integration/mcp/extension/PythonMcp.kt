package community.flock.wirespec.integration.mcp.extension

import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.ir.IR
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.RawElement
import community.flock.wirespec.compiler.core.ir.RawExpression
import community.flock.wirespec.compiler.core.ir.File as LanguageFile

/** Python uses the official SDK, `mcp`. A class body is no scope for its methods, so they name the class. */
internal object PythonMcp : McpDialect {

    override fun extend(ir: IR, packageName: PackageName, server: McpServer, tools: List<McpTool>): IR = ir + listOf(
        LanguageFile(
            Name.of(packageName.toDir() + MCP_DEFINITION),
            listOf(RawElement(DEFINITION_IMPORTS), mcpDefinition(server, tools, qualifier = RawExpression(MCP_DEFINITION))),
        ),
        LanguageFile(Name.of(packageName.toDir() + MCP_TOOLS), listOf(RawElement(SOURCE + "\n"))),
        pythonHandlers(packageName, tools),
    )

    private const val DEFINITION_IMPORTS = "from __future__ import annotations\nfrom dataclasses import dataclass\nfrom typing import Optional\n\n"

    private const val DOC = "\"\"\""

    private val SOURCE = """
        |from __future__ import annotations
        |import base64
        |import json
        |import uuid
        |from typing import Any, Callable, Optional
        |import mcp.types as types
        |from mcp.server.context import ServerRequestContext
        |from mcp.server.lowlevel import Server
        |from .McpDefinition import McpDefinition
        |from .wirespec import Wirespec
        |
        |
        |class _InvalidArgument(Exception):
        |    ${DOC}The model gets to see the message, so it can correct the call.$DOC
        |
        |
        |class McpTools:
        |    ${DOC}The endpoints of the contract as tools for the MCP Python SDK.
        |
        |    A tool calls its endpoint through the transportation, with the headers taken from the context of the MCP request, such as
        |    the credentials of the caller. When the transportation fails, the client is only told that the call failed: log the cause
        |    in the transportation.
        |    $DOC
        |
        |    def __init__(self, transportation: Wirespec.Transportation, headers: Callable[[ServerRequestContext[Any, Any]], dict[str, list[str]]]):
        |        self._transportation = transportation
        |        self._headers = headers
        |        self._tools = {tool.name: tool for tool in McpDefinition.tools()}
        |
        |    def server(self) -> Server[Any]:
        |        ${DOC}A server with only these tools.$DOC
        |        server = McpDefinition.server()
        |
        |        async def on_list_tools(context: ServerRequestContext[Any, Any], params: Optional[types.PaginatedRequestParams]) -> types.ListToolsResult:
        |            return types.ListToolsResult(tools=self.tools())
        |
        |        async def on_call_tool(context: ServerRequestContext[Any, Any], params: types.CallToolRequestParams) -> types.CallToolResult:
        |            return await self.call(params.name, params.arguments or {}, self._headers(context))
        |
        |        return Server(server.name, version=server.version, instructions=server.instructions, on_list_tools=on_list_tools, on_call_tool=on_call_tool)
        |
        |    def tools(self) -> list[types.Tool]:
        |        ${DOC}The tools, to list in a server of your own next to other tools.$DOC
        |        return [types.Tool.model_validate_json(tool.definition) for tool in self._tools.values()]
        |
        |    async def call(self, name: str, arguments: dict[str, Any], headers: dict[str, list[str]]) -> types.CallToolResult:
        |        ${DOC}Calls the endpoint of one of the tools, with the headers of the caller.$DOC
        |        tool = self._tools.get(name)
        |        if tool is None:
        |            return _result(True, [_text("Unknown tool: " + name)])
        |        try:
        |            return _tool_result(tool, await self._transportation.transport(_request(tool, arguments, headers)))
        |        except _InvalidArgument as error:
        |            return _result(True, [_text(str(error))])
        |        except Exception:
        |            return _result(True, [_text("The call failed, it may or may not have been carried out")])
        |
        |
        |def _request(tool: McpDefinition.Tool, given: dict[str, Any], caller_headers: dict[str, list[str]]) -> Wirespec.RawRequest:
        |    arguments = {name: value for name, value in given.items() if value is not None}
        |    missing = [name for name in tool.required if name not in arguments]
        |    if missing:
        |        raise _InvalidArgument("Missing arguments: " + ", ".join(missing))
        |    unknown = [name for name in arguments if name not in tool.arguments]
        |    if unknown:
        |        raise _InvalidArgument("Unknown arguments: " + ", ".join(unknown))
        |    headers = _values(tool.headers, arguments)
        |    body: Optional[bytes] = None
        |    if "body" in arguments and tool.contentType is not None:
        |        value = arguments["body"]
        |        if tool.contentType == "multipart/form-data":
        |            boundary = "wirespec-" + uuid.uuid4().hex
        |            headers["Content-Type"] = [tool.contentType + "; boundary=" + boundary]
        |            body = _form(tool, value, boundary)
        |        else:
        |            headers["Content-Type"] = [tool.contentType]
        |            body = (_string(value) if tool.isText else _write(value)).encode("utf-8")
        |    # The name of a header is not case-sensitive, so a header of the caller replaces an argument
        |    replaced = {name.lower() for name in caller_headers}
        |    return Wirespec.RawRequest(
        |        method=tool.method,
        |        path=[_segment(segment[1:-1], arguments) if segment.startswith("{") else segment for segment in tool.path],
        |        queries=_values(tool.queries, arguments),
        |        headers={**{name: values for name, values in headers.items() if name.lower() not in replaced}, **caller_headers},
        |        body=body,
        |    )
        |
        |
        |def _segment(name: str, arguments: dict[str, Any]) -> str:
        |    ${DOC}A blank value, or one that means another folder, would make the path that of another endpoint.$DOC
        |    value = _string(arguments[name])
        |    if not value.strip() or value in (".", ".."):
        |        raise _InvalidArgument(name + ' cannot be "' + value + '"')
        |    return value
        |
        |
        |def _values(names: list[str], arguments: dict[str, Any]) -> dict[str, list[str]]:
        |    return {name: [_string(item) for item in _list(arguments[name])] for name in names if name in arguments}
        |
        |
        |def _list(value: Any) -> list[Any]:
        |    return [item for item in value if item is not None] if isinstance(value, list) else [value]
        |
        |
        |def _string(value: Any) -> str:
        |    return value if isinstance(value, str) else _write(value)
        |
        |
        |def _write(value: Any) -> str:
        |    return json.dumps(value, ensure_ascii=False, separators=(",", ":"))
        |
        |
        |def _form(tool: McpDefinition.Tool, body: Any, boundary: str) -> bytes:
        |    if not isinstance(body, dict):
        |        raise _InvalidArgument("body is no object")
        |    form = b""
        |    for name, value in body.items():
        |        if value is None:
        |            continue
        |        parts = [_file(name, item) for item in _list(value)] if name in tool.files else [('Content-Disposition: form-data; name="' + _quoted(name) + '"\r\n\r\n', _string(value).encode("utf-8"))]
        |        for head, content in parts:
        |            form += ("--" + boundary + "\r\n" + head).encode("utf-8") + content + b"\r\n"
        |    return form + ("--" + boundary + "--\r\n").encode("utf-8")
        |
        |
        |def _file(field: str, file: Any) -> tuple[str, bytes]:
        |    name = file.get("name") if isinstance(file, dict) else None
        |    content = file.get("contentBase64") if isinstance(file, dict) else None
        |    if not isinstance(name, str) or not isinstance(content, str):
        |        raise _InvalidArgument(field + " needs a name and contentBase64")
        |    head = 'Content-Disposition: form-data; name="' + _quoted(field) + '"; filename="' + _quoted(name) + '"\r\nContent-Type: application/octet-stream\r\n\r\n'
        |    try:
        |        return head, base64.b64decode("".join(content.split()), validate=True)
        |    except ValueError:
        |        raise _InvalidArgument(field + ".contentBase64 is not valid base64")
        |
        |
        |def _quoted(value: str) -> str:
        |    ${DOC}As a browser writes a name between quotes.$DOC
        |    return value.replace('"', "%22").replace("\r", "%0D").replace("\n", "%0A")
        |
        |
        |def _tool_result(tool: McpDefinition.Tool, response: Wirespec.RawResponse) -> types.CallToolResult:
        |    body = response.body or b""
        |    status = "HTTP " + str(response.statusCode)
        |    if not 200 <= response.statusCode <= 299:
        |        return _result(True, [_text((status + " " + body.decode("utf-8", errors="replace")).strip())])
        |    content = _content(tool, body, (_header(response, "Content-Type") or ["application/json"])[0]) if body else _text("Done (" + status + ")")
        |    headers = [(name, _header(response, name)) for name in tool.responseHeaders]
        |    return _result(False, [content] + [_text(name + ": " + ", ".join(values)) for name, values in headers if values])
        |
        |
        |def _content(tool: McpDefinition.Tool, body: bytes, content_type: str) -> types.ContentBlock:
        |    mime_type = content_type.split(";")[0].strip().lower()
        |    if mime_type.startswith("text/") or mime_type in ("application/json", "application/xml") or mime_type.endswith("+json"):
        |        return _text(body.decode("utf-8", errors="replace"))
        |    encoded = base64.b64encode(body).decode("ascii")
        |    if mime_type in ("image/png", "image/jpeg", "image/gif", "image/webp"):
        |        return types.ImageContent(data=encoded, mime_type=mime_type)
        |    return types.EmbeddedResource(resource=types.BlobResourceContents(uri="tool://" + tool.name, mime_type=mime_type, blob=encoded))
        |
        |
        |def _header(response: Wirespec.RawResponse, name: str) -> Optional[list[str]]:
        |    return next((values for key, values in response.headers.items() if key.lower() == name.lower()), None)
        |
        |
        |def _text(text: str) -> types.ContentBlock:
        |    return types.TextContent(text=text)
        |
        |
        |def _result(is_error: bool, content: list[types.ContentBlock]) -> types.CallToolResult:
        |    return types.CallToolResult(content=content, is_error=is_error)
    """.trimMargin()
}
