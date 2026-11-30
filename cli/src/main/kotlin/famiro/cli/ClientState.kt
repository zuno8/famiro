package famiro.cli

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

@Serializable
data class ClientState(
    val privateKey: String,
    val uid: String,
    val refreshToken: String,
    val home: String,
    val hubKey: String,
    val seq: Long = 0,
    val offset: Long = 0,
)

class StateFile(private val file: File) {
    private val json = Json { prettyPrint = true }

    fun load(): ClientState? = file.takeIf { it.exists() }?.let { json.decodeFromString(ClientState.serializer(), it.readText()) }

    fun save(state: ClientState) {
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(ClientState.serializer(), state))
        Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-------"))
    }
}
