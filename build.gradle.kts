import com.android.build.api.artifact.ScopedArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import com.android.build.api.variant.ScopedArtifacts
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.net.URI
import java.nio.file.FileSystems
import java.nio.file.Files
import java.util.zip.ZipFile

plugins {
    base
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
}

// Plugin code runs on ATAK's kotlin-stdlib: compile every module for exactly that level.
val atakKotlin =
    KotlinVersion.fromVersion(
        libs.versions.kotlinStdlib
            .get()
            .substringBeforeLast('.'),
    )

// ATAK ships these groups at runtime and its copies win: the SDK's docs/dependencies.txt
// (civReleaseRuntimeClasspath, test libraries left out), plus libraries vendored into main.jar.
// Declare them compileOnly.
val atakShips =
    Regex(
        listOf(
            """androidx(\..+)?""",
            """org\.jetbrains(\.kotlinx?)?""",
            """com\.squareup\.(okhttp3|okio)""",
            """com\.google\.(guava|errorprone|code\.findbugs)""",
            """gov\.tak(\..+)?""",
            """io\.github\.missioncommand""",
            """org\.greenrobot|com\.caverock|com\.github\.mik3y|org\.gavaghan|javax\.inject|org\.jspecify""",
            """org\.simpleframework|org\.apache\.sanselan|commons-lang|com\.ekito(\..+)?|ch\.acra|org\.achartengine|org\.gdal""",
            """com\.google\.zxing|me\.dm7\.barcodescanner|com\.github\.kenglxn\.QRGen""",
        ).joinToString("|"),
    )

// The one exception (docs/decisions.md B12): what :matrix bundles for the plugin's own process, by exact coordinates.
// ATAK's parent-first class loader keeps ATAK's own copies in ATAK's process, and the deny scan refuses ATAK's side
// reaching these. A reviewed decision; a change needs review.
val pluginProcessShips =
    setOf(
        "org.jetbrains.kotlin:kotlin-stdlib",
        "org.jetbrains.kotlin:kotlin-stdlib-common",
        "org.jetbrains.kotlin:kotlin-stdlib-jdk7",
        "org.jetbrains.kotlin:kotlin-stdlib-jdk8",
        "org.jetbrains:annotations",
        "org.jetbrains.kotlinx:kotlinx-coroutines-bom",
        "org.jetbrains.kotlinx:kotlinx-coroutines-core",
        "org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm",
    )

// ATAK's process loads these packages from ATAK's own copies: its plugin class loader asks ATAK's first, so the copies
// :matrix bundles never run there (on a device, kotlin.Unit comes from ATAK's loader). Reachability stops at them, as
// at main.jar; a reference into them is still judged by the rules. Only what pluginProcessShips bundles and atakShips
// names.
val atakProvidedPackages = listOf("kotlin/", "kotlinx/coroutines/", "org/jetbrains/annotations/", "org/intellij/lang/annotations/")

subprojects {
    tasks.withType<KotlinJvmCompile>().configureEach {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_17
            apiVersion = atakKotlin // no API newer than ATAK's runtime
            languageVersion = atakKotlin
            allWarningsAsErrors = true
            // ATAK's release mapping breaks invokedynamic lambdas. String templates compile to StringBuilder,
            // not invokedynamic, so the bytecode has no invokedynamic at all.
            freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
        }
    }
    configurations
        .matching { it.name.endsWith("RuntimeClasspath", ignoreCase = true) && !it.name.contains("test", ignoreCase = true) }
        .configureEach {
            resolutionStrategy.eachDependency {
                check(!atakShips.matches(requested.group) || "${requested.group}:${requested.name}" in pluginProcessShips) {
                    "ATAK ships ${requested.group}:${requested.name}; declare it compileOnly"
                }
            }
        }
}

