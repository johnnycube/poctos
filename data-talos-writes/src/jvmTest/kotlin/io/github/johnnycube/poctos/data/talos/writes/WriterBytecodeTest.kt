package io.github.johnnycube.poctos.data.talos.writes

import io.github.johnnycube.taloskmp.writes.TalosWriter
import java.io.File
import java.lang.classfile.Attributes
import java.lang.classfile.ClassFile
import java.lang.classfile.ClassModel
import java.lang.classfile.Instruction
import java.lang.classfile.MethodModel
import java.lang.classfile.Opcode
import java.lang.classfile.attribute.SignatureAttribute
import java.lang.classfile.instruction.BranchInstruction
import java.lang.classfile.instruction.FieldInstruction
import java.lang.classfile.instruction.InvokeDynamicInstruction
import java.lang.classfile.instruction.InvokeInstruction
import java.lang.classfile.instruction.LoadInstruction
import java.lang.classfile.instruction.NewObjectInstruction
import java.lang.classfile.instruction.StoreInstruction
import java.lang.classfile.instruction.TypeCheckInstruction
import java.lang.reflect.AccessFlag
import java.util.jar.JarFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Inside the write channel, the compile fence holds nothing: this module declares talos-kmp's writes artifact and opts in
 * to its marker, so any of its code could build a writer. This test reads the module's compiled classes, so it sees what
 * the compiler made of every shape of the source (a reference, a default argument, a lambda), and holds the module to
 * one way:
 *
 * - exactly one call builds a writer, talos-kmp's `TalosClient.writer` or a `TalosWriterProvider.writer`, in
 *   `TalosMachineWrites.writerFor`;
 * - the check it is given is a `TicketCheck` that method built right before, held in a local nothing else writes;
 * - `TicketCheck` is the module's only `SendCheck`: final, with one constructor (the ticket and the write it handed
 *   out); no lambda becomes a `SendCheck`, and nothing names `SendCheck.Always`;
 * - `TicketCheck` compares the attempt's action with the ticket's. No attempt can show that: a reboot always has a reboot
 *   mode and a shutdown has none, so today another action is refused for its mode too;
 * - no class of the module is a `TalosWriter` or a `TalosWriterProvider`;
 * - no public declaration names a type of the writes artifact, so the gateway, which may not compile against it, never
 *   needs it. What is public is the module's committed ABI dump (`checkKotlinAbi` ties it to the code); the artifact's
 *   types are the classes of the jar that holds `TalosWriter`, which include `RebootMode` and `WriteAccepted`.
 */
class WriterBytecodeTest {
    private val classes: Map<String, ClassModel> = run {
        val root = File(TalosWriteChannels::class.java.protectionDomain.codeSource.location.toURI())
        assertTrue(root.isDirectory, "the module's classes are a folder: $root")
        root.walkTopDown().filter { it.isFile && it.extension == "class" }
            .map { ClassFile.of().parse(it.readBytes()) }
            .associateBy { it.thisClass().asInternalName() }
    }

