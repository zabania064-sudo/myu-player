import com.myu.player.core.LyricsParse
import java.io.File
fun main(args: Array<String>) {
    val lines = LyricsParse.parse(File(args[0]).readText())
    check(lines.size == 10) { "expected 10 lines, got ${lines.size}" }
    check(lines[0].timeMs == 0L && lines[0].text.startsWith("Line one")) { lines[0].toString() }
    check(lines[2].timeMs == 6000L && lines[2].text.contains("Line three")) { lines[2].toString() }
    check(lines.all { it.text.isNotBlank() }) { "blank line text" }
    check(lines.zipWithNext().all { (a,b) -> a.timeMs < b.timeMs }) { "not sorted" }
    // render-list simulation: current line at 8s = index 2
    val current = lines.indexOfLast { it.timeMs <= 8000 }
    check(current == 2) { "current=$current" }
    println("LYRICS TEST PASS: ${lines.size} lines, current@8s=${lines[current].text}")
    lines.forEach { println("${it.timeMs}ms  ${it.text}") }
}
