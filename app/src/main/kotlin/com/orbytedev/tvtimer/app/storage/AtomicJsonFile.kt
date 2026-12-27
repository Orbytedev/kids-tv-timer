package com.orbytedev.tvtimer.app.storage

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.READ

private val json = Json {
    ignoreUnknownKeys = true // file do bản app mới hơn ghi vẫn đọc được
    encodeDefaults = true
}

/**
 * Một file JSON chịu được rút điện, gồm bản chính và bản sao `.bak` giống hệt nhau. Mỗi bản được ghi
 * ra `.tmp`, fsync, rồi đổi tên đè lên, nên lúc nào cũng còn ít nhất một bản đọc được.
 * `.bak` không giữ dữ liệu cũ hơn: đọc bản cũ có thể làm mất PIN vừa đặt hoặc gỡ khoá TV.
 *
 * Chỉ tạo một đối tượng cho mỗi file: hai đối tượng sẽ tranh nhau file `.tmp`.
 */
internal class AtomicJsonFile<T : Any>(
    private val dir: File,
    name: String,
    private val serializer: KSerializer<T>,
) {
    private val main = File(dir, name)
    private val backup = File(dir, "$name.bak")
    private val temp = File(dir, "$name.tmp")

    /**
     * `null` khi chưa có file, hoặc cả hai bản đều hỏng nội dung.
     *
     * @throws IOException khi không bản nào đọc ra dữ liệu và có bản bị lỗi đọc. Lỗi đọc không có
     * nghĩa là chưa có dữ liệu, nên bên gọi không được tạo dữ liệu mới đè lên.
     */
    @Synchronized
    fun read(): T? {
        var failure: IOException? = null
        for (file in listOf(main, backup)) {
            try {
                decode(file)?.let { return it }
            } catch (e: IOException) {
                failure = failure ?: e
            }
        }
        failure?.let { throw it }
        return null
    }

    @Synchronized
    fun write(value: T) {
        val bytes = json.encodeToString(serializer, value).toByteArray()
        replace(main, bytes)
        replace(backup, bytes)
    }

    /** `null` khi file không có hoặc nội dung không phải JSON đúng kiểu. Lỗi đọc thì ném ra. */
    private fun decode(file: File): T? =
        try {
            json.decodeFromString(serializer, Files.readAllBytes(file.toPath()).decodeToString())
        } catch (_: NoSuchFileException) {
            null
        } catch (_: IllegalArgumentException) { // gồm cả SerializationException
            null
        }

    private fun replace(target: File, bytes: ByteArray) {
        FileOutputStream(temp).use {
            it.write(bytes)
            it.fd.sync()
        }
        Files.move(temp.toPath(), target.toPath(), ATOMIC_MOVE)
        syncDir()
    }

    // Để việc đổi tên cũng xuống đĩa. Hệ thống file không hỗ trợ thì bỏ qua.
    private fun syncDir() {
        runCatching { FileChannel.open(dir.toPath(), READ).use { it.force(true) } }
    }
}
