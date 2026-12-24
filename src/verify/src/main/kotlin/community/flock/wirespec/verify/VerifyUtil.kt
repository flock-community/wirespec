package community.flock.wirespec.verify

import arrow.core.nonEmptyListOf
import arrow.core.nonEmptySetOf
import community.flock.wirespec.compiler.core.CompilationContext
import community.flock.wirespec.compiler.core.FileUri
import community.flock.wirespec.compiler.core.ModuleContent
import community.flock.wirespec.compiler.core.ParseContext
import community.flock.wirespec.compiler.core.WirespecSpec
import community.flock.wirespec.compiler.core.compile
import community.flock.wirespec.compiler.core.emit.EmitShared
import community.flock.wirespec.compiler.core.parse
import community.flock.wirespec.compiler.core.emit.importReferences
import community.flock.wirespec.compiler.core.parse.ast.Definition
import community.flock.wirespec.compiler.core.parse.ast.Endpoint
import community.flock.wirespec.compiler.core.parse.ast.Refined
import community.flock.wirespec.compiler.core.ir.ContainerBuilder
import community.flock.wirespec.compiler.test.Fixture
import community.flock.wirespec.compiler.utils.NoLogger
import community.flock.wirespec.emitters.java.JavaEmitter
import community.flock.wirespec.emitters.kotlin.KotlinEmitter
import community.flock.wirespec.emitters.python.PythonEmitter
import community.flock.wirespec.emitters.rust.RustEmitter
import community.flock.wirespec.emitters.scala.ScalaEmitter
import community.flock.wirespec.emitters.typescript.TypeScriptEmitter
import community.flock.wirespec.compiler.core.ir.AssertStatement
import community.flock.wirespec.compiler.core.ir.Assignment
import community.flock.wirespec.compiler.core.ir.BinaryOp
import community.flock.wirespec.compiler.core.ir.ConstructorStatement
import community.flock.wirespec.compiler.core.ir.Expression
import community.flock.wirespec.compiler.core.ir.FieldCall
import community.flock.wirespec.compiler.core.ir.FunctionCall
import community.flock.wirespec.compiler.core.ir.RawExpression
import community.flock.wirespec.compiler.core.ir.Import
import community.flock.wirespec.compiler.core.ir.Main
import community.flock.wirespec.compiler.core.ir.Name
import community.flock.wirespec.compiler.core.ir.Type
import community.flock.wirespec.compiler.core.ir.VariableReference
import community.flock.wirespec.compiler.core.ir.transformChildren
import community.flock.wirespec.compiler.core.ir.transformer
import community.flock.wirespec.compiler.core.ir.emit.IrEmitter
import community.flock.wirespec.compiler.core.ir.generator.JavaGenerator
import community.flock.wirespec.compiler.core.ir.generator.KotlinGenerator
import community.flock.wirespec.compiler.core.ir.generator.PythonGenerator
import community.flock.wirespec.compiler.core.ir.generator.RustGenerator
import community.flock.wirespec.compiler.core.ir.generator.ScalaGenerator
import community.flock.wirespec.compiler.core.ir.generator.TypeScriptGenerator
import io.kotest.matchers.shouldBe
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.MountableFile
import java.io.File
import community.flock.wirespec.compiler.core.ir.File as AstFile

internal val languages = mapOf(
    "java-17" to Language(JavaEmitter(emitShared = EmitShared(true))) { "eclipse-temurin:17-jdk" },
    "java-21" to Language(JavaEmitter(emitShared = EmitShared(true))) { "eclipse-temurin:21-jdk" },
    "kotlin-1" to Language(KotlinEmitter(emitShared = EmitShared(true))) { VerifyImage.KOTLIN_1.image },
    "kotlin-2" to Language(KotlinEmitter(emitShared = EmitShared(true))) { VerifyImage.KOTLIN_2.image },
    "python" to Language(PythonEmitter(emitShared = EmitShared(true))) { VerifyImage.PYTHON.image },
    "typescript" to Language(TypeScriptEmitter()) { VerifyImage.TYPESCRIPT.image },
    "rust" to Language(RustEmitter(emitShared = EmitShared(true))) { VerifyImage.RUST.image },
    "scala" to Language(ScalaEmitter(emitShared = EmitShared(true))) { VerifyImage.SCALA.image },
).onEach { (name, lang) -> lang.name = name }
    .let { all ->
        // Set by the per-language test tasks in src/verify/build.gradle.kts
        System.getProperty("verify.languages")?.split(',')?.toSet()?.let { declared ->
            check(declared == all.keys) { "src/verify/build.gradle.kts declares languages $declared, but VerifyUtil.kt has ${all.keys}" }
        }
        System.getProperty("verify.language")?.let { language -> all.filterKeys { it == language } } ?: all
    }

