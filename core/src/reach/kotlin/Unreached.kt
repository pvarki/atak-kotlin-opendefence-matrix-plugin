// Never reached from ReachRoot: scanReach fails if the scan judges, and so refuses, this forbidden class.
object Unreached {
    fun run(): Any = ProcessBuilder("true")
}
