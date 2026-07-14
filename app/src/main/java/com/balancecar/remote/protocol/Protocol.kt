package com.balancecar.remote.protocol

import com.balancecar.remote.model.DriveCommand
import com.balancecar.remote.model.Telemetry
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

private const val MAX_FRAME_BYTES = 128

sealed interface IncomingFrame {
    val sequence: Int

    data class Ack(
        override val sequence: Int,
        val ok: Boolean,
        val message: String,
    ) : IncomingFrame

    data class Parameter(
        override val sequence: Int,
        val key: String,
        val value: Float,
    ) : IncomingFrame

    data class TelemetryFrame(
        override val sequence: Int,
        val telemetry: Telemetry,
    ) : IncomingFrame

    data class Unknown(
        override val sequence: Int,
        val raw: String,
    ) : IncomingFrame
}

class ProtocolCodec {
    private val nextSequence = AtomicInteger(1)

    fun legacyDrive(command: DriveCommand): ByteArray = command.legacyText.toByteArray(Charsets.UTF_8)

    fun drive(command: DriveCommand): ByteArray =
        frame(sequence(), "CMD", "MOVE", command.v1Value)

    fun arm(): ByteArray = frame(sequence(), "SYS", "ARM")

    fun disarm(): ByteArray = frame(sequence(), "SYS", "DISARM")

    fun ping(): ByteArray = frame(sequence(), "SYS", "PING")

    fun prepareJump(): ByteArray = frame(sequence(), "JUMP", "PREPARE")

    fun cancelJump(): ByteArray = frame(sequence(), "JUMP", "CANCEL")

    fun resetAccelerationExtrema(): ByteArray = frame(sequence(), "IMU", "RESET_G_EXTREMA")

    fun getAllParameters(): ByteArray = frame(sequence(), "PARAM", "GET", "ALL")

    fun getParameter(key: String): ByteArray = frame(sequence(), "PARAM", "GET", checkedToken(key))

    fun setParameter(key: String, value: Float): ByteArray =
        frame(sequence(), "PARAM", "SET", checkedToken(key), formatFloat(value))

    fun saveParameters(): ByteArray = frame(sequence(), "PARAM", "SAVE")

    fun restoreParameters(): ByteArray = frame(sequence(), "PARAM", "DEFAULTS")

    fun parse(bytes: ByteArray): IncomingFrame = parse(bytes.toString(Charsets.UTF_8))

    fun parse(text: String): IncomingFrame {
        val raw = text.trim()
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_FRAME_BYTES) {
            return IncomingFrame.Unknown(0, raw)
        }
        val parts = raw.split('|')
        if (parts.size < 4 || parts[0] != "V1") return IncomingFrame.Unknown(0, raw)
        val sequence = parts[1].toIntOrNull() ?: 0

        return when {
            parts[2] == "ACK" -> IncomingFrame.Ack(
                sequence = sequence,
                ok = parts[3] == "OK",
                message = parts.drop(4).joinToString("|").ifBlank { parts[3] },
            )

            parts.size >= 6 && parts[2] == "PARAM" && parts[3] == "VALUE" -> {
                val value = parts[5].toFloatOrNull()
                if (value == null) IncomingFrame.Unknown(sequence, raw)
                else IncomingFrame.Parameter(sequence, parts[4], value)
            }

            parts[2] == "TEL" -> IncomingFrame.TelemetryFrame(
                sequence,
                parseTelemetry(parts.drop(3).joinToString("|"), raw),
            )

            else -> IncomingFrame.Unknown(sequence, raw)
        }
    }

    private fun parseTelemetry(payload: String, raw: String): Telemetry {
        val fields = payload.split(';').mapNotNull { field ->
            val separator = field.indexOf('=')
            if (separator <= 0) null else field.substring(0, separator) to field.substring(separator + 1)
        }.toMap()

        return Telemetry(
            pitchDeg = (fields["p"] ?: fields["pitch"])?.toFloatOrNull(),
            speed = (fields["s"] ?: fields["speed"])?.toFloatOrNull(),
            batteryV = (fields["b"] ?: fields["battery"])?.toFloatOrNull(),
            pwmLeft = (fields["a"] ?: fields["pwm_a"])?.toIntOrNull(),
            pwmRight = (fields["c"] ?: fields["pwm_b"])?.toIntOrNull(),
            armed = (fields["r"] ?: fields["armed"])?.let { it == "1" || it.equals("true", ignoreCase = true) },
            cameraDataValid = fields["q"]?.let { it == "1" || it.equals("true", ignoreCase = true) },
            cameraSequence = fields["n"]?.toIntOrNull(),
            trackingActive = (fields["t"] ?: fields["track"])?.let { it == "1" || it.equals("true", ignoreCase = true) },
            lineErrorPixels = (fields["l"] ?: fields["line"])?.toIntOrNull(),
            lineConfidence = (fields["f"] ?: fields["conf"])?.toIntOrNull(),
            trackingTurnTarget = (fields["u"] ?: fields["ta"])?.toIntOrNull(),
            accelerationMinG = fields["gn"]?.toFloatOrNull(),
            accelerationMaxG = fields["gx"]?.toFloatOrNull(),
            jumpState = fields["j"]?.toIntOrNull(),
            raw = raw,
        )
    }

    private fun sequence(): Int = nextSequence.getAndUpdate { current ->
        if (current >= 65535) 1 else current + 1
    }

    private fun frame(sequence: Int, vararg tokens: String): ByteArray {
        val text = buildString {
            append("V1|")
            append(sequence)
            tokens.forEach {
                append('|')
                append(checkedToken(it))
            }
        }
        val bytes = text.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_FRAME_BYTES) { "消息超过 $MAX_FRAME_BYTES 字节" }
        return bytes
    }

    private fun checkedToken(value: String): String {
        require(value.isNotBlank()) { "协议字段不能为空" }
        require(value.none { it == '|' || it == ';' || it == '\n' || it == '\r' }) {
            "协议字段包含保留字符"
        }
        return value
    }

    private fun formatFloat(value: Float): String {
        require(value.isFinite()) { "参数必须是有限数值" }
        return String.format(Locale.US, "%.4f", value).trimEnd('0').trimEnd('.')
    }
}