internal class Language(
    val emitter: IrEmitter,
    val image: () -> String,
) {
    lateinit var name: String
    override fun toString() = name
    private lateinit var fixture: Fixture

    private val workspaceDir: File by lazy {
        File(System.getProperty("buildDir"), "generated-workspace/${name.lowercase()}").apply { mkdirs() }
    }

    val container: GenericContainer<*> by lazy {
        GenericContainer(image())
            .withCommand("tail", "-f", "/dev/null")
            .also { it.start() }
    }

    private val tsExtraFiles: (File) -> Unit = { outputDir ->
        File(outputDir, "tsconfig.json").writeText(
            """
                {
                  "compilerOptions": {
                    "strict": true,
                    "noEmit": true,
                    "skipLibCheck": true,
                    "target": "ES2019",
                    "module": "CommonJS",
                    "moduleResolution": "node10",
                    "ignoreDeprecations": "6.0"
                  },
                  "include": ["./**/*.ts"]
                }
                """.trimIndent()
        )
        // The strictest settings a project can have, for the generated code only: the test files next to it do not meet them.
        File(outputDir, "tsconfig.strict.json").writeText(
            """
                {
                  "compilerOptions": {
                    "strict": true,
                    "noEmit": true,
                    "target": "ES2022",
                    "module": "ESNext",
                    "moduleResolution": "bundler",
                    "types": [],
                    "isolatedModules": true,
                    "verbatimModuleSyntax": true,
                    "noFallthroughCasesInSwitch": true,
                    "noUncheckedIndexedAccess": true,
                    "noUnusedLocals": true,
                    "noUnusedParameters": true
                  },
                  "include": ["./*/**/*.ts", "./Client.ts", "./Wirespec.ts"]
                }
                """.trimIndent()
        )
    }

    fun generate(file: AstFile, outputDir: File) {
        val name = file.name.pascalCase()
        val transformed = emitter.transformTestFile(file)
        val (fileName, content) = when (emitter) {
            is JavaEmitter -> "${name}.java" to JavaGenerator.generate(transformed)
            is KotlinEmitter -> "${name}.kt" to KotlinGenerator.generate(transformed)
            is PythonEmitter -> "${name}.py" to PythonGenerator.generate(transformed)
            is RustEmitter -> "${name}.rs" to RustGenerator.generate(transformed)
            is ScalaEmitter -> "${name}.scala" to ScalaGenerator.generate(transformed)
            is TypeScriptEmitter -> "${name}.ts" to TypeScriptGenerator.generate(transformed)
            else -> error("Unknown language: $name")
        }
        outputDir.resolve(fileName).writeText(content)
    }

    @Suppress("UNUSED_PARAMETER")
    fun start(name: String, fixture: Fixture, extraFiles: (File) -> Unit = {}) {
        this.fixture = fixture

        val emitted = object : CompilationContext, NoLogger {
            override val spec = WirespecSpec
            override val emitters = nonEmptySetOf(emitter)
        }.compile(nonEmptyListOf(ModuleContent(FileUri("N/A"), fixture.source)))

        val files = emitted.fold(
            { error -> throw AssertionError("Compilation failed: $error") },
            { it }
        )

        workspaceDir.mkdirs()
        workspaceDir.listFiles()?.forEach { it.deleteRecursively() }
        files.forEach { file ->
            val target = File(workspaceDir, file.file)
            target.parentFile.mkdirs()
            target.writeText(file.result)
        }

        tsExtraFiles(workspaceDir)
        extraFiles(workspaceDir)

        container
    }

    fun compile() {
        // Copied in rather than bind-mounted: on macOS a bind mount can lag behind files just written
        // on the host, so the container compiled half-updated sources, mostly with languages in parallel.
        exec("rm -rf /app/gen")
        container.copyFileToContainer(MountableFile.forHostPath(workspaceDir.path), "/app/gen")
        val verifyCommand = when (emitter) {
            is JavaEmitter -> "find /app/gen -name '*.java' | xargs javac -d /tmp/out"
            is KotlinEmitter -> "/opt/kotlinc/bin/kotlinc -nowarn -include-runtime /app/gen/ -d /tmp/run.jar"
            is PythonEmitter -> "python -m mypy --disable-error-code=empty-body --disable-error-code=arg-type /app/gen/"
            is RustEmitter -> "rm -rf /app/src/generated && cp -r /app/gen/community/flock/wirespec/generated /app/src/generated && printf 'mod generated;\\nfn main() {}\\n' > /app/src/main.rs && cd /app && cargo build"
            is ScalaEmitter -> "find /app/gen -name '*.scala' | xargs scala-cli compile"
            is TypeScriptEmitter -> "cd /app/gen && tsc --noEmit && tsc --project tsconfig.strict.json"
            else -> error("Unknown language: ${emitter::class.simpleName}")
        }
        exec(verifyCommand)
    }

    fun run(testFile: AstFile) {
        val resolved = if (emitter is TypeScriptEmitter) testFile.adaptForTypeScript(fixture) else testFile
        generate(resolved, workspaceDir)
        compile()
        val fileName = testFile.name.pascalCase()
        val runCommand: String = when (emitter) {
            is JavaEmitter -> "java -ea -cp /tmp/out $fileName"
            is KotlinEmitter -> "java -ea -cp /tmp/run.jar ${fileName}Kt"
            is PythonEmitter -> "cd /app/gen && python ${fileName}.py"
            is RustEmitter -> {
                // Build use statements from the test file's imports
                val imports = resolved.elements.filterIsInstance<Import>()
                val hasEndpointImports = imports.any { it.path.contains("endpoint") }
                val useStatements = imports.flatMap { imp ->
                    val typeName = imp.type.name.pascalCase()
                    val snakeName = imp.type.name.snakeCase()
                    when {
                        imp.path.contains("endpoint") -> listOf(
                            "use generated::endpoint::${snakeName}::*;",
                            "use generated::endpoint::${snakeName}::${typeName}::*;",
                        )
                        imp.path.contains("model") -> listOf("use generated::model::${snakeName}::${typeName};")
                        imp.path.contains("client") -> listOf("use generated::client::${snakeName}::${typeName};")
                        imp.path.endsWith(".generator") -> listOf("use generated::generator::${snakeName}::${typeName};", "use generated::wirespec::*;")
                        else -> listOf("use generated::${snakeName}::${typeName};")
                    }
                }.distinct().joinToString("\n")
                // Import specific wirespec traits to avoid name clashes with endpoint types (Request, Response, etc.)
                val wirespecUse = if (hasEndpointImports) {
                    "use generated::wirespec::{BodySerializer, BodyDeserializer, PathSerializer, PathDeserializer, ParamSerializer, ParamDeserializer, BodySerialization, PathSerialization, ParamSerialization, Serializer, Deserializer, Serialization, RawRequest, RawResponse, Method};"
                } else ""
                // Generate the test file content (which contains fn main())
                val transformedRust = emitter.transformTestFile(resolved)
                val rustContent = RustGenerator.generate(transformedRust)
                // Filter out the Import lines the generator produced from Java-style paths
                // (e.g. `use community.flock.wirespec.generated.model::X;`). These contain '.'
                // in the first path segment and would be invalid Rust — run() regenerates
                // them below with correct Rust module paths.
                val filteredContent = rustContent.lines()
                    .filter { line ->
                        !(line.startsWith("use ") &&
                            line.removePrefix("use ").substringBefore("::").contains('.'))
                    }
                    .joinToString("\n")
                val mainRs = "mod generated;\n$useStatements\n$wirespecUse\n\n$filteredContent"
                container.execInContainer("sh", "-c", "cat > /app/src/main.rs << 'RUSTEOF'\n$mainRs\nRUSTEOF")
                "cd /app && cargo build && cargo run"
            }

            is ScalaEmitter -> "find /app/gen -name '*.scala' | xargs scala-cli run --main-class $fileName"
            is TypeScriptEmitter -> "cd /app/gen && tsx ${fileName}.ts"
            else -> error("Unknown language: $name")
        }
        exec(runCommand)
    }

    fun exec(command: String) {
        val result = container.execInContainer("sh", "-c", command)
        if (result.stdout.isNotBlank()) {
            println("=== stdout ===")
            println(result.stdout)
        }
        if (result.stderr.isNotBlank()) {
            println("=== stderr ===")
            println(result.stderr)
        }
        if (result.exitCode != 0) {
            println("=== exit code ===")
            println(result.exitCode)
        }
        result.exitCode shouldBe 0
    }
}

