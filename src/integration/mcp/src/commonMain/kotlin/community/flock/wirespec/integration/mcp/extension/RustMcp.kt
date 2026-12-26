package community.flock.wirespec.integration.mcp.extension

import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.ir.Element
import community.flock.wirespec.compiler.core.ir.IR
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.RawElement
import community.flock.wirespec.compiler.core.ir.File as LanguageFile

/**
 * Rust uses the official SDK, the crate `rmcp`, and reads JSON with the `serde_json` that it exports. Its base64 is
 * written out here, as `rmcp` does not export one. The files are modules, declared in the `mod.rs` of the root.
 */
internal object RustMcp : McpDialect {

    private val MODULES = listOf("mcp_definition", "mcp_tools", "mcp_handlers")

    override fun extend(ir: IR, packageName: PackageName, server: McpServer, tools: List<McpTool>): IR = ir
        .map { element -> (element as? LanguageFile)?.takeIf { it.name.value() == packageName.toDir() + "mod" }?.withModules() ?: element }
        .plus(
            listOf(
                LanguageFile(Name.of(packageName.toDir() + MODULES.first()), listOf(mcpDefinition(server, tools))),
                LanguageFile(Name.of(packageName.toDir() + MODULES[1]), listOf(RawElement(SOURCE + "\n"))),
                rustHandlers(packageName, tools),
            ),
        )

    private fun LanguageFile.withModules(): LanguageFile = copy(
        elements = elements.map<Element, Element> { element ->
            (element as? RawElement)?.let { RawElement(it.code.trimEnd() + MODULES.joinToString("") { module -> "\npub mod $module;" }) } ?: element
        },
    )

