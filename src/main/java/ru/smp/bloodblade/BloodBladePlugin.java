package ru.smp.bloodblade;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.boss.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.*;

public class BloodBladePlugin extends JavaPlugin {
    public enum State { IDLE, COUNTDOWN, BUILDING, FIGHT, RESTORING }

    /** Куда и в каком режиме вернуть игрока. */
    public record Return(Location loc, GameMode mode) {}

    State state = State.IDLE;
    Arena arena;
    final Set<UUID> joined = new LinkedHashSet<>();
    final Set<UUID> fighters = new LinkedHashSet<>();
    final Map<UUID, Return> returns = new HashMap<>();
    private BossBar bar;
    private String name;
    private int total, left, fightTime;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadReturns();
        Arena.restore(this, null, true, () -> {}); // если сервер упал во время ивента
        getServer().getPluginManager().registerEvents(new EventListeners(this), this);
        getServer().getScheduler().runTaskTimer(this, this::second, 20L, 20L);
        getServer().getScheduler().runTaskTimer(this, this::particles, 5L, 5L);
    }

    @Override
    public void onDisable() {
        for (UUID id : new ArrayList<>(fighters)) sendBack(Bukkit.getPlayer(id));
        fighters.clear();
        if (arena != null) Arena.restore(this, arena, true, () -> {});
        if (bar != null) bar.removeAll();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        String sub = args.length > 0 ? args[0].toLowerCase() : "";
        if (args.length == 1 && (sub.equals("join") || sub.equals("leave"))) {
            if (!(sender instanceof Player p)) return true;
            if (state != State.COUNTDOWN) {
                msg(p, "Сейчас нет открытой регистрации.");
            } else if (sub.equals("join")) {
                joined.add(p.getUniqueId());
                msg(p, "Ты участвуешь! Игроков: " + joined.size());
            } else {
                joined.remove(p.getUniqueId());
                msg(p, "Ты вышел из ивента.");
            }
            return true;
        }
        if (!sender.hasPermission("bloodblade.admin")) {
            msg(sender, "Нет прав. Участие: /bloodblade join");
            return true;
        }
        if (args.length == 1 && sub.equals("setreward")) {
            if (!(sender instanceof Player p) || p.getInventory().getItemInMainHand().getType().isAir()) {
                msg(sender, "Возьми Кровавый клинок в руку.");
                return true;
            }
            YamlConfiguration yml = new YamlConfiguration();
            yml.set("item", p.getInventory().getItemInMainHand().clone());
            try {
                yml.save(new File(getDataFolder(), "reward.yml"));
                msg(p, "Награда сохранена.");
            } catch (Exception e) {
                msg(p, "Ошибка сохранения: " + e.getMessage());
            }
            return true;
        }
        if (args.length == 1 && sub.equals("stop")) {
            if (state == State.IDLE || state == State.RESTORING) msg(sender, "Нечего останавливать.");
            else finish(null, "Ивент остановлен администратором.");
            return true;
        }
        if (args.length != 4) return false;
        start(sender, args);
        return true;
    }

    private void start(CommandSender sender, String[] a) {
        if (state != State.IDLE) { msg(sender, "Ивент уже идёт."); return; }
        if (reward() == null) { msg(sender, "Сначала: /bloodblade setreward с клинком в руке."); return; }
        if (new File(getDataFolder(), "arena-backup.txt").exists()) {
            msg(sender, "Прошлая арена не восстановлена, смотри консоль."); return;
        }
        Location base = sender instanceof Player p ? p.getLocation()
                : new Location(Bukkit.getWorlds().get(0), 0, 64, 0);
        Location center;
        int seconds;
        try {
            center = new Location(base.getWorld(), coord(a[0], base.getX()), coord(a[1], base.getY()), coord(a[2], base.getZ()));
            String t = a[3].toLowerCase();
            int mult = t.endsWith("m") || t.endsWith("м") ? 60 : 1;
            seconds = Integer.parseInt(t.replaceAll("[smсм]$", "")) * mult;
        } catch (NumberFormatException e) {
            msg(sender, "Пример: /bloodblade 100 70 -200 5m"); return;
        }
        if (seconds < 5 || seconds > 86400) { msg(sender, "Время: от 5 секунд до 24 часов."); return; }
        Arena a2 = new Arena(this, center,
                Math.max(10, Math.min(40, getConfig().getInt("arena-radius", 25))),
                Math.max(6, Math.min(20, getConfig().getInt("arena-height", 9))));
        String problem = a2.problem();
        if (problem != null) { msg(sender, "Здесь строить нельзя: " + problem); return; }

        arena = a2;
        name = "Кровавая жатва";
        total = left = seconds;
        joined.clear();
        state = State.COUNTDOWN;
        bar = Bukkit.createBossBar("§c" + name, BarColor.RED, BarStyle.SOLID);
        Bukkit.broadcastMessage("§4☠ §cИвент «" + name + "» на " + arena.cx + " " + arena.cy + " " + arena.cz
                + " через " + format(seconds) + "! Участвовать: §f/bloodblade join");
    }

    private static double coord(String s, double base) {
        if (s.startsWith("~")) return base + (s.length() == 1 ? 0 : Double.parseDouble(s.substring(1)));
        return Double.parseDouble(s);
    }

    private static String format(int s) {
        return String.format("%d:%02d", s / 60, s % 60);
    }

    private void second() {
        if (state == State.IDLE) return;
        for (Player p : Bukkit.getOnlinePlayers()) bar.addPlayer(p);
        if (state == State.COUNTDOWN) {
            left--;
            bar.setTitle("§c☠ " + name + " §f— " + format(left) + " §7(/bloodblade join: " + joined.size() + ")");
            bar.setProgress(Math.max(0, (double) left / total));
            if (left == 30 || left == 10 || (left <= 5 && left > 0))
                Bukkit.broadcastMessage("§cДо «" + name + "»: " + left + " сек.");
            if (left <= 0) open();
        } else if (state == State.FIGHT) {
            fightTime++;
            bar.setTitle("§4" + name + " §f— в живых: " + fighters.size());
            bar.setProgress(1);
            boolean sudden = fightTime >= getConfig().getInt("sudden-death-after", 600);
            if (sudden && fightTime % 2 == 0) {
                for (UUID id : new ArrayList<>(fighters)) {
                    Player p = Bukkit.getPlayer(id);
                    if (p != null && fighters.size() > 1) p.damage(2.0);
                }
            }
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.isDead()) continue;
                boolean fighter = fighters.contains(p.getUniqueId());
                if (fighter && !arena.contains(p.getLocation()))
                    p.teleport(new Location(arena.world, arena.cx + 0.5, arena.cy, arena.cz + 0.5));
                else if (!fighter && p.getGameMode() != GameMode.SPECTATOR && arena.contains(p.getLocation()))
                    eject(p);
            }
        }
    }

    private void particles() {
        if (state != State.COUNTDOWN) return;
        World w = arena.world;
        if (!w.isChunkLoaded(arena.cx >> 4, arena.cz >> 4)) return;
        Particle.DustOptions red = new Particle.DustOptions(Color.fromRGB(150, 0, 0), 2f);
        double phase = System.currentTimeMillis() / 800.0;
        for (int i = 0; i < 90; i++) {
            double ang = i * Math.PI / 45 + phase / 4;
            w.spawnParticle(Particle.DUST, arena.cx + 0.5 + Math.cos(ang) * arena.radius, arena.cy + 0.3,
                    arena.cz + 0.5 + Math.sin(ang) * arena.radius, 1, 0, 0, 0, 0, red, true);
        }
        for (int i = 0; i < 24; i++) {
            double ang = phase + i * 0.6;
            w.spawnParticle(Particle.DUST, arena.cx + 0.5 + Math.cos(ang) * 2, arena.cy + i * 0.4,
                    arena.cz + 0.5 + Math.sin(ang) * 2, 2, 0.1, 0.1, 0.1, 0, red, true);
        }
        Location c = new Location(w, arena.cx + 0.5, arena.cy + 1, arena.cz + 0.5);
        w.spawnParticle(Particle.LAVA, c, 8, 1.5, 0.3, 1.5);
        w.spawnParticle(Particle.DRIPPING_LAVA, c.clone().add(0, 6, 0), 15, 3, 1, 3);
    }

    private void open() {
        joined.removeIf(id -> Bukkit.getPlayer(id) == null || Bukkit.getPlayer(id).isDead());
        int min = Math.max(2, getConfig().getInt("min-players", 2));
        if (joined.size() < min) { finish(null, "Мало участников (нужно " + min + "), ивент отменён."); return; }
        String problem = arena.problem();
        if (problem != null) { finish(null, "Арену построить нельзя: " + problem); return; }
        state = State.BUILDING;
        bar.setTitle("§4Арена поднимается...");
        for (Player p : Bukkit.getOnlinePlayers())
            if (arena.contains(p.getLocation())) eject(p);
        try {
            arena.build(this::fight);
        } catch (Exception e) {
            getLogger().severe("Постройка отменена: " + e);
            finish(null, "Ошибка постройки арены.");
        }
    }

    private void fight() {
        joined.removeIf(id -> Bukkit.getPlayer(id) == null || Bukkit.getPlayer(id).isDead());
        if (joined.size() < 2) { finish(null, "Участники разошлись, ивент отменён."); return; }
        state = State.FIGHT;
        fightTime = 0;
        int i = 0, n = joined.size();
        for (UUID id : joined) {
            Player p = Bukkit.getPlayer(id);
            returns.put(id, new Return(p.getLocation(), p.getGameMode()));
            fighters.add(id);
            double ang = 2 * Math.PI * i++ / n;
            Location spawn = new Location(arena.world, arena.cx + 0.5 + Math.cos(ang) * (arena.radius - 4),
                    arena.cy, arena.cz + 0.5 + Math.sin(ang) * (arena.radius - 4));
            spawn.setDirection(new org.bukkit.util.Vector(-Math.cos(ang), 0, -Math.sin(ang)));
            p.leaveVehicle();
            p.closeInventory();
            p.teleport(spawn);
            p.setGameMode(GameMode.SURVIVAL);
            p.setFlying(false);
            p.setGliding(false);
            p.setHealth(p.getAttribute(Attribute.MAX_HEALTH).getValue());
            p.setFoodLevel(20);
            p.setNoDamageTicks(100);
            p.sendTitle("§4БОЙ!", "§cВыживет только один", 5, 40, 10);
        }
        saveReturns();
    }

    void eliminate(Player p) {
        if (!fighters.remove(p.getUniqueId())) return;
        Bukkit.broadcastMessage("§c" + p.getName() + " выбывает. Осталось: " + fighters.size());
        // проверяем на следующем тике, чтобы обработать одновременные смерти
        getServer().getScheduler().runTask(this, () -> {
            if (state != State.FIGHT || fighters.size() > 1) return;
            Player winner = fighters.isEmpty() ? null : Bukkit.getPlayer(fighters.iterator().next());
            finish(winner, winner == null ? "Победителей нет." : "Победитель: " + winner.getName() + "!");
        });
    }

    private void finish(Player winner, String message) {
        state = State.RESTORING;
        Bukkit.broadcastMessage("§4☠ §c" + message);
        arena.cancelTask();
        for (UUID id : new ArrayList<>(fighters)) sendBack(Bukkit.getPlayer(id));
        fighters.clear();
        joined.clear();
        if (winner != null) {
            for (ItemStack rest : winner.getInventory().addItem(reward()).values()) {
                winner.getWorld().dropItem(winner.getLocation(), rest).setOwner(winner.getUniqueId());
                msg(winner, "Инвентарь полон: клинок лежит у твоих ног.");
            }
        }
        bar.removeAll();
        Arena.restore(this, arena, false, () -> {
            state = State.IDLE;
            arena = null;
        });
    }

    private ItemStack reward() {
        return YamlConfiguration.loadConfiguration(new File(getDataFolder(), "reward.yml")).getItemStack("item");
    }

    private void eject(Player p) {
        int x = arena.cx + arena.radius + 3;
        p.teleport(new Location(arena.world, x + 0.5, arena.world.getHighestBlockYAt(x, arena.cz) + 1, arena.cz + 0.5));
        msg(p, "Ты перемещён за пределы арены.");
    }

    void sendBack(Player p) {
        if (p == null || p.isDead()) return;
        Return r = returns.remove(p.getUniqueId());
        if (r == null) return;
        p.setFireTicks(0);
        p.teleport(r.loc());
        p.setGameMode(r.mode());
        p.setFallDistance(0);
        saveReturns();
    }

    void saveReturns() {
        YamlConfiguration yml = new YamlConfiguration();
        returns.forEach((id, r) -> {
            yml.set(id + ".loc", r.loc());
            yml.set(id + ".mode", r.mode().name());
        });
        try {
            yml.save(new File(getDataFolder(), "returns.yml"));
        } catch (Exception e) {
            getLogger().warning("returns.yml: " + e.getMessage());
        }
    }

    private void loadReturns() {
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "returns.yml"));
        for (String key : yml.getKeys(false)) {
            Location loc = yml.getLocation(key + ".loc");
            if (loc != null) returns.put(UUID.fromString(key),
                    new Return(loc, GameMode.valueOf(yml.getString(key + ".mode", "SURVIVAL"))));
        }
    }

    static void msg(CommandSender s, String text) {
        s.sendMessage("§4[Ивент] §f" + text);
    }
}
