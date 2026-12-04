type MessageId = String(/^[0-9a-f-]{36}$/g)
enum Role { USER, ASSISTANT }
type Note { id: String, text: String }
type Problem { code: String, description: String? }
type Token { iss: String }

endpoint GetNote GET /notes/{id: String} -> {
  200 -> Note
  404 -> Problem
}

endpoint PostNote POST Note /notes ?{role: Role, roles: Role[], limit: Integer?} #{`Note-Id`: MessageId, token: Token?} -> {
  200 -> Note #{`Note-Id`: MessageId}
}

endpoint GetCalendar GET /calendar ?{from: String?, to: String?} -> {
  200 -> Note
}
