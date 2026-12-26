endpoint GetNote GET /notes/{id: String} ? {lines: Integer32?} -> {
  200 -> String # {`x-total`: Integer32}
  404 -> String
}

endpoint GetLatestNote GET /notes/latest -> {
  200 -> String
}

endpoint PutNote PUT String /notes/{id: String} # {`Editor`: String?} -> {
  204 -> Unit
}

endpoint GetPicture GET /notes/{id: String}/picture -> {
  200 -> Bytes # {`Content-Type`: String}
}

endpoint GetArchive GET /notes/{id: String}/archive -> {
  200 -> Bytes
}

@McpIgnore
endpoint GetSecret GET /notes/{id: String}/secret -> {
  200 -> String
}
