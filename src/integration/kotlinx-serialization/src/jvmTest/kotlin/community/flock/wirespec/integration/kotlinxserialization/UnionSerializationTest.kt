package community.flock.wirespec.integration.kotlinxserialization

import community.flock.wirespec.integration.kotlinxserialization.kotlin.generated.model.Cat
import community.flock.wirespec.integration.kotlinxserialization.kotlin.generated.model.Dog
import community.flock.wirespec.integration.kotlinxserialization.kotlin.generated.model.Owner
import community.flock.wirespec.integration.kotlinxserialization.kotlin.generated.model.Pet
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class UnionSerializationTest {

    private val owner = Owner(name = "Alice", pets = listOf(Cat("Tom", 9), Dog("Rex", "Boxer"), Dog("Max", null)))

    private val json =
        """{"name":"Alice","pets":[{"name":"Tom","lives":9},{"name":"Rex","breed":"Boxer"},{"name":"Max","breed":null}]}"""

    @Test
    fun `Should write a union member without a class discriminator`() {
        assertEquals("""{"name":"Tom","lives":9}""", Json.encodeToString<Pet>(Cat("Tom", 9)))
        assertEquals(json, Json.encodeToString(owner))
    }

    @Test
    fun `Should read the first member of a union whose required fields the JSON has`() {
        assertEquals(Cat("Tom", 9), Json.decodeFromString<Pet>("""{"name":"Tom","lives":9}"""))
        assertEquals(owner, Json.decodeFromString<Owner>(json))
    }

    @Test
    fun `Should read a member that ignores the properties of another when unknown keys are ignored`() {
        val lenient = Json { ignoreUnknownKeys = true }

        assertEquals(Cat("Tom", 9), lenient.decodeFromString<Pet>("""{"name":"Tom","lives":9,"breed":"Siamese"}"""))
        assertEquals(Dog("Rex", "Boxer"), lenient.decodeFromString<Pet>("""{"name":"Rex","breed":"Boxer","age":3}"""))
    }

    @Test
    fun `Should fail on JSON that fits no member of a union`() {
        assertFailsWith<SerializationException> { Json.decodeFromString<Pet>("""{"lives":9}""") }
    }
}
