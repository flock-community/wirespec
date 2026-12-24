package community.flock.wirespec.emitters.kotlin

import community.flock.wirespec.compiler.core.addBackticks
import community.flock.wirespec.compiler.core.emit.DEFAULT_GENERATED_PACKAGE_STRING
import community.flock.wirespec.compiler.core.emit.EmitShared
import community.flock.wirespec.compiler.core.emit.FileExtension
import community.flock.wirespec.compiler.core.emit.HasPackageName
import community.flock.wirespec.compiler.core.emit.Keywords
import community.flock.wirespec.compiler.core.emit.LanguageEmitter.Companion.firstToUpper
import community.flock.wirespec.compiler.core.emit.LanguageEmitter.Companion.irNeedsWirespecImport
import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.emit.importReferences
import community.flock.wirespec.compiler.core.emit.plus
import community.flock.wirespec.compiler.core.parse.ast.Channel
import community.flock.wirespec.compiler.core.parse.ast.Definition
import community.flock.wirespec.compiler.core.parse.ast.Endpoint
import community.flock.wirespec.compiler.core.parse.ast.Enum
import community.flock.wirespec.compiler.core.parse.ast.FieldIdentifier
import community.flock.wirespec.compiler.core.parse.ast.Identifier
import community.flock.wirespec.compiler.core.parse.ast.Module
import community.flock.wirespec.compiler.core.parse.ast.Refined
import community.flock.wirespec.compiler.core.parse.ast.Rpc
import community.flock.wirespec.compiler.core.parse.ast.Type
import community.flock.wirespec.compiler.core.parse.ast.Union
import community.flock.wirespec.compiler.utils.Logger
import community.flock.wirespec.compiler.core.ir.converter.convert
import community.flock.wirespec.compiler.core.ir.converter.convertClientServer
import community.flock.wirespec.compiler.core.ir.converter.convertToGenerator
import community.flock.wirespec.compiler.core.ir.ConstructorStatement
import community.flock.wirespec.compiler.core.ir.Element
import community.flock.wirespec.compiler.core.ir.File
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.Namespace
import community.flock.wirespec.compiler.core.ir.Package
import community.flock.wirespec.compiler.core.ir.Struct
import community.flock.wirespec.compiler.core.ir.VariableReference
import community.flock.wirespec.compiler.core.ir.Visibility
import community.flock.wirespec.compiler.core.ir.collectCustomTypeNames
import community.flock.wirespec.compiler.core.ir.findElement
import community.flock.wirespec.compiler.core.ir.import
import community.flock.wirespec.compiler.core.ir.transform
import community.flock.wirespec.compiler.core.ir.transformChildren
import community.flock.wirespec.compiler.core.ir.emit.IrEmitter
import community.flock.wirespec.compiler.core.ir.emit.placeInPackage
import community.flock.wirespec.compiler.core.ir.emit.prependImports
import community.flock.wirespec.compiler.core.ir.generator.Generator
import community.flock.wirespec.compiler.core.ir.generator.KotlinGenerator
import community.flock.wirespec.compiler.core.ir.Statement
import community.flock.wirespec.compiler.core.ir.Transformer
import community.flock.wirespec.compiler.core.ir.transformer.SanitizationConfig
import community.flock.wirespec.compiler.core.ir.transformer.ensureEmptyStructHasConstructor
import community.flock.wirespec.compiler.core.ir.transformer.injectEnumLabelField
import community.flock.wirespec.compiler.core.ir.transformer.markMembersAsOverride
import community.flock.wirespec.compiler.core.ir.transformer.sanitizeFieldName
import community.flock.wirespec.compiler.core.ir.transformer.sanitizeEnumDefaults
import community.flock.wirespec.compiler.core.ir.transformer.sanitizeNames
import community.flock.wirespec.compiler.core.ir.Enum as LanguageEnum
import community.flock.wirespec.compiler.core.ir.File as LanguageFile
import community.flock.wirespec.compiler.core.ir.Function as LanguageFunction
import community.flock.wirespec.compiler.core.ir.Interface as LanguageInterface
import community.flock.wirespec.compiler.core.ir.Package as LanguagePackage
import community.flock.wirespec.compiler.core.ir.Type as LanguageType
import community.flock.wirespec.compiler.core.ir.Union as LanguageUnion

