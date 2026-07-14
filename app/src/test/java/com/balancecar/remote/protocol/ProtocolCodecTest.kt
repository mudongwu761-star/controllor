package com.balancecar.remote.protocol

import com.balancecar.remote.model.DriveCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolCodecTest {
    private val codec = ProtocolCodec()

    @Test
    fun legacyCommandMatchesCurrentFirmware() {
        assertEquals("front", codec.legacyDrive(DriveCommand.FORWARD).decodeToString())
        assertEquals("back", codec.legacyDrive(DriveCommand.BACKWARD).decodeToString())
        assertEquals("stop", codec.legacyDrive(DriveCommand.STOP).decodeToString())
    }

    @Test
    fun encodesV1ParameterWithoutLocaleComma() {
        val frame = codec.setParameter("balance.kp", 12.5f).decodeToString()
        assertTrue(frame.matches(Regex("V1\\|\\d+\\|PARAM\\|SET\\|balance\\.kp\\|12\\.5")))
        assertTrue(frame.toByteArray().size <= 128)
    }

    @Test
    fun encodesJumpCommands() {
        assertTrue(codec.prepareJump().decodeToString().matches(Regex("V1\\|\\d+\\|JUMP\\|PREPARE")))
        assertTrue(codec.cancelJump().decodeToString().matches(Regex("V1\\|\\d+\\|JUMP\\|CANCEL")))
    }

    @Test
    fun encodesAccelerationExtremaReset() {
        assertTrue(
            codec.resetAccelerationExtrema().decodeToString()
                .matches(Regex("V1\\|\\d+\\|IMU\\|RESET_G_EXTREMA")),
        )
    }

    @Test
    fun parsesAck() {
        val frame = codec.parse("V1|7|ACK|OK|applied") as IncomingFrame.Ack
        assertEquals(7, frame.sequence)
        assertTrue(frame.ok)
        assertEquals("applied", frame.message)
    }

    @Test
    fun parsesParameterValue() {
        val frame = codec.parse("V1|8|PARAM|VALUE|balance.kd|3.25") as IncomingFrame.Parameter
        assertEquals("balance.kd", frame.key)
        assertEquals(3.25f, frame.value)
    }

    @Test
    fun parsesTelemetry() {
        val frame = codec.parse(
            "V1|0|TEL|pitch=1.25;speed=-4.5;battery=11.7;pwm_a=120;pwm_b=-118;armed=1",
        ) as IncomingFrame.TelemetryFrame
        assertEquals(1.25f, frame.telemetry.pitchDeg)
        assertEquals(-4.5f, frame.telemetry.speed)
        assertEquals(11.7f, frame.telemetry.batteryV)
        assertEquals(120, frame.telemetry.pwmLeft)
        assertEquals(-118, frame.telemetry.pwmRight)
        assertTrue(frame.telemetry.armed == true)
    }

    @Test
    fun parsesCompactVisualTelemetry() {
        val frame = codec.parse(
            "V1|0|TEL|p=1.25;s=250;b=11.7;a=120;c=-118;r=1;q=1;n=42;t=1;l=-21;f=88;u=60;gn=0.245;gx=2.731;j=2",
        ) as IncomingFrame.TelemetryFrame
        assertTrue(frame.telemetry.cameraDataValid == true)
        assertEquals(42, frame.telemetry.cameraSequence)
        assertTrue(frame.telemetry.trackingActive == true)
        assertEquals(-21, frame.telemetry.lineErrorPixels)
        assertEquals(88, frame.telemetry.lineConfidence)
        assertEquals(0.245f, frame.telemetry.accelerationMinG)
        assertEquals(2.731f, frame.telemetry.accelerationMaxG)
        assertEquals(2, frame.telemetry.jumpState)
    }

    @Test
    fun rejectsOversizedFrameInsteadOfParsingTruncatedData() {
        val oversized = "V1|0|TEL|" + "x".repeat(128)
        assertTrue(codec.parse(oversized) is IncomingFrame.Unknown)
    }

    @Test
    fun rejectsUnknownFrame() {
        assertFalse(codec.parse("front") is IncomingFrame.Ack)
        assertTrue(codec.parse("front") is IncomingFrame.Unknown)
    }
}
