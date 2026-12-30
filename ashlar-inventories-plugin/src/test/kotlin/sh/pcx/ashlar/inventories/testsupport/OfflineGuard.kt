package sh.pcx.ashlar.inventories.testsupport

import io.mockk.coEvery
import sh.pcx.ashlar.inventories.internal.service.InventoryService

/** For a mocked [InventoryService]: the player is nowhere online, so a guarded write simply runs. */
fun InventoryService.runsOfflineWrites() {
    coEvery { whileOffline<Any>(any(), any()) } coAnswers { secondArg<suspend () -> Any>().invoke() }
}
