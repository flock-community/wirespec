package community.flock.wirespec.integration.jackson.extension

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import community.flock.wirespec.integration.jackson.kotlin.generated.model.Cat
import community.flock.wirespec.integration.jackson.kotlin.generated.model.Dog
import community.flock.wirespec.integration.jackson.kotlin.generated.model.Owner
import community.flock.wirespec.integration.jackson.kotlin.generated.model.Pet
import io.kotest.assertions.json.shouldEqualJson
import io.kotest.matchers.shouldBe
import tools.jackson.module.kotlin.jsonMapper
import tools.jackson.module.kotlin.kotlinModule
import kotlin.test.Test

class JacksonExtensionUnionTest {

    private val json =
        //language=json
        """
        |{
        |  "name": "Alice",
        |  "pets": [
        |    { "name": "Tom", "lives": 9 },
        |    { "name": "Rex", "breed": "Boxer" }
        |  ]
        |}
        """.trimMargin()

    private val catJson = """{"name":"Tom","lives":9}"""

    private val owner = Owner(name = "Alice", pets = listOf(Cat("Tom", 9), Dog("Rex", "Boxer")))

    private val jackson2 = ObjectMapper().registerKotlinModule()
    private val jackson3 = jsonMapper { addModule(kotlinModule()) }

    @Test
    fun `Jackson 2 writes a union without a type property`() {
        jackson2.writeValueAsString(owner) shouldEqualJson json
    }

    @Test
    fun `Jackson 2 reads a union by its fields`() {
        jackson2.readValue(json, Owner::class.java) shouldBe owner
        jackson2.readValue(catJson, Pet::class.java) shouldBe Cat("Tom", 9)
    }

    @Test
    fun `Jackson 3 writes a union without a type property`() {
        jackson3.writeValueAsString(owner) shouldEqualJson json
    }

    @Test
    fun `Jackson 3 reads a union by its fields`() {
        jackson3.readValue(json, Owner::class.java) shouldBe owner
        jackson3.readValue(catJson, Pet::class.java) shouldBe Cat("Tom", 9)
    }
}
