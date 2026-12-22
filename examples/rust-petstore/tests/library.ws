type Problem { message: String }
type Item { itemName: String, size: Integer32 }

endpoint UploadFile PUT Bytes /files/{name: String} -> {
  200 -> Bytes
}

endpoint DownloadFile GET /files/{name: String} -> {
  200 -> Bytes #{`Content-Type`: String}
  404 -> Problem
}

endpoint PostItem POST Item /items -> {
  200 -> Item
}
