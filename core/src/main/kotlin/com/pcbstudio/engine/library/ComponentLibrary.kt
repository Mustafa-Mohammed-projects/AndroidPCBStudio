package com.pcbstudio.engine.library

import com.pcbstudio.domain.model.*
import com.pcbstudio.domain.model.Category.*
import kotlin.math.ceil

/** Plugin point: supply extra parts. */
fun interface ComponentProvider {
    fun components(): List<Component>
}

/** Built-in parts, generated from part families. */
object ComponentLibrary : ComponentProvider {
    private val builtIn: List<Component> by lazy { build() }

    override fun components(): List<Component> = builtIn

    /** Finds a part by id. */
    fun byId(id: String): Component? = builtIn.firstOrNull { it.id == id }

    /** Case-insensitive search over names and footprints, optionally limited to a category. */
    fun search(query: String, category: Category? = null): List<Component> = builtIn.filter {
        (category == null || it.category == category) &&
            (it.name.contains(query.trim(), true) || it.footprint.name.contains(query.trim(), true))
    }

    private fun symbol(footprint: Footprint, names: List<String>?): Symbol {
        val count = footprint.pads.size
        require(names == null || names.size == count) { "${footprint.name}: expected $count pin names" }
        val left = ceil(count / 2.0).toInt()
        val width = 10.16
        val height = (left + 1) * 2.54
        val pins = footprint.pads.mapIndexed { i, p ->
            val onLeft = i < left
            val row = if (onLeft) i else count - 1 - i
            // Offsets are multiples of 2.54 mm so pins always land on every editor grid.
            Pin(p.number, names?.get(i) ?: p.number, Point(if (onLeft) -7.62 else 7.62, (row - (left - 1) / 2) * 2.54))
        }
        return Symbol(width, height, pins)
    }

    private fun part(
        name: String, category: Category, footprint: Footprint, color: Int, pins: List<String>? = null,
        shape: BodyShape = BodyShape.BOX, spice: String? = null,
    ): Component {
        val id = "$name-${footprint.name}".lowercase().replace(Regex("[^a-z0-9.]+"), "-").trim('-')
        // A search link, so no unverified datasheet addresses are shipped.
        val query = java.net.URLEncoder.encode("$name datasheet", "UTF-8")
        return Component(id, "$name (${footprint.name})", category, symbol(footprint, pins), footprint,
            Model3D(shape, color), "https://duckduckgo.com/?q=$query", spice, pins != null)
    }