// One class file's constant pool, read with DataInputStream.
class ConstantPool(
    input: InputStream,
) {
    private val tags: IntArray
    private val first: IntArray
    private val second: IntArray
    private val utf8: Array<String?>
    val thisClass: String
    val supertypes: List<String> // the superclass, then the interfaces

    init {
        val data = DataInputStream(input.buffered())
        check(data.readInt() == 0xCAFEBABE.toInt()) { "not a class file" }
        data.skipBytes(4) // minor and major version
        val count = data.readUnsignedShort()
        tags = IntArray(count)
        first = IntArray(count)
        second = IntArray(count)
        utf8 = arrayOfNulls(count)
        var i = 1
        while (i < count) {
            val tag = data.readUnsignedByte()
            tags[i] = tag
            when (tag) {
                1 -> {
                    utf8[i] = data.readUTF() // the class file's modified UTF-8, as DataInput defines it
                }

                3, 4 -> {
                    data.readInt()
                }

                5, 6 -> {
                    data.readLong()
                    i++ // a long or double takes two entries
                }

                7, 8, 16, 19, 20 -> {
                    first[i] = data.readUnsignedShort()
                }

                9, 10, 11, 12, 17, 18 -> {
                    first[i] = data.readUnsignedShort()
                    second[i] = data.readUnsignedShort()
                }

                15 -> {
                    data.skipBytes(3)
                }

                else -> {
                    error("unknown constant tag $tag") // never skipped: its length is unknown
                }
            }
            i++
        }
        data.skipBytes(2) // access flags
        thisClass = className(data.readUnsignedShort())
        val superClass = data.readUnsignedShort() // 0 only for java/lang/Object and module-info
        val interfaces = List(data.readUnsignedShort()) { className(data.readUnsignedShort()) }
        supertypes = listOfNotNull(superClass.takeIf { it != 0 }?.let(::className)) + interfaces
    }

    val indices get() = 1 until tags.size

    fun tag(index: Int) = tags[index]

    private fun text(index: Int) = checkNotNull(utf8[index]) { "constant $index is not text" }

    // A class constant's name, array forms included: [Ljava/lang/reflect/Method;
    fun className(index: Int) = text(first[index])

    // A field or method reference (tags 9, 10, 11): its owner's name and its own name.
    fun member(index: Int) = className(first[index]) to text(first[second[index]])

    // A name-and-type constant's descriptor (tag 12).
    fun descriptor(index: Int) = text(second[index])

    // Every class this one names: class constants (arrays unwrapped), and every L...; type in any text constant, which
    // covers member descriptors, declared field and method types and signatures. Over-approximates, which is the safe
    // side for reachability.
    fun referencedClasses(): Set<String> =
        indices.flatMapTo(HashSet()) { n ->
            when (tags[n]) {
                7 -> listOf(className(n).trimStart('[').removeSurrounding("L", ";"))
                1 -> descriptorTypes.findAll(utf8[n].orEmpty()).map { it.groupValues[1] }.toList()
                else -> emptyList()
            }
        }

    private val descriptorTypes = Regex("L([\\w/\$]+);")

    // What this class references outside `own`: each class (arrays unwrapped) as owner, and each field and method
    // as owner.name, without descriptors.
    fun surface(own: (String) -> Boolean): Set<String> =
        indices.mapNotNullTo(sortedSetOf()) { n ->
            when (tags[n]) {
                7 -> className(n).trimStart('[').removeSurrounding("L", ";").takeIf { it.length > 1 && !own(it) }
                9, 10, 11 -> member(n).takeUnless { own(it.first) }?.let { "${it.first}.${it.second}" }
                else -> null
            }
        }
}

// Each class's supertypes, for the rules that match through them: from the scanned classes, then the compile
// classpath, then the JDK that runs the build (the SDK-free :core has no android.jar). A class found nowhere has none.
class Hierarchy(
    scanned: List<ConstantPool>,
    classpath: Iterable<File>,
) : AutoCloseable {
    private val direct = scanned.associateTo(HashMap()) { it.thisClass to it.supertypes }
    private val zips = classpath.filter { it.isFile }.map(::ZipFile)
    private val dirs = classpath.filter { it.isDirectory }
    private val jdk = Files.list(FileSystems.getFileSystem(URI.create("jrt:/")).getPath("/modules")).use { it.toList() }
    private val lineages = HashMap<String, Set<String>>()

    private fun supertypes(name: String): List<String> =
        direct.getOrPut(name) {
            val file = "$name.class"
            val input =
                zips.firstNotNullOfOrNull { zip -> zip.getEntry(file)?.let(zip::getInputStream) }
                    ?: dirs.map { File(it, file) }.firstOrNull { it.isFile }?.inputStream()
                    ?: jdk.map { it.resolve(file) }.firstOrNull(Files::isRegularFile)?.let(Files::newInputStream)
            input?.use { ConstantPool(it).supertypes }.orEmpty()
        }

    // The class itself, then every supertype.
    fun lineage(name: String): Set<String> =
        lineages.getOrPut(name) {
            val seen = linkedSetOf(name)
            val queue = ArrayDeque(seen)
            while (queue.isNotEmpty()) supertypes(queue.removeFirst()).filter(seen::add).forEach(queue::addLast)
            seen
        }

    override fun close() = zips.forEach(ZipFile::close)
}

