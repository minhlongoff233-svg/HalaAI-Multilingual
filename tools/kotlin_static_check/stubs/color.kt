package androidx.compose.ui.graphics

@JvmInline value class Color(val packed: ULong) {
    constructor(color: Long) : this(color.toULong())
    constructor(color: Int) : this(color.toULong())
    constructor(red: Float, green: Float, blue: Float, alpha: Float = 1f) : this(0uL)
    fun copy(alpha: Float = 1f, red: Float = 0f, green: Float = 0f, blue: Float = 0f): Color = this
    companion object {
        val White = Color(0xFFFFFFFF)
        val Black = Color(0xFF000000)
        val Transparent = Color(0x00000000)
        val Unspecified = Color(0x00000000)
        val Red = Color(0xFFFF0000)
    }
}
