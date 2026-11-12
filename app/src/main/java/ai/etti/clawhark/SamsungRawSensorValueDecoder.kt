package ai.etti.clawhark

internal data class SamsungRawSensorDecodedValues(
    val rawSignedIntBits: List<Int>,
    val rawUnsignedIntBits: List<Long>,
    val packed24BitCounts: List<Int>,
    val decodedKind: String?
)

internal object SamsungRawSensorValueDecoder {
    fun decode(values: FloatArray, sensorStringType: String?): SamsungRawSensorDecodedValues {
        val rawSigned = values.map { java.lang.Float.floatToRawIntBits(it) }
        val rawUnsigned = rawSigned.map { it.toLong() and UINT32_MASK }
        val packed24Bit = if (isPacked24BitRawSensor(sensorStringType, rawSigned)) {
            rawSigned.map { it and PACKED_24_BIT_MASK }
        } else {
            emptyList()
        }
        return SamsungRawSensorDecodedValues(
            rawSignedIntBits = rawSigned,
            rawUnsignedIntBits = rawUnsigned,
            packed24BitCounts = packed24Bit,
            decodedKind = if (packed24Bit.isNotEmpty()) "packed_raw_24bit_counts" else null
        )
    }

    private fun isPacked24BitRawSensor(sensorStringType: String?, rawSigned: List<Int>): Boolean {
        val type = sensorStringType.orEmpty().lowercase()
        if ("hr_raw" !in type && "ppg" !in type) return false
        return rawSigned.isNotEmpty() && rawSigned.all { (it ushr 24) == 0 }
    }

    private const val UINT32_MASK = 0xffffffffL
    private const val PACKED_24_BIT_MASK = 0x00ffffff
}
