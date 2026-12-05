package com.pcbstudio.engine

import com.pcbstudio.domain.model.*
import com.pcbstudio.domain.usecase.DesignUseCases
import com.pcbstudio.engine.library.ComponentLibrary
import com.pcbstudio.engine.schematic.Schematic
import com.pcbstudio.engine.spice.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI

class Round8Test {
    private fun dc(v: Double) = Element.VoltageSource("a", "0") { v }
    private fun src(node: String, v: Double) = Element.VoltageSource(node, "0") { v }

    // ---- AC ----------------------------------------------------------------------------------------------------------

    @Test fun rcLowPassHasMinus3dbAtTheCornerFrequency() {
        val r = 1000.0; val c = 1.0 / (2 * PI * r * 1000.0)
        val sim = SpiceSimulator(listOf(
            Element.VoltageSource("in", "0", 1000.0) { 0.0 },
            Element.Resistor("in", "out", r), Element.Capacitor("out", "0", c),
        ))
        val pts = sim.ac(listOf(10.0, 1000.0, 100_000.0))
        assertEquals(1.0, pts[0].magnitude.getValue("out"), 0.01)
        assertEquals(1 / Math.sqrt(2.0), pts[1].magnitude.getValue("out"), 0.001)
        assertEquals(-45.0, pts[1].phaseDeg.getValue("out"), 0.1)
        assertEquals(-3.01, pts[1].db("out"), 0.02)
        assertTrue(pts[2].magnitude.getValue("out") < 0.02)
        assertEquals(1.0, pts[1].magnitude.getValue("in"), 1e-9)
    }

    @Test fun sweepIsLogarithmic() {
        val f = SpiceSimulator(emptyList()).sweep(10.0, 100_000.0, 10)
        assertEquals(41, f.size)
        assertEquals(10.0, f.first(), 1e-9); assertEquals(100_000.0, f.last(), 1e-6)
        assertEquals(f[10] / f[0], 10.0, 1e-9)
        assertThrows(IllegalArgumentException::class.java) { SpiceSimulator(emptyList()).sweep(0.0, 10.0) }
    }

    @Test fun acNeedsASource() {
        assertThrows(SimulationException::class.java) { SpiceSimulator(listOf(Element.Resistor("a", "0", 1.0))).ac(listOf(1.0)) }
    }

    // ---- transistors -----------------------------------------------------------------------------------------------------

    private fun npnStage(vin: Double, rb: Double) = SpiceSimulator(listOf(
        src("vcc", 5.0), src("in", vin),
        Element.Resistor("vcc", "c", 1000.0), Element.Resistor("in", "b", rb),
        Element.Bjt("c", "b", "0", betaF = 200.0),
    )).dcOperatingPoint()

    @Test fun npnSwitchSaturatesAndCutsOff() {
        val on = npnStage(5.0, 10_000.0)
        assertTrue(on.getValue("c") < 0.3)
        assertEquals(0.75, on.getValue("b"), 0.1)
        val off = npnStage(0.0, 10_000.0)
        assertEquals(5.0, off.getValue("c"), 0.01)
    }

    @Test fun npnAmplifiesInTheActiveRegion() {
        val v = SpiceSimulator(listOf(
            src("vcc", 10.0), Element.Resistor("vcc", "c", 1000.0), Element.Resistor("vcc", "b", 1_000_000.0),
            Element.Bjt("c", "b", "0", betaF = 200.0),
        )).dcOperatingPoint()
        // Ib = (10 - 0.65) / 1M, Ic = 200 * Ib = 1.87 mA -> Vc = 8.1 V
        assertEquals(8.1, v.getValue("c"), 0.3)
    }

    @Test fun pnpSwitchesTheHighSide() {
        val v = SpiceSimulator(listOf(
            src("vcc", 5.0), src("in", 0.0),
            Element.Resistor("in", "b", 10_000.0), Element.Resistor("c", "0", 1000.0),
            Element.Bjt("c", "b", "vcc", pnp = true, betaF = 150.0),
        )).dcOperatingPoint()
        assertTrue(v.getValue("c") > 4.5)
    }

    @Test fun mosfetConductsAboveThreshold() {
        fun vd(vg: Double) = SpiceSimulator(listOf(
            src("vdd", 10.0), src("g", vg), Element.Resistor("vdd", "d", 1000.0),
            Element.Mosfet("d", "g", "0", vth = 2.0, kp = 0.01),
        )).dcOperatingPoint().getValue("d")
        assertEquals(10.0, vd(1.0), 0.01)
        assertTrue(vd(5.0) < 5.0)
        assertTrue(vd(8.0) < vd(5.0))
        // Sat: Id = 5mA * ... check against hand calculation for vg = 3 (saturation): Id = 0.005 * 1 = 5 mA -> Vd = 5 V
        assertEquals(5.0, vd(3.0), 0.05)
    }

    @Test fun pmosHighSideSwitch() {
        val v = SpiceSimulator(listOf(
            src("vdd", 10.0), src("g", 0.0), Element.Resistor("d", "0", 1000.0),
            Element.Mosfet("d", "g", "vdd", pmos = true, vth = 2.0, kp = 0.05),
        )).dcOperatingPoint()
        assertTrue(v.getValue("d") > 8.0)
    }

