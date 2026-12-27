package com.orbytedev.tvtimer.app.storage

import com.orbytedev.tvtimer.core.AuthData
import com.orbytedev.tvtimer.core.Budget
import com.orbytedev.tvtimer.core.ChildId
import com.orbytedev.tvtimer.core.PersistedState
import com.orbytedev.tvtimer.core.defaultSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class AtomicJsonFileTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val dir: File get() = tmp.root
    private val main: File get() = File(dir, "state.json")
    private val bak: File get() = File(dir, "state.json.bak")

    private fun state(used: Long) = PersistedState(
        settings = defaultSettings(),
        budget = Budget("2027-01-01", mapOf(ChildId.CHI to used), emptyMap()),
        locked = true,
    )

    private fun truncate(file: File) = file.writeText(file.readText().dropLast(10))

    @Test
    fun emptyDirectoryLoadsNothing() {
        assertNull(FileStateStore(dir).load())
        assertNull(FileAuthStore(dir).load())
    }

    @Test
    fun savedStateIsReadBack() {
        FileStateStore(dir).save(state(600))

        assertEquals(state(600), FileStateStore(dir).load())
    }

    @Test
    fun savedAuthDataIsReadBack() {
        val auth = AuthData("hash", "salt", listOf("a", "b"), "SECRET", 42)

        FileAuthStore(dir).save(auth)

        assertEquals(auth, FileAuthStore(dir).load())
        assertEquals(true, File(dir, "auth.json").exists())
    }

    @Test
    fun truncatedMainFileFallsBackToAnIdenticalCopy() {
        val store = FileStateStore(dir)
        store.save(state(600))
        store.save(state(615))
        truncate(main)

        assertEquals(state(615), store.load())
    }

    @Test
    fun missingMainFileFallsBackToAnIdenticalCopy() {
        val store = FileStateStore(dir)
        store.save(state(600))
        store.save(state(615))
        main.delete()

        assertEquals(state(615), store.load())
    }

    @Test
    fun losingTheMainAuthFileNeverBringsBackDataFromBeforeThePin() {
        val store = FileAuthStore(dir)
        store.save(AuthData(totpSecretBase32 = "SECRET"))
        val withPin = AuthData("hash", "salt", listOf("token"), "SECRET", 42)
        store.save(withPin)
        File(dir, "auth.json").writeText("")

        assertEquals(withPin, store.load())
    }

    @Test
    fun unreadableMainFileStillReadsTheCopy() {
        val store = FileStateStore(dir)
        store.save(state(600))
        main.delete()
        main.mkdir() // đọc một thư mục ném IOException, kể cả khi chạy bằng root

        assertEquals(state(600), store.load())
    }

    @Test
    fun readErrorWithNoUsableCopyIsNotMistakenForNoData() {
        main.mkdir()

        assertThrows(IOException::class.java) { FileStateStore(dir).load() }

        bak.writeText("{")
        assertThrows(IOException::class.java) { FileStateStore(dir).load() }
    }

    @Test
    fun bothVersionsCorruptLoadsNothingAndCanBeSavedAgain() {
        val store = FileStateStore(dir)
        store.save(state(600))
        store.save(state(615))
        truncate(main)
        bak.writeBytes(ByteArray(64))

        assertNull(store.load())
        store.save(state(0))
        assertEquals(state(0), store.load())
    }

    @Test
    fun leftoverTemporaryFileIsIgnored() {
        val store = FileStateStore(dir)
        store.save(state(600))
        File(dir, "state.json.tmp").writeText("{\"settings\":")

        assertEquals(state(600), store.load())
        store.save(state(615))
        assertEquals(state(615), store.load())
    }

    @Test
    fun unknownFieldsFromANewerAppAreIgnored() {
        val store = FileStateStore(dir)
        store.save(state(600))
        main.writeText(main.readText().replaceFirst("{", "{\"addedLater\":{\"x\":1},"))

        assertEquals(state(600), store.load())
    }

    @Test
    fun defaultValuesAreWrittenToDisk() {
        FileStateStore(dir).save(state(600))

        assertEquals(true, main.readText().contains("\"approvalRequired\":false"))
    }
}
