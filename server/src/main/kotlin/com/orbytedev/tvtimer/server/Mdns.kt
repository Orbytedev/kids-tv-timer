package com.orbytedev.tvtimer.server

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/** The name phones can open instead of the TV's IP address. */
const val TV_HOSTNAME = "tv.local"

private const val TYPE_A = 1
private const val TYPE_NSEC = 47
private const val TYPE_ANY = 255
private const val CLASS_IN = 1
/** Top bit of a record's class: "this replaces what you cached". */
private const val CACHE_FLUSH = 0x8000
private const val FLAG_RESPONSE = 0x8000
private const val FLAGS_ANSWER = 0x8400
internal const val HOST_TTL_SEC = 120
/** For askers that are not mDNS resolvers themselves, which must not keep the answer long. */
private const val LEGACY_TTL_SEC = 10

internal class Question(val name: String, val type: Int)

internal class Record(val name: String, val type: Int, val ttl: Long, val data: ByteArray)

internal class Message(val id: Int, val isResponse: Boolean, val questions: List<Question>, val records: List<Record>)

/** Reads a DNS message, or null when [packet] is not a well-formed one: anyone on the network can send anything. */
internal fun parseMessage(packet: ByteArray, length: Int = packet.size): Message? = try {
    Reader(packet, length).message()
} catch (_: IndexOutOfBoundsException) {
    null
}

private class Reader(private val bytes: ByteArray, private val length: Int) {
    private var at = 0

    private fun byte(index: Int): Int {
        if (index >= length) throw IndexOutOfBoundsException()
        return bytes[index].toInt() and 0xff
    }

    private fun u16(): Int = ((byte(at) shl 8) or byte(at + 1)).also { at += 2 }

    private fun u32(): Long = (u16().toLong() shl 16) or u16().toLong()

    private fun name(): String {
        val labels = StringBuilder()
        var index = at
        var end = -1
        var jumps = 0
        while (true) {
            val size = byte(index)
            if (size == 0) break
            if (size and 0xc0 == 0xc0) {
                // A compression pointer; the limit stops a packet that points at itself.
                if (++jumps > 16) throw IndexOutOfBoundsException()
                if (end < 0) end = index + 2
                index = ((size and 0x3f) shl 8) or byte(index + 1)
                continue
            }
            if (index + size >= length || labels.length > 255) throw IndexOutOfBoundsException()
            if (labels.isNotEmpty()) labels.append('.')
            labels.append(String(bytes, index + 1, size, Charsets.UTF_8))
            index += size + 1
        }
        at = if (end < 0) index + 1 else end
        return labels.toString()
    }

    fun message(): Message {
        val id = u16()
        val flags = u16()
        val questionCount = u16()
        val recordCount = u16() + u16() + u16()
        val questions = List(questionCount) {
            val name = name()
            val type = u16()
            u16() // class, whose top bit asks for a unicast reply; multicast reaches that asker too
            Question(name, type)
        }
        val records = List(recordCount) {
            val name = name()
            val type = u16()
            u16()
            val ttl = u32()
            val size = u16()
            if (at + size > length) throw IndexOutOfBoundsException()
            Record(name, type, ttl, bytes.copyOfRange(at, at + size)).also { at += size }
        }
        return Message(id, flags and FLAG_RESPONSE != 0, questions, records)
    }
}

private fun DataOutputStream.writeName(name: String) {
    for (label in name.split('.')) {
        val bytes = label.toByteArray(Charsets.UTF_8)
        writeByte(bytes.size)
        write(bytes)
    }
    writeByte(0)
}

private fun DataOutputStream.writeRecord(name: String, type: Int, recordClass: Int, ttl: Int, data: ByteArray) {
    writeName(name)
    writeShort(type)
    writeShort(recordClass)
    writeInt(ttl)
    writeShort(data.size)
    write(data)
}

private fun packet(write: DataOutputStream.() -> Unit): ByteArray {
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).write()
    return bytes.toByteArray()
}

private fun DataOutputStream.writeHeader(id: Int, flags: Int, questions: Int, answers: Int, additional: Int) {
    for (value in intArrayOf(id, flags, questions, answers, 0, additional)) writeShort(value)
}

/** Asks whether anyone already answers to [name]. */
internal fun probeQuery(name: String): ByteArray = packet {
    writeHeader(id = 0, flags = 0, questions = 1, answers = 0, additional = 0)
    writeName(name)
    writeShort(TYPE_ANY)
    writeShort(CLASS_IN)
}

/** NSEC data saying [name] has an A record and nothing else. */
private fun onlyA(name: String): ByteArray = packet {
    writeName(name)
    writeByte(0) // window 0
    writeByte(1) // one byte of type bits
    writeByte(0x40) // bit 1: A
}

/**
 * The records for [name]. An iPhone also asks for an IPv6 address and waits seconds for it unless told there is
 * none, so each answer carries an NSEC record saying so.
 *
 * @param legacy set for an asker on another port than 5353, which expects a plain DNS reply to its question.
 */
internal fun answer(
    name: String,
    address: ByteArray,
    askedForA: Boolean = true,
    ttl: Int = HOST_TTL_SEC,
    legacy: Message? = null,
): ByteArray = packet {
    val question = legacy?.questions?.firstOrNull { it.name.equals(name, ignoreCase = true) }
    val recordClass = if (legacy == null) CLASS_IN or CACHE_FLUSH else CLASS_IN
    val seconds = if (legacy == null) ttl else minOf(ttl, LEGACY_TTL_SEC)
    writeHeader(legacy?.id ?: 0, FLAGS_ANSWER, questions = if (question == null) 0 else 1, answers = 1, additional = 1)
    if (question != null) {
        writeName(question.name)
        writeShort(question.type)
        writeShort(CLASS_IN)
    }
    val a: DataOutputStream.() -> Unit = { writeRecord(name, TYPE_A, recordClass, seconds, address) }
    val nsec: DataOutputStream.() -> Unit = { writeRecord(name, TYPE_NSEC, recordClass, seconds, onlyA(name)) }
    if (askedForA) {
        a()
        nsec()
    } else {
        nsec()
        a()
    }
}

/** What to send back for [query], or null when it does not ask about [name]. */
internal fun replyTo(query: Message, name: String, address: ByteArray, legacy: Boolean): ByteArray? {
    if (query.isResponse) return null
    val asked = query.questions.filter { it.name.equals(name, ignoreCase = true) }
    if (asked.isEmpty()) return null
    val askedForA = asked.any { it.type == TYPE_A || it.type == TYPE_ANY }
    return answer(name, address, askedForA, legacy = query.takeIf { legacy })
}

/** True when [message] shows another machine holding [name]. */
internal fun claimsName(message: Message, name: String, ownAddress: ByteArray): Boolean =
    message.isResponse && message.records.any {
        it.type == TYPE_A && it.ttl > 0 && it.name.equals(name, ignoreCase = true) && !it.data.contentEquals(ownAddress)
    }
