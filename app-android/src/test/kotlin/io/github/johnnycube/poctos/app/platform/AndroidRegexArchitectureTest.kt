package io.github.johnnycube.poctos.app.platform

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every regex of the main code reads the same on Android's engine (ICU) as on the JDK's, which the JVM tests run on
 * (a fault of pock8s: its `SecretSealing.PLACEHOLDER` held a bare `}`, which ICU refuses, so Apply YAML crashed on
 * Android at the first paste while every JVM test passed; poctos takes the same test). The scan reads the main code of
 * every module as the architecture scans do (`ShippedSources`), takes each regex literal ([RegexScan]) and walks it by
 * [IcuRegexRules]. A regex that is not a literal is named in [OPAQUE] with why it is safe. The root build file declares
 * the repository's Kotlin files as inputs of the app's unit tests.
 *
 * `RegexDeviceTest` (androidTest) compiles the same patterns on a device: its list is kept equal to what this scan finds
 * in the code the app ships ([deviceListMatchesTheShippedPatterns]).
 */
class AndroidRegexArchitectureTest {
    @get:Rule
    val planted = TemporaryFolder()

    private val repository = File("..").canonicalFile
    private val found by lazy { RegexScan.scan(repository) }

    @Test
    fun everyRegexOfTheMainCodeReadsTheSameOnAndroid() {
        assertTrue(found.size >= MIN_FOUND, "found only ${found.size} regexes: the scan lost its way")
        val refused = found.flatMap { regex ->
            regex.pattern?.let(IcuRegexRules::problems).orEmpty().map { "${regex.file}:${regex.line} ${regex.pattern}: $it" }
        }
        assertEquals(emptyList(), refused)
    }

    /** The write fence's error pattern held a bare `]` (build logic, which runs on the JVM only); escaped as in pock8s. */
    @Test
    fun theScanSeesTheWriteFencesErrorPatternAndTheLogFilter() {
        val fence = found.filter { it.file.endsWith("buildlogic/WriteFence.kt") }.mapNotNull { it.pattern }
        assertTrue(FIXED_FENCE_ERROR in fence, "WriteFence's error pattern as the scan reads it: $fence")
        val filter = found.filter { it.file.endsWith("feature/logs/LogList.kt") }.map { it.pattern }
        assertEquals(listOf(ESCAPED), filter, "the log's filter: the user's text through Regex.escape")
    }

    /** What the scan cannot read as a literal is exactly the list, each entry with its reason. */
    @Test
    fun onlyTheListedExpressionsAreNotLiterals() {
        val opaque = found.flatMap { regex -> regex.opaque.map { "${regex.file.substringAfterLast('/')}: $it" } }.toSet()
        assertEquals(OPAQUE.keys, opaque)
    }

    /** The filled-in patterns compile on the JDK: the scan read them as the compiler does. */
    @Test
    fun everyFoundPatternCompilesOnTheJdk() {
        found.mapNotNull { it.pattern }.forEach { Regex(it) }
    }

    @Test
    fun deviceListMatchesTheShippedPatterns() {
        val shipped = found.filter { regex -> SHIPPED_ELSEWHERE.none { regex.file.startsWith(it) } }.mapNotNull { it.pattern }.toSet()
        val device = devicePatterns()
        assertEquals(
            shipped.sorted(),
            device.sorted(),
            "RegexDeviceTest.PATTERNS must list every pattern the app ships; as Kotlin:\n" +
                shipped.sorted().joinToString("\n") { "            ${kotlinLiteral(it)}," },
        )
    }

