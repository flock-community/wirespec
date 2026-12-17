type MessageId = String(/^[0-9a-f-]{36}$/g)
enum Role { USER, ASSISTANT }
type Note { id: String, text: String }
type Token { iss: String }

endpoint PostNote POST Note /notes ?{role: Role, roles: Role[], limit: Integer?} #{`Note-Id`: MessageId, token: Token?} -> {
  200 -> Note #{`Note-Id`: MessageId}
}

endpoint GetCalendar GET /calendar ?{from: String?, to: String?} -> {
  200 -> Note
}

endpoint UploadFile PUT Bytes /files/{id: String} #{`File-Name`: String} -> {
  200 -> Note
}

endpoint UploadImage PUT Bytes /images #{`Content-Type`: String} -> {
  204 -> Unit
}

endpoint DownloadFile GET /files/{id: String} -> {
  200 -> Bytes
}
