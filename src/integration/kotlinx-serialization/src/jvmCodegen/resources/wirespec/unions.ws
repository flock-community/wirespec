type Pet = Cat | Dog

type Cat {
    name: String,
    lives: Integer
}

type Dog {
    name: String,
    breed: String?
}

type Owner {
    name: String,
    pets: Pet[]
}
