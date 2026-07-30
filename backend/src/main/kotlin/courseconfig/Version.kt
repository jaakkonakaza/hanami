package fi.aalto.cs.hanami.courseconfig

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

@Serializable(with = VersionSerializer::class)
class Version(
    val major: Int,
    val minor: Int,
) {
    private data class Components(
        val major: Int,
        val minor: Int,
    )

    init {
        require(major >= 0 && minor >= 0) { "version components must be non-negative" }
    }

    private constructor(components: Components) : this(components.major, components.minor)

    constructor(versionString: String) : this(parse(versionString))

    operator fun compareTo(other: Version): Int {
        val majorComparison = major.compareTo(other.major)
        return if (majorComparison == 0) minor.compareTo(other.minor) else majorComparison
    }

    override fun toString(): String = "$major.$minor"

    override fun hashCode(): Int = 31 * major + minor

    override fun equals(other: Any?): Boolean = other is Version && major == other.major && minor == other.minor

    companion object {
        val DEFAULT: Version = Version(1, 0)
        internal const val MAX_CHARS = 21

        private val VERSION_PATTERN = Regex("^[0-9]{1,10}\\.[0-9]{1,10}$")

        private fun parse(value: String): Components {
            require(value.length <= MAX_CHARS && VERSION_PATTERN.matches(value)) {
                "version must contain two non-negative integer components"
            }
            val separator = value.indexOf('.')
            return Components(
                major = value.substring(0, separator).toInt(),
                minor = value.substring(separator + 1).toInt(),
            )
        }
    }
}

object VersionSerializer : KSerializer<Version> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Version", PrimitiveKind.STRING)

    override fun serialize(
        encoder: Encoder,
        value: Version,
    ) {
        encoder.encodeString(value.toString())
    }

    override fun deserialize(decoder: Decoder): Version = Version(decoder.decodeString())
}
