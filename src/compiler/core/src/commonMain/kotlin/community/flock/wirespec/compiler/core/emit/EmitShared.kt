package community.flock.wirespec.compiler.core.emit

import community.flock.wirespec.compiler.core.Value
import kotlin.jvm.JvmOverloads
import kotlin.jvm.JvmSynthetic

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
