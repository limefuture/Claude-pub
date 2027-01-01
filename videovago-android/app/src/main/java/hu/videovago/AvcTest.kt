package hu.videovago

import java.io.DataInputStream
import java.io.File

/** Temporary: config, then samples (length, start flag, bytes) in; an Annex B stream out. */
object AvcTest {
    @JvmStatic
    fun main(a: Array<String>) {
        val d = DataInputStream(File(a[0]).inputStream().buffered())
        fun blob() = ByteArray(d.readInt()).also { d.readFully(it) }
        val cfg = blob()
        val list = List(d.readInt()) { (d.readInt() == 1) to blob() }
        val c = AvcStart().also { it.headers(cfg) }
        val t = System.nanoTime()
        val out = list.map { (s, b) -> c.convert(b, s) }
        val ms = (System.nanoTime() - t) / 1000000
        File(a[1]).outputStream().use { o ->
            o.write(if (c.gap) AvcStart.allowGaps(cfg) else cfg)
            out.forEach { o.write(it) }
        }
        println("gap=${c.gap} ${ms}ms first ${AvcStart.types(out[0])}")
    }
}