    /** The rules on two patterns that failed on a device and on each other shape they refuse or allow. */
    @Test
    fun theRulesRefuseWhatIcuRefusesOrReadsOtherwise() {
        assertTrue(IcuRegexRules.problems(UNESCAPED_PLACEHOLDER).any { "unescaped }" in it }, "Placeholder")
        assertTrue(IcuRegexRules.problems(OLD_TEMPLATE).any { "unescaped }" in it }, "Template")
        listOf(
            """\[([A-Z_]+)]""",
            "a{",
            "a{x}",
            "{2}",
            "x{,3}",
            """\p{Alpha}""",
            """\P{javaLowerCase}""",
            """\h+""",
            """\R""",
            """\X""",
            """\b{g}""",
            "(?U)\\w",
            "(?u)a",
            "(?d)a",
            "(?<=a+)b",
            "(?<!x*)y",
            "(?<=a{2,})b",
            "[a-z&&[^b]]",
            "[a--b]",
            "[]a]",
            "(?<na_me>a)",
            "(a",
            """(a)\2""",
            """\2(a)""",
            """\8""",
            """(a)(b)\12""",
            "[[:alpha:]]",
            "[:alpha:]",
            "[:^alpha:]",
            "[a[:digit:]]",
        ).forEach { assertTrue(IcuRegexRules.problems(it).isNotEmpty(), it) }
        listOf(
            FIXED_PLACEHOLDER,
            FIXED_TEMPLATE,
            "a{2,4}",
            "x{3}+",
            "a{2,}?",
            """\d{1,3}(\.\d{1,3}){3}""",
            "(?<=[a-z0-9])(?=[A-Z])",
            "(?<! )",
            """(?im)^\s*at\s+[\w$.]+\(""",
            """(?<set>\w+)/\k<set>""",
            """\Qa}b]{\E""",
            "[^}]",
            """[\]]""",
            """\{\}""",
            "(?:a|b)+?",
            "a++",
            """\Aa\z|b\Z""",
            "[-a-z0-9.]",
            """(a)(b)\2\1""",
            """(?<n>a)\1""",
            """(?:a)(b)\1""",
            """[(]\(?(x)\1""",
            """\0101""",
            "[a:b]",
            "[^:#]",
        ).forEach { assertEquals(emptyList(), IcuRegexRules.problems(it), it) }
    }

    /** The planted sources: what the scan must find in a file of main code, and what it must skip. */
    @Test
    fun theScanFindsTheDeviceWalksPatternsInSourceAndSkipsCommentsStringsAndTests() {
        val root = planted.root
        plant(
            root,
            "data-x/src/commonMain/kotlin/x/Sealing.kt",
            "object Sealing {\n    private val P = Regex(\"\"\"$UNESCAPED_PLACEHOLDER\"\"\", RegexOption.DOT_MATCHES_ALL)\n}",
        )
        plant(
            root,
            "descriptors-x/src/commonMain/kotlin/x/Template.kt",
            "private val placeholder = Regex(\"\\\\{\\\\{\\\\s*([A-Za-z0-9_.-]*)\\\\s*}}\")",
        )
        plant(
            root,
            "feature-x/src/commonMain/kotlin/x/Constant.kt",
            "private const val CLOSE = \"}}\"\nval t = Regex(\"\\\\{\\\\{x\$CLOSE\")",
        )
        plant(
            root,
            "feature-x/src/commonMain/kotlin/x/Receiver.kt",
            "val r = \"a]\".toRegex()\nval p = java.util.regex.Pattern.compile(\"b}\")",
        )
        plant(
            root,
            "feature-x/src/commonMain/kotlin/x/Quiet.kt",
            "// Regex(\"a}\")\n/** Regex(\"b}\") */\nval s = \"Regex(\\\"c}\\\")\"\nval ok = Regex(\"[a-z]{2}\")",
        )
        plant(root, "feature-x/src/commonMain/kotlin/x/Opaque.kt", "fun f(pattern: String) = Regex(pattern)")
        plant(root, "feature-x/src/commonTest/kotlin/x/Test.kt", "val bad = Regex(\"a}\")")

        val scanned = RegexScan.scan(root)
        val refused = scanned.filter { regex -> regex.pattern?.let(IcuRegexRules::problems).orEmpty().isNotEmpty() }
        assertEquals(
            listOf(
                "data-x/src/commonMain/kotlin/x/Sealing.kt:2",
                "descriptors-x/src/commonMain/kotlin/x/Template.kt:1",
                "feature-x/src/commonMain/kotlin/x/Constant.kt:2",
                "feature-x/src/commonMain/kotlin/x/Receiver.kt:1",
                "feature-x/src/commonMain/kotlin/x/Receiver.kt:2",
            ),
            refused.map { "${it.file}:${it.line}" }.sorted(),
        )
        assertEquals(UNESCAPED_PLACEHOLDER, refused.first { it.file.endsWith("Sealing.kt") }.pattern)
        assertEquals(OLD_TEMPLATE, refused.first { it.file.endsWith("Template.kt") }.pattern)
        assertEquals(listOf("pattern"), scanned.single { it.file.endsWith("Opaque.kt") }.opaque)
        assertEquals(listOf("[a-z]{2}"), scanned.filter { it.file.endsWith("Quiet.kt") }.map { it.pattern })
    }

