@spec:McpServer("petstore", version: "2.1.0", instructions: "
  Pets and their photos.

  - A pet is identified by its id.
")

@Description("The pets in the store, by name.")
@McpTool("list_pets", title: "List pets")
endpoint GetPets GET /api/pets ? {
  @Description("Only the pets with one of these tags") tags: String[]?,
  page: Integer32(0,_)?
} # { `X-Request-Id`: String?, `Authorization`: String? } -> {
  200 -> Pet[] # { `x-total`: Integer32 }
}

endpoint GetPetById GET /api/pets/{id: PetId} -> {
  200 -> Pet
  404 -> Error
}

endpoint CreatePet POST Pet /api/pets -> {
  201 -> Pet
}

@McpTool(destructive: false)
// Changes the notes of a pet
endpoint PutNotes PUT String /api/pets/{id: PetId}/notes -> {
  204 -> Unit
}

@OpenAPIContentType("multipart/form-data")
endpoint AddPhotos POST PhotoForm /api/pets/{id: PetId}/photos -> {
  204 -> Unit
}

endpoint GetPhoto GET /api/pets/{id: PetId}/photos/{name: String} -> {
  200 -> Bytes
}

@McpIgnore
endpoint GetSecret GET /api/pets/{id: PetId}/secret -> {
  200 -> String
}

type PetId = String(/^[a-z0-9\/.-]{1,36}$/g)

// A pet, and its young
type Pet {
  id: PetId?,
  @Description("What the pet answers to") name: String,
  kind: Kind?,
  weight: Number?,
  owner: Owner?,
  young: Pet[]?,
  labels: {String?}?
}

enum Kind {
  CAT, DOG
}

type Owner = Person | Shelter

type Person {
  born: Date
}

type Shelter {
  city: String
}

type Date = String(date)

type PhotoForm {
  caption: String?,
  photos: Bytes[]
}

type Error {
  message: String
}
