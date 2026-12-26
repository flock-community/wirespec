# MCP integration

An [IR extension](https://wirespec.io/docs/plugins#ir-extensions) that generates the endpoints of a contract as the tools of
an [MCP](https://modelcontextprotocol.io) server, in Java, Kotlin, Scala, TypeScript, Python and Rust. The official MCP SDK of
the language runs the server.

## Usage

The extension is bundled with every Wirespec plugin as `Mcp`:

```shell
wirespec compile -i ./wirespec -o ./src/generated -l Kotlin --shared -e Mcp
```

The [documentation](https://wirespec.io/docs/integration/mcp) has the dependency of each language, the annotations and an
example of a server.

## How it works

| File                             | What it holds                                                                             |
|----------------------------------|-------------------------------------------------------------------------------------------|
| `McpTool.kt`, `JsonSchema.kt`    | The tools and the JSON Schemas of their arguments, from the AST                           |
| `McpDefinition.kt`               | The generated `McpDefinition`, written with the IR DSL, so it is the same in all languages |
| `JavaMcp.kt`, `KotlinMcp.kt`, ... | The generated `McpTools`, the link between the tools and the SDK of one language           |
| `McpHandlers.kt`                 | The generated `McpHandlers`, which lets a tool call the handlers in the application itself |

## Tests

- `jvmTest` runs the generated Kotlin in the MCP Java SDK.
- `VerifyMcpTest` in [`src/verify`](../../verify) has the same conversations with the generated code of every language, in
  the SDK of that language: `./gradlew :src:verify:allTests -Pverify`.