    private fun plant(root: File, path: String, text: String) {
        root.resolve(path).apply { parentFile.mkdirs() }.writeText(text)
    }

    /** The decoded literals of `RegexDeviceTest.PATTERNS`. */
    private fun devicePatterns(): List<String> {
        val kotlin = KotlinFile(repository.resolve(DEVICE_TEST).readText())
        val start = kotlin.code.indexOf("val PATTERNS")
        assertTrue(start >= 0, "$DEVICE_TEST has no PATTERNS")
        val end = kotlin.code.indexOf(')', kotlin.code.indexOf("listOf(", start))
        return kotlin.strings.values.filter { it.start in start..end }.sortedBy { it.start }.map { literal ->
            literal.parts.joinToString("") { part ->
                (part as? LiteralPart.Text)?.text ?: error("a template in PATTERNS: $part")
            }
        }
    }

    private fun kotlinLiteral(text: String): String = buildString {
        append('"')
        text.forEach { c ->
            when {
                c == '\\' -> append("\\\\")
                c == '"' -> append("\\\"")
                c == '$' -> append("\\$")
                c == '\n' -> append("\\n")
                c.code < 0x20 || c.code > 0x7E -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
        append('"')
    }

    private companion object {
        /** The repository holds about 20 regexes, the build logic's included; far fewer means the scan stopped reading. */
        const val MIN_FOUND = 16

        const val DEVICE_TEST = "app-android/src/androidTest/kotlin/io/github/johnnycube/poctos/app/RegexDeviceTest.kt"

        /** Modules of the repository that are not in the app: the build logic and the test configurations. */
        val SHIPPED_ELSEWHERE = listOf("build-logic/", "domain-testing/", "ui-testing/")

        const val UNESCAPED_PLACEHOLDER = """^\s*(\$\{[^}]*}|\$\([^)]*\)|\{\{.*}}|<[^<>]+>|%\{[^}]*}|__[A-Za-z0-9_.-]+__)\s*$"""
        const val FIXED_PLACEHOLDER = """^\s*(\$\{[^\}]*\}|\$\([^)]*\)|\{\{.*\}\}|<[^<>]+>|%\{[^\}]*\}|__[A-Za-z0-9_.-]+__)\s*$"""
        const val OLD_TEMPLATE = """\{\{\s*([A-Za-z0-9_.-]*)\s*}}"""
        const val FIXED_TEMPLATE = """\{\{\s*([A-Za-z0-9_.-]*)\s*\}\}"""
        const val FIXED_FENCE_ERROR = """^(?:e:\s*)?(?:file://)?(\S+?\.kt):(\d+):\d+:?\s+(?:error:\s+)?\[([A-Z_]+)\]"""

        /** What the scan reads for `Regex.escape(…)`. */
        const val ESCAPED = """\Qx\E"""

        /**
         * Each expression the scan cannot read as a literal, by file name, with why it reads the same on Android: none in
         * poctos today.
         */
        val OPAQUE = emptyMap<String, String>()
    }
}
