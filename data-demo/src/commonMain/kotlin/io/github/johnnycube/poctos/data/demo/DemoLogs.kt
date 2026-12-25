package io.github.johnnycube.poctos.data.demo

import io.github.johnnycube.poctos.domain.model.LogSource
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * The made-up logs of the demo's machines. Every line says "demo", so that a log says by itself what it is, also in a window
 * without the band. A new line comes every [EVERY]; the kernel log starts with the boot.
 */
internal object DemoLogs {
    val EVERY: Duration = 4.seconds

    /** What the log [source] of [machine], up since [started], holds at [now], oldest first; null for a log it does not have. */
    fun kept(machine: DemoMachine, source: LogSource, started: Instant, now: Instant): List<String>? = when (source) {
        LogSource.Kernel -> {
            val booted = started + BOOT.size.seconds
            BOOT.mapIndexed { index, text -> kernelLine(started + index.seconds, text.replace(HOST, machine.hostname)) } +
                lines(machine, source, count = ((now - booted) / EVERY).toInt().coerceIn(0, KERNEL_LINES), now)
        }
        is LogSource.Service ->
            if (source.id !in machine.services) {
                null
            } else {
                lines(machine, source, count = ((now - started) / EVERY).toInt().coerceIn(1, SERVICE_LINES), now)
            }
    }

    private fun lines(machine: DemoMachine, source: LogSource, count: Int, now: Instant): List<String> =
        List(count) { index -> line(machine, source, index, now - EVERY * (count - 1 - index)) }

    /** The line that comes [index]th, written at [at]. */
    fun line(machine: DemoMachine, source: LogSource, index: Int, at: Instant): String = when (source) {
        LogSource.Kernel -> kernelLine(at, RUNNING[index % RUNNING.size])
        is LogSource.Service -> {
            val texts = TEXTS[source.id] ?: GENERAL
            "$at ${source.id}: ${texts[index % texts.size].replace(HOST, machine.hostname)}"
        }
    }

    private fun kernelLine(at: Instant, text: String): String = "kern:    info: [$at]: demo: $text"

    /** Stands for the machine's hostname in the texts below. */
    private const val HOST = "%host"
    private const val SERVICE_LINES = 60
    private const val KERNEL_LINES = 30

    private val BOOT = listOf(
        "this is a made-up kernel log, no machine wrote it",
        "Linux version 6.18.2-talos",
        "Command line: talos.platform=metal console=ttyS0",
        "nvme0n1: p1 p2 p3 p4 p5 p6",
        "eth0: link up, 1000 Mbit/s",
        "XFS (nvme0n1p6): mounted filesystem",
        "%host is up",
    )
    private val RUNNING = listOf(
        "cni0: port 3(veth3) entered forwarding state",
        "eth0: received a frame for nobody, dropped",
        "cni0: port 4(veth4) entered disabled state",
        "nvme0n1: temperature 38 degrees",
    )
    private val GENERAL = listOf(
        "[demo] %host: health check successful",
        "[demo] %host: nothing to do",
        "[demo] %host: still running",
    )
    private val TEXTS = mapOf(
        DemoMachine.KUBELET to listOf(
            "[demo] sync loop: pod demo/web-1 is running on %host",
            "[demo] probe succeeded: demo/web-1, readiness",
            "[demo] node status of %host updated",
            "[demo] image demo/web:1 is already there",
        ),
        DemoMachine.ETCD to listOf(
            "[demo] compacted the tree index of %host",
            "[demo] finished scheduled compaction",
            "[demo] saved a snapshot of the demo's database",
        ),
        "apid" to listOf("[demo] %host answered a call of poctos", "[demo] %host: health check successful"),
    )
}
