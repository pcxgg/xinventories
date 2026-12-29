package sh.pcx.ashlar.inventories.unit.service

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.entity.Player
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.service.ExpirationService
import java.util.UUID
import java.util.concurrent.Executors

/** The exemption permission is read on the player's own thread (their region on Folia). */
@DisplayName("Expiration exemption check")
class ExpirationExclusionThreadTest {

    private val playerThread = Executors.newSingleThreadExecutor { Thread(it, "player-region") }

    @AfterEach
    fun tearDown() {
        unmockkAll()
        playerThread.shutdownNow()
    }

    @Test
    @DisplayName("hasPermission runs on the player's dispatcher, not the caller's thread")
    fun permissionReadOnPlayerThread() = runBlocking {
        val uuid = UUID.randomUUID()
        val threads = mutableListOf<String>()
        val player = mockk<Player> {
            every { uniqueId } returns uuid
            every { isOnline } returns true
            every { hasPermission(any<String>()) } answers { threads += Thread.currentThread().name.substringBefore(" @"); true }
        }
        mockkStatic(Bukkit::class)
        every { Bukkit.getPlayer(uuid) } returns player
        every { Bukkit.getOfflinePlayer(uuid) } returns mockk<OfflinePlayer> { every { isOp } returns false }
        val plugin = mockk<MockedPlugin>(relaxed = true) {
            every { dispatcherFor(player) } returns playerThread.asCoroutineDispatcher()
        }
        val service = ExpirationService(plugin, CoroutineScope(Dispatchers.Default), mockk(relaxed = true), mockk(relaxed = true))

        val excluded = kotlinx.coroutines.withContext(Dispatchers.Default) { service.isExcluded(uuid) }

        assertTrue(excluded)
        assertEquals(listOf("player-region"), threads)
    }
}
