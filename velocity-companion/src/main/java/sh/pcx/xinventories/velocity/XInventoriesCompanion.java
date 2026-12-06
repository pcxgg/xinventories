package sh.pcx.xinventories.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import org.slf4j.Logger;

/**
 * Optional Velocity plugin for xInventories. It tells the backend servers when a player switches
 * between them: the server they leave gets a {@link SwitchNotice#LEAVING} notice before the switch,
 * the server they arrive on an {@link SwitchNotice#ARRIVED} notice after it. It holds no state and
 * needs no configuration; xInventories works the same without it, except for what the notices add
 * (an early save on the server being left, and a warning when sync is off).
 *
 * <p>Players cannot send on the channel: the proxy drops every message on it that does not come
 * from this plugin, so a client cannot fake a notice.
 */
public final class XInventoriesCompanion {

    private static final MinecraftChannelIdentifier CHANNEL =
            MinecraftChannelIdentifier.from(SwitchNotice.CHANNEL);

    private final ProxyServer proxy;
    private final Logger logger;

    @Inject
    public XInventoriesCompanion(ProxyServer proxy, Logger logger) {
        this.proxy = proxy;
        this.logger = logger;
    }

    @Subscribe
    public void onProxyInitialize(ProxyInitializeEvent event) {
        proxy.getChannelRegistrar().register(CHANNEL);
        logger.info("Announcing server switches to xInventories on channel {}", SwitchNotice.CHANNEL);
    }

    /** Runs last (lowest priority), so the target is the one other plugins settled on. */
    @Subscribe(priority = Short.MIN_VALUE)
    public void onServerPreConnect(ServerPreConnectEvent event) {
        RegisteredServer target = event.getResult().getServer().orElse(null);
        Player player = event.getPlayer();
        ServerConnection current = player.getCurrentServer().orElse(null);
        if (target == null || current == null || current.getServer().equals(target)) {
            return;
        }
        current.sendPluginMessage(CHANNEL, SwitchNotice.encode(SwitchNotice.LEAVING, player.getUniqueId(),
                current.getServerInfo().getName(), target.getServerInfo().getName()));
    }

    @Subscribe
    public void onServerPostConnect(ServerPostConnectEvent event) {
        Player player = event.getPlayer();
        RegisteredServer previous = event.getPreviousServer();
        player.getCurrentServer().ifPresent(current -> current.sendPluginMessage(CHANNEL,
                SwitchNotice.encode(SwitchNotice.ARRIVED, player.getUniqueId(),
                        previous == null ? null : previous.getServerInfo().getName(),
                        current.getServerInfo().getName())));
    }

    /** Nothing but this plugin may send on the channel, in either direction. */
    @Subscribe(priority = Short.MAX_VALUE)
    public void onPluginMessage(PluginMessageEvent event) {
        if (event.getIdentifier().equals(CHANNEL)) {
            event.setResult(PluginMessageEvent.ForwardResult.handled());
        }
    }
}
