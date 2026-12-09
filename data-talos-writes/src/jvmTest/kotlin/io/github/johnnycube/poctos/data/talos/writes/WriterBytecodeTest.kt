package io.github.johnnycube.poctos.data.talos.writes

import java.io.File
import java.lang.classfile.ClassFile
import java.lang.classfile.ClassModel
import java.lang.classfile.MethodModel
import java.lang.classfile.attribute.SignatureAttribute
import java.lang.classfile.instruction.InvokeDynamicInstruction
import java.lang.classfile.instruction.InvokeInstruction
import java.lang.classfile.instruction.LoadInstruction
import java.lang.classfile.instruction.NewObjectInstruction
import java.lang.classfile.instruction.StoreInstruction
import java.lang.classfile.instruction.TypeCheckInstruction
import java.lang.reflect.AccessFlag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Inside the write channel, the compile fence holds nothing: this module declares talos-kmp's writes artifact and opts in
 * to its marker, so any of its code could build a writer. This test reads the module's compiled classes, so it sees what
 * the compiler made of every shape of the source (a reference, a default argument, a lambda), and holds the module to
 * one way (M4-5 step A3, design 5 and 8.2):
 *
 * - exactly one call builds a writer, talos-kmp's `TalosClient.writer` or a `TalosWriterProvider.writer`, in
 *   `TalosMachineWrites.writerFor`; none without a check (`writer$default`, which hands `SendCheck.Always`);
 * - the check it is given is a `TicketCheck` that method built right before, held in a local nothing else writes;
 * - `TicketCheck` is the module's only `SendCheck`: final, with one constructor (the ticket and the write it handed
 *   out); no lambda becomes a `SendCheck`, and nothing names `SendCheck.Always`;
 * - no class of the module is a `TalosWriter` or a `TalosWriterProvider`;
 * - no class other modules may use names a type of the writes artifact in a signature, so the gateway, which may not
 *   compile against it, never needs it.
 */
class WriterBytecodeTest {
    private val classes: Map<String, ClassModel> = run {
        val root = File(TalosWriteChannels::class.java.protectionDomain.codeSource.location.toURI())
        assertTrue(root.isDirectory, "the module's classes are a folder: $root")
        root.walkTopDown().filter { it.isFile && it.extension == "class" }
            .map { ClassFile.of().parse(it.readBytes()) }
            .associateBy { it.thisClass().asInternalName() }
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
        assertEquals(1, builds.size, builds.joinToString { (o, m, c) -> "${o.thisClass().asInternalName()}.${m.methodName()}: ${c.owner().asInternalName()}.${c.name()}" })
        val (owner, method, call) = builds.single()
        assertEquals("$CHANNEL/TalosMachineWrites", owner.thisClass().asInternalName())
        assertEquals("writerFor", method.methodName().stringValue())
        assertEquals("writer", call.name().stringValue(), "never writer\$default, which sends without a check")
    }

    @Test
    fun theCheckIsATicketCheckBuiltRightBefore() {
        val writerFor = classes.getValue("$CHANNEL/TalosMachineWrites").methods().single { it.methodName().stringValue() == "writerFor" }
        val code = writerFor.code().orElseThrow().elementList()
        val news = code.withIndex().filter { (_, e) -> e is NewObjectInstruction }
        assertEquals(listOf("$CHANNEL/TicketCheck", "$CHANNEL/TalosMachineWrites\$Armed"), news.map { (it.value as NewObjectInstruction).className().asInternalName() })
        val built = code.withIndex().first { (_, e) -> e is InvokeInstruction && e.owner().asInternalName() == "$CHANNEL/TicketCheck" && e.name().stringValue() == "<init>" }
        val stored = assertIs<StoreInstruction>(code[built.index + 1], "the check is held in a local")
        assertEquals(1, code.count { it is StoreInstruction && it.slot() == stored.slot() }, "the check's local is written once")
        val call = code.indexOfFirst { it is InvokeInstruction && buildsAWriter(it) }
        assertTrue(call > built.index, "the writer is built after the check")
        // The compiler casts the check to the parameter's type right before the call; nothing else may come between.
        val cast = code[call - 1] as? TypeCheckInstruction
        assertTrue(cast == null || cast.type().asInternalName() == SEND_CHECK, "only the cast to SendCheck: $cast")
        val argument = code[if (cast == null) call - 1 else call - 2]
        assertTrue(argument is LoadInstruction && argument.slot() == stored.slot(), "the writer's check is the TicketCheck built here, not $argument")
    }

