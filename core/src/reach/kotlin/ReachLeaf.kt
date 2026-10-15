import java.lang.reflect.Method

// Reached from ReachRoot only through a declared type, so the scan must follow descriptors as well as calls.
object ReachLeaf {
    fun call(): Any? = method(ReachLeaf::class.java)?.invoke(this)

    private fun method(type: Class<*>): Method? = type.getDeclaredMethod("call")
}
