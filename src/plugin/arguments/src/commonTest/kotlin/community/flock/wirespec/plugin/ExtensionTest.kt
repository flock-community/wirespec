package community.flock.wirespec.plugin

import community.flock.wirespec.compiler.core.emit.FileExtension
import community.flock.wirespec.compiler.core.emit.PackageName
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlin.test.Test

class ExtensionTest {

    private val packageName = PackageName("community.flock.wirespec.generated")

    @Test
    fun testExtensions() {
        Extension.toString() shouldBe "Avro, GraphQLClient, Jackson, JvmBuilder, KotestDsl, KotlinxSerialization, RustSerde, RustSerdeSkipNone, SpringMappingAnnotations, SpringNativeHints"
    }

    @Test
    fun testNamesAreTheClassNames() {
        Extension.entries.forEach { extension ->
            val language = FileExtension.entries.first { extension.supports(it) }
            val type = extension.toIrExtension(packageName, language).shouldNotBeNull()::class
            type.simpleName shouldBe "${extension.name}Extension"
            Extension.of(type) shouldBe extension
        }
    }

    @Test
    fun testSupportedLanguages() {
        FileExtension.entries.associateWith { language -> Extension.entries.filter { it.supports(language) } }
            .filterValues { it.isNotEmpty() } shouldBe mapOf(
            FileExtension.Java to listOf(Extension.Avro, Extension.GraphQLClient, Extension.Jackson, Extension.JvmBuilder, Extension.SpringMappingAnnotations, Extension.SpringNativeHints),
            FileExtension.Kotlin to Extension.entries - Extension.RustSerde - Extension.RustSerdeSkipNone,
            FileExtension.Scala to listOf(Extension.GraphQLClient, Extension.JvmBuilder),
            FileExtension.Rust to listOf(Extension.RustSerde, Extension.RustSerdeSkipNone),
        )
    }

    @Test
    fun testUnsupportedLanguagesAreLeftOut() {
        Extension.entries.toIrExtensions(packageName, FileExtension.Kotlin) shouldHaveSize Extension.entries.size - 2
        Extension.entries.toIrExtensions(packageName, FileExtension.TypeScript).shouldBeEmpty()
        Extension.Avro.toIrExtension(packageName, FileExtension.TypeScript).shouldBeNull()
    }
}