private fun Fixture.refinedTypeNames(): Set<String> {
    val ctx = object : ParseContext, NoLogger {
        override val spec = WirespecSpec
    }
    val ast = ctx.parse(nonEmptyListOf(ModuleContent(FileUri("N/A"), source)))
        .getOrNull() ?: return emptySet()
    return ast.modules.toList()
        .flatMap { it.statements.toList() }
        .filterIsInstance<Refined>()
        .map { it.identifier.value }
        .toSet()
}

/**
 * Adapts a canonical (non-TS) test file for TypeScript:
 * inlines refined wrappers, rewrites validate calls, and rebuilds imports.
 */
private fun AstFile.adaptForTypeScript(fixture: Fixture): AstFile {
    val refinedTypes = fixture.refinedTypeNames()
    val main = elements.filterIsInstance<Main>().firstOrNull() ?: return this
    val body = main.body

    // Analyze: variable->type mapping and validate targets
    val variableTypes = mutableMapOf<Name, String>()
    val validateTargets = mutableSetOf<Name>()
    for (stmt in body) {
        if (stmt !is Assignment) continue
        when (val value = stmt.value) {
            is ConstructorStatement -> (value.type as? Type.Custom)?.let { variableTypes[stmt.name] = it.name.pascalCase() }
            is FunctionCall -> if (value.name == Name("validate") && value.receiver is VariableReference)
                validateTargets.add((value.receiver as VariableReference).name)

            else -> {}
        }
    }

    // Refined wrappers to inline: refined type assignments NOT used as validate targets
    val inlineMap = body.filterIsInstance<Assignment>()
        .filter { variableTypes[it.name] in refinedTypes && it.name !in validateTargets }
        .mapNotNull { a ->
            (a.value as? ConstructorStatement)?.namedArguments?.get(Name("value"))?.let { a.name to it }
        }
        .toMap()

    if (validateTargets.isEmpty() && inlineMap.isEmpty()) return this

    // Transform: inline refs + rewrite validate calls
    val t = transformer {
        expression { expr, self ->
            when {
                expr is VariableReference && expr.name in inlineMap -> inlineMap.getValue(expr.name)
                expr is FunctionCall && expr.name == Name("validate") && expr.receiver is VariableReference -> {
                    val varName = (expr.receiver as VariableReference).name
                    val typeName = variableTypes[varName] ?: return@expression expr.transformChildren(self)
                    val arg = if (typeName in refinedTypes) Name("value") to FieldCall(
                        VariableReference(varName),
                        Name("value")
                    )
                    else Name("obj") to VariableReference(varName)
                    FunctionCall(name = Name("validate$typeName"), arguments = mapOf(arg))
                }

                else -> expr.transformChildren(self)
            }
        }
    }

    // Second pass: wrap variable-to-variable equality in JSON.stringify for TypeScript
    // TypeScript uses === which compares references, not structural equality for arrays
    val jsonStringifyTransformer = transformer {
        statement { stmt, self ->
            if (stmt is AssertStatement && stmt.expression is BinaryOp) {
                val op = stmt.expression as BinaryOp
                if ((op.operator == BinaryOp.Operator.EQUALS || op.operator == BinaryOp.Operator.NOT_EQUALS) &&
                    op.left is VariableReference && op.right is VariableReference
                ) {
                    fun jsonStringify(e: Expression): FunctionCall = FunctionCall(
                        receiver = RawExpression("JSON"),
                        name = Name.of("stringify"),
                        arguments = mapOf(Name.of("_") to e),
                    )
                    AssertStatement(
                        BinaryOp(jsonStringify(op.left), op.operator, jsonStringify(op.right)),
                        stmt.message,
                    )
                } else {
                    stmt.transformChildren(self)
                }
            } else {
                stmt.transformChildren(self)
            }
        }
    }

    val transformedBody = body
        .filter { it !is Assignment || it.name !in inlineMap }
        .map { t.transformStatement(it) }
        .map { jsonStringifyTransformer.transformStatement(it) }

    // Rebuild imports: only validated types + their validate functions
    val newImports = validateTargets.flatMap { varName ->
        val typeName = variableTypes[varName] ?: return@flatMap emptyList()
        listOf(
            Import("./model/$typeName", Type.Custom(typeName)),
            Import("./model/$typeName", Type.Custom("validate$typeName")),
        )
    }.distinct()

    val existingMain = elements.filterIsInstance<Main>().firstOrNull()
    return copy(elements = newImports + elements.filter { it !is Import && it !is Main } + Main(statics = existingMain?.statics.orEmpty(), body = transformedBody))
}