// The rules of gradle/class-scan-rules.txt, applied to one class file's constant pool. The file fails closed: a blank
// file, an empty section, a lost rule kind or a lost pinned rule stops the build.
class ClassScanRules(
    lines: List<String>,
) {
    private val packages = mutableListOf<String>()
    private val classes = mutableSetOf<String>()
    private val methods = mutableSetOf<Pair<String, String>>()
    private val packageMethods = mutableListOf<Pair<String, String>>()
    private val fields = mutableSetOf<Pair<String, String>>()
    private val descriptorType = Regex("L([^;]+);")
    private val internalName = Regex("[\\w/\$]*") // java/lang/String; a tab or a dot fails to parse

    // The rules no edit of the file may drop, and no exception may lift.
    val pinned = listOf("package java/lang/reflect/", "package dalvik/system/", "class java/lang/ClassLoader")

    // Every rule as written, words single-spaced: what an exception names.
    val all: Set<String>

    // -Xlambdas=class, -Xsam-conversions=class and -Xstring-concat=inline leave Kotlin no reason for these. Always on.
    private val handleConstants =
        mapOf(15 to "method handle constant", 16 to "method type constant", 17 to "dynamic constant", 18 to "invokedynamic")

    init {
        val sections = mutableListOf<Pair<String, MutableList<String>>>()
        lines.forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("## ")) {
                sections += line to mutableListOf()
                return@forEach
            }
            val rule = line.substringBefore('#').trim().takeIf { it.isNotEmpty() } ?: return@forEach
            val words = rule.split(' ').filter(String::isNotEmpty)
            val section = sections.lastOrNull() ?: error("class-scan-rules.txt: '$rule' is outside a ## section")
            section.second += words.joinToString(" ")
            when {
                !words.all(internalName::matches) -> error("class-scan-rules.txt: cannot read '$rule'")
                words.size == 2 && words[0] == "package" && words[1].endsWith("/") -> packages += words[1]
                words.size == 2 && words[0] == "class" -> classes += words[1]
                words.size == 3 && words[0] == "method" && words[1].endsWith("/") -> packageMethods += words[1] to words[2]
                words.size == 3 && words[0] == "method" -> methods += words[1] to words[2]
                words.size == 3 && words[0] == "field" -> fields += words[1] to words[2]
                else -> error("class-scan-rules.txt: cannot read '$rule'")
            }
        }
        check(sections.isNotEmpty()) { "class-scan-rules.txt has no rules" }
        sections.filter { it.second.isEmpty() }.forEach { error("class-scan-rules.txt: section '${it.first}' has no rules") }
        check(listOf(packages, classes, methods, packageMethods, fields).none { it.isEmpty() }) { "class-scan-rules.txt lost a rule kind" }
        all = sections.flatMap { it.second }.toSet()
        pinned.filter { it !in all }.forEach { error("class-scan-rules.txt lost the pinned rule '$it'") }
    }

    // A class rule also matches every subtype. A package rule matches by name only: java/lang/Class implements
    // java/lang/reflect/Type. Each hit comes with the rule that made it.
    private fun forbidden(
        name: String,
        lineage: (String) -> Set<String>,
    ): Pair<String, String>? =
        packages.firstOrNull { name.startsWith(it) }?.let { name to "package $it" }
            ?: lineage(name).firstOrNull { it in classes }?.let { (if (it == name) name else "$name (a $it)") to "class $it" }

    private fun callRule(member: Pair<String, String>): String? =
        if (member in methods) {
            "method ${member.first} ${member.second}"
        } else {
            packageMethods
                .firstOrNull { (owner, name) -> member.first.startsWith(owner) && member.second == name }
                ?.let { "method ${it.first} ${it.second}" }
        }

    /** Every forbidden reference in [pool], with the rule it breaks; null for the constants no rule names. */
    fun hits(
        pool: ConstantPool,
        lineage: (String) -> Set<String>,
    ): Map<String, String?> {
        val hits = sortedMapOf<String, String?>()
        for (n in pool.indices) {
            when (pool.tag(n)) {
                // Any class used, array forms included.
                7 -> {
                    pool
                        .className(n)
                        .trimStart('[')
                        .removeSurrounding("L", ";")
                        .let { forbidden(it, lineage) }
                        ?.let { hits += it }
                }

                // The JVM resolves a member through its owner's supertypes: Sub.setDefault reaches Authenticator's.
                9, 10, 11 -> {
                    val (owner, name) = pool.member(n)
                    val rule: (String) -> String? =
                        if (pool.tag(n) == 9) { o -> "field $o $name".takeIf { (o to name) in fields } } else { o -> callRule(o to name) }
                    lineage(owner).firstNotNullOfOrNull { o -> rule(o)?.let { o to it } }?.let { (o, r) ->
                        hits[if (o == owner) "$owner.$name" else "$owner.$name (in $o)"] = r
                    }
                }

                // The type of every field or method used, even when no class constant names it.
                12 -> {
                    descriptorType.findAll(pool.descriptor(n)).mapNotNull { forbidden(it.groupValues[1], lineage) }.forEach { hits += it }
                }

                15, 16, 17, 18 -> {
                    hits[handleConstants.getValue(pool.tag(n))] = null
                }
            }
        }
        return hits
    }
}

