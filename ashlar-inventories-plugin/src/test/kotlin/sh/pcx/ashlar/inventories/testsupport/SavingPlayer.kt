package sh.pcx.ashlar.inventories.testsupport

import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock

/** A player whose file can be "written": MockBukkit's saveData is not implemented and would skip the test. */
class SavingPlayer(server: ServerMock, name: String) : PlayerMock(server, name) {
    /** How often the file was written. */
    var saves = 0
        private set

    override fun saveData() {
        saves++
    }
}

private var number = 0

fun ServerMock.addSavingPlayer(): SavingPlayer = SavingPlayer(this, "Saving${number++}").also(::addPlayer)
