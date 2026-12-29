package com.orbytedev.tvtimer.core.auth

import java.nio.ByteBuffer
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

/** RFC 6238 viết lại độc lập cho test, đóng vai ứng dụng xác thực trên điện thoại. */
fun testTotp(secretBase32: String, step: Long): String {
    val bits = secretBase32.map { BASE32.indexOf(it).toString(2).padStart(5, '0') }.joinToString("")
    val key = bits.chunked(8).filter { it.length == 8 }.map { it.toInt(2).toByte() }.toByteArray()
    val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(key, "HmacSHA1")) }
    val hash = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array())
    val value = ByteBuffer.wrap(hash, hash.last().toInt() and 0x0F, 4).int and Int.MAX_VALUE
    return "%06d".format(Locale.ROOT, value % 1_000_000)
}