// A plugin's reviewed exceptions to the deny rules, gradle/class-scan-exceptions-<module>.txt: each lets one class, by
// its exact name, reach what one rule denies, nothing else. Nested classes and lambdas are other classes. The file
// fails closed: an exception outside a "## " section (which says why, and where it was reviewed), for a rule the
// deny file does not have, for a pinned rule, or that no scanned class uses, stops the build. invokedynamic and the
// other handle constants have no rule, so nothing lifts them.
class ClassScanExceptions(
    lines: List<String>,
    rules: ClassScanRules,
) {
    private val allowed = mutableSetOf<Pair<String, String>>()
    private val used = mutableSetOf<Pair<String, String>>()
    private val className = Regex("[\\w\$]+(/[\\w\$]+){1,}") // a/b/C: at least one package

    init {
        var section = false
        lines.forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("## ")) {
                section = true
                return@forEach
            }
            val entry = line.substringBefore('#').trim().takeIf { it.isNotEmpty() } ?: return@forEach
            val words = entry.split(' ').filter(String::isNotEmpty)
            check(section) { "class-scan exceptions: '$entry' is outside a ## section that says why" }
            check(words.size >= 4 && words[0] == "allow" && className.matches(words[1])) { "class-scan exceptions: cannot read '$entry'" }
            val rule = words.drop(2).joinToString(" ")
            check(rule in rules.all) { "class-scan exceptions: '$rule' is not a rule in class-scan-rules.txt" }
            check(rule !in rules.pinned) { "class-scan exceptions: the pinned rule '$rule' cannot be lifted" }
            check(allowed.add(words[1] to rule)) { "class-scan exceptions: '$entry' is listed twice" }
        }
    }

    /** The classes some exception names. */
    val classes: Set<String> get() = allowed.mapTo(sortedSetOf()) { it.first }

    /** Whether [cls] may break [rule]; a use is remembered, so an exception nothing uses can be refused. */
    fun allows(
        cls: String,
        rule: String?,
    ): Boolean = rule != null && (cls to rule).let { it in allowed && used.add(it).let { true } }

    fun unused(): List<String> = (allowed - used).map { "allow ${it.first} ${it.second}" }
}

