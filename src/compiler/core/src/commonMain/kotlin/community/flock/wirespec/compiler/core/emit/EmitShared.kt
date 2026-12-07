package community.flock.wirespec.compiler.core.emit

import community.flock.wirespec.compiler.core.Value
import kotlin.jvm.JvmOverloads
import kotlin.jvm.JvmSynthetic

/**
 * Whether to emit the shared Wirespec code, and the [packageName] it goes into. The generated code imports the shared
 * code from that package, whether it is emitted or not. Without a package it is `community.flock.wirespec.<language>`,
 * the package the Wirespec integrations are built on. A library that publishes generated code sets a package of its
 * own, so its copy of the shared code doesn't clash with the one of an application on another Wirespec version.
 */
public class EmitShared @JvmOverloads constructor(
    override val value: Boolean,
    public val packageName: PackageName? = null,
) : Value<Boolean> {
    override fun toString(): String = value.toString()

    public fun packageNameOr(language: String): PackageName = packageName ?: PackageName("$DEFAULT_SHARED_PACKAGE_STRING.$language")

    public companion object {

        @JvmSynthetic
        public operator fun invoke(value: Boolean? = null, packageName: String? = null): EmitShared = EmitShared(value == true, packageName?.let(PackageName::invoke))
    }
}