internal fun Fixture.definitions(): List<Definition> {
    val ctx = object : ParseContext, NoLogger {
        override val spec = WirespecSpec
    }
    val ast = ctx.parse(nonEmptyListOf(ModuleContent(FileUri("N/A"), source)))
        .getOrNull() ?: return emptyList()
    return ast.modules.toList().flatMap { it.statements.toList() }
}


private fun Fixture.endpointNames(): List<String> =
    definitions().filterIsInstance<Endpoint>().map { it.identifier.value }

private fun Fixture.modelNames(): List<String> =
    definitions().filterIsInstance<Endpoint>()
        .flatMap { it.importReferences() }
        .distinctBy { it.value }
        .map { it.value }

internal fun ContainerBuilder.endpointClientImports(lang: Language, fixture: Fixture) {
    val endpoints = fixture.endpointNames()
    val models = fixture.modelNames()
    clientImportsShared(lang, endpoints, models)
    when (lang.emitter) {
        is JavaEmitter -> endpoints.forEach { import("community.flock.wirespec.generated.client", "${it}Client") }
        is KotlinEmitter -> endpoints.forEach { import("community.flock.wirespec.generated.client", "${it}Client") }
        is TypeScriptEmitter -> endpoints.forEach {
            val camel = Name.of(it).camelCase()
            import("./client/${it}Client", "${camel}Client")
        }
        is PythonEmitter -> endpoints.forEach {
            raw("from community.flock.wirespec.generated.client.${it}Client import ${it}Client")
        }
        is ScalaEmitter -> endpoints.forEach { import("community.flock.wirespec.generated.client", "${it}Client") }
        is RustEmitter -> endpoints.forEach { import("community.flock.wirespec.generated.client", "${it}Client") }
    }
}