// J1's hard stop (AGENTS.md): code that runs in ATAK's process may not reach the entry points the rules enumerate.
abstract class ScanClasses : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val rules: RegularFileProperty

    @get:Classpath
    abstract val jars: ListProperty<RegularFile>

    @get:Classpath
    abstract val dirs: ListProperty<Directory>

    // Read only for supertypes, never scanned.
    @get:Classpath
    abstract val classpath: ConfigurableFileCollection

    // Supertypes also resolve from the JDK that runs the build (jrt:/): a JDK change reruns the scan.
    @get:Input
    val javaVersion: String = System.getProperty("java.version")

    @get:Input
    val javaVendor: String = System.getProperty("java.vendor")

    @get:OutputFile
    abstract val report: RegularFileProperty

    // The plugin's namespace: its generated R classes stay out of the surface.
    @get:Input
    @get:Optional
    abstract val namespace: Property<String>

    @get:OutputFile
    abstract val surface: RegularFileProperty

    // scanProbes: every class must be refused, so a scanner or rule that lets one through fails the build. A probe an
    // exception names must pass instead, which checks the exceptions too.
    @get:Input
    abstract val refuseAll: Property<Boolean>

    // The module's reviewed exceptions (ClassScanExceptions); none when the file does not exist.
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val exceptions: ConfigurableFileCollection

    // The classes ATAK's process instantiates (plugin.xml's impl attributes). When set, the scan judges every class
    // reachable from them and only those: the rest of the APK runs in the plugin's own process (docs/decisions.md B12).
    @get:Input
    abstract val roots: ListProperty<String>

    // Package prefixes ATAK's process loads from ATAK, not from the APK: reachability never enters them.
    @get:Input
    abstract val external: ListProperty<String>

    // scanReach: the exact set of classes the scan must refuse, so pruning that drops a reachable class fails the
    // build.
    @get:Input
    abstract val expectRefused: SetProperty<String>

    // The classes reachable from `roots` among the scanned ones; null when no roots are set (scan everything). Fails
    // closed: a root missing from the scanned classes, as after a rename, would otherwise leave nothing to judge.
    private fun reachable(
        pools: List<ConstantPool>,
        roots: List<String>,
    ): Set<String>? {
        if (roots.isEmpty()) return null
        val byName = pools.associateBy { it.thisClass }
        roots.filter { it !in byName }.takeIf { it.isNotEmpty() }?.let {
            throw GradleException("Scan roots not among the scanned classes: $it")
        }
        val seen = roots.toMutableSet()
        val queue = ArrayDeque(roots)
        while (queue.isNotEmpty()) {
            byName
                .getValue(queue.removeFirst())
                .referencedClasses()
                .filter { it in byName && external.get().none(it::startsWith) && seen.add(it) }
                .forEach(queue::addLast)
        }
        return seen
    }

    @TaskAction
    fun scan() {
        val out = report.get().asFile
        out.delete() // a failed run never leaves the last run's clean report behind
        val file = rules.get().asFile
        if (!file.isFile) throw GradleException("$file is missing")
        val rules = ClassScanRules(file.readLines())
        val exemptions =
            ClassScanExceptions(
                exceptions.files
                    .filter { it.isFile }
                    .also { check(it.size <= 1) { "more than one class-scan exceptions file: $it" } }
                    .flatMap { it.readLines() },
                rules,
            )
        val read = mutableListOf<Pair<String, Result<ConstantPool>>>()

        fun record(
            label: String,
            open: () -> InputStream,
        ) {
            read += label to runCatching { open().use(::ConstantPool) }
        }

        // AGP dexes every file whose name ends in .class, in any case: match the same way.
        fun isClass(name: String) = name.endsWith(".class", ignoreCase = true)
        dirs.get().map { it.asFile }.filter { it.isDirectory }.forEach { root ->
            root.walk().filter { it.isFile && isClass(it.name) }.forEach { f ->
                record(f.relativeTo(root).invariantSeparatorsPath) { f.inputStream() }
            }
        }
        jars.get().map { it.asFile }.forEach { jar ->
            ZipFile(jar).use { zip ->
                zip.entries().asSequence().filter { !it.isDirectory && isClass(it.name) }.forEach { entry ->
                    record("${jar.name}!${entry.name}") { zip.getInputStream(entry) }
                }
            }
        }
        // Every class is read before any is judged: the rules match through the scanned classes' supertypes too.
        val pools = read.mapNotNull { it.second.getOrNull() }
        val reached = reachable(pools, roots.get())
        val judged = read.filter { (_, pool) -> reached == null || pool.getOrNull()?.thisClass?.let(reached::contains) != false }
        val exempted = mutableMapOf<String, Set<String>>()
        val results =
            Hierarchy(pools, classpath.files)
                .use { hierarchy ->
                    judged.map { (label, pool) ->
                        label to
                            try {
                                val cls = pool.getOrThrow().thisClass
                                val (waived, left) =
                                    rules.hits(pool.getOrThrow(), hierarchy::lineage).entries.partition { exemptions.allows(cls, it.value) }
                                if (waived.isNotEmpty()) exempted[label] = waived.mapTo(sortedSetOf()) { "${it.key} by '${it.value}'" }
                                left.mapTo(sortedSetOf()) { it.key }
                            } catch (e: Exception) {
                                // A probe the scan cannot judge is a scanner fault, not a refusal.
                                if (refuseAll.get()) throw GradleException("Cannot scan probe $label", e)
                                setOf("unreadable ($e)") // a class the scan cannot read is refused
                            }
                    }
                }.sortedBy { it.first }
        val failed = results.filter { it.second.isNotEmpty() }
        val scope = reached?.let { " of ${read.size} dexed, reached from ${roots.get().joinToString()}" }.orEmpty()
        out.writeText(
            results.joinToString("") { (label, hits) ->
                val note = exempted[label]?.let { " (exempted: ${it.joinToString()})" }.orEmpty()
                "$label: ${hits.joinToString().ifEmpty { "ok" }}$note\n"
            } +
                "${results.size} classes$scope, ${failed.size} with forbidden references, ${exempted.size} with exceptions\n",
        )
        val surfacePools = pools.filter { reached == null || it.thisClass in reached }
        val own = surfacePools.map { it.thisClass }.toSet()
        val generated = namespace.orNull?.let { Regex(Regex.escape(it.replace('.', '/')) + "/R(\\$.*)?") }
        surface.get().asFile.writeText(
            surfacePools
                .flatMapTo(sortedSetOf()) { pool -> pool.surface { it in own || generated?.matches(it) == true } }
                .joinToString("") { "$it\n" },
        )
        if (results.isEmpty()) throw GradleException("No classes to scan: the scan's inputs are wired wrong")
        exemptions.unused().takeIf { it.isNotEmpty() }?.let {
            throw GradleException("Exceptions no scanned class uses; remove them:\n" + it.joinToString("\n") { e -> "  $e" })
        }
        // A set property is never absent, only empty; an empty expectation would be no check at all.
        expectRefused.get().takeIf { it.isNotEmpty() }?.let { expected ->
            val refused = failed.map { it.first.substringAfter('!').removeSuffix(".class") }.toSet()
            if (refused == expected) return
            throw GradleException("The reachability scan refused $refused, but must refuse exactly $expected")
        }
        if (refuseAll.get()) {
            val mustPass = exemptions.classes.map { "$it.class" }.toSet()
            val wrong =
                results.filter { (label, hits) ->
                    val named = mustPass.any { label == it || label.endsWith("!$it") }
                    if (named) hits.isNotEmpty() else hits.isEmpty()
                }
            if (wrong.isEmpty()) return
            throw GradleException(
                "The scan judged these probes wrongly (gradle/class-scan-rules.txt and the probes' exceptions):\n" +
                    wrong.joinToString("\n") { "  ${it.first}: ${it.second.joinToString().ifEmpty { "passed" }}" },
            )
        }
        if (failed.isNotEmpty()) {
            throw GradleException(
                "Forbidden references (gradle/class-scan-rules.txt):\n" +
                    failed.joinToString("\n") { (label, hits) -> "  $label: ${hits.joinToString()}" },
            )
        }
    }
}

