package com.pcbstudio.engine.library

import com.pcbstudio.domain.model.*
import com.pcbstudio.domain.model.Category.*
import com.pcbstudio.engine.library.SymbolKind.*

/** Plugin point: supply extra parts. */
fun interface ComponentProvider {
    fun components(): List<Component>
}

/** Built-in parts, generated from part families. */
object ComponentLibrary : ComponentProvider {
    private val builtIn: List<Component> by lazy { build() }

    private val index: Map<String, Component> by lazy { builtIn.associateBy { it.id } }
    private val user = java.util.concurrent.CopyOnWriteArrayList<Component>()

    /** Built-in parts followed by imported ones. */
    override fun components(): List<Component> = builtIn + user

    /** Parts imported by the user. */
    fun userComponents(): List<Component> = user.toList()

    /** Names of the categories used by imported parts that are not built-in categories. */
    fun customCategories(): List<String> = user.mapNotNull { it.customCategory }.distinct().sorted()

    /**
     * Adds or replaces imported parts.
     * @throws IllegalArgumentException when an id collides with a built-in part.
     */
    fun register(list: List<Component>) {
        list.forEach { require(it.id !in index) { "Id ${it.id} is already used by a built-in part" } }
        list.forEach { c -> user.removeAll { it.id == c.id }; user += c }
    }

    /** Removes imported parts. */
    fun unregister(ids: Collection<String>) { user.removeAll { it.id in ids } }

    /** Finds a part by id. */
    fun byId(id: String): Component? = index[id] ?: user.firstOrNull { it.id == id }

    /** Case-insensitive search over names, values and footprints, optionally limited to a category. */
    fun search(query: String, category: Category? = null, customCategory: String? = null): List<Component> {
        val q = query.trim()
        return components().filter {
            (category == null || (it.customCategory == null && it.category == category)) &&
                (customCategory == null || it.customCategory == customCategory) &&
                (it.name.contains(q, true) || it.value.contains(q, true) || it.footprint.name.contains(q, true))
        }
    }

    internal val prefixes = mapOf(RESISTOR to "R", CAPACITOR to "C", INDUCTOR to "L", DIODE to "D", TRANSISTOR to "Q",
        IC to "U", MODULE to "U", CONNECTOR to "J", CRYSTAL to "Y", RELAY to "K", TRANSFORMER to "T", SENSOR to "U",
        DISPLAY to "DS", SWITCH to "SW", MISC to "X", POWER to "#PWR", SOURCE to "BT", OPTO to "U", MOTOR to "M")

    private val none = Footprint("-", emptyList(), 0.0, 0.0, 0.0)

    private fun part(
        name: String, category: Category, fp: Footprint, color: Int, pins: List<String>? = null,
        kind: SymbolKind = BOX, layout: Layout? = null, shape: BodyShape = BodyShape.BOX, spice: String? = null,
        value: String = name, prefix: String = prefixes.getValue(category),
    ): Component {
        require(pins == null || pins.size == fp.pads.size) { "$name: expected ${fp.pads.size} pin names" }
        val specs = fp.pads.mapIndexed { i, p -> PinSpec(p.number, pins?.get(i) ?: "") }
        val id = "$name-${fp.name}".lowercase().replace(Regex("[^a-z0-9.]+"), "-").trim('-')
        // A search link, so no unverified datasheet addresses are shipped.
        val query = java.net.URLEncoder.encode("$name datasheet", "UTF-8")
        return Component(id, "$name (${fp.name})", value, prefix, category, SymbolArt.build(kind, specs, layout), fp,
            Model3D(shape, color), "https://duckduckgo.com/?q=$query", spice, pins != null)
    }

    private fun power(label: String, net: String, kind: SymbolKind, rail: String = label) = Component(
        "power-" + label.lowercase().replace("+", "p").replace("-", "m").replace(Regex("[^a-z0-9]+"), ""), "Power port $label", label, "#PWR", POWER,
        SymbolArt.build(kind, listOf(PinSpec("1", net)), rail = rail), none, Model3D(BodyShape.BOX, 0), "", null, true, net,
    )

    /** Virtual test source (not on the board). Pin 1 is +, pin 2 is -. */
    private fun source(name: String, value: String, spice: String) = Component(
        "source-" + name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-'), name, value, "V", SOURCE,
        SymbolArt.build(SymbolKind.SOURCE_AC, listOf(PinSpec("1", "+"), PinSpec("2", "-"))), none, Model3D(BodyShape.BOX, 0), "",
        spice, true,
    )

