package community.flock.wirespec.plugin.gradle

import arrow.core.NonEmptyList
import community.flock.wirespec.compiler.core.emit.DEFAULT_GENERATED_PACKAGE_STRING
import community.flock.wirespec.compiler.core.emit.EmitShared
import community.flock.wirespec.compiler.core.emit.Emitted
import community.flock.wirespec.compiler.core.emit.Emitter
import community.flock.wirespec.compiler.core.emit.FileExtension
import community.flock.wirespec.compiler.core.emit.PackageName
import community.flock.wirespec.compiler.core.emit.SpecInfo
import community.flock.wirespec.compiler.core.instantiate
import community.flock.wirespec.compiler.core.ir.extension.IrExtension
import community.flock.wirespec.compiler.core.ir.extension.SyncExtension
import community.flock.wirespec.compiler.utils.Logger
import community.flock.wirespec.plugin.Extension
import community.flock.wirespec.plugin.Language
import community.flock.wirespec.plugin.io.ClassPath
import community.flock.wirespec.plugin.io.Directory
import community.flock.wirespec.plugin.io.FilePath
import community.flock.wirespec.plugin.io.Name
import community.flock.wirespec.plugin.io.Source
import community.flock.wirespec.plugin.io.write
import community.flock.wirespec.plugin.toEmitter
import community.flock.wirespec.plugin.toIrExtension
import community.flock.wirespec.plugin.withExtensions
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.options.Option
import org.gradle.work.DisableCachingByDefault
import java.io.File

@DisableCachingByDefault(because = "Abstract base class of the Wirespec tasks")
public abstract class BaseWirespecTask : DefaultTask() {

    @get:OutputDirectory
    @get:Option(option = "output", description = "output directory")
    public abstract val output: DirectoryProperty

    @get:OutputDirectory
    @get:Optional
    @get:Option(option = "testOutput", description = "test output directory")
    public abstract val testOutput: DirectoryProperty

    @get:Input
    @get:Option(option = "language", description = "language")
    public abstract val language: Property<Language>

    @get:Input
    @get:Optional
    @get:Option(option = "shared", description = "emit shared code")
    public abstract val shared: Property<Boolean>

    @get:Input
    @get:Optional
    @get:Option(option = "sharedPackageName", description = "package of the shared code, instead of community.flock.wirespec.<language>")
    public abstract val sharedPackageName: Property<String>

    @get:Input
    @get:Optional
    public abstract val extensionClasses: ListProperty<Class<*>>

    @get:Input
    @get:Optional
    @get:Option(option = "packageName", description = "package name")
    public abstract val packageName: Property<String>

    @get:Input
    @get:Optional
    @get:Option(option = "strict", description = "strict parsing mode")
    public abstract val strict: Property<Boolean>

    @get:Input
    @get:Optional
    @get:Option(option = "ignoreDefaults", description = "leave field default values out of the emitted code")
    public abstract val ignoreDefaults: Property<Boolean>

    @get:Input
    @get:Optional
    @get:Option(option = "sync", description = "emit endpoint handlers, channels and rpc services as synchronous functions")
    public abstract val sync: Property<Boolean>

    @get:Input
    @get:Optional
    @get:Option(option = "specTitle", description = "the title of the spec, instead of the one it declares: for OpenAPI and AsyncAPI")
    public abstract val specTitle: Property<String>

    @get:Input
    @get:Optional
    @get:Option(option = "specVersion", description = "the version of the spec, instead of the one it declares: for OpenAPI and AsyncAPI")
    public abstract val specVersion: Property<String>

    @Internal
    public val wirespecLogger: Logger = object : Logger(Level.INFO) {
        override fun debug(string: String) = logger.debug(string)
        override fun info(string: String) = logger.info(string)
        override fun warn(string: String) = logger.warn(string)
        override fun error(string: String) = logger.error(string)
    }

    protected fun packageNameValue(): PackageName = packageName.getOrElse(DEFAULT_GENERATED_PACKAGE_STRING).let(PackageName::invoke)
    protected fun sharedValue(): EmitShared = EmitShared(shared.getOrElse(false), sharedPackageName.orNull)

    protected fun extensionInstances(language: FileExtension): List<IrExtension> = extensionClasses.getOrElse(emptyList()).mapNotNull { extensionClass ->
        try {
            when (val bundled = Extension.of(extensionClass.kotlin)) {
                null -> extensionClass.instantiate<IrExtension>(packageNameValue(), sharedValue(), language)
                else -> bundled.toIrExtension(packageNameValue(), language)
            }
        } catch (e: Exception) {
            logger.error("Cannot create instance of extension: ${extensionClass.simpleName}", e)
            throw e
        }
    }

    protected fun emitter(): Emitter = language.get()
        .toEmitter(packageNameValue(), sharedValue(), SpecInfo(specTitle.orNull, specVersion.orNull))
        .let { it.withExtensions(listOfNotNull(SyncExtension(it.extension).takeIf { sync.getOrElse(false) }) + extensionInstances(it.extension)) }

    protected fun writer(directory: Directory, testDirectory: Directory? = null): (NonEmptyList<Emitted>) -> Unit = { emittedList ->
        emittedList.forEach { emitted ->
            val target = if (emitted.test && testDirectory != null) testDirectory else directory
            FilePath(target.path.value + "/" + emitted.file).write(emitted.result)
        }
    }

    public inline fun <reified E : Source.Type> ClassPath.readFromClasspath(preProcess: ((String) -> String)): Source<E> {
        val file = File(value)
        val classLoader = javaClass.classLoader
        val inputStream = classLoader
            .getResourceAsStream(value) ?: error("Could not find file: $value on the classpath.")
        val content = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val name = file.name.split(".").first()
        logger.info("Found 1 file from classpath: $file")
        return Source(name = Name(name), content = preProcess(content))
    }

    protected fun handleError(string: String): Nothing = throw RuntimeException(string)
}
