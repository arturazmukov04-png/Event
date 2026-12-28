package ru.smp.bloodblade;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/** Постройка арены и точное восстановление местности. */
public class Arena {
    private static final int PER_TICK = 1500;
    private final BloodBladePlugin plugin;
    private final File backup;
    public final World world;
    public final int cx, cy, cz, radius, height;
    private BukkitTask task;

    public Arena(BloodBladePlugin plugin, Location c, int radius, int height) {
        this.plugin = plugin;
        this.backup = new File(plugin.getDataFolder(), "arena-backup.txt");
        this.world = c.getWorld();
        this.cx = c.getBlockX();
        this.cy = c.getBlockY();
        this.cz = c.getBlockZ();
        this.radius = radius;
        this.height = height;
    }

    public boolean contains(Location l) {
        if (!world.equals(l.getWorld())) return false;
        int dx = l.getBlockX() - cx, dz = l.getBlockZ() - cz, y = l.getBlockY();
        return dx * dx + dz * dz <= radius * radius && y >= cy - 1 && y <= cy + height;
    }

    /** null = можно строить, иначе причина отказа (чтобы не уничтожить постройки игроков). */
    public String problem() {
        if (cy - 1 < world.getMinHeight() || cy + height + 1 >= world.getMaxHeight())
            return "неподходящая высота Y";
        for (int x = (cx - radius) >> 4; x <= (cx + radius) >> 4; x++) {
            for (int z = (cz - radius) >> 4; z <= (cz + radius) >> 4; z++) {
                Chunk chunk = world.getChunkAt(x, z);
                for (var state : chunk.getTileEntities())
                    if (contains(state.getLocation()))
                        return "в зоне есть сундуки/печи/таблички и т.п. на " + state.getX() + " " + state.getY() + " " + state.getZ();
                for (Entity e : chunk.getEntities())
                    if ((e instanceof Hanging || e instanceof ArmorStand) && contains(e.getLocation()))
                        return "в зоне есть рамки, картины или стойки для брони";
            }
        }
        return null;
    }

    private List<int[]> positions() {
        List<int[]> list = new ArrayList<>();
        for (int y = cy - 1; y <= cy + height; y++)
            for (int x = -radius; x <= radius; x++)
                for (int z = -radius; z <= radius; z++)
                    if (x * x + z * z <= radius * radius) list.add(new int[]{cx + x, y, cz + z});
        return list;
    }

    private Material design(int x, int y, int z) {
        int dx = x - cx, dz = z - cz;
        double d = Math.sqrt(dx * dx + dz * dz);
        boolean wall = d > radius - 1.5;
        if (y == cy - 1) {
            if ((dx % 8 == 0 && dz % 8 == 0)) return Material.SHROOMLIGHT;
            if (d < 3) return Material.REDSTONE_BLOCK;
            if ((int) d % 6 == 0 || dx == 0 || dz == 0) return Material.RED_NETHER_BRICKS;
            return (Math.floorMod(x * 31 + z * 17, 7) == 0) ? Material.NETHER_WART_BLOCK : Material.BLACKSTONE;
        }
        if (y == cy + height) return Material.BARRIER;
        if (wall) {
            double angle = Math.toDegrees(Math.atan2(dz, dx)) + 180;
            if (angle % 30 < 4) return (y - cy) % 4 == 2 ? Material.SHROOMLIGHT : Material.CRIMSON_HYPHAE;
            if (y - cy < 2) return Material.POLISHED_BLACKSTONE_BRICKS;
            return y - cy == height - 1 ? Material.RED_NETHER_BRICKS : Material.RED_STAINED_GLASS;
        }
        return Material.AIR;
    }

    /** Сначала сохраняет местность на диск, потом строит по частям. */
    public void build(Runnable done) throws IOException {
        List<int[]> list = positions();
        plugin.getDataFolder().mkdirs();
        File tmp = new File(backup.getPath() + ".tmp");
        try (PrintWriter out = new PrintWriter(tmp, StandardCharsets.UTF_8)) {
            out.println(world.getName());
            for (int[] p : list)
                out.println(p[0] + ";" + p[1] + ";" + p[2] + ";" + world.getBlockAt(p[0], p[1], p[2]).getBlockData().getAsString());
            if (out.checkError()) throw new IOException("не удалось записать копию местности");
        }
        Files.move(tmp.toPath(), backup.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        run(list.size(), i -> {
            int[] p = list.get(i);
            world.getBlockAt(p[0], p[1], p[2]).setType(design(p[0], p[1], p[2]), false);
        }, done);
    }

    private interface Step { void apply(int index); }

    private void run(int size, Step step, Runnable done) {
        task = new BukkitRunnable() {
            int i = 0;
            @Override public void run() {
                for (int n = 0; n < PER_TICK && i < size; n++) step.apply(i++);
                if (i >= size) {
                    cancel();
                    done.run();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    public void cancelTask() {
        if (task != null) task.cancel();
    }

    /** Восстанавливает местность из файла. instant = за один тик (выключение/после сбоя). */
    public static void restore(BloodBladePlugin plugin, Arena arena, boolean instant, Runnable done) {
        File file = new File(plugin.getDataFolder(), "arena-backup.txt");
        if (arena != null) arena.cancelTask();
        if (!file.exists()) { done.run(); return; }
        try {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            World w = Bukkit.getWorld(lines.get(0));
            if (w == null) {
                plugin.getLogger().severe("Мир " + lines.get(0) + " не загружен, копия арены сохранена.");
                done.run();
                return;
            }
            Step step = i -> {
                String[] s = lines.get(i + 1).split(";", 4);
                Block b = w.getBlockAt(Integer.parseInt(s[0]), Integer.parseInt(s[1]), Integer.parseInt(s[2]));
                b.setBlockData(Bukkit.createBlockData(s[3]), false);
            };
            Runnable finish = () -> { file.delete(); done.run(); };
            if (instant || arena == null) {
                for (int i = 0; i < lines.size() - 1; i++) step.apply(i);
                finish.run();
            } else {
                arena.run(lines.size() - 1, step, finish);
            }
        } catch (Exception e) {
            plugin.getLogger().severe("Ошибка восстановления арены: " + e);
            done.run();
        }
    }
}
