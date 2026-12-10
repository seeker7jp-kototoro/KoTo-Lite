package org.skepsun.kototoro.reader.lens

import java.io.ByteArrayOutputStream

/**
 * Minimal protobuf writer/reader for the Lens OCR endpoint.
 * No protobuf runtime is used: the wire format here is small and fixed.
 */
internal object LensProto {

	fun varint(value: Long): ByteArray {
		var v = value
		val out = ByteArrayOutputStream(10)
		while (true) {
			val low = (v and 0x7FL).toInt()
			v = v ushr 7
			if (v == 0L) {
				out.write(low)
				break
			}
			out.write(low or 0x80)
		}
		return out.toByteArray()
	}

	fun tag(field: Int, wire: Int): ByteArray = varint(((field shl 3) or wire).toLong())

	fun int(field: Int, value: Long): ByteArray = tag(field, 0) + varint(value)

	fun bytes(field: Int, payload: ByteArray): ByteArray =
		tag(field, 2) + varint(payload.size.toLong()) + payload
}

internal class LensProtoReader(private val data: ByteArray) {

	private var pos = 0

	fun hasMore(): Boolean = pos < data.size

	fun readVarint(): Long {
		var result = 0L
		var shift = 0
		while (pos < data.size) {
			val b = data[pos++].toInt() and 0xFF
			result = result or ((b and 0x7F).toLong() shl shift)
			if (b and 0x80 == 0) {
				return result
			}
			shift += 7
			if (shift > 63) {
				return result
			}
		}
		return result
	}

	fun readBytes(): ByteArray {
		val length = readVarint().toInt()
		if (length <= 0) {
			return ByteArray(0)
		}
		val end = minOf(pos + length, data.size)
		val out = data.copyOfRange(pos, end)
		pos = end
		return out
	}

	fun readFixed32(): Float {
		if (pos + 4 > data.size) {
			pos = data.size
			return 0f
		}
		val bits = (data[pos].toInt() and 0xFF) or
			((data[pos + 1].toInt() and 0xFF) shl 8) or
			((data[pos + 2].toInt() and 0xFF) shl 16) or
			((data[pos + 3].toInt() and 0xFF) shl 24)
		pos += 4
		return Float.fromBits(bits)
	}

	fun skip(wire: Int) {
		when (wire) {
			0 -> readVarint()
			1 -> pos = minOf(pos + 8, data.size)
			2 -> {
				val length = readVarint().toInt()
				pos = minOf(pos + length, data.size)
			}
			5 -> pos = minOf(pos + 4, data.size)
			else -> pos = data.size
		}
	}
}

internal class LensField(
	val number: Int,
	val wire: Int,
	val intValue: Long = 0L,
	val floatValue: Float = 0f,
	val bytesValue: ByteArray? = null,
)

internal fun parseLensFields(data: ByteArray): List<LensField> {
	val reader = LensProtoReader(data)
	val out = ArrayList<LensField>()
	while (reader.hasMore()) {
		val key = reader.readVarint()
		val field = (key ushr 3).toInt()
		val wire = (key and 7L).toInt()
		when (wire) {
			0 -> out.add(LensField(field, wire, intValue = reader.readVarint()))
			2 -> out.add(LensField(field, wire, bytesValue = reader.readBytes()))
			5 -> out.add(LensField(field, wire, floatValue = reader.readFixed32()))
			1 -> reader.skip(1)
			else -> return out
		}
	}
	return out
}

internal data class LensTextBlock(
	val text: String,
	val left: Float,
	val top: Float,
	val right: Float,
	val bottom: Float,
)

/** Reads the paragraphs Lens returns: layout -> paragraph -> line -> word, with a normalized box per paragraph. */
internal fun parseLensResponse(response: ByteArray): List<LensTextBlock> {
	val top = parseLensFields(response)
	val objects = top.firstOrNull { it.number == 2 && it.bytesValue != null }?.bytesValue ?: return emptyList()
	val text = parseLensFields(objects).firstOrNull { it.number == 3 && it.bytesValue != null }?.bytesValue ?: return emptyList()
	val layout = parseLensFields(text).firstOrNull { it.number == 1 && it.bytesValue != null }?.bytesValue ?: return emptyList()
	val blocks = ArrayList<LensTextBlock>()
	for (paragraph in parseLensFields(layout)) {
		if (paragraph.number != 1 || paragraph.bytesValue == null) {
			continue
		}
		val fields = parseLensFields(paragraph.bytesValue)
		val builder = StringBuilder()
		for (line in fields) {
			if (line.number != 2 || line.bytesValue == null) {
				continue
			}
			for (word in parseLensFields(line.bytesValue)) {
				if (word.number != 1 || word.bytesValue == null) {
					continue
				}
				val wordFields = parseLensFields(word.bytesValue)
				val body = wordFields.firstOrNull { it.number == 2 && it.bytesValue != null }?.bytesValue
					?: continue
				val separator = wordFields.firstOrNull { it.number == 3 && it.bytesValue != null }?.bytesValue
				builder.append(String(body, Charsets.UTF_8))
				builder.append(if (separator != null) String(separator, Charsets.UTF_8) else " ")
			}
		}
		val value = builder.toString().trim()
		if (value.isEmpty()) {
			continue
		}
		val geometry = fields.firstOrNull { it.number == 3 && it.bytesValue != null }?.bytesValue ?: continue
		val box = paragraphBox(geometry) ?: continue
		blocks.add(LensTextBlock(value, box[0], box[1], box[2], box[3]))
	}
	return blocks
}

/** Returns left, top, right, bottom in 0..1 units from the paragraph geometry message. */
private fun paragraphBox(geometry: ByteArray): FloatArray? {
	val geometryFields = parseLensFields(geometry)
	val bounding = geometryFields.firstOrNull { it.number == 1 && it.bytesValue != null }?.bytesValue ?: return null
	val boxFields = parseLensFields(bounding)
	val cx = boxFields.firstOrNull { it.number == 1 }?.floatValue ?: return null
	val cy = boxFields.firstOrNull { it.number == 2 }?.floatValue ?: return null
	val width = boxFields.firstOrNull { it.number == 3 }?.floatValue ?: return null
	val height = boxFields.firstOrNull { it.number == 4 }?.floatValue ?: return null
	if (width <= 0f || height <= 0f) {
		return null
	}
	return floatArrayOf(cx - width / 2f, cy - height / 2f, cx + width / 2f, cy + height / 2f)
}