    @Test
    fun theTicketCheckIsTheOnlyCheckAndFinal() {
        val checks = classes.values.filter { model -> model.interfaces().any { it.asInternalName() == SEND_CHECK } }.map { it.thisClass().asInternalName() }
        assertEquals(listOf("$CHANNEL/TicketCheck"), checks)
        val check = classes.getValue("$CHANNEL/TicketCheck")
        assertTrue(check.flags().has(AccessFlag.FINAL), "TicketCheck is final")
        assertEquals("java/lang/Object", check.superclass().orElseThrow().asInternalName())
        val constructors = check.methods().filter { it.methodName().stringValue() == "<init>" }
        assertEquals(listOf("(L$DOMAIN/write/WriteTicket;L$DOMAIN/model/MachineWrite;)V"), constructors.map { it.methodType().stringValue() })
        classes.values.forEach { model ->
            val implemented = model.interfaces().map { it.asInternalName() } + model.superclass().map { it.asInternalName() }.orElse("")
            assertTrue(implemented.none { it in setOf(WRITER, WRITER_PROVIDER) }, "${model.thisClass().asInternalName()} is no writer")
            assertTrue(model.superclass().map { it.asInternalName() != "$CHANNEL/TicketCheck" }.orElse(true), "nothing extends the check")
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
                        assertTrue(made !in setOf("L$SEND_CHECK;", "L$WRITER;", "L$WRITER_PROVIDER;"), "$name.${method.methodName()} makes $made")
                    }
                }
            }
            val pool = model.constantPool().map { it.toString() }
            assertTrue(pool.none { "$SEND_CHECK\$Companion" in it || "$SEND_CHECK\$Always" in it }, "$name names SendCheck.Always")
        }
    }

    /** What other modules use: every class but the internal ones, whose sources the test reads to be sure they are. */
    @Test
    fun noClassOtherModulesUseNamesATypeOfTheWritesArtifact() {
        val sources = File("src/jvmMain/kotlin/io/github/johnnycube/poctos/data/talos/writes")
        INTERNAL.forEach { assertTrue("internal class $it(" in sources.resolve("$it.kt").readText(), "$it is internal") }
        val exposed = classes.values
            .filter { model -> model.flags().has(AccessFlag.PUBLIC) && INTERNAL.none { model.thisClass().asInternalName().startsWith("$CHANNEL/$it") } }
        assertTrue(exposed.any { it.thisClass().asInternalName() == "$CHANNEL/WriteConnection" }, exposed.map { it.thisClass().asInternalName() }.toString())
        val naming = exposed.flatMap { model ->
            val members = model.methods().filter { visible(it.flags().flags()) }.map { it.methodName().stringValue() to it.methodType().stringValue() + signature(it) } +
                model.fields().filter { visible(it.flags().flags()) }.map { it.fieldName().stringValue() to it.fieldType().stringValue() }
            members.filter { (_, descriptor) -> WRITES_ARTIFACT in descriptor }.map { (member, _) -> "${model.thisClass().asInternalName()}.$member" }
        }
        assertEquals(emptyList(), naming)
    }

    private fun signature(method: MethodModel): String =
        method.findAttribute(java.lang.classfile.Attributes.signature()).map(SignatureAttribute::asMethodSignature).map { it.signatureString() }.orElse("")

    private fun visible(flags: Set<AccessFlag>) = AccessFlag.PUBLIC in flags || AccessFlag.PROTECTED in flags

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
        const val WRITER = "${WRITES_ARTIFACT}TalosWriter"
        const val WRITER_KT = "io/github/johnnycube/taloskmp/client/WriterKt"
        const val WRITER_PROVIDER = "io/github/johnnycube/taloskmp/client/TalosWriterProvider"

        /** The module's internal classes, which only it uses, and their nested classes. */
        val INTERNAL = listOf("TalosMachineWrites", "TicketCheck")
    }
}
