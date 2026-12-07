package com.jarvis.bridge;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * JARVIS AI Player Bridge – vanilla-compatible server companion.
 * Human players need no client mod. Requires Paper 1.21.4 (a modified server, so the
 * configuration is "vanilla-compatible", not strictly vanilla).
 */
public final class JarvisBridgePlugin extends JavaPlugin implements Listener {
    private final Set<String> aiPlayers = new HashSet<>();
    private final Set<String> frozen = new HashSet<>();
    private Set<String> allowedCommands = new HashSet<>();
    private String prefix = "[AI] ";
    private boolean eventLog = true;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("JARVIS AI Player Bridge enabled – " + aiPlayers.size() + " registered AI players");
    }

    private void loadSettings() {
        reloadConfig();
        aiPlayers.clear();
        for (String n : getConfig().getStringList("ai-players")) aiPlayers.add(n.toLowerCase(Locale.ROOT));
        allowedCommands = new HashSet<>();
        for (String c : getConfig().getStringList("allowed-commands")) allowedCommands.add(c.toLowerCase(Locale.ROOT));
        prefix = getConfig().getString("tab-prefix", "[AI] ");
        eventLog = getConfig().getBoolean("event-log", true);
    }

    private boolean isAI(Player p) { return aiPlayers.contains(p.getName().toLowerCase(Locale.ROOT)); }

    private void log(String type, Player p, String detail) {
        if (!eventLog) return;
        File f = new File(getDataFolder(), "events.jsonl");
        String esc = detail.replace("\\", "\\\\").replace("\"", "\\\"");
        String line = String.format(Locale.ROOT,
            "{\"t\":%d,\"type\":\"%s\",\"player\":\"%s\",\"x\":%.2f,\"y\":%.2f,\"z\":%.2f,\"world\":\"%s\",\"detail\":\"%s\"}%n",
            System.currentTimeMillis(), type, p.getName(), p.getLocation().getX(), p.getLocation().getY(), p.getLocation().getZ(),
            p.getWorld().getName(), esc);
        try (FileWriter w = new FileWriter(f, true)) { w.write(line); } catch (IOException e) { getLogger().warning(e.getMessage()); }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (!isAI(p)) return;
        p.playerListName(Component.text(prefix, NamedTextColor.AQUA).append(Component.text(p.getName())));
        log("join", p, "registered AI player");
        getLogger().info("AI player joined: " + p.getName());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { if (isAI(e.getPlayer())) { log("quit", e.getPlayer(), ""); frozen.remove(e.getPlayer().getName().toLowerCase(Locale.ROOT)); } }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        if (!isAI(p)) return;
        Component msg = e.deathMessage();
        log("death", p, msg == null ? "" : PlainTextComponentSerializer.plainText().serialize(msg));
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) { if (isAI(e.getPlayer())) log("break", e.getPlayer(), e.getBlock().getType().getKey().toString()); }

    @EventHandler
    public void onAdvancement(PlayerAdvancementDoneEvent e) {
        if (isAI(e.getPlayer())) log("advancement", e.getPlayer(), e.getAdvancement().getKey().toString());
    }

    @EventHandler
    public void onChat(AsyncChatEvent e) {
        if (isAI(e.getPlayer())) log("chat", e.getPlayer(), PlainTextComponentSerializer.plainText().serialize(e.message()));
    }

    @EventHandler
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (!isAI(e.getPlayer())) return;
        String cmd = e.getMessage().substring(1).split(" ")[0].toLowerCase(Locale.ROOT);
        if (!allowedCommands.contains(cmd)) {
            e.setCancelled(true);
            log("blocked-command", e.getPlayer(), cmd);
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        if (frozen.contains(e.getPlayer().getName().toLowerCase(Locale.ROOT)) && e.hasChangedPosition()) e.setCancelled(true);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) return false;
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "list" -> {
                List<String> online = Bukkit.getOnlinePlayers().stream().filter(this::isAI).map(Player::getName).toList();
                sender.sendMessage(Component.text("JARVIS AI online (" + online.size() + "): " + String.join(", ", online), NamedTextColor.AQUA));
            }
            case "freeze", "unfreeze" -> {
                if (args.length < 2) return false;
                String n = args[1].toLowerCase(Locale.ROOT);
                if (args[0].equalsIgnoreCase("freeze")) frozen.add(n); else frozen.remove(n);
                sender.sendMessage(Component.text(args[0] + " " + args[1], NamedTextColor.YELLOW));
            }
            case "kickall" -> {
                int n = 0;
                for (Player p : Bukkit.getOnlinePlayers()) if (isAI(p)) { p.kick(Component.text("Disconnected by server admin (JARVIS Bridge)")); n++; }
                sender.sendMessage(Component.text("Kicked " + n + " AI players", NamedTextColor.YELLOW));
            }
            case "reload" -> { loadSettings(); sender.sendMessage(Component.text("JARVIS Bridge reloaded", NamedTextColor.GREEN)); }
            default -> { return false; }
        }
        return true;
    }
}
