package com.alti.android

import com.alti.android.data.AltitudeMath
import com.alti.android.model.AltitudeUnit
import com.alti.android.model.CoordinateFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class AltitudeMathTest {
    @Test
    fun standardSeaLevelPressureYieldsZeroAltitude() {
        val altitude = AltitudeMath.barometricAltitudeMeters(1013.25, 1013.25)
        assertNotNull(altitude)
        assertEquals(0.0, altitude!!, 0.01)
    }

    @Test
    fun barometricAltitudeAndQnhInferenceRoundTrip() {
        val knownAltitude = 1480.0
        val trueQnh = 1018.4
        val pressure = trueQnh * (1.0 - knownAltitude / 44330.0).pow(5.255)

        val computedAlt = AltitudeMath.barometricAltitudeMeters(pressure, trueQnh)!!
        assertEquals(knownAltitude, computedAlt, 0.5)

        val inferredQnh = AltitudeMath.inferredSeaLevelPressureHPa(pressure, knownAltitude)!!
        assertEquals(trueQnh, inferredQnh, 0.05)
    }

    @Test
    fun unitConversionsMetersAndFeet() {
        val feet = AltitudeUnit.FEET.convertFromMeters(1000.0)
        assertEquals(3280.84, feet, 0.05)
        assertEquals(1000.0, AltitudeUnit.FEET.toMeters(feet), 0.01)
    }

    @Test
    fun coordinateDmsAndCardinalDirections() {
        val dms = CoordinateFormat.DMS.format(39.9042, 116.4074)
        assertTrue(dms.contains("39°54′"))
        assertTrue(dms.contains("N"))
        assertTrue(dms.contains("116°24′"))
        assertTrue(dms.contains("E"))

        assertEquals("北", AltitudeMath.cardinalDirection(0.0))
        assertEquals("东", AltitudeMath.cardinalDirection(90.0))
        assertEquals("南", AltitudeMath.cardinalDirection(180.0))
        assertEquals("西", AltitudeMath.cardinalDirection(270.0))
        assertEquals("西北", AltitudeMath.cardinalDirection(315.0))
    }
}
