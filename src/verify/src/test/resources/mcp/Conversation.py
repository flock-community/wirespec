import asyncio
import json
import sys

import httpx2

from com.acme.petstore.McpTools import McpTools
from com.acme.petstore.wirespec import Wirespec


class Transportation(Wirespec.Transportation):
    async def transport(self, request):
        last = request.path[-1]
        if last == "broken":
            raise RuntimeError("db.internal is down")
        if last == "forbidden":
            return response(403, "text/plain", b"No access")
        if last == "empty":
            return Wirespec.RawResponse(statusCode=204, headers={}, body=None)
        if last == "photo.png":
            return response(200, "image/png", bytes([255, 0, 1]))
        if last == "photo.pdf":
            return response(200, "application/pdf", bytes([255, 0, 1, 2]))
        return response(200, "text/plain;charset=UTF-8", echo(request).encode("utf-8"))


def response(status, content_type, body):
    return Wirespec.RawResponse(statusCode=status, headers={"content-type": [content_type], "X-Total": ["7"]}, body=body)


def echo(request):
    return "\n".join(
        [request.method + " " + "|".join(request.path)]
        + ["?" + name + "=" + "|".join(values) for name, values in sorted(request.queries.items())]
        + [name + ": " + "|".join(values) for name, values in sorted(request.headers.items())]
        + ["no body" if request.body is None else request.body.decode("utf-8")]
    )


async def main(file):
    """Sends every request of a file to the generated server, and writes a line with the result of each."""
    server = McpTools(Transportation(), lambda context: {"Authorization": [context.request.headers["authorization"]]}).server()
    app = server.streamable_http_app(json_response=True, stateless_http=True)
    headers = {"Authorization": "Bearer token", "Accept": "application/json, text/event-stream"}
    async with app.router.lifespan_context(app), httpx2.AsyncClient(transport=httpx2.ASGITransport(app), base_url="http://localhost:8000", headers=headers) as client:
        with open(file, encoding="utf-8") as lines:
            for line in lines:
                answer = await client.post("/mcp", json=json.loads(line))
                print("result: " + json.dumps(answer.json().get("result", answer.text)))


asyncio.run(main(sys.argv[1]))