// J1's reviewed guard (AGENTS.md): the external surface a scan computed must match gradle/class-surface-<module>.txt
// exactly. It never writes the file: writeClassSurface does, and review reads the diff.
abstract class CheckClassSurface : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val surface: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val lock: RegularFileProperty

    @TaskAction
    fun compare() {
        val computed = surface.get().asFile.readText()
        val locked = lock.get().asFile.readText()
        if (computed == locked) return
        val now = computed.lines().filter(String::isNotEmpty).toSet()
        val then = locked.lines().filter(String::isNotEmpty).toSet()
        val diff = (now - then).map { "+$it" } + (then - now).map { "-$it" }
        throw GradleException(
            "${lock.get().asFile.name} does not match the compiled classes. Run ./gradlew writeClassSurface and " +
                "review the diff:\n" +
                diff.ifEmpty { listOf("(the same lines: sorted, unique, one per line)") }.joinToString("\n") { "  $it" },
        )
    }
}

abstract class WriteClassSurface : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val surface: RegularFileProperty

    @get:Internal
    abstract val lock: RegularFileProperty

    @TaskAction
    fun write() = lock.get().asFile.writeText(surface.get().asFile.readText())
}

// Each module scans exactly the classes that run in ATAK: :core its jar, resources included, as :app receives it (the
// SDK-free job runs that), and :app every variant's dexed classes. Test classes are never scanned. The surface lock
// covers :core and :app's civRelease. All of it hangs off check.
subprojects {
    val lock = rootProject.layout.projectDirectory.file("gradle/class-surface-${project.name}.txt")
    tasks.withType<ScanClasses>().configureEach {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Scans the classes that run in ATAK for forbidden references."
        rules = rootProject.layout.projectDirectory.file("gradle/class-scan-rules.txt")
        report = project.layout.buildDirectory.file("reports/class-scan/$name.txt")
        surface = project.layout.buildDirectory.file("reports/class-surface/$name.txt")
        refuseAll.convention(false)
        exceptions.from(rootProject.layout.projectDirectory.file("gradle/class-scan-exceptions-${project.name}.txt"))
        roots.convention(emptyList())
        external.convention(emptyList())
    }
    tasks.withType<CheckClassSurface>().configureEach {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Checks the external classes and members the classes that run in ATAK use against ${lock.asFile.name}."
        this.lock = lock
    }
    tasks.withType<WriteClassSurface>().configureEach {
        description = "Rewrites ${lock.asFile.name} from the compiled classes, for review."
        this.lock = lock
    }
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        val scan =
            tasks.register<ScanClasses>("scanClasses") {
                jars.add(tasks.named<Jar>("jar").flatMap { it.archiveFile })
                classpath.from(configurations.named("compileClasspath"))
            }
        val checkSurface = tasks.register<CheckClassSurface>("checkClassSurface") { surface = scan.flatMap { it.surface } }
        tasks.register<WriteClassSurface>("writeClassSurface") { surface = scan.flatMap { it.surface } }
        tasks.named("check") { dependsOn(scan, checkSurface) }
        // The scanner itself: the same scan over :core's probe classes must refuse every one of them.
        extensions.getByType<SourceSetContainer>().matching { it.name == "probe" }.configureEach {
            val probes =
                tasks.register<ScanClasses>("scanProbes") {
                    description = "Checks that the scan refuses every probe class."
                    dirs.add(tasks.named<KotlinJvmCompile>(getCompileTaskName("kotlin")).flatMap { it.destinationDirectory })
                    classpath.from(configurations.named(compileClasspathConfigurationName))
                    refuseAll = true
                    exceptions.setFrom(project.file("src/probe/class-scan-exceptions.txt"))
                }
            tasks.named("check") { dependsOn(probes) }
        }
        // Reachability (docs/decisions.md B12): from ReachRoot the scan must refuse ReachLeaf, and never judge
        // Unreached.
        extensions.getByType<SourceSetContainer>().matching { it.name == "reach" }.configureEach {
            val reach =
                tasks.register<ScanClasses>("scanReach") {
                    description = "Checks that a scan with roots judges exactly the classes it reaches."
                    dirs.add(tasks.named<KotlinJvmCompile>(getCompileTaskName("kotlin")).flatMap { it.destinationDirectory })
                    classpath.from(configurations.named(compileClasspathConfigurationName))
                    roots = listOf("ReachRoot")
                    expectRefused = setOf("ReachLeaf")
                }
            tasks.named("check") { dependsOn(reach) }
        }
    }
    // :matrix runs in the plugin's own process. Its own classes pass the deny scan and have a surface lock; its
    // dependencies are the allow-list (pluginProcessShips) and are not scanned (docs/decisions.md B12).
    pluginManager.withPlugin("com.android.library") {
        val all =
            tasks.register("scanClasses") {
                group = LifecycleBasePlugin.VERIFICATION_GROUP
                description = "Scans every variant's own classes for forbidden references."
            }
        val checkSurface = tasks.register<CheckClassSurface>("checkClassSurface")
        val writeSurface = tasks.register<WriteClassSurface>("writeClassSurface")
        tasks.named("check") { dependsOn(all, checkSurface) }
        val components = extensions.getByType<LibraryAndroidComponentsExtension>()
        components.onVariants { variant ->
            val scan =
                tasks.register<ScanClasses>("scan${variant.name.replaceFirstChar { it.uppercase() }}Classes") {
                    namespace = variant.namespace
                    classpath.from(variant.compileClasspath, components.sdkComponents.bootClasspath)
                }
            variant.artifacts
                .forScope(ScopedArtifacts.Scope.PROJECT)
                .use(scan)
                .toGet(ScopedArtifact.CLASSES, ScanClasses::jars, ScanClasses::dirs)
            all.configure { dependsOn(scan) }
            if (variant.name == "release") {
                checkSurface.configure { surface = scan.flatMap { it.surface } }
                writeSurface.configure { surface = scan.flatMap { it.surface } }
            }
        }
    }
    pluginManager.withPlugin("com.android.application") {
        // ATAK's process instantiates only plugin.xml's impl classes; Android runs the manifest's components in the
        // plugin's own process. So the scan judges what those classes reach (docs/decisions.md B12).
        val pluginXml = file("src/main/assets/plugin.xml")
        val roots =
            Regex("impl=\"([^\"]+)\"")
                .findAll(pluginXml.takeIf { it.isFile }?.readText().orEmpty())
                .map { it.groupValues[1].replace('.', '/') }
                .toList()
        check(roots.isNotEmpty()) { "$pluginXml names no impl class: the scan would have no roots" }
        val all =
            tasks.register("scanClasses") {
                group = LifecycleBasePlugin.VERIFICATION_GROUP
                description = "Scans every variant's classes that run in ATAK for forbidden references."
            }
        val checkSurface = tasks.register<CheckClassSurface>("checkClassSurface")
        val writeSurface = tasks.register<WriteClassSurface>("writeClassSurface")
        tasks.named("check") { dependsOn(all, checkSurface) }
        val components = extensions.getByType<ApplicationAndroidComponentsExtension>()
        components.onVariants { variant ->
            val scan =
                tasks.register<ScanClasses>("scan${variant.name.replaceFirstChar { it.uppercase() }}Classes") {
                    namespace = variant.namespace
                    classpath.from(variant.compileClasspath, components.sdkComponents.bootClasspath)
                    this.roots = roots
                    external = atakProvidedPackages
                }
            // What gets dexed: the module, :core and any bundled library; ATAK's main.jar stays compileOnly.
            variant.artifacts
                .forScope(ScopedArtifacts.Scope.ALL)
                .use(scan)
                .toGet(ScopedArtifact.CLASSES, ScanClasses::jars, ScanClasses::dirs)
            all.configure { dependsOn(scan) }
            // The variant TPP builds; without it, the surface tasks have no input and fail.
            if (variant.name == "civRelease") {
                checkSurface.configure { surface = scan.flatMap { it.surface } }
                writeSurface.configure { surface = scan.flatMap { it.surface } }
            }
        }
    }
}

