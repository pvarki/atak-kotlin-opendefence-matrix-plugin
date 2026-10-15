// scanReach's root (root build.gradle.kts): clean itself, it reaches ReachLeaf, which the scan must refuse.
object ReachRoot {
    fun run(): Any? = ReachLeaf.call()
}
