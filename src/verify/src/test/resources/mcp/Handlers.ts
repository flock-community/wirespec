import {readFileSync} from 'node:fs'
import {createMcpHandler} from '@modelcontextprotocol/server'
import {GetArchive} from './endpoint/GetArchive'
import {GetLatestNote} from './endpoint/GetLatestNote'
import {GetNote} from './endpoint/GetNote'
import {GetPicture} from './endpoint/GetPicture'
import {PutNote} from './endpoint/PutNote'
import {mcpHandlers, type McpHandlers} from './McpHandlers'
import {mcpServer} from './McpTools'
import type {Wirespec} from './Wirespec'

const handlers: McpHandlers = {
  getNote: async (request) => {
    switch (request.path.id) {
      case "broken": throw new Error("db.internal is down")
      case "none": return GetNote.response404({body: "No such note"})
      default: return GetNote.response200({xTotal: 3, body: "Note " + request.path.id + ", lines " + (request.queries.lines ?? null)})
    }
  },
  getLatestNote: async () => GetLatestNote.response200({body: "The latest note"}),
  putNote: async (request) => {
    if (request.body !== "Milk & \"eggs\"" || request.headers.Editor !== "Ann") throw new Error(JSON.stringify(request))
    return PutNote.response204()
  },
  getPicture: async () => GetPicture.response200({contentType: "image/png", body: new Uint8Array([255, 0, 1])}),
  getArchive: async () => GetArchive.response200({body: new Uint8Array([255, 0, 1, 2])}),
}

const serialization: Wirespec.Serialization = {
  serializeBody: (body) => new TextEncoder().encode(String(body)),
  deserializeBody: <T>(raw: Uint8Array) => new TextDecoder().decode(raw) as T,
  serializePath: (value) => String(value),
  deserializePath: <T>(raw: string) => raw as T,
  serializeParam: (value) => [String(value)],
  deserializeParam: <T>(values: string[]) => values[0] as T,
}

const handler = createMcpHandler(() => mcpServer(mcpHandlers(handlers, serialization), () => ({})))

/** Sends every request of a file to the generated server, whose tools call the handlers above. */
async function main(file: string) {
  for (const line of readFileSync(file, "utf8").trim().split("\n")) {
    const answer = await handler.fetch(new Request("http://localhost/mcp", {
      method: "POST",
      headers: {"Content-Type": "application/json", "Accept": "application/json, text/event-stream"},
      body: line,
    }))
    const text = await answer.text()
    const message = text.startsWith("{") ? text : text.split("\n").find((it) => it.startsWith("data: {"))?.slice("data: ".length) ?? text
    console.log("result: " + JSON.stringify(JSON.parse(message).result ?? message))
  }
}

main(process.argv[2]!)