// gradle/atak-lines.txt is the one list of the ATAK lines the plugin ships (README, ATAK lines). The records each line
// needs elsewhere follow it: its trust lines for TPP's devkit build, and its main.jar's sweep into the deny rules. A
// line added without them, or retired with them left behind, fails here, without the SDK.
val checkAtakLines by tasks.registering {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Checks that each ATAK line in gradle/atak-lines.txt, and only those, has its trust lines and sweep record."
    val table = layout.projectDirectory.file("gradle/atak-lines.txt").asFile
    val metadata = layout.projectDirectory.file("gradle/verification-metadata.xml").asFile
    val rules = layout.projectDirectory.file("gradle/class-scan-rules.txt").asFile
    val properties = layout.projectDirectory.file("gradle.properties").asFile
    listOf(table, metadata, rules, properties).forEach { inputs.file(it) }
    doLast {
        val problems = mutableListOf<String>()
        val hex = Regex("[0-9a-f]{64}")
        val rows =
            table
                .readLines()
                .map { it.substringBefore('#').trim() }
                .filter { it.isNotEmpty() }
                .map { row -> row.split(' ', '\t').filter(String::isNotEmpty) }
                .filter { row ->
                    val ok =
                        row.size == 5 &&
                            Regex("[0-9]{1,4}\\.[0-9]{1,4}").matches(row[0]) &&
                            Regex(Regex.escape(row[0]) + "\\.0\\.[0-9]{1,6}").matches(row[1]) &&
                            hex.matches(row[2]) &&
                            Regex("[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,4}").matches(row[3]) &&
                            hex.matches(row[4])
                    if (!ok) problems += "gradle/atak-lines.txt: cannot read '${row.joinToString(" ")}'"
                    ok
                }
        val lines = rows.map { it[0] }
        val order = lines.map { line -> line.split('.').let { it[0].toInt() * 1000 + it[1].toInt() } }
        if (lines.isEmpty()) problems += "gradle/atak-lines.txt lists no line"
        if (order != order.sorted().distinct()) problems += "gradle/atak-lines.txt: list each line once, oldest first"
        val atakVersion =
            java.util
                .Properties()
                .apply { properties.reader().use(::load) }
                .getProperty("atakVersion")
        if (atakVersion !in lines.map { "$it.0" }) {
            problems += "gradle.properties: atakVersion $atakVersion is not a line in gradle/atak-lines.txt"
        }

        // takdev and the SDK come from the TAK repo in TPP's devkit build: trusted per line, never beyond the lines.
        val xml = metadata.readText()
        mapOf("atak-connected-test" to rows.map { it[1] }.toSet(), "atak-gradle-takdev" to rows.map { it[3] }.toSet())
            .forEach { (name, want) ->
                val have = Regex("""name="$name" version="([0-9.]+)"/>""").findAll(xml).map { it.groupValues[1] }.toSet()
                (want - have).forEach { problems += "gradle/verification-metadata.xml: no trust line for $name $it" }
                (have - want).forEach { problems += "gradle/verification-metadata.xml: $name $it is trusted, but no line uses it" }
            }
        val artifacts =
            listOf("common" to "api", "common" to "javadoc") +
                listOf("odk", "release", "sdk").flatMap { group -> listOf("apk", "coreRules", "mapping").map { group to it } } +
                listOf("release" to "keystore")
        for (line in lines) {
            val version = line.replace(".", "\\.") + """\.0\.[0-9]+([.-].*)?"""
            for ((group, name) in artifacts) {
                val trust = """<trust group="com\.atakmap\.app\.civ\.$group" name="$name" version="$version" regex="true"/>"""
                if (trust !in xml) problems += "gradle/verification-metadata.xml: no trust line for ATAK $line's $group $name"
            }
        }
        Regex("""version="([0-9]+)\\\.([0-9]+)\\\.0\\\.""")
            .findAll(xml)
            .map { "${it.groupValues[1]}.${it.groupValues[2]}" }
            .toSet()
            .minus(lines.toSet())
            .forEach { problems += "gradle/verification-metadata.xml: trust lines for ATAK $it, which gradle/atak-lines.txt does not list" }

        // Each shipped line's main.jar is swept into the deny rules, and the record names that main.jar.
        val swept =
            Regex("""^# Swept: ATAK ([0-9]+\.[0-9]+), main\.jar ([0-9.]+),""", RegexOption.MULTILINE)
                .findAll(rules.readText())
                .associate { it.groupValues[1] to it.groupValues[2] }
        for (row in rows) {
            if (swept[row[0]] != row[1]) problems += "gradle/class-scan-rules.txt: no sweep record for ATAK ${row[0]}, main.jar ${row[1]}"
        }
        (swept.keys - lines.toSet()).forEach {
            problems += "gradle/class-scan-rules.txt: a sweep record for ATAK $it, which is not shipped"
        }

        if (problems.isNotEmpty()) throw GradleException("ATAK lines (README, ATAK lines):\n" + problems.joinToString("\n") { "  $it" })
    }
}
tasks.check { dependsOn(checkAtakLines) }

val ktlint by configurations.creating
dependencies {
    ktlint(libs.ktlint.cli) {
        attributes { attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL)) }
    }
}
val ktlintPatterns = listOf("**/src/**/*.kt", "**/*.kts", "!**/build/**", "!.gradle-home/**")
val ktlintCheck by tasks.registering(JavaExec::class) {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Checks Kotlin style."
    classpath = ktlint // a hash-verified Maven artifact, not a downloaded script
    mainClass = "com.pinterest.ktlint.Main"
    args(ktlintPatterns)
}
tasks.check { dependsOn(ktlintCheck) }
tasks.register<JavaExec>("ktlintFormat") {
    description = "Fixes Kotlin style."
    classpath = ktlint
    mainClass = "com.pinterest.ktlint.Main"
    args(listOf("--format") + ktlintPatterns)
}
