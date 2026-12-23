type Problem { message: String }
type Item { itemName: String, size: Integer32 }
type Attachment { file: Bytes, preview: Bytes?, pages: Bytes[], item: Item }

endpoint UploadFile PUT Bytes /files/{name: String} -> {
  200 -> Bytes
}

endpoint DownloadFile GET /files/{name: String} -> {
  200 -> Bytes
  404 -> Problem
}

endpoint PostItem POST Item /items -> {
  200 -> Item
}

endpoint PostAttachment POST Attachment /attachments -> {
  200 -> Attachment
}