internal fun ContainerBuilder.mainClientImports(lang: Language, fixture: Fixture) {
    val endpoints = fixture.endpointNames()
    val models = fixture.modelNames()
    clientImportsShared(lang, endpoints, models)
    when (lang.emitter) {
        is JavaEmitter -> import("community.flock.wirespec.generated", "Client")
        is KotlinEmitter -> import("community.flock.wirespec.generated", "Client")
        is TypeScriptEmitter -> import("./Client", "client")
        is PythonEmitter -> raw("from community.flock.wirespec.generated.Client import Client")
        is ScalaEmitter -> import("community.flock.wirespec.generated", "Client")
        is RustEmitter -> import("community.flock.wirespec.generated", "Client")
    }
}

internal fun ContainerBuilder.endpointImports(lang: Language, fixture: Fixture) {
    endpointImports(lang, fixture.endpointNames(), fixture.modelNames())
}

private fun ContainerBuilder.clientImportsShared(lang: Language, endpoints: List<String>, models: List<String>) {
    endpointImports(lang, endpoints, models)
    when (lang.emitter) {
        is KotlinEmitter -> {
            import("kotlin.coroutines", "createCoroutine")
            import("kotlin.coroutines", "resume")
        }
        is PythonEmitter -> {
            endpoints.forEach { raw("from community.flock.wirespec.generated.endpoint.$it import Response200") }
            raw("import asyncio")
        }
        else -> {}
    }
}

private fun ContainerBuilder.endpointImports(lang: Language, endpoints: List<String>, models: List<String>) {
    when (lang.emitter) {
        is JavaEmitter -> {
            import("community.flock.wirespec.java", "Wirespec")
            endpoints.forEach { import("community.flock.wirespec.generated.endpoint", it) }
            models.forEach { import("community.flock.wirespec.generated.model", it) }
        }
        is KotlinEmitter -> {
            import("community.flock.wirespec.kotlin", "Wirespec")
            import("kotlin.reflect", "typeOf")
            endpoints.forEach { import("community.flock.wirespec.generated.endpoint", it) }
            models.forEach { import("community.flock.wirespec.generated.model", it) }
        }
        is TypeScriptEmitter -> {
            import("./Wirespec", "Wirespec")
            endpoints.forEach { import("./endpoint/$it", it) }
            models.forEach { import("./model/$it", it) }
        }
        is PythonEmitter -> {
            import("community.flock.wirespec.generated.wirespec", "Wirespec")
            endpoints.forEach { import("community.flock.wirespec.generated.endpoint.$it", it) }
            models.forEach { import("community.flock.wirespec.generated.model.$it", it) }
        }
        is ScalaEmitter -> {
            import("community.flock.wirespec.scala", "Wirespec")
            endpoints.forEach { import("community.flock.wirespec.generated.endpoint", it) }
            models.forEach { import("community.flock.wirespec.generated.model", it) }
        }
        is RustEmitter -> {
            endpoints.forEach { import("community.flock.wirespec.generated.endpoint", it) }
            models.forEach { import("community.flock.wirespec.generated.model", it) }
        }
    }
}
