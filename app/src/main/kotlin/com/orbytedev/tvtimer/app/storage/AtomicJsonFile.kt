package com.orbytedev.tvtimer.app.storage

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.READ

private val json = Json {
    ignoreUnknownKeys = true // file do bản app mới hơn ghi vẫn đọc được
    encodeDefaults = true
}

/**
 * Một file JSON chịu được rút điện: ghi ra `.tmp`, fsync, rồi đổi tên đè lên file chính.
 * Bản trước đó được giữ ở `.bak` và được dùng khi file chính mất hoặc hỏng.
 */
internal class AtomicJsonFile<T : Any>(
    private val dir: File,
    name: String,
    private val serializer: KSerializer<T>,
) {
    private val main = File(dir, name)
    private val backup = File(dir, "$name.bak")
    private val temp = File(dir, "$name.tmp")

    /** `null` khi chưa có file, hoặc cả bản chính lẫn bản `.bak` đều không đọc được. */
    @Synchronized
    fun read(): T? = decode(main) ?: decode(backup)

    @Synchronized
    fun write(value: T) {
        FileOutputStream(temp).use {
            it.write(json.encodeToString(serializer, value).toByteArray())
            it.fd.sync()
        }
        // Không để một bản chính đã hỏng đè lên bản .bak còn tốt.
        if (decode(main) != null) move(main, backup)
        move(temp, main)
        syncDir()
    }

    // Exception chứ không chỉ IOException: JSON cụt hoặc toàn byte 0 ném SerializationException.
    private fun decode(file: File): T? =
        runCatching { json.decodeFromString(serializer, file.readText()) }.getOrNull()

    private fun move(from: File, to: File) {
        Files.move(from.toPath(), to.toPath(), ATOMIC_MOVE)
    }

    // Để việc đổi tên cũng xuống đĩa. Hệ thống file không hỗ trợ thì bỏ qua.
    private fun syncDir() {
        runCatching { FileChannel.open(dir.toPath(), READ).use { it.force(true) } }
    }
}