    private fun build(): List<Component> {
        val out = mutableListOf<Component>()
        val f = Footprints
        val two = listOf("1", "2")
        val polar = listOf("+", "-")
        val diodePins = listOf("A", "K")
        val smdDiodePins = listOf("K", "A")

        // Virtual signal sources for the simulator.
        out += source("Signal Sine 1V 1kHz", "1V 1kHz", "V {1} {2} SIN 1 1k 0")
        out += source("Signal Sine 5V 50Hz", "5V 50Hz", "V {1} {2} SIN 5 50 0")
        out += source("Signal Square 5V 1kHz", "5V 1kHz", "V {1} {2} SQUARE 5 1k 0.5")
        out += source("Signal Square 3.3V 100Hz", "3.3V 100Hz", "V {1} {2} SQUARE 3.3 100 0.5")
        out += source("DC Source 5V", "5V", "V {1} {2} DC 5")
        out += source("DC Source 12V", "12V", "V {1} {2} DC 12")

        // Power ports.
        out += power("GND", "GND", GROUND)
        out += power("VCC", "VCC", RAIL)
        out += power("+3V3", "+3V3", RAIL)
        out += power("+5V", "+5V", RAIL)
        out += power("+9V", "+9V", RAIL)
        out += power("+12V", "+12V", RAIL)
        out += power("-12V", "-12V", RAIL)
        out += power("VBAT", "VBAT", RAIL)

        // Resistors.
        val axial = f.inline("Axial-10.16", 2, 10.16, 6.3, 2.4, 2.4)
        val common = listOf("10" to "10", "100" to "100", "220" to "220", "330" to "330", "470" to "470",
            "1k" to "1k", "2.2k" to "2.2k", "4.7k" to "4.7k", "10k" to "10k", "22k" to "22k",
            "47k" to "47k", "100k" to "100k", "1M" to "1MEG")
        val extra = listOf("1", "2.2", "4.7", "15", "33", "68", "150", "680", "1.5k", "3.3k", "6.8k", "15k", "33k", "68k", "150k", "470k")
            .map { it to it }
        for (fp in listOf(f.R0402, f.R0603, f.R0805, f.R1206, axial)) {
            val all = if (fp === f.R0603 || fp === f.R0805 || fp === axial) common + extra else common
            for ((label, spice) in all) out += part("Resistor $label", RESISTOR, fp, 0x222222, two, RES, spice = "R {1} {2} $spice", value = label)
        }
        for (k in listOf("1k", "10k", "100k")) out += part("NTC Thermistor $k", RESISTOR, f.inline("Disc-P5", 2, 5.0, 6.0, 3.0, 8.0), 0x7B3F00, two, RES, value = "NTC $k")
        for (k in listOf("1k", "10k", "100k")) out += part("Trimmer $k", RESISTOR, f.inline("Trimmer-3296", 3, 2.54, 9.5, 4.8, 10.0, 1.6, 0.9), 0x1F5FBF, listOf("CCW", "WIPER", "CW"), POT, value = k)

        // Capacitors.
        for (fp in listOf(f.R0402, f.R0603, f.R0805)) {
            for ((label, spice) in listOf("22pF" to "22p", "100pF" to "100p", "330pF" to "330p", "1nF" to "1n", "2.2nF" to "2.2n", "10nF" to "10n",
                "100nF" to "100n", "220nF" to "220n", "1uF" to "1u", "4.7uF" to "4.7u", "10uF" to "10u")) {
                out += part("Ceramic Capacitor $label", CAPACITOR, fp, 0xB8860B, two, CAP, spice = "C {1} {2} $spice", value = label)
            }
        }
        for (uf in listOf(1, 4, 10, 22, 47, 100, 220, 470, 1000, 2200)) {
            val big = uf >= 470
            val fp = f.inline(if (big) "Radial-D10" else "Radial-D6.3", 2, if (big) 5.0 else 2.5,
                if (big) 10.0 else 6.3, if (big) 10.0 else 6.3, if (big) 16.0 else 11.0)
            val label = if (uf == 4) "4.7uF" else "${uf}uF"
            out += part("Electrolytic Capacitor $label", CAPACITOR, fp, 0x1F3A93, polar, CAP_POLAR, shape = BodyShape.CYLINDER, spice = "C {1} {2} ${label.dropLast(2)}u", value = label)
        }
        for (uf in listOf(1, 10, 47)) {
            out += part("Tantalum Capacitor ${uf}uF", CAPACITOR, f.chip("Tantalum-A", 2.8, 1.5, 3.2, 1.6, 1.6),
                0xD4A017, polar, CAP_POLAR, spice = "C {1} {2} ${uf}u", value = "${uf}uF")
        }
        for (nf in listOf(10, 100, 470)) {
            out += part("Film Capacitor ${nf}nF", CAPACITOR, f.inline("Film-P5", 2, 5.0, 7.2, 2.5, 6.5), 0xA93226, two, CAP, spice = "C {1} {2} ${nf}n", value = "${nf}nF")
        }

        // Inductors.
        for (uh in listOf(1, 10, 22, 47, 100)) {
            out += part("Inductor ${uh}uH", INDUCTOR, f.chip("SMD-L-4x4", 3.4, 1.8, 4.0, 4.0, 2.0), 0x444444, two, IND, spice = "L {1} {2} ${uh}u", value = "${uh}uH")
            out += part("Radial Inductor ${uh}uH", INDUCTOR, f.inline("L-Radial-P5", 2, 5.0, 8.0, 8.0, 9.0),
                0x2E4053, two, IND, shape = BodyShape.CYLINDER, spice = "L {1} {2} ${uh}u", value = "${uh}uH")
        }
        for (uh in listOf(100, 330)) {
            out += part("Toroidal Inductor ${uh}uH", INDUCTOR, f.inline("Toroid-P10", 2, 10.16, 14.0, 14.0, 7.0, 2.4, 1.2),
                0x6E5A1E, two, IND, shape = BodyShape.CYLINDER, spice = "L {1} {2} ${uh}u", value = "${uh}uH")
        }

        // Diodes and LEDs.
        val do35 = f.inline("DO-35", 2, 7.62, 4.0, 1.9, 1.9)
        val do41 = f.inline("DO-41", 2, 10.16, 5.2, 2.7, 2.7, 2.2, 1.1)
        out += part("1N4148", DIODE, do35, 0xC0392B, diodePins, DIO, spice = "D {A} {K} IS=2.52n N=1.752")
        for (n in listOf("1N4001", "1N4004", "1N4007")) out += part(n, DIODE, do41, 0x111111, diodePins, DIO, spice = "D {A} {K}")
        for (n in listOf("1N5819", "1N5822")) out += part(n, DIODE, do41, 0x111111, diodePins, SCHOTTKY, spice = "D {A} {K}")
        for (v in listOf("3.3V", "5.1V", "9.1V", "12V")) out += part("Zener $v", DIODE, do35, 0x884400, diodePins, ZENER, value = "Z $v")
        out += part("1N4148W", DIODE, f.SOD123, 0x222222, smdDiodePins, DIO, spice = "D {A} {K}")
        out += part("M7", DIODE, f.SMA, 0x222222, smdDiodePins, DIO, spice = "D {A} {K}")
        out += part("SS14", DIODE, f.SMA, 0x222222, smdDiodePins, SCHOTTKY, spice = "D {A} {K}")
        val leds = listOf("Red" to 0xE74C3C, "Green" to 0x2ECC71, "Blue" to 0x3498DB, "Yellow" to 0xF1C40F, "White" to 0xF4F6F7, "Orange" to 0xE67E22)
        for ((color, rgb) in leds) {
            out += part("LED $color 5mm", DIODE, f.inline("LED-5mm", 2, 2.54, 5.0, 5.0, 8.5), rgb, diodePins, LED, shape = BodyShape.CYLINDER, value = "LED $color")
            out += part("LED $color 3mm", DIODE, f.inline("LED-3mm", 2, 2.54, 3.0, 3.0, 5.0, 1.5, 0.8), rgb, diodePins, LED, shape = BodyShape.CYLINDER, value = "LED $color")
            out += part("LED $color SMD", DIODE, f.R0805, rgb, smdDiodePins, LED, value = "LED $color")
        }
        out += part("LED Infrared 5mm", DIODE, f.inline("LED-5mm", 2, 2.54, 5.0, 5.0, 8.5), 0x6C3483, diodePins, LED, shape = BodyShape.CYLINDER, value = "IR LED")
        out += part("RGB LED Common Cathode", DIODE, f.inline("LED-RGB-5mm", 4, 2.54, 5.0, 5.0, 8.5), 0xF4F6F7, listOf("R", "K", "G", "B"), shape = BodyShape.CYLINDER)
        out += part("Bridge Rectifier DB107", DIODE, f.dip(4), 0x111111)

        // Transistors. TO-92 pin order differs between makers and prefixes.
        val to92 = f.TO92
        val to220 = f.TO220
        // Simulation models are typical textbook values (IS, BF); datasheet curves differ.
        fun npn(bf: Int) = "Q {C} {B} {E} NPN BF=$bf"
        fun pnp(bf: Int) = "Q {C} {B} {E} PNP BF=$bf"
        for (n in listOf("BC547", "BC337")) out += part(n, TRANSISTOR, to92, 0x111111, listOf("C", "B", "E"), NPN, spice = npn(300))
        for (n in listOf("BC557", "BC327")) out += part(n, TRANSISTOR, to92, 0x111111, listOf("C", "B", "E"), PNP, spice = pnp(250))
        for (n in listOf("2N3904", "PN2222A", "2N2222", "S8050")) out += part(n, TRANSISTOR, to92, 0x111111, listOf("E", "B", "C"), NPN, spice = npn(200))
        for (n in listOf("2N3906", "2N2907", "S8550")) out += part(n, TRANSISTOR, to92, 0x111111, listOf("E", "B", "C"), PNP, spice = pnp(150))
        out += part("BC847", TRANSISTOR, f.SOT23, 0x111111, listOf("B", "E", "C"), NPN, spice = npn(300))
        out += part("BC857", TRANSISTOR, f.SOT23, 0x111111, listOf("B", "E", "C"), PNP, spice = pnp(250))
        out += part("2N7000", TRANSISTOR, to92, 0x111111, listOf("S", "G", "D"), NMOS, spice = "M {D} {G} {S} NMOS VTH=2.1 KP=0.07")
        out += part("2N7002", TRANSISTOR, f.SOT23, 0x111111, listOf("G", "S", "D"), NMOS, spice = "M {D} {G} {S} NMOS VTH=2.1 KP=0.07")
        for (n in listOf("IRF540N", "IRFZ44N", "IRF3205", "IRF630")) out += part(n, TRANSISTOR, to220, 0x1C1C1C, listOf("G", "D", "S"), NMOS, spice = "M {D} {G} {S} NMOS VTH=3.5 KP=1.5")
        out += part("IRLZ44N", TRANSISTOR, to220, 0x1C1C1C, listOf("G", "D", "S"), NMOS, spice = "M {D} {G} {S} NMOS VTH=1.8 KP=3")
        out += part("IRF9540N", TRANSISTOR, to220, 0x1C1C1C, listOf("G", "D", "S"), PMOS, spice = "M {D} {G} {S} PMOS VTH=3.5 KP=1")
        for (n in listOf("TIP120", "TIP122")) out += part(n, TRANSISTOR, to220, 0x1C1C1C, listOf("B", "C", "E"), NPN, spice = "Q {C} {B} {E} NPN BF=1000")
        for (n in listOf("TIP31C", "TIP41C")) out += part(n, TRANSISTOR, to220, 0x1C1C1C, listOf("B", "C", "E"), NPN, spice = npn(60))
        for (n in listOf("TIP32C", "TIP42C")) out += part(n, TRANSISTOR, to220, 0x1C1C1C, listOf("B", "C", "E"), PNP, spice = pnp(60))
        out += part("BT136 Triac", TRANSISTOR, to220, 0x1C1C1C, listOf("MT1", "MT2", "G"))

        // ICs.
        fun ic(name: String, fp: Footprint, pins: String? = null, kind: SymbolKind = BOX, layout: Layout? = null, category: Category = IC, spice: String? = null) {
            out += part(name, category, fp, 0x151515, pins?.split(" "), kind, layout, spice = spice)
        }
        val reg = Layout(left = listOf("IN"), right = listOf("OUT"), bottom = listOf("GND", "ADJ"))
        ic("NE555", f.dip(8), "GND TRIG OUT RESET CTRL THRES DISCH VCC", layout = Layout(listOf("TRIG", "THRES", "CTRL"), listOf("OUT", "DISCH"), listOf("VCC", "RESET"), listOf("GND")))
        ic("NE555D", f.soic(8), "GND TRIG OUT RESET CTRL THRES DISCH VCC", layout = Layout(listOf("TRIG", "THRES", "CTRL"), listOf("OUT", "DISCH"), listOf("VCC", "RESET"), listOf("GND")))
        ic("NE556", f.dip(14), "DIS1 THR1 CTL1 RST1 OUT1 TRG1 GND TRG2 OUT2 RST2 CTL2 THR2 DIS2 VCC")
        ic("LM741", f.dip(8), "OFS1 IN- IN+ V- OFS2 OUT V+ NC", OPAMP, spice = "X {OUT} {IN+} {IN-} {V+} {V-} GBW=1meg")
        ic("TL071", f.dip(8), "OFS1 IN- IN+ V- OFS2 OUT V+ NC", OPAMP, spice = "X {OUT} {IN+} {IN-} {V+} {V-} GBW=3meg HEAD=1.5")
        for (n in listOf("TL072", "TL082", "NE5532", "LM833")) ic(n, f.dip(8), "OUT1 IN1- IN1+ V- IN2+ IN2- OUT2 V+",
            spice = "X {OUT1} {IN1+} {IN1-} {V+} {V-} GBW=3meg ; X {OUT2} {IN2+} {IN2-} {V+} {V-} GBW=3meg")
        ic("LM386", f.dip(8), "GAIN IN- IN+ GND OUT VS BYPASS GAIN8")
        ic("LM358", f.dip(8), "OUT1 IN1- IN1+ GND IN2+ IN2- OUT2 VCC",
            spice = "X {OUT1} {IN1+} {IN1-} {VCC} {GND} GBW=1meg HEAD=1.5 ; X {OUT2} {IN2+} {IN2-} {VCC} {GND} GBW=1meg HEAD=1.5")
        ic("LM324", f.dip(14), "OUT1 IN1- IN1+ VCC IN2+ IN2- OUT2 OUT3 IN3- IN3+ GND IN4+ IN4- OUT4",
            spice = listOf("1" to "OUT1 IN1+ IN1-", "2" to "OUT2 IN2+ IN2-", "3" to "OUT3 IN3+ IN3-", "4" to "OUT4 IN4+ IN4-")
                .joinToString(" ; ") { (_, p) -> p.split(" ").let { "X {${it[0]}} {${it[1]}} {${it[2]}} {VCC} {GND} GBW=1meg HEAD=1.5" } })
        ic("LM393", f.dip(8), "OUT1 IN1- IN1+ GND IN2+ IN2- OUT2 VCC")
        ic("LM339", f.dip(14), "OUT2 OUT1 VCC IN1- IN1+ IN2- IN2+ IN3- IN3+ IN4- IN4+ GND OUT4 OUT3")
        val quad = "1A 1B 1Y 2A 2B 2Y GND 3Y 3A 3B 4Y 4A 4B VCC"
        for (n in listOf("74HC00", "74HC08", "74HC32", "74HC86")) ic(n, f.dip(14), quad)
        ic("74HC02", f.dip(14), "1Y 1A 1B 2Y 2A 2B GND 3A 3B 3Y 4A 4B 4Y VCC")
        ic("74HC04", f.dip(14), "1A 1Y 2A 2Y 3A 3Y GND 4Y 4A 5Y 5A 6Y 6A VCC")
        ic("74HC14", f.dip(14), "1A 1Y 2A 2Y 3A 3Y GND 4Y 4A 5Y 5A 6Y 6A VCC")
        ic("74HC74", f.dip(14), "1CLR 1D 1CLK 1PRE 1Q 1Q̅ GND 2Q̅ 2Q 2PRE 2CLK 2D 2CLR VCC")
        ic("74HC138", f.dip(16), "A B C G2A G2B G1 Y7 GND Y6 Y5 Y4 Y3 Y2 Y1 Y0 VCC")
        ic("74HC164", f.dip(14), "DSA DSB Q0 Q1 Q2 Q3 GND CP MR Q4 Q5 Q6 Q7 VCC")
        ic("74HC165", f.dip(16), "PL CP D4 D5 D6 D7 Q7N GND Q7 DS D0 D1 D2 D3 CE VCC")
        ic("74HC245", f.dip(20), "DIR A1 A2 A3 A4 A5 A6 A7 A8 GND B8 B7 B6 B5 B4 B3 B2 B1 OE VCC")
        ic("74HC4051", f.dip(16), "Y4 Y6 Z Y7 Y5 E VEE GND S2 S1 S0 Y3 Y0 Y1 Y2 VCC")
        ic("74HC595", f.dip(16), "QB QC QD QE QF QG QH GND QH' SRCLR SRCLK RCLK OE SER QA VCC")
        ic("CD4017", f.dip(16), "Q5 Q1 Q0 Q2 Q6 Q7 Q3 VSS Q8 Q4 Q9 CO CLKINH CLK RESET VDD")
        ic("MAX232", f.dip(16), "C1+ V+ C1- C2+ C2- V- T2OUT R2IN R2OUT T2IN T1IN R1OUT R1IN T1OUT GND VCC")
        ic("MAX7219", f.dip(24), "DIN DIG0 DIG4 GND DIG6 DIG2 DIG3 DIG7 GND DIG5 DIG1 LOAD CLK SEGA SEGF SEGB SEGG ISET V+ SEGC SEGE SEGDP SEGD DOUT")
        ic("24C02", f.dip(8), "A0 A1 A2 GND SDA SCL WP VCC")
        ic("24LC256", f.dip(8), "A0 A1 A2 GND SDA SCL WP VCC")
        ic("DS1307", f.dip(8), "X1 X2 VBAT GND SDA SCL SQW VCC")
        ic("MCP3008", f.dip(16), "CH0 CH1 CH2 CH3 CH4 CH5 CH6 CH7 DGND CS DIN DOUT CLK AGND VREF VDD")
        ic("ULN2003A", f.dip(16), "1B 2B 3B 4B 5B 6B 7B GND COM 7C 6C 5C 4C 3C 2C 1C")
        ic("ULN2803A", f.dip(18), "1B 2B 3B 4B 5B 6B 7B 8B GND COM 8C 7C 6C 5C 4C 3C 2C 1C")
        ic("L293D", f.dip(16), "EN1 1A 1Y GND GND 2Y 2A VCC2 EN2 3A 3Y GND GND 4Y 4A VCC1")
        ic("ATmega328P", f.dip(28), "PC6 PD0 PD1 PD2 PD3 PD4 VCC GND PB6 PB7 PD5 PD6 PD7 PB0 PB1 PB2 PB3 PB4 PB5 AVCC AREF GND PC0 PC1 PC2 PC3 PC4 PC5")
        ic("ATmega8", f.dip(28), "PC6 PD0 PD1 PD2 PD3 PD4 VCC GND PB6 PB7 PD5 PD6 PD7 PB0 PB1 PB2 PB3 PB4 PB5 AVCC AREF GND PC0 PC1 PC2 PC3 PC4 PC5")
        val m32 = "PB0 PB1 PB2 PB3 PB4 PB5 PB6 PB7 RESET VCC GND XTAL2 XTAL1 PD0 PD1 PD2 PD3 PD4 PD5 PD6 PD7 PC0 PC1 PC2 PC3 PC4 PC5 PC6 PC7 AVCC GND AREF PA7 PA6 PA5 PA4 PA3 PA2 PA1 PA0"
        ic("ATmega16", f.dip(40, 15.24), m32)
        ic("ATmega32", f.dip(40, 15.24), m32)
        for (n in listOf("ATtiny85", "ATtiny13A")) ic(n, f.dip(8), "PB5 PB3 PB4 GND PB0 PB1 PB2 VCC")
        ic("PIC16F877A", f.dip(40, 15.24))
        ic("PIC16F84A", f.dip(18))
        ic("PIC12F675", f.dip(8))
        ic("STM32F103C8T6", f.dual("LQFP48-placeholder", 48, 0.5, 8.5, 7.0, 1.4, 0.3))
        out += part("LM317", IC, to220, 0x1C1C1C, listOf("ADJ", "OUT", "IN"), layout = reg)
        out += part("LM337", IC, to220, 0x1C1C1C, listOf("ADJ", "IN", "OUT"), layout = reg)
        for (n in listOf("LM7805", "LM7809", "LM7812")) out += part(n, IC, to220, 0x1C1C1C, listOf("IN", "GND", "OUT"), layout = reg)
        out += part("LM7905", IC, to220, 0x1C1C1C, listOf("GND", "IN", "OUT"), layout = reg)
        out += part("78L05", IC, to92, 0x111111, listOf("OUT", "GND", "IN"), layout = reg)
        for (n in listOf("AMS1117-3.3", "AMS1117-5.0", "LM1117-3.3")) out += part(n, IC, f.SOT223, 0x111111, listOf("GND", "OUT", "IN"), layout = reg)
        out += part("LM2596 Buck", IC, f.TO220_5, 0x1C1C1C, listOf("VIN", "OUT", "GND", "FB", "ON/OFF"),
            layout = Layout(left = listOf("VIN", "ON/OFF"), right = listOf("OUT", "FB"), bottom = listOf("GND")))

        // Optocouplers.
        out += part("PC817", OPTO, f.dip(4), 0x151515, listOf("A", "K", "E", "C"), OPTO_S)
        out += part("4N35", OPTO, f.dip(6), 0x151515, listOf("A", "K", "NC", "E", "C", "B"))
        out += part("MOC3021", OPTO, f.dip(6), 0x151515, listOf("A", "K", "NC", "MT", "SUB", "MT"))

        // Modules: outline placeholders, numbering must be checked.
        for ((name, pins, rows) in listOf(Triple("Arduino UNO", 32, 48.26), Triple("Arduino Nano", 30, 15.24),
            Triple("Raspberry Pi Pico", 40, 17.78), Triple("ESP8266 NodeMCU", 30, 22.86),
            Triple("ESP32 DevKit", 38, 22.86), Triple("ESP-12F", 16, 15.24), Triple("STM32 Blue Pill", 40, 22.86))) {
            val fp = f.dual("Module-${name.replace(' ', '-')}", pins, 2.54, rows, rows + 2.0, 3.0, 1.7, 1.0)
            out += part(name, MODULE, fp, 0x0E6655)
        }

        // Connectors.
        for (n in listOf(2, 3, 4, 5, 6, 8, 10, 16, 20)) {
            out += part("Pin Header 1x$n", CONNECTOR, f.inline("Header-1x$n", n, 2.54, n * 2.54, 2.54, 8.5, 1.7, 1.0), 0x111111, kind = HEADER)
        }
        for (n in listOf(4, 6, 8, 10, 15)) {
            out += part("Female Header 1x$n", CONNECTOR, f.inline("Socket-1x$n", n, 2.54, n * 2.54, 2.54, 8.5, 1.7, 1.0), 0x222222, kind = HEADER)
        }
        for (n in listOf(6, 10, 16, 20, 40)) {
            out += part("Pin Header 2x${n / 2}", CONNECTOR, f.dual("Header-2x${n / 2}", n, 2.54, 2.54, 5.08, 8.5, 1.7, 1.0), 0x111111)
        }
        for (n in 2..6) out += part("JST-XH $n-pin", CONNECTOR, f.inline("JST-XH-$n", n, 2.5, n * 2.5 + 2.4, 5.75, 7.0), 0xF5F5DC, kind = HEADER)
        for (n in 2..4) out += part("JST-PH $n-pin", CONNECTOR, f.inline("JST-PH-$n", n, 2.0, n * 2.0 + 3.0, 4.5, 6.0, 1.2, 0.7), 0xF5F5DC, kind = HEADER)
        for (n in 2..4) out += part("Screw Terminal $n-pin", CONNECTOR, f.inline("Terminal-5.08-$n", n, 5.08, n * 5.08, 7.6, 10.0, 2.6, 1.4), 0x1E8449, kind = HEADER)
        out += part("DC Barrel Jack", CONNECTOR, f.inline("DC-Jack", 3, 4.7, 14.0, 9.0, 11.0, 2.6, 1.6), 0x111111, kind = HEADER)
        out += part("USB Micro-B", CONNECTOR, f.inline("USB-MicroB-placeholder", 5, 0.65, 7.5, 5.0, 2.7, 0.4, 0.0), 0xAAB7B8, kind = HEADER)
        out += part("USB Type-C 6-pin", CONNECTOR, f.inline("USB-C-placeholder", 6, 1.0, 9.0, 7.3, 3.2, 0.6, 0.0), 0xAAB7B8, kind = HEADER)
        out += part("HDMI Type-A", CONNECTOR, f.inline("HDMI-placeholder", 19, 0.5, 15.0, 11.0, 6.0, 0.3, 0.0), 0xAAB7B8, kind = HEADER)

        // Crystals, relays, transformers.
        for (x in listOf("4MHz", "8MHz", "12MHz", "16MHz", "20MHz")) {
            out += part("Crystal $x", CRYSTAL, f.inline("HC-49S", 2, 4.88, 11.0, 4.7, 3.5, 1.5, 0.8), 0xBDC3C7, two, XTAL, value = x)
        }
        out += part("Crystal 32.768kHz", CRYSTAL, f.inline("Cylinder-3x8", 2, 1.27, 3.0, 3.0, 8.0, 0.9, 0.5), 0xBDC3C7, two, XTAL, shape = BodyShape.CYLINDER, value = "32.768kHz")
        for (v in listOf("5V", "12V", "24V")) out += part("Relay $v SPDT", RELAY, f.dual("Relay-placeholder", 6, 5.0, 12.0, 15.0, 15.5, 2.5, 1.3), 0x2874A6)
        for (v in listOf("6V", "9V", "12V", "24V")) out += part("Transformer 230V-$v", TRANSFORMER, f.dual("Transformer-placeholder", 4, 10.0, 25.0, 28.0, 24.0, 2.8, 1.5), 0x5D4037, kind = XFMR)

        // Sensors.
        fun sensor(name: String, pins: String, fp: Footprint? = null, kind: SymbolKind = BOX) {
            val list = pins.split(" ")
            out += part(name, SENSOR, fp ?: f.inline("Sensor-1x${list.size}", list.size, 2.54, 15.0, 8.0, 12.0, 1.7, 1.0), 0x2471A3, list, kind)
        }
        sensor("DHT11", "VCC DATA NC GND")
        sensor("DHT22", "VCC DATA NC GND")
        sensor("LM35DZ", "VS VOUT GND", to92)
        sensor("DS18B20", "GND DQ VDD", to92)
        sensor("TSOP38238 IR Receiver", "OUT GND VCC", to92)
        sensor("HC-SR04", "VCC TRIG ECHO GND")
        sensor("HC-SR501 PIR", "VCC OUT GND", f.inline("PIR-1x3", 3, 2.54, 32.0, 24.0, 18.0, 1.7, 1.0))
        sensor("MQ-2 Gas Module", "VCC GND DOUT AOUT")
        sensor("MPU6050 GY-521", "VCC GND SCL SDA XDA XCL AD0 INT")
        sensor("BMP280 4-pin Breakout", "VCC GND SCL SDA")
        out += part("LDR 5mm", SENSOR, f.inline("LDR-5mm", 2, 3.4, 5.0, 5.0, 2.0), 0xD35400, two, LDR, shape = BodyShape.CYLINDER, value = "LDR")

        // Displays.
        out += part("LCD 16x2", DISPLAY, f.inline("LCD1602-1x16", 16, 2.54, 80.0, 36.0, 12.0, 1.7, 1.0), 0x196F3D,
            "VSS VDD VO RS RW E D0 D1 D2 D3 D4 D5 D6 D7 A K".split(" "))
        out += part("LCD 20x4", DISPLAY, f.inline("LCD2004-1x16", 16, 2.54, 98.0, 60.0, 12.0, 1.7, 1.0), 0x196F3D,
            "VSS VDD VO RS RW E D0 D1 D2 D3 D4 D5 D6 D7 A K".split(" "))
        out += part("OLED 128x64 I2C", DISPLAY, f.inline("OLED-1x4", 4, 2.54, 27.0, 27.0, 4.0, 1.7, 1.0), 0x17202A) // VCC/GND order varies
        out += part("TM1637 4-digit", DISPLAY, f.inline("TM1637-1x4", 4, 2.54, 42.0, 24.0, 8.0, 1.7, 1.0), 0x7B241C, listOf("CLK", "DIO", "VCC", "GND"))
        for (type in listOf("Common Anode", "Common Cathode")) {
            out += part("7-Segment $type", DISPLAY, f.dual("7SEG-10", 10, 2.54, 15.24, 19.0, 8.0, 1.6, 0.9), 0x7B241C)
        }

        // Switches.
        out += part("Push Button 6x6", SWITCH, f.dual("Tact-6x6", 4, 6.5, 4.5, 6.0, 5.0, 1.8, 1.0), 0x333333)
        out += part("Push Button 12x12", SWITCH, f.dual("Tact-12x12", 4, 12.5, 5.0, 12.0, 7.3, 2.2, 1.3), 0x333333)
        out += part("Push Button 2-pin", SWITCH, f.inline("Push-2pin", 2, 5.0, 12.0, 12.0, 8.0, 2.2, 1.2), 0x333333, two, PUSH)
        out += part("Toggle Switch SPDT", SWITCH, f.inline("Toggle-1x3", 3, 4.7, 13.0, 8.0, 10.0, 2.5, 1.4), 0x566573, listOf("A", "COM", "B"), SPDT)
        out += part("Slide Switch SPDT", SWITCH, f.inline("Slide-1x3", 3, 2.54, 8.6, 3.7, 4.0), 0x566573, listOf("A", "COM", "B"), SPDT)
        for (n in listOf(1, 2, 4, 8)) out += part("DIP Switch $n-way", SWITCH, f.dip(n * 2), 0xC0392B)

        // Fuses, potentiometers, buzzers, sources, motors.
        for (a in listOf("500mA", "1A", "2A", "5A")) out += part("Fuse $a 5x20", MISC, f.inline("Fuse-5x20", 2, 22.0, 20.0, 5.0, 5.0, 2.8, 1.5), 0xD6EAF8, two, FUSE, value = a, prefix = "F")
        for (v in listOf("1k", "10k", "50k", "100k", "500k")) {
            out += part("Potentiometer $v", RESISTOR, f.inline("Pot-1x3", 3, 5.0, 16.0, 16.0, 10.0, 2.4, 1.3), 0x2C3E50, listOf("CCW", "WIPER", "CW"), POT, value = v, prefix = "RV")
        }
        for (n in listOf("Active Buzzer 5V", "Passive Buzzer")) {
            out += part(n, MISC, f.inline("Buzzer-12mm", 2, 7.6, 12.0, 12.0, 9.5), 0x101010, polar, BUZZER, shape = BodyShape.CYLINDER, value = n, prefix = "BZ")
        }
        out += part("Speaker 8 ohm", MISC, f.inline("Speaker-P5", 2, 5.0, 28.0, 28.0, 10.0, 2.2, 1.2), 0x222222, polar, BUZZER, shape = BodyShape.CYLINDER, value = "8R", prefix = "LS")
        out += part("Battery 9V", SOURCE, f.inline("Snap-9V", 2, 12.0, 26.0, 17.0, 48.0, 2.4, 1.2), 0x212F3C, polar, BATTERY, value = "9V", spice = "V {1} {2} DC 9")
        out += part("Battery AA 1.5V", SOURCE, f.inline("Holder-AA", 2, 50.0, 55.0, 15.0, 15.0, 2.4, 1.2), 0x1F618D, polar, BATTERY, value = "1.5V", spice = "V {1} {2} DC 1.5")
        out += part("Battery CR2032 3V", SOURCE, f.inline("Holder-CR2032", 2, 20.0, 21.0, 21.0, 5.0, 2.4, 1.2), 0xAAB7B8, polar, BATTERY, shape = BodyShape.CYLINDER, value = "3V", spice = "V {1} {2} DC 3")
        out += part("LiPo 3.7V", SOURCE, f.inline("JST-PH-2-LiPo", 2, 2.0, 7.0, 4.5, 6.0, 1.2, 0.7), 0xF5F5DC, polar, BATTERY, value = "3.7V", spice = "V {1} {2} DC 3.7")
        out += part("DC Motor", MOTOR, f.inline("Motor-P5", 2, 5.08, 25.0, 25.0, 20.0, 2.4, 1.3), 0xB0B5BA, two, MOTOR_S, shape = BodyShape.CYLINDER, value = "M")
        out += part("Vibration Motor", MOTOR, f.inline("Motor-P3", 2, 2.54, 10.0, 10.0, 3.5, 1.6, 0.9), 0xB0B5BA, two, MOTOR_S, shape = BodyShape.CYLINDER, value = "M")
        out += part("Fan 12V", MOTOR, f.inline("Fan-2pin", 2, 2.54, 40.0, 40.0, 10.0, 1.8, 1.0), 0x1C2833, two, MOTOR_S, value = "Fan")
        out += part("Servo SG90", MOTOR, f.inline("Servo-1x3", 3, 2.54, 23.0, 12.5, 22.0, 1.7, 1.0), 0x2E86C1, listOf("GND", "VCC", "SIG"))
        out += part("Stepper 28BYJ-48", MOTOR, f.inline("Stepper-1x5", 5, 2.54, 28.0, 28.0, 19.0, 1.7, 1.0), 0xB0B5BA)
        return out
    }
}