public open class KotlinEmitter(
    override val packageName: PackageName = PackageName(DEFAULT_GENERATED_PACKAGE_STRING),
    private val emitShared: EmitShared = EmitShared(),
) : IrEmitter, HasPackageName {

    override val generator: Generator = KotlinGenerator

    override val extension: FileExtension = FileExtension.Kotlin

    private val sharedPackageName: PackageName = emitShared.packageNameOr("kotlin")

    override val supportsDefaults: Boolean = true

    private val wirespecImports = listOf(
        import(sharedPackageName.value, "Wirespec"),
        import("kotlin.reflect", "typeOf"),
    )

    private val sanitizationConfig: SanitizationConfig by lazy {
        SanitizationConfig(
            reservedKeywords = reservedKeywords,
            escapeKeyword = { it.addBackticks() },
            fieldNameCase = { name ->
                val sanitized = if (name.parts.size > 1) name.camelCase() else name.value().sanitizeSymbol()
                Name(listOf(sanitized))
            },
            // Parameters must be cased exactly like fields: constructor named arguments are
            // field-cased, so a diverging parameter name (ranDoMQueRY vs RanDoMQueRY) breaks the call.
            parameterNameCase = { name ->
                val sanitized = if (name.parts.size > 1) name.camelCase() else name.value().sanitizeSymbol()
                Name(listOf(sanitized))
            },
            sanitizeSymbol = { it.sanitizeSymbol() },
            extraStatementTransforms = statementTransforms { sanitizationConfig },
        )
    }

    // Model bodies serialize by reflection on the property name, so keep the wire name verbatim
    // and backtick-escape non-identifier names (`house-number`); endpoints keep camelCase.
    private val modelSanitizationConfig: SanitizationConfig by lazy {
        sanitizationConfig.copy(
            fieldNameCase = { name -> Name(listOf(name.value())) },
            sanitizeSymbol = { it.sanitizeFieldSymbol() },
            extraStatementTransforms = statementTransforms { modelSanitizationConfig },
        )
    }

    // Named arguments are cased by [namedArguments], the config of the file being sanitized, so a
    // model constructed from another file (a generator) names its fields the way the model does.
    private fun statementTransforms(namedArguments: () -> SanitizationConfig): (Statement, Transformer) -> Statement = { stmt, tr ->
        when {
            stmt is ConstructorStatement -> ConstructorStatement(
                type = tr.transformType(stmt.type),
                namedArguments = stmt.namedArguments.map { (name, expr) ->
                    namedArguments().sanitizeFieldName(name) to tr.transformExpression(expr)
                }.toMap(),
            )
            // References to parameters carry the raw wire name (Refresh-Token); case them
            // like the parameters they refer to, since the generator emits names verbatim.
            stmt is VariableReference -> {
                val cased = sanitizationConfig.parameterNameCase(stmt.name)
                val sanitized = sanitizationConfig.sanitizeSymbol(cased.value())
                val escaped = if (sanitized in reservedKeywords) sanitized.addBackticks() else sanitized
                VariableReference(Name(listOf(escaped)))
            }
            else -> stmt.transformChildren(tr)
        }
    }

    override fun emitShared(): File? {

        val clientServer = convertClientServer()

        val wirespecShared = sharedPackageName.convert()
            .transform {
                matchingElements { file: File ->
                    val (packageElements, rest) = file.elements.partition { it is Package }
                    file.copy(elements = packageElements + import("kotlin.reflect", "KType") + rest)
                }
                injectAfter { namespace: Namespace ->
                    if (namespace.name == Name.of("Wirespec")) clientServer else emptyList()
                }
            }

        return if (emitShared.value) {
            wirespecShared.withExplicitVisibility()
        } else {
            null
        }
    }

    // Generated code is often compiled in a library under explicit API mode, so every declaration
    // spells its visibility out. Overrides are left alone: they take the visibility they override.
    private fun File.withExplicitVisibility(): File = transform {
        matchingElements { element: Element ->
            when (element) {
                is Namespace -> element.copy(visibility = element.visibility.orPublic())
                is LanguageInterface -> element.copy(
                    visibility = element.visibility.orPublic(),
                    fields = element.fields.map { if (it.isOverride) it else it.copy(visibility = it.visibility.orPublic()) },
                )
                is LanguageUnion -> element.copy(visibility = element.visibility.orPublic())
                is LanguageEnum -> element.copy(visibility = element.visibility.orPublic())
                is Struct -> element.copy(
                    visibility = element.visibility.orPublic(),
                    constructors = element.constructors.map { it.copy(visibility = it.visibility.orPublic()) },
                )
                is LanguageFunction -> if (element.isOverride) element else element.withExplicitVisibility()
                else -> element
            }
        }
    }

    /**
     * The generator camelCases the name of a function without a visibility, but writes the name of one with a
     * visibility verbatim, so a function that only gets its visibility here keeps the name it would have had.
     */
    private fun LanguageFunction.withExplicitVisibility(): LanguageFunction =
        if (visibility != null) this else copy(name = Name(listOf(name.camelCase())), visibility = Visibility.PUBLIC)

    private fun Visibility?.orPublic(): Visibility = this ?: Visibility.PUBLIC

    override fun emit(definition: Definition, module: Module, logger: Logger): File {
        val file = super.emit(definition, module, logger)
        return file
            .prependImports(wirespecImports.takeIf { module.irNeedsWirespecImport() })
            .placeInPackage(packageName = packageName, definition = definition)
            .withExplicitVisibility()
    }

    override fun emitGenerator(definition: Definition, module: Module): LanguageFile? {
        val generatorFile = when (definition) {
            is Type -> definition.convertToGenerator(module)
            is Enum -> definition.convertToGenerator()
            is Refined -> definition.convertToGenerator()
            is Union -> definition.convertToGenerator()
            else -> return null
        }
        // A Type generator calls the model constructor, whose parameters keep the wire name.
        val sanitized = generatorFile.transform {
            matching<LanguageType.Custom> { it.withModelName(module) }
        }.sanitizeNames(if (definition is Type) modelSanitizationConfig else sanitizationConfig)
        val generatorOwnName = "${Name.of(definition.identifier.value).pascalCase().sanitizeSymbol()}Generator"
        val modelImports = sanitized.collectCustomTypeNames()
            .asSequence()
            .filterNot { it.startsWith("Wirespec.") || it == "Wirespec" }
            .filterNot { it == generatorOwnName }
            .map { it.substringBefore('<') }
            .distinct()
            .map { import("${packageName.value}.model", it) }
            .toList()
        return sanitized
            .prependImports(wirespecImports + modelImports)
            .placeInPackage(packageName = packageName, subPackage = "generator")
            .withExplicitVisibility()
    }

    /**
     * A model file is named after its sanitized identifier (`Product.Series` becomes `ProductSeries`), so a generator
     * refers to it by that name. Runtime types such as `Wirespec.Generator` keep theirs, even when a schema has the same name.
     */
    private fun LanguageType.Custom.withModelName(module: Module): LanguageType.Custom = name.value()
        .takeIf { name -> !name.startsWith("Wirespec.") && module.statements.any { it.identifier.value == name } }
        ?.let { copy(name = Name.of(Name.of(it).pascalCase().sanitizeSymbol())) }
        ?: this

    override fun emit(type: Type, module: Module): File =
        type.convert()
            .sanitizeNames(modelSanitizationConfig)
            .sanitizeEnumDefaults { it.sanitizeEnum() }
            .ensureEmptyStructHasConstructor()

    override fun emit(enum: Enum, module: Module): File = enum
        .convert()
        .sanitizeNames(sanitizationConfig)
        .injectEnumLabelField(sanitizeEntry = { it.sanitizeEnum() })

    override fun emit(union: Union): File = union
        .convert()
        .sanitizeNames(sanitizationConfig)

    override fun emit(refined: Refined): File {
        val file = refined.convert().sanitizeNames(sanitizationConfig)
        val updatedStruct = file.findElement<Struct>()?.markMembersAsOverride()
        return LanguageFile(Name.of(refined.identifier.sanitize()), listOfNotNull(updatedStruct))
    }

    override fun emit(endpoint: Endpoint): File {
        val imports = endpoint.buildModelImports(packageName)
        val endpointNamespace = endpoint.convert().findElement<Namespace>()!!
        val body = endpointNamespace.injectApiObject(endpoint)
        return LanguageFile(Name.of(endpoint.identifier.sanitize()), listOf(body))
            .sanitizeNames(sanitizationConfig)
            .prependImports(imports.takeIf { it.isNotEmpty() })
    }

    override fun emit(channel: Channel): File = channel
        .convert()
        .sanitizeNames(sanitizationConfig)
        .prependImports(channel.buildModelImports(packageName).takeIf { it.isNotEmpty() })

    override fun emit(rpc: Rpc): File = rpc
        .convert()
        .sanitizeNames(sanitizationConfig)
        .prependImports(rpc.buildModelImports(packageName).takeIf { it.isNotEmpty() })

    override fun emitEndpointClient(endpoint: Endpoint): File {
        val imports = endpoint.buildModelImports(packageName)
        val endpointImport = import("${packageName.value}.endpoint", endpoint.identifier.value)
        val file = super.emitEndpointClient(endpoint).sanitizeNames(sanitizationConfig)
        val subPackageName = packageName + "client"
        return File(
            name = Name.of(subPackageName.toDir() + file.name.pascalCase()),
            elements = buildList {
                add(LanguagePackage(subPackageName.value))
                addAll(wirespecImports)
                addAll(imports)
                add(endpointImport)
                addAll(file.elements)
            }
        ).withExplicitVisibility()
    }

    override fun emitClient(endpoints: List<Endpoint>, logger: Logger): File {
        val imports = endpoints.flatMap { it.importReferences() }.distinctBy { it.value }
            .map { import("${packageName.value}.model", it.value) }
        val endpointImports = endpoints
            .map { import("${packageName.value}.endpoint", it.identifier.value) }
        val clientImports = endpoints
            .map { import("${packageName.value}.client", "${it.identifier.value}Client") }
        val allImports = imports + endpointImports + clientImports
        val file = super.emitClient(endpoints, logger).sanitizeNames(sanitizationConfig)
        return File(
            name = Name.of(packageName.toDir() + file.name.pascalCase()),
            elements = buildList {
                add(LanguagePackage(packageName.value))
                addAll(wirespecImports)
                addAll(allImports)
                addAll(file.elements)
            }
        ).withExplicitVisibility()
    }

    private fun Identifier.sanitize(): String = value
        .split(".", " ")
        .mapIndexed { index, s -> if (index > 0) s.firstToUpper() else s }
        .joinToString("")
        .filter { it.isLetterOrDigit() || it == '_' }
        .sanitizeFirstIsDigit()
        .let { if (this is FieldIdentifier) it.sanitizeKeywords() else it }

    private fun String.sanitizeFirstIsDigit() = if (firstOrNull()?.isDigit() == true) "_${this}" else this

    private fun String.sanitizeKeywords() = if (this in reservedKeywords) addBackticks() else this

    private fun String.sanitizeSymbol(): String = this
        .split(".", " ", "-")
        .mapIndexed { index, s -> if (index > 0) s.firstToUpper() else s }
        .joinToString("")
        .filter { it.isLetterOrDigit() || it == '_' }
        .sanitizeFirstIsDigit()

    /**
     * Field-name sanitizer for model bodies: preserve the name verbatim (it is the JSON wire key)
     * and only backtick-escape it when it is not a bare Kotlin identifier. Kotlin/JVM allow
     * backtick identifiers containing `-` or starting with a digit, which reflect to the exact name.
     */
    private fun String.sanitizeFieldSymbol(): String = if (isBareIdentifier()) this else addBackticks()

    private fun String.isBareIdentifier(): Boolean =
        isNotEmpty() && (first().isLetter() || first() == '_') && all { it.isLetterOrDigit() || it == '_' }

    private fun String.sanitizeEnum() = split("-", ", ", ".", " ", "//")
        .joinToString("_")
        .sanitizeFirstIsDigit()
        .sanitizeKeywords()

    public companion object : Keywords by KotlinGenerator

}