    private fun build(): List<Component> {
        val out = mutableListOf<Component>()
        val f = Footprints
        val two = listOf("1", "2")
        val polar = listOf("+", "-")
        val diodePins = listOf("A", "K")

        // Resistors: common values in every chip size and axial.
        val axial = f.inline("Axial-10.16", 2, 10.16, 6.3, 2.4, 2.4)
        val values = listOf("10" to "10", "100" to "100", "220" to "220", "330" to "330", "470" to "470",
            "1k" to "1k", "2.2k" to "2.2k", "4.7k" to "4.7k", "10k" to "10k", "22k" to "22k",
            "47k" to "47k", "100k" to "100k", "1M" to "1MEG")
        for (fp in listOf(f.R0402, f.R0603, f.R0805, f.R1206, axial)) for ((label, spice) in values) {
            out += part("Resistor $label", RESISTOR, fp, 0x222222, two, spice = "R {1} {2} $spice")
        }

        // Capacitors.
        for (fp in listOf(f.R0402, f.R0603, f.R0805)) {
            for ((label, spice) in listOf("22pF" to "22p", "100pF" to "100p", "1nF" to "1n", "10nF" to "10n",
                "100nF" to "100n", "1uF" to "1u", "10uF" to "10u")) {
                out += part("Ceramic Capacitor $label", CAPACITOR, fp, 0xB8860B, two, spice = "C {1} {2} $spice")
            }
        }
        for (uf in listOf(1, 10, 47, 100, 220, 470, 1000)) {
            val big = uf >= 470
            val fp = f.inline(if (big) "Radial-D10" else "Radial-D6.3", 2, if (big) 5.0 else 2.5,
                if (big) 10.0 else 6.3, if (big) 10.0 else 6.3, if (big) 16.0 else 11.0)
            out += part("Electrolytic Capacitor ${uf}uF", CAPACITOR, fp, 0x1F3A93, polar, BodyShape.CYLINDER, "C {1} {2} ${uf}u")
        }
        for (uf in listOf(1, 10, 47)) {
            out += part("Tantalum Capacitor ${uf}uF", CAPACITOR, f.chip("Tantalum-A", 2.8, 1.5, 3.2, 1.6, 1.6),
                0xD4A017, polar, spice = "C {1} {2} ${uf}u")
        }
        for (nf in listOf(10, 100, 470)) {
            out += part("Film Capacitor ${nf}nF", CAPACITOR, f.inline("Film-P5", 2, 5.0, 7.2, 2.5, 6.5),
                0xA93226, two, spice = "C {1} {2} ${nf}n")
        }

        // Inductors.
        for (uh in listOf(1, 10, 22, 47, 100)) {
            out += part("Inductor ${uh}uH", INDUCTOR, f.chip("SMD-L-4x4", 3.4, 1.8, 4.0, 4.0, 2.0), 0x444444, two, spice = "L {1} {2} ${uh}u")
            out += part("Radial Inductor ${uh}uH", INDUCTOR, f.inline("L-Radial-P5", 2, 5.0, 8.0, 8.0, 9.0),
                0x2E4053, two, BodyShape.CYLINDER, "L {1} {2} ${uh}u")
        }
        for (uh in listOf(100, 330)) {
            out += part("Toroidal Inductor ${uh}uH", INDUCTOR, f.inline("Toroid-P10", 2, 10.16, 14.0, 14.0, 7.0, 2.4, 1.2),
                0x6E5A1E, two, BodyShape.CYLINDER, "L {1} {2} ${uh}u")
        }

        // Diodes and LEDs.
        val do35 = f.inline("DO-35", 2, 7.62, 4.0, 1.9, 1.9)
        val do41 = f.inline("DO-41", 2, 10.16, 5.2, 2.7, 2.7, 2.2, 1.1)
        out += part("1N4148", DIODE, do35, 0xC0392B, diodePins, spice = "D {A} {K} IS=2.52n N=1.752")
        for (n in listOf("1N4001", "1N4004", "1N4007", "1N5819", "1N5822")) {
            out += part(n, DIODE, do41, 0x111111, diodePins, spice = "D {A} {K}")
        }
        for (v in listOf("3.3V", "5.1V", "9.1V", "12V")) out += part("Zener $v", DIODE, do35, 0x884400, diodePins)
        for ((color, rgb) in listOf("Red" to 0xE74C3C, "Green" to 0x2ECC71, "Blue" to 0x3498DB, "Yellow" to 0xF1C40F, "White" to 0xF4F6F7)) {
            out += part("LED $color 5mm", DIODE, f.inline("LED-5mm", 2, 2.54, 5.0, 5.0, 8.5), rgb, diodePins, BodyShape.CYLINDER)
            out += part("LED $color SMD", DIODE, f.R0805, rgb, diodePins)
        }
        out += part("Bridge Rectifier DB107", DIODE, f.dip(4), 0x111111)

        // Transistors. TO-92 pin order differs between makers and prefixes.
        val to92 = f.inline("TO-92", 3, 2.54, 4.8, 3.8, 4.8, 1.5, 0.8)
        val to220 = f.inline("TO-220", 3, 2.54, 10.0, 4.5, 15.0, 1.9, 1.2)
        for (n in listOf("BC547", "BC557")) out += part(n, TRANSISTOR, to92, 0x111111, listOf("C", "B", "E"))
        for (n in listOf("2N3904", "2N3906", "PN2222A")) out += part(n, TRANSISTOR, to92, 0x111111, listOf("E", "B", "C"))
        out += part("2N2222", TRANSISTOR, to92, 0x111111) // pin order depends on package and maker
        out += part("2N7000", TRANSISTOR, to92, 0x111111, listOf("S", "G", "D"))
        for (n in listOf("IRF540N", "IRFZ44N", "IRF9540N", "IRLZ44N")) out += part(n, TRANSISTOR, to220, 0x1C1C1C, listOf("G", "D", "S"))
        for (n in listOf("TIP120", "TIP122", "TIP31C")) out += part(n, TRANSISTOR, to220, 0x1C1C1C, listOf("B", "C", "E"))

        // ICs with standard DIP pinouts.
        fun ic(name: String, fp: Footprint, pins: String? = null) {
            out += part(name, IC, fp, 0x151515, pins?.split(" "))
        }
        ic("NE555", f.dip(8), "GND TRIG OUT RESET CTRL THRES DISCH VCC")
        ic("NE555D", f.soic(8), "GND TRIG OUT RESET CTRL THRES DISCH VCC")
        ic("LM741", f.dip(8), "OFS1 IN- IN+ V- OFS2 OUT V+ NC")
        ic("LM386", f.dip(8), "GAIN IN- IN+ GND OUT VS BYPASS GAIN8")
        ic("LM358", f.dip(8), "OUT1 IN1- IN1+ GND IN2+ IN2- OUT2 VCC")
        ic("LM324", f.dip(14), "OUT1 IN1- IN1+ VCC IN2+ IN2- OUT2 OUT3 IN3- IN3+ GND IN4+ IN4- OUT4")
        val quad = "1A 1B 1Y 2A 2B 2Y GND 3Y 3A 3B 4Y 4A 4B VCC"
        for (n in listOf("74HC00", "74HC08", "74HC32", "74HC86")) ic(n, f.dip(14), quad)
        ic("74HC02", f.dip(14), "1Y 1A 1B 2Y 2A 2B GND 3A 3B 3Y 4A 4B 4Y VCC")
        ic("74HC04", f.dip(14), "1A 1Y 2A 2Y 3A 3Y GND 4Y 4A 5Y 5A 6Y 6A VCC")
        ic("74HC14", f.dip(14), "1A 1Y 2A 2Y 3A 3Y GND 4Y 4A 5Y 5A 6Y 6A VCC")
        ic("74HC595", f.dip(16), "QB QC QD QE QF QG QH GND QH' SRCLR SRCLK RCLK OE SER QA VCC")
        for (n in listOf("74HC74", "74HC138", "74HC164", "74HC165", "74HC245")) {
            ic(n, f.dip(when (n) { "74HC74", "74HC164" -> 14; "74HC245" -> 20; else -> 16 }))
        }
        ic("ULN2003A", f.dip(16), "1B 2B 3B 4B 5B 6B 7B GND COM 7C 6C 5C 4C 3C 2C 1C")
        ic("L293D", f.dip(16), "EN1 1A 1Y GND GND 2Y 2A VCC2 EN2 3A 3Y GND GND 4Y 4A VCC1")
        ic("ATmega328P", f.dip(28), "PC6 PD0 PD1 PD2 PD3 PD4 VCC GND PB6 PB7 PD5 PD6 PD7 PB0 " +
            "PB1 PB2 PB3 PB4 PB5 AVCC AREF GND PC0 PC1 PC2 PC3 PC4 PC5")
        ic("ATtiny85", f.dip(8), "PB5 PB3 PB4 GND PB0 PB1 PB2 VCC")
        ic("STM32F103C8T6", f.dual("LQFP48-placeholder", 48, 0.5, 8.5, 7.0, 1.4, 0.3))
        out += part("LM317", IC, to220, 0x1C1C1C, listOf("ADJ", "OUT", "IN"))
        for (n in listOf("LM7805", "LM7809", "LM7812")) out += part(n, IC, to220, 0x1C1C1C, listOf("IN", "GND", "OUT"))
        out += part("LM7905", IC, to220, 0x1C1C1C, listOf("GND", "IN", "OUT"))

        // Modules: outline placeholders, numbering must be checked.
        for ((name, pins, rows) in listOf(Triple("Arduino UNO", 32, 48.26), Triple("Arduino Nano", 30, 15.24),
            Triple("Raspberry Pi Pico", 40, 17.78), Triple("ESP8266 NodeMCU", 30, 22.86),
            Triple("ESP32 DevKit", 38, 22.86), Triple("ESP-12F", 16, 15.24))) {
            val fp = f.dual("Module-${name.replace(' ', '-')}", pins, 2.54, rows, rows + 2.0, 3.0, 1.7, 1.0)
            out += part(name, MODULE, fp, 0x0E6655)
        }

        // Connectors.
        for (n in listOf(2, 3, 4, 5, 6, 8, 10, 16, 20)) {
            out += part("Pin Header 1x$n", CONNECTOR, f.inline("Header-1x$n", n, 2.54, n * 2.54, 2.54, 8.5, 1.7, 1.0), 0x111111)
        }
        for (n in listOf(6, 10, 16, 20, 40)) {
            out += part("Pin Header 2x${n / 2}", CONNECTOR, f.dual("Header-2x${n / 2}", n, 2.54, 2.54, 5.08, 8.5, 1.7, 1.0), 0x111111)
        }
        for (n in 2..6) out += part("JST-XH $n-pin", CONNECTOR, f.inline("JST-XH-$n", n, 2.5, n * 2.5 + 2.4, 5.75, 7.0), 0xF5F5DC)
        for (n in 2..4) out += part("Screw Terminal $n-pin", CONNECTOR, f.inline("Terminal-5.08-$n", n, 5.08, n * 5.08, 7.6, 10.0, 2.6, 1.4), 0x1E8449)
        out += part("USB Micro-B", CONNECTOR, f.inline("USB-MicroB-placeholder", 5, 0.65, 7.5, 5.0, 2.7, 0.4, 0.0), 0xAAB7B8)
        out += part("USB Type-C 6-pin", CONNECTOR, f.inline("USB-C-placeholder", 6, 1.0, 9.0, 7.3, 3.2, 0.6, 0.0), 0xAAB7B8)
        out += part("HDMI Type-A", CONNECTOR, f.inline("HDMI-placeholder", 19, 0.5, 15.0, 11.0, 6.0, 0.3, 0.0), 0xAAB7B8)

        // Crystals, relays, transformers.
        for (x in listOf("8MHz", "12MHz", "16MHz", "20MHz")) {
            out += part("Crystal $x", CRYSTAL, f.inline("HC-49S", 2, 4.88, 11.0, 4.7, 3.5, 1.5, 0.8), 0xBDC3C7, two)
        }
        out += part("Crystal 32.768kHz", CRYSTAL, f.inline("Cylinder-3x8", 2, 1.27, 3.0, 3.0, 8.0, 0.9, 0.5), 0xBDC3C7, two, BodyShape.CYLINDER)
        for (v in listOf("5V", "12V", "24V")) out += part("Relay $v SPDT", RELAY, f.dual("Relay-placeholder", 6, 5.0, 12.0, 15.0, 15.5, 2.5, 1.3), 0x2874A6)
        for (v in listOf("6V", "9V", "12V", "24V")) out += part("Transformer 230V-$v", TRANSFORMER, f.dual("Transformer-placeholder", 4, 10.0, 25.0, 28.0, 24.0, 2.8, 1.5), 0x5D4037)

        // Sensors.
        fun sensor(name: String, pins: String, fp: Footprint? = null) {
            val list = pins.split(" ")
            out += part(name, SENSOR, fp ?: f.inline("Sensor-1x${list.size}", list.size, 2.54, 15.0, 8.0, 12.0, 1.7, 1.0), 0x2471A3, list)
        }
        sensor("DHT11", "VCC DATA NC GND")
        sensor("LM35DZ", "VS VOUT GND", to92)
        sensor("HC-SR04", "VCC TRIG ECHO GND")
        out += part("PIR HC-SR501", SENSOR, f.inline("PIR-1x3", 3, 2.54, 32.0, 24.0, 18.0, 1.7, 1.0), 0xECF0F1)
        out += part("LDR 5mm", SENSOR, f.inline("LDR-5mm", 2, 3.4, 5.0, 5.0, 2.0), 0xD35400, two, BodyShape.CYLINDER)

        // Displays.
        out += part("LCD 16x2", DISPLAY, f.inline("LCD1602-1x16", 16, 2.54, 80.0, 36.0, 12.0, 1.7, 1.0), 0x196F3D,
            "VSS VDD VO RS RW E D0 D1 D2 D3 D4 D5 D6 D7 A K".split(" "))
        out += part("OLED 128x64 I2C", DISPLAY, f.inline("OLED-1x4", 4, 2.54, 27.0, 27.0, 4.0, 1.7, 1.0), 0x17202A) // VCC/GND order varies
        for (type in listOf("Common Anode", "Common Cathode")) {
            out += part("7-Segment $type", DISPLAY, f.dual("7SEG-10", 10, 2.54, 15.24, 19.0, 8.0, 1.6, 0.9), 0x7B241C)
        }

        // Switches.
        out += part("Push Button 6x6", SWITCH, f.dual("Tact-6x6", 4, 6.5, 4.5, 6.0, 5.0, 1.8, 1.0), 0x333333)
        out += part("Push Button 12x12", SWITCH, f.dual("Tact-12x12", 4, 12.5, 5.0, 12.0, 7.3, 2.2, 1.3), 0x333333)
        out += part("Toggle Switch SPDT", SWITCH, f.inline("Toggle-1x3", 3, 4.7, 13.0, 8.0, 10.0, 2.5, 1.4), 0x566573)
        out += part("Slide Switch SPDT", SWITCH, f.inline("Slide-1x3", 3, 2.54, 8.6, 3.7, 4.0), 0x566573)
        for (n in listOf(1, 2, 4, 8)) out += part("DIP Switch $n-way", SWITCH, f.dip(n * 2), 0xC0392B)

        // Fuses, potentiometers, buzzers.
        for (a in listOf("500mA", "1A", "2A", "5A")) out += part("Fuse $a 5x20", MISC, f.inline("Fuse-5x20", 2, 22.0, 20.0, 5.0, 5.0, 2.8, 1.5), 0xD6EAF8, two)
        for (v in listOf("1k", "10k", "50k", "100k", "500k")) {
            out += part("Potentiometer $v", MISC, f.inline("Pot-1x3", 3, 5.0, 16.0, 16.0, 10.0, 2.4, 1.3), 0x2C3E50, listOf("CCW", "WIPER", "CW"))
        }
        for (n in listOf("Active Buzzer 5V", "Passive Buzzer")) {
            out += part(n, MISC, f.inline("Buzzer-12mm", 2, 7.6, 12.0, 12.0, 9.5), 0x101010, polar, BodyShape.CYLINDER)
        }
        return out
    }
}
