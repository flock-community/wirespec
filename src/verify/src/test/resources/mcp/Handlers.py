import asyncio
import json
import sys

from com.acme.notes.McpHandlers import McpHandlers
from com.acme.notes.McpTools import McpTools
from com.acme.notes.endpoint.GetArchive import GetArchive, Response200 as Archive
from com.acme.notes.endpoint.GetLatestNote import GetLatestNote, Response200 as LatestNote
from com.acme.notes.endpoint.GetNote import GetNote, Response200 as Note, Response404 as NoNote
from com.acme.notes.endpoint.GetPicture import GetPicture, Response200 as Picture
from com.acme.notes.endpoint.PutNote import PutNote, Response204 as Saved
from com.acme.notes.wirespec import Wirespec


class NoteController(GetNote.Handler, GetLatestNote.Handler, PutNote.Handler):
    async def get_note(self, request):
        if request.path.id == "broken":
            raise RuntimeError("db.internal is down")
        if request.path.id == "none":
            return NoNote("No such note")
        return Note(3, "Note " + request.path.id + ", lines " + ("null" if request.queries.lines is None else str(request.queries.lines)))

    async def get_latest_note(self, request):
        return LatestNote("The latest note")

    async def put_note(self, request):
        if request.body != 'Milk & "eggs"' or request.headers.Editor != "Ann":
            raise RuntimeError(str(request))
        return Saved()


class FileController(GetPicture.Handler, GetArchive.Handler):
    async def get_picture(self, request):
        return Picture("image/png", bytes([255, 0, 1]))

    async def get_archive(self, request):
        return Archive(bytes([255, 0, 1, 2]))


class TextSerialization(Wirespec.Serialization):
    def serializeBody(self, t, type):
        return str(t).encode("utf-8")

    def deserializeBody(self, raw, type):
        return raw.decode("utf-8")

    def serializePath(self, t, type):
        return str(t)

    def deserializePath(self, raw, type):
        return raw

    def serializeParam(self, value, type):
        return [str(value)]

    def deserializeParam(self, values, type):
        return type(values[0])


async def main(file):
    """Calls the tool of every request of a file, which calls the handlers above."""
    tools = McpTools(McpHandlers([NoteController(), FileController()], TextSerialization()), lambda context: {})
    with open(file, encoding="utf-8") as lines:
        for line in lines:
            params = json.loads(line)["params"]
            result = await tools.call(params["name"], params["arguments"], {})
            print("result: " + result.model_dump_json(by_alias=True, exclude_none=True))


asyncio.run(main(sys.argv[1]))
