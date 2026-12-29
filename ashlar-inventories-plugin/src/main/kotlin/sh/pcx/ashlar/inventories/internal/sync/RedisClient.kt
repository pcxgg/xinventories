package sh.pcx.ashlar.inventories.internal.sync

import kotlinx.coroutines.*
import redis.clients.jedis.DefaultJedisClientConfig
import redis.clients.jedis.HostAndPort
import redis.clients.jedis.Jedis
import redis.clients.jedis.JedisPool
import redis.clients.jedis.JedisPoolConfig
import redis.clients.jedis.JedisPubSub
import sh.pcx.ashlar.inventories.internal.model.SyncMessage
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Redis client wrapper for sync operations.
 * Manages connection pooling, pub/sub subscriptions, and key-value operations.
 */
class RedisClient(
    private val host: String,
    private val port: Int,
    private val password: String?,
    private val timeout: Int,
    private val scope: CoroutineScope
) {
    private var pool: JedisPool? = null
    @Volatile
    private var subscriber: RedisPubSubHandler? = null
    private var subscriberJob: Job? = null
    private val connected = AtomicBoolean(false)
    private val messageHandlers = ConcurrentHashMap<String, MutableList<(SyncMessage) -> Unit>>()

    // False from the first failed call until Redis answers again (the subscription is back):
    // network sync is paused meanwhile, and the outage is reported once, not for every call.
    private val reachable = AtomicBoolean(true)
    private val recoveryListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    /** How long the subscription waits before trying again after Redis went away (doubling up to 10 s). */
    internal var resubscribeFirstMillis = 1_000L

    /**
     * The connection settings: the timeout, the password when one is set, and the server's
     * default protocol (RESP2 on the Redis versions networks run), so Jedis does not try RESP3
     * and warn about it on every new connection.
     */
    private fun clientConfig(): DefaultJedisClientConfig = DefaultJedisClientConfig.builder()
        .timeoutMillis(timeout)
        .apply { if (!password.isNullOrBlank()) password(password) }
        .serverDefaultProtocol()
        .build()

    /** Called (on an IO thread) each time Redis answers again after an outage. */
    fun onRecovered(listener: () -> Unit) {
        recoveryListeners += listener
    }

    /** Whether Redis answered the last call (false during an outage). */
    val isReachable: Boolean get() = reachable.get()

    /** A call failed: Redis is unreachable until the subscription is back. Reported once. */
    private fun unreachable(what: String, e: Exception) {
        if (reachable.compareAndSet(true, false)) {
            Logging.warning(
                "Lost the connection to Redis at $host:$port ($what: ${e.message ?: e.javaClass.simpleName}). " +
                    "Network sync is paused: players cannot be handed to another server until Redis is back. " +
                    "Retrying in the background."
            )
        } else {
            Logging.debug { "Redis still unreachable ($what: ${e.message})" }
        }
    }

    /** The subscription is up again: Redis answers. */
    private fun recovered() {
        if (reachable.compareAndSet(false, true)) {
            Logging.info("Redis at $host:$port answers again; network sync resumes.")
            recoveryListeners.forEach { listener ->
                try {
                    listener()
                } catch (e: Exception) {
                    Logging.error("A Redis recovery listener failed", e)
                }
            }
        }
    }

    /**
     * Initializes the Redis connection pool.
     */
    fun connect(): Boolean {
        return try {
            val config = JedisPoolConfig().apply {
                maxTotal = 10
                maxIdle = 5
                minIdle = 1
                testOnBorrow = true
                testOnReturn = true
                testWhileIdle = true
                setMaxWait(Duration.ofMillis(timeout.toLong()))
                blockWhenExhausted = true
            }

            pool = JedisPool(config, HostAndPort(host, port), clientConfig())

            // Test connection
            pool?.resource?.use { jedis ->
                jedis.ping()
            }

            connected.set(true)
            Logging.info("Connected to Redis at $host:$port")
            true
        } catch (e: Exception) {
            Logging.error("Failed to connect to Redis at $host:$port", e)
            false
        }
    }

    /**
     * Disconnects from Redis and cleans up resources.
     */
    fun disconnect() {
        try {
            connected.set(false)
            subscriberJob?.cancel()
            subscriber?.let { if (it.isSubscribed) it.unsubscribe() }
            pool?.close()
            connected.set(false)
            Logging.info("Disconnected from Redis")
        } catch (e: Exception) {
            Logging.error("Error disconnecting from Redis", e)
        }
    }

    /**
     * Checks if the client is connected to Redis.
     */
    fun isConnected(): Boolean = connected.get() && pool?.isClosed == false

    /**
     * Gets a Jedis instance from the pool.
     */
    private fun getJedis(): Jedis? {
        return try {
            pool?.resource
        } catch (e: Exception) {
            unreachable("getting a connection", e)
            null
        }
    }

    /**
     * Publishes a message to a channel.
     */
    fun publish(channel: String, message: SyncMessage): Boolean {
        return try {
            getJedis()?.use { jedis ->
                val json = MessageSerializer.serialize(message)
                jedis.publish(channel, json)
                Logging.debug { "Published to $channel: ${message::class.simpleName}" }
                true
            } ?: false
        } catch (e: Exception) {
            unreachable("Failed to publish message to $channel", e)
            false
        }
    }

    /**
     * Subscribes to a channel and routes messages to registered handlers.
     */
    fun subscribe(channel: String) {
        if (subscriberJob != null) {
            Logging.warning("Already subscribed to Redis channels")
            return
        }

        // A connection of its own (subscribing blocks it), opened again whenever it is lost: when
        // Redis goes away the subscription ends with an error, and without a new one this server
        // would never hear from the others again.
        subscriberJob = scope.launch(Dispatchers.IO) {
            var pause = resubscribeFirstMillis
            while (isActive) {
                val handler = RedisPubSubHandler(channel, onSubscribed = { recovered() }) { channelName, message ->
                    handleMessage(channelName, message)
                }
                subscriber = handler
                try {
                    Jedis(HostAndPort(host, port), clientConfig()).use { jedis ->
                        Logging.debug { "Subscribing to Redis channel: $channel" }
                        jedis.subscribe(handler, channel)
                    }
                    // subscribe() returned: unsubscribed on purpose (disconnect).
                    if (!connected.get()) break
                } catch (e: Exception) {
                    if (!isActive || !connected.get()) break
                    unreachable("the subscription to $channel", e)
                }
                if (reachable.get()) pause = resubscribeFirstMillis
                delay(pause)
                pause = minOf(pause * 2, RESUBSCRIBE_MAX_MILLIS)
            }
        }
    }

    /**
     * Registers a handler for messages on a specific channel.
     */
    fun onMessage(channel: String, handler: (SyncMessage) -> Unit) {
        messageHandlers.getOrPut(channel) { mutableListOf() }.add(handler)
    }

    /**
     * Removes all handlers for a channel.
     */
    fun removeHandlers(channel: String) {
        messageHandlers.remove(channel)
    }

    /**
     * Handles incoming messages and routes to registered handlers.
     */
    private fun handleMessage(channel: String, jsonMessage: String) {
        val message = MessageSerializer.deserialize(jsonMessage)
        if (message == null) {
            Logging.warning("Received invalid message on $channel: $jsonMessage")
            return
        }

        Logging.debug { "Received from $channel: ${message::class.simpleName}" }

        messageHandlers[channel]?.forEach { handler ->
            try {
                handler(message)
            } catch (e: Exception) {
                Logging.error("Error in message handler for $channel", e)
            }
        }
    }

    // ==================== Key-Value Operations ====================

    /**
     * Sets a key with optional expiration.
     */
    fun set(key: String, value: String, expirationSeconds: Int? = null): Boolean {
        return try {
            getJedis()?.use { jedis ->
                if (expirationSeconds != null) {
                    jedis.setex(key, expirationSeconds.toLong(), value)
                } else {
                    jedis.set(key, value)
                }
                true
            } ?: false
        } catch (e: Exception) {
            unreachable("Failed to set key: $key", e)
            false
        }
    }

    /**
     * Gets a value by key.
     */
    fun get(key: String): String? {
        return try {
            getJedis()?.use { jedis ->
                jedis.get(key)
            }
        } catch (e: Exception) {
            unreachable("Failed to get key: $key", e)
            null
        }
    }

    /**
     * Deletes a key.
     */
    fun delete(key: String): Boolean {
        return try {
            getJedis()?.use { jedis ->
                jedis.del(key) > 0
            } ?: false
        } catch (e: Exception) {
            unreachable("Failed to delete key: $key", e)
            false
        }
    }

    /**
     * Deletes [key] only while it still holds [expected], in one step on the Redis server; true
     * when it was deleted. For taking over a lock: a plain read and delete could delete a lock
     * another server took in between.
     */
    fun deleteIfEquals(key: String, expected: String): Boolean {
        return try {
            getJedis()?.use { jedis ->
                val deleted = jedis.eval(DELETE_IF_EQUALS_SCRIPT, listOf(key), listOf(expected))
                (deleted as? Long ?: 0L) > 0L
            } ?: false
        } catch (e: Exception) {
            unreachable("Failed to delete key: $key", e)
            false
        }
    }

    /**
     * Checks if a key exists.
     */
    fun exists(key: String): Boolean {
        return try {
            getJedis()?.use { jedis ->
                jedis.exists(key)
            } ?: false
        } catch (e: Exception) {
            unreachable("Failed to check key existence: $key", e)
            false
        }
    }

    /**
     * Sets a key only if it doesn't exist (for locking).
     * Returns true if the key was set, false if it already existed.
     */
    fun setNx(key: String, value: String, expirationSeconds: Int): Boolean {
        return try {
            getJedis()?.use { jedis ->
                val result = jedis.set(key, value, redis.clients.jedis.params.SetParams().nx().ex(expirationSeconds.toLong()))
                result == "OK"
            } ?: false
        } catch (e: Exception) {
            unreachable("Failed to setNx key: $key", e)
            false
        }
    }

    /**
     * Gets all keys matching a pattern.
     */
    fun keys(pattern: String): Set<String> {
        return try {
            getJedis()?.use { jedis ->
                jedis.keys(pattern)
            } ?: emptySet()
        } catch (e: Exception) {
            unreachable("Failed to get keys matching: $pattern", e)
            emptySet()
        }
    }

    /**
     * Sets the expiration time on a key.
     */
    fun expire(key: String, seconds: Int): Boolean {
        return try {
            getJedis()?.use { jedis ->
                jedis.expire(key, seconds.toLong()) == 1L
            } ?: false
        } catch (e: Exception) {
            unreachable("Failed to set expiration on key: $key", e)
            false
        }
    }

    /**
     * Gets the TTL of a key in seconds.
     */
    fun ttl(key: String): Long {
        return try {
            getJedis()?.use { jedis ->
                jedis.ttl(key)
            } ?: -2
        } catch (e: Exception) {
            unreachable("Failed to get TTL for key: $key", e)
            -2
        }
    }

    /**
     * Internal pub/sub handler class.
     */
    private class RedisPubSubHandler(
        private val targetChannel: String,
        private val onSubscribed: () -> Unit,
        // Not called onMessage: inside the override below, that name is the override itself, and
        // the first message on the channel recursed until the stack overflowed, which ended the
        // subscription for good.
        private val deliver: (String, String) -> Unit
    ) : JedisPubSub() {

        override fun onMessage(channel: String, message: String) {
            if (channel == targetChannel) {
                deliver(channel, message)
            }
        }

        override fun onSubscribe(channel: String, subscribedChannels: Int) {
            Logging.debug { "Subscribed to channel: $channel (total: $subscribedChannels)" }
            onSubscribed()
        }

        override fun onUnsubscribe(channel: String, subscribedChannels: Int) {
            Logging.debug { "Unsubscribed from channel: $channel (remaining: $subscribedChannels)" }
        }

        override fun onPSubscribe(pattern: String, subscribedChannels: Int) {
            Logging.debug { "Pattern subscribed: $pattern" }
        }

        override fun onPUnsubscribe(pattern: String, subscribedChannels: Int) {
            Logging.debug { "Pattern unsubscribed: $pattern" }
        }

        override fun onPMessage(pattern: String, channel: String, message: String) {
            onMessage(channel, message)
        }
    }

    private companion object {
        const val RESUBSCRIBE_MAX_MILLIS = 10_000L

        const val DELETE_IF_EQUALS_SCRIPT =
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end"
    }
}
