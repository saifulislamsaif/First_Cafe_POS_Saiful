package com.example.cafepos.core.api

import com.example.cafepos.core.catalog.PosJson
import kotlinx.serialization.Serializable
import java.io.File

/** What the fake server remembers. Persisted so that it survives our process being killed (TC-15). */
@Serializable
data class FakeServerState(
    val catalogVersion: Int = 1,
    val nextOrderNo: Int = 1,
    val orders: List<StoredServerOrder> = emptyList(),
)

@Serializable
data class StoredServerOrder(
    val clientOrderId: String,
    val serverOrderNo: String,
    val receiptNo: String,
    val receivedAtServer: Long,
    /** The exact JSON body received. */
    val body: String,
)

interface FakeServerStore {
    fun load(): FakeServerState
    fun save(state: FakeServerState)
}

class InMemoryFakeServerStore(private var state: FakeServerState = FakeServerState()) : FakeServerStore {
    override fun load(): FakeServerState = state
    override fun save(state: FakeServerState) { this.state = state }
}

/** JSON file, written to a temp file then renamed so a crash never leaves half a file. */
class FileFakeServerStore(private val file: File) : FakeServerStore {
    override fun load(): FakeServerState =
        if (!file.exists()) FakeServerState() else runCatching { PosJson.decodeFromString<FakeServerState>(file.readText()) }.getOrElse { FakeServerState() }

    override fun save(state: FakeServerState) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(PosJson.encodeToString(FakeServerState.serializer(), state))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
