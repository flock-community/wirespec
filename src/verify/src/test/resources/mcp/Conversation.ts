import {readFileSync} from 'node:fs'
import {createMcpHandler} from '@modelcontextprotocol/server'
import {mcpServer} from './McpTools'
import type {Wirespec} from './Wirespec'

/** Sends every request of a file to the generated server, and writes a line with the result of each. */
const transportation: Wirespec.Transportation = {
  transport: async (request) => {
    switch (request.path[request.path.length - 1]) {
      case "broken": throw new Error("db.internal is down")
      case "forbidden": return response(403, "text/plain", new TextEncoder().encode("No access"))
      case "empty": return {statusCode: 204, headers: {}, body: undefined}
      case "photo.png": return response(200, "image/png", new Uint8Array([255, 0, 1]))
      case "photo.pdf": return response(200, "application/pdf", new Uint8Array([255, 0, 1, 2]))
      default: return response(200, "text/plain;charset=UTF-8", new TextEncoder().encode(echo(request)))
    }
  },
}

function response(statusCode: number, contentType: string, body: Uint8Array): Wirespec.RawResponse {
  return {statusCode, headers: {"content-type": [contentType], "X-Total": ["7"]}, body}
}

function echo(request: Wirespec.RawRequest): string {
  const sorted = (values: Record<string, string[]>) => Object.entries(values).sort(([a], [b]) => a < b ? -1 : 1)
  return [
    request.method + " " + request.path.join("|"),
    ...sorted(request.queries).map(([name, values]) => "?" + name + "=" + values.join("|")),
    ...sorted(request.headers).map(([name, values]) => name + ": " + values.join("|")),
    request.body === undefined ? "no body" : new TextDecoder().decode(request.body),
  ].join("\n")
}

const handler = createMcpHandler(() => mcpServer(transportation, (context) => ({"Authorization": [context.http?.req?.headers.get("authorization") ?? ""]})))

async function main(file: string) {
  for (const line of readFileSync(file, "utf8").trim().split("\n")) {
    const answer = await handler.fetch(new Request("http://localhost/mcp", {
      method: "POST",
      headers: {"Authorization": "Bearer token", "Content-Type": "application/json", "Accept": "application/json, text/event-stream"},
      body: line,
    }))
    const text = await answer.text()
    const message = text.startsWith("{") ? text : text.split("\n").find((it) => it.startsWith("data: {"))?.slice("data: ".length) ?? text
    console.log("result: " + JSON.stringify(JSON.parse(message).result ?? message))
  }
}

main(process.argv[2]!)