    @Test fun commonEmitterTransientInvertsTheSignal() {
        val sim = SpiceSimulator(listOf(
            src("vcc", 10.0), Element.Resistor("vcc", "c", 4700.0), Element.Resistor("vcc", "b", 1_000_000.0),
            Element.Bjt("c", "b", "0", betaF = 200.0),
            Element.VoltageSource("sig", "0", 1000.0) { t -> 0.01 * Math.sin(2 * PI * 1000.0 * t) },
            Element.Capacitor("sig", "b", 1e-6, initialVolts = -0.65),
        ))
        val s = sim.transient(0.004, 2e-6)
        val late = s.filter { it.time > 0.002 }
        val vb = late.map { it.volts.getValue("b") }; val vc = late.map { it.volts.getValue("c") }
        assertTrue(vc.max() - vc.min() > 0.2)
        // Inverting: collector is highest when the base is lowest.
        assertTrue(vb.indexOf(vb.min()).let { i -> vc[i] > vc.average() })
    }

    // ---- op-amps -------------------------------------------------------------------------------------------------------------

    private fun invAmp(vin: Double) = SpiceSimulator(listOf(
        src("vp", 12.0), src("vn", -12.0), src("in", vin),
        Element.Resistor("in", "m", 1000.0), Element.Resistor("m", "out", 10_000.0),
        Element.OpAmp("out", "0", "m", "vp", "vn"),
    ))

    @Test fun invertingAmplifierHasGainMinusTen() {
        assertEquals(-5.0, invAmp(0.5).dcOperatingPoint().getValue("out"), 0.01)
        assertEquals(5.0, invAmp(-0.5).dcOperatingPoint().getValue("out"), 0.01)
    }

    @Test fun opAmpSaturatesNearTheRails() {
        val out = invAmp(2.0).dcOperatingPoint().getValue("out")
        assertEquals(-10.5, out, 0.2)
    }

    @Test fun voltageFollower() {
        val v = SpiceSimulator(listOf(
            src("vp", 5.0), src("in", 2.0), Element.OpAmp("out", "in", "out", "vp", "0"), Element.Resistor("out", "0", 10_000.0),
        )).dcOperatingPoint()
        assertEquals(2.0, v.getValue("out"), 0.01)
    }

    @Test fun comparatorSwitchesBetweenRails() {
        fun out(vin: Double) = SpiceSimulator(listOf(
            src("vp", 5.0), src("in", vin), src("ref", 2.5), Element.OpAmp("out", "in", "ref", "vp", "0"),
            Element.Resistor("out", "0", 10_000.0),
        )).dcOperatingPoint().getValue("out")
        assertTrue(out(3.0) > 3.4)
        assertTrue(out(2.0) < 1.6)
    }

    @Test fun opAmpBandwidthShowsInAc() {
        val sim = SpiceSimulator(listOf(
            Element.VoltageSource("in", "0", 1000.0) { 0.0 },
            src("vp", 12.0), src("vn", -12.0),
            Element.Resistor("in", "m", 1000.0), Element.Resistor("m", "out", 10_000.0),
            Element.OpAmp("out", "0", "m", "vp", "vn", gbw = 1e6),
        ))
        val pts = sim.ac(listOf(100.0, 91_000.0, 10_000_000.0))
        assertEquals(10.0, pts[0].magnitude.getValue("out"), 0.1)
        // Closed-loop gain 11 (noise gain) -> corner near 1 MHz / 11 = 91 kHz: -3 dB.
        assertEquals(10 / Math.sqrt(2.0), pts[1].magnitude.getValue("out"), 0.5)
        assertTrue(pts[2].magnitude.getValue("out") < 1.5)
    }

    // ---- from the schematic ----------------------------------------------------------------------------------------------------

    @Test fun opAmpFollowerFromTheSchematic() {
        val lm358 = ComponentLibrary.search("LM358").first()
        var s = Schematic().addPart(lm358.id, "U", Point(0.0, 0.0))
        var d = Design(s)
        val pins = DesignUseCases.pinPositions(d)
        fun label(pin: String, name: String) { d = d.copy(schematic = d.schematic.addLabel(pins.getValue("U1.$pin"), name)) }
        label("8", "VCC"); label("4", "GND"); label("1", "OUT"); label("2", "OUT"); label("3", "2V")
        val net = SpiceNetlist.build(d)
        assertTrue(net.problems.toString(), net.problems.isEmpty())
        assertEquals(2, net.elements.count { it is Element.OpAmp })
        val v = SpiceSimulator(net.elements).dcOperatingPoint()
        assertEquals(2.0, v.getValue("OUT"), 0.02)
    }

    @Test fun libraryTransistorsAndOpAmpsAreSimulatable() {
        for (name in listOf("2N3904", "BC557", "2N7000", "IRF9540N", "TIP120", "LM741", "TL072", "LM324")) {
            val c = ComponentLibrary.search(name).firstOrNull { it.name.startsWith(name) }
            assertNotNull(name, c)
            assertNotNull("$name has no model", c!!.spiceModel)
        }
    }
}