    private val SOURCE = """
        |use std::borrow::Cow;
        |use std::collections::HashMap;
        |use rmcp::model::{CallToolRequestParams, CallToolResponse, CallToolResult, ContentBlock, Implementation, JsonObject, ListToolsResult, PaginatedRequestParams, ResourceContents, ServerCapabilities, ServerConfig, Tool};
        |use rmcp::serde_json::{self, Value};
        |use rmcp::service::RequestContext;
        |use rmcp::{ErrorData, RoleServer, ServerHandler};
        |use super::mcp_definition::McpDefinition;
        |use super::wirespec::{RawRequest, RawResponse, Transportation};
        |
        |/// The endpoints of the contract as tools for the MCP Rust SDK: serve it with any transport of `rmcp`, or call
        |/// `tools` and `call` from a `ServerHandler` of your own.
        |///
        |/// A tool calls its endpoint through the transportation, with the headers taken from the context of the MCP request, such
        |/// as the credentials of the caller. When the transportation fails, the client is only told that the call failed: log the
        |/// cause in the transportation.
        |#[derive(Clone)]
        |pub struct McpTools<T: Transportation> {
        |    pub transportation: T,
        |    pub headers: fn(&RequestContext<RoleServer>) -> HashMap<String, Vec<String>>,
        |}
        |
        |impl<T: Transportation + Send + Sync + 'static> ServerHandler for McpTools<T> {
        |    fn get_info(&self) -> ServerConfig {
        |        let server = McpDefinition::server();
        |        let config = ServerConfig::new(ServerCapabilities::builder().enable_tools().build()).with_server_info(Implementation::new(server.name, server.version));
        |        match server.instructions {
        |            Some(instructions) => config.with_instructions(instructions),
        |            None => config,
        |        }
        |    }
        |
        |    async fn list_tools(&self, _request: Option<PaginatedRequestParams>, _context: RequestContext<RoleServer>) -> Result<ListToolsResult, ErrorData> {
        |        Ok(ListToolsResult::with_all_items(self.tools()?))
        |    }
        |
        |    async fn call_tool(&self, request: CallToolRequestParams, context: RequestContext<RoleServer>) -> Result<CallToolResponse, ErrorData> {
        |        self.call(&request.name, request.arguments.unwrap_or_default(), (self.headers)(&context)).await.map(CallToolResponse::from)
        |    }
        |}
        |
        |impl<T: Transportation> McpTools<T> {
        |    /// The tools, to list in a server of your own next to other tools.
        |    pub fn tools(&self) -> Result<Vec<Tool>, ErrorData> {
        |        McpDefinition::tools().iter().map(|tool| serde_json::from_str(&tool.definition).map_err(|error| ErrorData::internal_error(error.to_string(), None))).collect()
        |    }
        |
        |    /// Calls the endpoint of one of the tools, with the headers of the caller.
        |    pub async fn call(&self, name: &str, arguments: JsonObject, headers: HashMap<String, Vec<String>>) -> Result<CallToolResult, ErrorData> {
        |        let tool = McpDefinition::tools().into_iter().find(|tool| tool.name == name).ok_or_else(|| ErrorData::invalid_params(format!("Unknown tool: {}", name), None))?;
        |        // The model gets to see why its arguments are refused, so it can correct the call
        |        let request = match request(&tool, arguments, headers) {
        |            Ok(request) => request,
        |            Err(message) => return Ok(CallToolResult::error(vec![ContentBlock::text(message)])),
        |        };
        |        Ok(match self.transportation.transport(&request).await {
        |            Ok(response) => result(&tool, response),
        |            Err(_) => CallToolResult::error(vec![ContentBlock::text("The call failed, it may or may not have been carried out")]),
        |        })
        |    }
        |}
        |
        |fn request(tool: &McpDefinition::Tool, given: JsonObject, caller_headers: HashMap<String, Vec<String>>) -> Result<RawRequest, String> {
        |    let arguments: JsonObject = given.into_iter().filter(|(_, value)| !value.is_null()).collect();
        |    let missing: Vec<&str> = tool.required.iter().filter(|name| !arguments.contains_key(*name)).map(String::as_str).collect();
        |    if !missing.is_empty() {
        |        return Err(format!("Missing arguments: {}", missing.join(", ")));
        |    }
        |    let unknown: Vec<&str> = arguments.keys().filter(|name| !tool.arguments.contains(name)).map(String::as_str).collect();
        |    if !unknown.is_empty() {
        |        return Err(format!("Unknown arguments: {}", unknown.join(", ")));
        |    }
        |    let mut headers = values(&tool.headers, &arguments);
        |    let mut body = None;
        |    if let (Some(value), Some(content_type)) = (arguments.get("body"), &tool.content_type) {
        |        if content_type == "multipart/form-data" {
        |            let form = Form::of(tool, value)?;
        |            headers.insert(String::from("Content-Type"), vec![format!("{}; boundary={}", content_type, form.boundary)]);
        |            body = Some(form.content);
        |        } else {
        |            headers.insert(String::from("Content-Type"), vec![content_type.clone()]);
        |            body = Some(if tool.is_text { string(value).into_owned() } else { value.to_string() }.into_bytes());
        |        }
        |    }
        |    // The name of a header is not case-sensitive, so a header of the caller replaces an argument
        |    headers.retain(|name, _| !caller_headers.keys().any(|caller| caller.eq_ignore_ascii_case(name)));
        |    headers.extend(caller_headers);
        |    Ok(RawRequest {
        |        method: tool.method.clone(),
        |        path: tool.path.iter().map(|part| segment(part, &arguments)).collect::<Result<_, _>>()?,
        |        queries: values(&tool.queries, &arguments),
        |        headers,
        |        body,
        |    })
        |}
        |
        |/// A blank value, or one that means another folder, would make the path that of another endpoint.
        |fn segment(part: &str, arguments: &JsonObject) -> Result<String, String> {
        |    let Some(name) = part.strip_prefix('{').and_then(|part| part.strip_suffix('}')) else {
        |        return Ok(part.to_string());
        |    };
        |    let value = arguments.get(name).map(string).unwrap_or_default();
        |    if value.trim().is_empty() || value == "." || value == ".." {
        |        return Err(format!("{} cannot be \"{}\"", name, value));
        |    }
        |    Ok(value.into_owned())
        |}
        |
        |fn values(names: &[String], arguments: &JsonObject) -> HashMap<String, Vec<String>> {
        |    names.iter().filter_map(|name| arguments.get(name).map(|value| (name.clone(), list(value).into_iter().map(|item| string(item).into_owned()).collect()))).collect()
        |}
        |
        |fn list(value: &Value) -> Vec<&Value> {
        |    match value {
        |        Value::Array(items) => items.iter().filter(|item| !item.is_null()).collect(),
        |        _ => vec![value],
        |    }
        |}
        |
        |fn string(value: &Value) -> Cow<'_, str> {
        |    match value {
        |        Value::String(string) => Cow::Borrowed(string),
        |        _ => Cow::Owned(value.to_string()),
        |    }
        |}
        |
        |struct Form {
        |    boundary: String,
        |    content: Vec<u8>,
        |}
        |impl Form {
        |    fn of(tool: &McpDefinition::Tool, body: &Value) -> Result<Form, String> {
        |        let fields = body.as_object().ok_or("body is no object")?;
        |        let mut form = Form { boundary: boundary(), content: Vec::new() };
        |        for (name, value) in fields.iter().filter(|(_, value)| !value.is_null()) {
        |            if tool.files.contains(name) {
        |                for file in list(value) {
        |                    form.file(name, file)?;
        |                }
        |            } else {
        |                form.part(&format!("Content-Disposition: form-data; name=\"{}\"\r\n\r\n", quoted(name)), string(value).as_bytes());
        |            }
        |        }
        |        let end = format!("--{}--\r\n", form.boundary);
        |        form.content.extend_from_slice(end.as_bytes());
        |        Ok(form)
        |    }
        |
        |    fn file(&mut self, field: &str, file: &Value) -> Result<(), String> {
        |        let (Some(name), Some(content)) = (file["name"].as_str(), file["contentBase64"].as_str()) else {
        |            return Err(format!("{} needs a name and contentBase64", field));
        |        };
        |        let content = decode_base64(content).ok_or_else(|| format!("{}.contentBase64 is not valid base64", field))?;
        |        self.part(&format!("Content-Disposition: form-data; name=\"{}\"; filename=\"{}\"\r\nContent-Type: application/octet-stream\r\n\r\n", quoted(field), quoted(name)), &content);
        |        Ok(())
        |    }
        |
        |    fn part(&mut self, head: &str, content: &[u8]) {
        |        self.content.extend_from_slice(format!("--{}\r\n{}", self.boundary, head).as_bytes());
        |        self.content.extend_from_slice(content);
        |        self.content.extend_from_slice(b"\r\n");
        |    }
        |}
        |
        |/// The keys of a `RandomState` are random, so a file cannot hold the boundary on purpose.
        |fn boundary() -> String {
        |    use std::hash::{BuildHasher, RandomState};
        |    format!("wirespec-{:016x}{:016x}", RandomState::new().hash_one(0), RandomState::new().hash_one(1))
        |}
        |
        |/// As a browser writes a name between quotes.
        |fn quoted(value: &str) -> String {
        |    value.replace('"', "%22").replace('\r', "%0D").replace('\n', "%0A")
        |}
        |
        |fn result(tool: &McpDefinition::Tool, response: RawResponse) -> CallToolResult {
        |    let body = response.body.as_deref().unwrap_or_default();
        |    let status = format!("HTTP {}", response.status_code);
        |    if !(200..300).contains(&response.status_code) {
        |        return CallToolResult::error(vec![ContentBlock::text(format!("{} {}", status, String::from_utf8_lossy(body)).trim())]);
        |    }
        |    let first = if body.is_empty() {
        |        ContentBlock::text(format!("Done ({})", status))
        |    } else {
        |        content(tool, body, header(&response, "Content-Type").map_or("application/json", |values| values[0].as_str()))
        |    };
        |    let headers = tool.response_headers.iter().filter_map(|name| header(&response, name).map(|values| ContentBlock::text(format!("{}: {}", name, values.join(", ")))));
        |    CallToolResult::success(std::iter::once(first).chain(headers).collect())
        |}
        |
        |fn content(tool: &McpDefinition::Tool, body: &[u8], content_type: &str) -> ContentBlock {
        |    let mime_type = content_type.split(';').next().unwrap_or_default().trim().to_lowercase();
        |    match mime_type.as_str() {
        |        "application/json" | "application/xml" => ContentBlock::text(String::from_utf8_lossy(body)),
        |        text if text.starts_with("text/") || text.ends_with("+json") => ContentBlock::text(String::from_utf8_lossy(body)),
        |        "image/png" | "image/jpeg" | "image/gif" | "image/webp" => ContentBlock::image(encode_base64(body), mime_type),
        |        _ => ContentBlock::resource(ResourceContents::blob(encode_base64(body), format!("tool://{}", tool.name)).with_mime_type(mime_type)),
        |    }
        |}
        |
        |fn header<'a>(response: &'a RawResponse, name: &str) -> Option<&'a Vec<String>> {
        |    response.headers.iter().find(|(key, values)| key.eq_ignore_ascii_case(name) && !values.is_empty()).map(|(_, values)| values)
        |}
        |
        |const BASE64: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        |
        |fn encode_base64(content: &[u8]) -> String {
        |    content
        |        .chunks(3)
        |        .flat_map(|chunk| {
        |            let bits = (0..3).fold(0u32, |bits, index| bits << 8 | u32::from(chunk.get(index).copied().unwrap_or_default()));
        |            (0..4).map(move |index| if index > chunk.len() { '=' } else { char::from(BASE64[(bits >> (18 - 6 * index) & 63) as usize]) })
        |        })
        |        .collect()
        |}
        |
        |/// The content of base64, with or without the padding, or None when there are other characters in it.
        |fn decode_base64(value: &str) -> Option<Vec<u8>> {
        |    let digits: Vec<u8> = value.bytes().filter(|byte| !byte.is_ascii_whitespace()).collect();
        |    let end = digits.len() - digits.iter().rev().take(2).take_while(|byte| **byte == b'=').count();
        |    digits[..end].chunks(4).try_fold(Vec::new(), |mut content, chunk| {
        |        let bits = chunk.iter().try_fold(0u32, |bits, digit| BASE64.iter().position(|it| it == digit).map(|value| bits << 6 | value as u32))?;
        |        let count = chunk.len() * 6 / 8;
        |        let bytes = (bits << (6 * (4 - chunk.len()))).to_be_bytes();
        |        (count > 0).then(|| {
        |            content.extend_from_slice(&bytes[1..=count]);
        |            content
        |        })
        |    })
        |}
    """.trimMargin()
}
