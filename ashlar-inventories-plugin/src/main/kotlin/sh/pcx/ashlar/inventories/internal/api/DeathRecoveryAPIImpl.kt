package sh.pcx.ashlar.inventories.internal.api

import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.api.DeathRecordInfo
import sh.pcx.ashlar.inventories.api.DeathRecoveryAPI
import sh.pcx.ashlar.inventories.internal.model.DeathRecord
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * Implementation of the DeathRecoveryAPI.
 * Adapts internal DeathRecoveryService to the public API interface.
 */
class DeathRecoveryAPIImpl(private val plugin: PluginContext) : DeathRecoveryAPI {

    private val deathRecoveryService get() = plugin.serviceManager.deathRecoveryService

    override fun isEnabled(): Boolean {
        return plugin.configManager.mainConfig.deathRecovery.enabled
    }

    override fun getDeathRecords(playerUuid: UUID, limit: Int): CompletableFuture<List<DeathRecordInfo>> {
        return CompletableFuture.supplyAsync {
            storageCall {
                deathRecoveryService.getDeathRecords(playerUuid, limit)
                    .map { it.toApiModel() }
            }
        }
    }

    override fun getDeathRecord(deathId: String): CompletableFuture<DeathRecordInfo?> {
        return CompletableFuture.supplyAsync {
            storageCall {
                deathRecoveryService.getDeathRecord(deathId)?.toApiModel()
            }
        }
    }

    override fun getMostRecentDeath(playerUuid: UUID): CompletableFuture<DeathRecordInfo?> {
        return CompletableFuture.supplyAsync {
            storageCall {
                deathRecoveryService.getMostRecentDeath(playerUuid)?.toApiModel()
            }
        }
    }

    override fun restoreDeathInventory(player: Player, deathId: String): CompletableFuture<Result<Unit>> {
        return CompletableFuture.supplyAsync {
            storageCall {
                deathRecoveryService.restoreDeathInventory(player, deathId)
            }
        }
    }

    override fun deleteDeathRecord(deathId: String): CompletableFuture<Boolean> {
        return CompletableFuture.supplyAsync {
            storageCall {
                deathRecoveryService.deleteDeathRecord(deathId)
            }
        }
    }

    override fun pruneDeathRecords(olderThan: Instant): CompletableFuture<Int> {
        return CompletableFuture.supplyAsync {
            storageCall {
                plugin.serviceManager.storageService.requireAvailable()
                plugin.serviceManager.storageService.storage.pruneDeathRecords(olderThan)
            }
        }
    }

    override fun getDeathRecordCount(playerUuid: UUID): CompletableFuture<Int> {
        return CompletableFuture.supplyAsync {
            storageCall {
                deathRecoveryService.getDeathRecordCount(playerUuid)
            }
        }
    }

    /**
     * Converts internal DeathRecord to API DeathRecordInfo.
     */
    private fun DeathRecord.toApiModel(): DeathRecordInfo {
        return DeathRecordInfo(
            id = id,
            playerUuid = playerUuid,
            timestamp = timestamp,
            world = world,
            x = x,
            y = y,
            z = z,
            deathCause = deathCause,
            killerName = killerName,
            killerUuid = killerUuid,
            group = group,
            snapshot = inventoryData.toSnapshot()
        )
    }
}
