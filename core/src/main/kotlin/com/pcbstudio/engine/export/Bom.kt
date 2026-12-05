package com.pcbstudio.engine.export

import com.pcbstudio.engine.gerber.Placement
import java.util.Locale

/** Where to look a part up. The links are searches, not product pages, so they never go stale. */
enum class Supplier(val label: String, private val template: String) {
    DIGIKEY("Digi-Key", "https://www.digikey.com/en/products/result?keywords=%s"),
    MOUSER("Mouser", "https://www.mouser.com/c/?q=%s"),
    LCSC("LCSC", "https://www.lcsc.com/search?q=%s");

    fun link(query: String): String = template.format(java.net.URLEncoder.encode(query, "UTF-8"))
}

/** One BOM line: identical parts (same library part and value) grouped. */
data class BomLine(
    val componentId: String,
    val name: String,
    val value: String,
    val footprint: String,
    val refs: List<String>,
    val datasheet: String,
    /** Unit price entered by the user; null when unknown. Prices are never guessed. */
    val unitPrice: Double?,
) {
    val quantity: Int get() = refs.size
    val total: Double? get() = unitPrice?.let { it * quantity }
    fun link(supplier: Supplier): String = supplier.link("$name $value ${footprint}".replace(Regex("\\s+"), " ").trim())
}

/** Bill of materials with optional user-entered prices and supplier search links. */
object Bom {
    fun lines(parts: List<Placement>, prices: Map<String, Double> = emptyMap()): List<BomLine> =
        parts.filter { it.component.isPhysical }
            .groupBy { it.component.id }.values.map { g ->
                val c = g[0].component
                BomLine(c.id, c.name, c.value, c.footprint.name, g.map { it.ref }.sortedWith(naturalRefs), c.datasheetUrl, prices[c.id])
            }.sortedWith(compareBy(naturalRefs) { it.refs.first() })

    /** Sum of the lines that have a price, and how many lines are missing one. */
    fun total(lines: List<BomLine>): Pair<Double, Int> = lines.mapNotNull { it.total }.sum() to lines.count { it.unitPrice == null }

    private val naturalRefs = Comparator<String> { a, b ->
        val pa = a.takeWhile { !it.isDigit() }; val pb = b.takeWhile { !it.isDigit() }
        if (pa != pb) pa.compareTo(pb) else (a.drop(pa.length).toIntOrNull() ?: 0).compareTo(b.drop(pb.length).toIntOrNull() ?: 0)
    }

    private fun cell(s: String): String {
        val safe = if (s.isNotEmpty() && s[0] in "=+-@") "'$s" else s
        return if (safe.any { it in ",\"\n" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    /** CSV with quantity, references, value, footprint, unit price, line total, datasheet and one search link per supplier. */
    fun csv(parts: List<Placement>, prices: Map<String, Double> = emptyMap(), currency: String = "USD"): String = buildString {
        val rows = lines(parts, prices)
        appendLine((listOf("Quantity", "References", "Name", "Value", "Footprint", "Unit price $currency", "Line total $currency", "Datasheet") +
            Supplier.entries.map { it.label }).joinToString(","))
        for (l in rows) {
            appendLine((listOf(l.quantity.toString(), l.refs.joinToString(" "), l.name, l.value, l.footprint,
                l.unitPrice?.let { String.format(Locale.US, "%.4f", it) }.orEmpty(), l.total?.let { String.format(Locale.US, "%.2f", it) }.orEmpty(),
                l.datasheet) + Supplier.entries.map { l.link(it) }).joinToString(",") { cell(it) })
        }
        val (sum, missing) = total(rows)
        appendLine(listOf("", "", "", "", "", "TOTAL", String.format(Locale.US, "%.2f", sum), if (missing > 0) "$missing line(s) without a price" else "").joinToString(",") { cell(it) })
    }
}