    /** Every class of talos-kmp's writes artifact: the jar or folder that holds `TalosWriter` on the test classpath. */
    private val artifact: Set<String> = run {
        val root = File(TalosWriter::class.java.protectionDomain.codeSource.location.toURI())
        val entries = if (root.isDirectory) {
            root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).invariantSeparatorsPath }.toList()
        } else {
            JarFile(root).use { jar -> jar.entries().asSequence().map { it.name }.toList() }
        }
        entries.filter {
            it.endsWith(".class") && !it.startsWith("META-INF/") && it != "module-info.class"
        }.map { it.removeSuffix(".class") }.toSet()
    }

    /** The module's committed ABI dump: what other modules may use. */
    private val dump: List<String> = run {
        val dir = File(System.getProperty("poctos.writes.apiDir") ?: fail("poctos.writes.apiDir is not set"))
        dir.resolve("data-talos-writes.api").readLines()
    }

    private fun ClassModel.invocations() = methods().flatMap { method ->
        method.code().map { code -> code.elementList().filterIsInstance<InvokeInstruction>().map { method to it } }.orElse(emptyList())
    }

    @Test
    fun theModuleIsRead() {
        assertTrue("$CHANNEL/TalosMachineWrites" in classes && "$CHANNEL/TicketCheck" in classes, classes.keys.toString())
        assertTrue(classes.size >= 8, "read ${classes.size} classes")
    }

    @Test
    fun exactlyOneCallBuildsAWriterInWriterFor() {
        val builds = classes.values.flatMap { owner -> owner.invocations().map { (method, call) -> Triple(owner, method, call) } }
            .filter { (_, _, call) -> buildsAWriter(call) }
        assertEquals(
            1,
            builds.size,
            builds.joinToString { (o, m, c) ->
                "${o.thisClass().asInternalName()}.${m.methodName()}: ${c.owner().asInternalName()}.${c.name()}"
            },
        )
        val (owner, method, call) = builds.single()
        assertEquals("$CHANNEL/TalosMachineWrites", owner.thisClass().asInternalName())
        assertEquals("writerFor", method.methodName().stringValue())
        assertEquals("writer", call.name().stringValue(), "the writer takes a check, with no default for it")
    }

    @Test
    fun theCheckIsATicketCheckBuiltRightBefore() {
        val writerFor = classes.getValue("$CHANNEL/TalosMachineWrites").methods().single { it.methodName().stringValue() == "writerFor" }
        val code = writerFor.code().orElseThrow().elementList()
        val news = code.withIndex().filter { (_, e) -> e is NewObjectInstruction }
        assertEquals(
            listOf("$CHANNEL/TicketCheck", "$CHANNEL/TalosMachineWrites\$Armed"),
            news.map {
                (it.value as NewObjectInstruction).className().asInternalName()
            },
        )
        val built = code.withIndex().first { (_, e) ->
            e is InvokeInstruction && e.owner().asInternalName() == "$CHANNEL/TicketCheck" &&
                e.name().stringValue() == "<init>"
        }
        val stored = assertIs<StoreInstruction>(code[built.index + 1], "the check is held in a local")
        assertEquals(1, code.count { it is StoreInstruction && it.slot() == stored.slot() }, "the check's local is written once")
        val call = code.indexOfFirst { it is InvokeInstruction && buildsAWriter(it) }
        assertTrue(call > built.index, "the writer is built after the check")
        // The compiler casts the check to the parameter's type right before the call; nothing else may come between.
        val cast = code[call - 1] as? TypeCheckInstruction
        assertTrue(cast == null || cast.type().asInternalName() == SEND_CHECK, "only the cast to SendCheck: $cast")
        val argument = code[if (cast == null) call - 1 else call - 2]
        assertTrue(
            argument is LoadInstruction && argument.slot() == stored.slot(),
            "the writer's check is the TicketCheck built here, not $argument",
        )
    }

    @Test
    fun theTicketCheckIsTheOnlyCheckAndFinal() {
        val checks = classes.values.filter { model ->
            model.interfaces().any { it.asInternalName() == SEND_CHECK }
        }.map { it.thisClass().asInternalName() }
        assertEquals(listOf("$CHANNEL/TicketCheck"), checks)
        val check = classes.getValue("$CHANNEL/TicketCheck")
        assertTrue(check.flags().has(AccessFlag.FINAL), "TicketCheck is final")
        assertEquals("java/lang/Object", check.superclass().orElseThrow().asInternalName())
        val constructors = check.methods().filter { it.methodName().stringValue() == "<init>" }
        assertEquals(
            listOf("(L$DOMAIN/write/WriteTicket;L$DOMAIN/model/MachineWrite;)V"),
            constructors.map {
                it.methodType().stringValue()
            },
        )
        classes.values.forEach { model ->
            assertTrue(model.superclass().map { it.asInternalName() != "$CHANNEL/TicketCheck" }.orElse(true), "nothing extends the check")
        }
    }

    @Test
    fun theTicketCheckComparesTheActionItself() {
        val check = classes.getValue("$CHANNEL/TicketCheck")
        fun readsTheAction(it: Instruction) =
            it is InvokeInstruction && it.owner().asInternalName() == OUTGOING_WRITE && it.name().stringValue() == "getAction"
        val method = check.invocations().single { (_, call) -> readsTheAction(call) }.first
        val code = method.code().orElseThrow().elementList().filterIsInstance<Instruction>()
        val read = code.indexOfFirst(::readsTheAction)
        // The action the ticket asks for is in a local, chosen from the expected write before.
        val expected = assertIs<LoadInstruction>(code[read + 1], "the attempt's action is compared with a local")
        val stored = code.indexOfFirst { it is StoreInstruction && it.slot() == expected.slot() }
        assertTrue(stored in 0 until read, "the local is set before: $stored")
        val chosenFrom = code.take(stored).filterIsInstance<FieldInstruction>().filter { it.owner().asInternalName() == WRITE_ACTION }
        assertEquals(setOf("REBOOT", "SHUTDOWN"), chosenFrom.map { it.name().stringValue() }.toSet())
        // Not the same: the branch to the refusal.
        val branch = assertIs<BranchInstruction>(code[read + 2], "the two are compared")
        assertEquals(Opcode.IF_ACMPNE, branch.opcode())
    }

    @Test
    fun noClassIsAWriterOrAWriterProvider() {
        classes.values.forEach { model ->
            val implemented = model.interfaces().map { it.asInternalName() } + model.superclass().map { it.asInternalName() }.orElse("")
            assertTrue(implemented.none { it in setOf(WRITER, WRITER_PROVIDER) }, "${model.thisClass().asInternalName()} is no writer")
        }
    }

    @Test
    fun noLambdaIsACheckAndNothingNamesTheCheckThatAllowsEverything() {
        classes.values.forEach { model ->
            val name = model.thisClass().asInternalName()
            model.methods().forEach { method ->
                method.code().ifPresent { code ->
                    code.elementList().filterIsInstance<InvokeDynamicInstruction>().forEach { indy ->
                        val made = indy.typeSymbol().returnType().descriptorString()
                        assertTrue(
                            made !in setOf("L$SEND_CHECK;", "L$WRITER;", "L$WRITER_PROVIDER;"),
                            "$name.${method.methodName()} makes $made",
                        )
                    }
                }
            }
            val pool = model.constantPool().map { it.toString() }
            assertTrue(pool.none { "$SEND_CHECK\$Companion" in it || "$SEND_CHECK\$Always" in it }, "$name names SendCheck.Always")
        }
    }

    /**
     * Every line of the ABI dump, and the generic signature of every class and member it lists (the JVM dump has
     * descriptors only, so a `List<TalosWriter>` would read as a `List`), names no class of the writes artifact.
     */
    @Test
    fun noPublicDeclarationNamesATypeOfTheWritesArtifact() {
        assertTrue(
            "io/github/johnnycube/taloskmp/writes/RebootMode" in artifact &&
                "io/github/johnnycube/taloskmp/writes/WriteAccepted" in artifact,
            "$artifact",
        )
        assertTrue(WRITER in artifact && SEND_CHECK in artifact, "$artifact")
        assertTrue(dump.any { it.startsWith("public abstract interface class $CHANNEL/WriteConnection") }, "the dump is read: $dump")
        assertEquals(emptyList(), dump.filter { line -> artifact.any { names(line, it) } })
        var owner: ClassModel? = null
        val signatures = dump.flatMap { line ->
            val declared = CLASS_LINE.find(line)?.groupValues?.get(1)
            if (declared != null) {
                owner = classes.getValue(declared)
                return@flatMap listOf("$declared: ${classSignature(owner)}")
            }
            val member = MEMBER_LINE.find(line) ?: return@flatMap emptyList()
            val (kind, name, descriptor) = member.destructured
            val model = assertNotNull(owner, line)
            val signature = if (kind == "fun") {
                signature(model.methods().single { it.methodName().stringValue() == name && it.methodType().stringValue() == descriptor })
            } else {
                model.fields().single { it.fieldName().stringValue() == name && it.fieldType().stringValue() == descriptor }
                    .findAttribute(Attributes.signature()).map { it.signature().stringValue() }.orElse("")
            }
            listOf("${model.thisClass().asInternalName()}.$name: $signature")
        }
        assertTrue(
            signatures.any {
                it.startsWith("$CHANNEL/WriteConnection.getClosed: ") && "StateFlow<Ljava/lang/Boolean;>" in it
            },
            "$signatures",
        )
        assertEquals(emptyList(), signatures.filter { line -> artifact.any { names(line, it) } })
    }

    /** Whether [text] names the class [type] (an internal name), also as the outer class of a nested one. */
    private fun names(text: String, type: String): Boolean = Regex(Regex.escape(type) + """(?!\w)""").containsMatchIn(text)

    private fun classSignature(model: ClassModel?): String =
        model?.findAttribute(Attributes.signature())?.map { it.signature().stringValue() }?.orElse("").orEmpty()

    private fun signature(method: MethodModel): String =
        method.findAttribute(Attributes.signature()).map(SignatureAttribute::asMethodSignature).map { it.signatureString() }.orElse("")

    private fun buildsAWriter(call: InvokeInstruction): Boolean {
        val owner = call.owner().asInternalName()
        val name = call.name().stringValue()
        return (owner == WRITER_KT && name.startsWith("writer")) || (owner == WRITER_PROVIDER && name == "writer")
    }

    private companion object {
        const val CHANNEL = "io/github/johnnycube/poctos/data/talos/writes"
        const val DOMAIN = "io/github/johnnycube/poctos/domain"
        const val WRITES_ARTIFACT = "io/github/johnnycube/taloskmp/writes/"
        const val SEND_CHECK = "${WRITES_ARTIFACT}SendCheck"
        const val OUTGOING_WRITE = "${WRITES_ARTIFACT}OutgoingWrite"
        const val WRITE_ACTION = "${WRITES_ARTIFACT}WriteAction"
        const val WRITER = "${WRITES_ARTIFACT}TalosWriter"
        const val WRITER_KT = "io/github/johnnycube/taloskmp/client/WriterKt"
        const val WRITER_PROVIDER = "io/github/johnnycube/taloskmp/client/TalosWriterProvider"

        /** A class line of the JVM ABI dump, `public final class a/b/C : d/E {`. */
        val CLASS_LINE = Regex("""^\S.*\bclass (\S+)""")

        /** A member line, `\tpublic final fun name (descriptor)type` or `\tpublic static final field NAME Ltype;`. */
        val MEMBER_LINE = Regex("""^\s.*\b(fun|field) (\S+) (\S+)$""")
    }
}
