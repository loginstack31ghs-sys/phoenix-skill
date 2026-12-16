package com.valo;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.function.Consumer;

/** Valorant Phoenix: Blaze, Curveball, Hot Hands, Run It Back */
public class Phoenix implements Listener {

    /** true = sol tik (ValoAgents tarafindan ayarlanir) */
    static boolean left = false;

    private static final Particle.DustOptions ORANGE = new Particle.DustOptions(Color.fromRGB(255, 120, 0), 1.5f);
    private static final Particle.DustOptions GOLD = new Particle.DustOptions(Color.fromRGB(255, 200, 40), 1.3f);
    private static final Particle.DustOptions WHITE = new Particle.DustOptions(Color.WHITE, 2.2f);

    private static final int ULT_TICKS = 200; // 10 saniye

    private final JavaPlugin plugin;
    private final Map<UUID, Ult> ults = new HashMap<>();

    private static class Ult {
        Location origin;
        BossBar bar;
        BukkitTask task;
    }

    public Phoenix(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void shutdown() {
        for (Ult u : ults.values()) {
            if (u.task != null) u.task.cancel();
            if (u.bar != null) u.bar.removeAll();
        }
        ults.clear();
    }

    public static List<String> lore(String id) {
        switch (id) {
            case "phx_blaze":
                return List.of("§6Ates duvari kurar. Duvar gorusu keser,", "§6icinden gecene hasar verir, sana can verir.",
                        "§eSag tik: §fduz duvar", "§eShift + sag tik: §fsaga kivrilan duvar", "§eSol tik: §fsola kivrilan duvar");
            case "phx_flash":
                return List.of("§6Kivrilan flas atar. Flasa bakanlar kor olur.", "§6(Sen etkilenmezsin)",
                        "§eSag tik: §fsaga kivrilir", "§eSol tik: §fsola kivrilir");
            case "phx_hot":
                return List.of("§6Ates topu atar, dustugu yerde ates havuzu olur.", "§6Havuzda durursan can kazanirsin, dusman yanar.",
                        "§eSag/Sol tik: §fat");
            case "phx_ult":
                return List.of("§6Bulundugun yeri isaretler. 10 saniye sonra", "§6veya olurken isaretli yere geri donersin.",
                        "§eSag/Sol tik: §fkullan");
            default:
                return List.of();
        }
    }

    // ==================== Yardimcilar ====================
    private double maxHp(Player p) {
        return p.getAttribute(Attribute.MAX_HEALTH).getValue();
    }

    private void heal(Player p, double amt) {
        p.setHealth(Math.min(maxHp(p), p.getHealth() + amt));
    }

    private void fireProof(Player p) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 30, 0, false, false));
    }

    private void burn(Player owner, LivingEntity e, double dmg) {
        e.setFireTicks(60);
        e.damage(dmg, owner);
    }

    private static void fx(Location l, Particle par, int n, double ox, double oy, double oz, double sp) {
        l.getWorld().spawnParticle(par, l, n, ox, oy, oz, sp);
    }

    private static void dust(Location l, int n, double ox, double oy, double oz, Particle.DustOptions d) {
        l.getWorld().spawnParticle(Particle.DUST, l, n, ox, oy, oz, 0, d);
    }

    private Vector rotY(Vector v, double rad) {
        double c = Math.cos(rad), s = Math.sin(rad);
        return new Vector(v.getX() * c - v.getZ() * s, v.getY(), v.getX() * s + v.getZ() * c);
    }

    /** Yerin ustunu bulur (asagi tarar). */
    private Location ground(Location l) {
        World w = l.getWorld();
        int bx = l.getBlockX(), bz = l.getBlockZ();
        int by = (int) Math.floor(l.getY()) + 1;
        for (int i = 0; i < 10; i++) {
            Block b = w.getBlockAt(bx, by - i, bz);
            if (!b.isPassable()) return new Location(w, l.getX(), b.getY() + 1.05, l.getZ());
        }
        return l.clone();
    }

    /** Duvar icin: onceki yukseklige yakin zemin bulur, yoksa null. */
    private Location groundNear(Location l, double refY) {
        World w = l.getWorld();
        int bx = l.getBlockX(), bz = l.getBlockZ();
        int by = (int) Math.floor(refY);
        for (int dy = 1; dy >= -3; dy--) {
            Block b = w.getBlockAt(bx, by + dy, bz);
            if (b.isPassable() && !b.isLiquid()
                    && !w.getBlockAt(bx, by + dy - 1, bz).isPassable()
                    && w.getBlockAt(bx, by + dy + 1, bz).isPassable()) {
                return new Location(w, l.getX(), by + dy, l.getZ());
            }
        }
        return null;
    }

    private void sphereBurst(Location c, double maxR, int ticks, Particle par, Particle.DustOptions dopt, int pts) {
        new BukkitRunnable() {
            int t = 0;
            public void run() {
                t++;
                double r = maxR * t / ticks;
                for (int i = 0; i < pts; i++) {
                    double u = Math.random() * 2 - 1, a = Math.random() * Math.PI * 2, s = Math.sqrt(1 - u * u);
                    Location pt = c.clone().add(r * s * Math.cos(a), r * u, r * s * Math.sin(a));
                    if (par != null) fx(pt, par, 1, 0, 0, 0, 0);
                    if (dopt != null) dust(pt, 1, 0, 0, 0, dopt);
                }
                if (t >= ticks) cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void ringBurst(Location c, double maxR, int ticks, Particle par) {
        new BukkitRunnable() {
            int t = 0;
            public void run() {
                t++;
                double r = maxR * t / ticks;
                for (int i = 0; i < 40; i++) {
                    double a = i * Math.PI * 2 / 40;
                    fx(c.clone().add(Math.cos(a) * r, 0.15, Math.sin(a) * r), par, 1, 0.02, 0.05, 0.02, 0.01);
                }
                if (t >= ticks) cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /** Fizik tabanli mermi: kivrilma + yercekimi + blok carpmasi. */
    private void fly(Location start, Vector vel, double gravity, double turn, int turnFrom, int turnTo, int life,
                     Consumer<Location> trail, Consumer<Location> end) {
        new BukkitRunnable() {
            Location loc = start.clone();
            Vector v = vel.clone();
            int t = 0;
            public void run() {
                t++;
                if (t >= turnFrom && t <= turnTo) v = rotY(v, turn);
                v.setY(v.getY() - gravity);
                double speed = v.length();
                RayTraceResult r = loc.getWorld().rayTraceBlocks(loc, v.clone().normalize(), speed, FluidCollisionMode.NEVER, true);
                if (r != null) {
                    Location hit = r.getHitPosition().toLocation(loc.getWorld());
                    hit.subtract(v.clone().normalize().multiply(0.15));
                    end.accept(hit);
                    cancel();
                    return;
                }
                for (int i = 0; i < 3; i++) trail.accept(loc.clone().add(v.clone().multiply(i / 3.0)));
                loc = loc.clone().add(v);
                if (t >= life) {
                    end.accept(loc);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    // ==================== CURVEBALL (Flas) ====================
    public void flash(Player p) {
        int dir = left ? -1 : 1; // +1 saga, -1 sola
        Location eye = p.getEyeLocation();
        p.swingMainHand();
        p.getWorld().playSound(eye, Sound.ENTITY_BLAZE_SHOOT, 1f, 1.7f);
        p.getWorld().playSound(eye, Sound.ITEM_FIRECHARGE_USE, 1f, 1.5f);
        Vector v = eye.getDirection().multiply(0.85);
        Location start = eye.clone().add(eye.getDirection().multiply(0.6)).add(0, -0.25, 0);
        fly(start, v, 0.008, dir * Math.toRadians(4.5), 6, 24, 30,
                pt -> {
                    fx(pt, Particle.FLAME, 2, 0.03, 0.03, 0.03, 0.004);
                    dust(pt, 2, 0.08, 0.08, 0.08, GOLD);
                    fx(pt, Particle.END_ROD, 1, 0.02, 0.02, 0.02, 0.0);
                },
                pt -> popFlash(p, pt));
    }

    private void popFlash(Player owner, Location l) {
        World w = l.getWorld();
        fx(l, Particle.END_ROD, 140, 0.3, 0.3, 0.3, 0.4);
        fx(l, Particle.FIREWORK, 70, 0.2, 0.2, 0.2, 0.3);
        fx(l, Particle.FLAME, 70, 0.3, 0.3, 0.3, 0.25);
        dust(l, 90, 1.3, 1.3, 1.3, WHITE);
        sphereBurst(l, 4.5, 8, Particle.END_ROD, null, 36);
        sphereBurst(l, 3.0, 6, null, GOLD, 24);
        w.playSound(l, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 2.5f, 1.2f);
        w.playSound(l, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 2f);

        for (Entity en : w.getNearbyEntities(l, 45, 45, 45)) {
            if (!(en instanceof LivingEntity le) || en.equals(owner) || en instanceof ArmorStand) continue;
            Location eye = le.getEyeLocation();
            Vector to = l.toVector().subtract(eye.toVector());
            double dist = to.length();
            if (dist > 45 || dist < 0.01) continue;
            Vector dn = to.clone().normalize();
            if (w.rayTraceBlocks(eye, dn, dist, FluidCollisionMode.NEVER, true) != null) continue; // duvar arkasi
            double dot = eye.getDirection().dot(dn);
            int ticks;
            if (dot > 0.8) ticks = 70;
            else if (dot > 0.5) ticks = 50;
            else if (dot > 0.15) ticks = 25;
            else continue;
            ticks = (int) (ticks * Math.max(0.5, 1.0 - dist / 70.0));
            le.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, ticks, 0, false, false));
            if (le instanceof Player pl) {
                pl.playSound(pl.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1f, 0.6f);
                pl.sendTitle("§f§lFLASHED", "", 0, 10, 10);
            }
        }
    }

    // ==================== HOT HANDS (Ates Topu) ====================
    public void hot(Player p) {
        Location eye = p.getEyeLocation();
        p.swingMainHand();
        p.getWorld().playSound(eye, Sound.ENTITY_BLAZE_SHOOT, 1.2f, 0.8f);
        Vector v = eye.getDirection().multiply(0.8).add(new Vector(0, 0.12, 0));
        Location start = eye.clone().add(eye.getDirection().multiply(0.6)).add(0, -0.25, 0);
        fly(start, v, 0.035, 0, 0, 0, 34,
                pt -> {
                    fx(pt, Particle.FLAME, 3, 0.06, 0.06, 0.06, 0.01);
                    fx(pt, Particle.SMALL_FLAME, 2, 0.1, 0.1, 0.1, 0.01);
                    fx(pt, Particle.DRIPPING_LAVA, 1, 0.05, 0.05, 0.05, 0);
                    dust(pt, 2, 0.1, 0.1, 0.1, ORANGE);
                },
                pt -> pool(p, pt));
    }

    private void pool(Player owner, Location impact) {
        Location c = ground(impact);
        World w = c.getWorld();
        final double R = 3.5;
        w.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.9f);
        w.playSound(c, Sound.ITEM_FIRECHARGE_USE, 1.5f, 0.6f);
        fx(c.clone().add(0, 0.3, 0), Particle.FLAME, 140, 0.6, 0.4, 0.6, 0.25);
        fx(c.clone().add(0, 0.3, 0), Particle.LAVA, 35, 0.8, 0.3, 0.8, 0);
        fx(c.clone().add(0, 0.3, 0), Particle.POOF, 25, 0.5, 0.3, 0.5, 0.08);
        ringBurst(c, R, 6, Particle.FLAME);

        new BukkitRunnable() {
            int t = 0;
            public void run() {
                t++;
                double r = R * Math.min(1.0, t / 6.0);
                // ic dolgu
                for (int i = 0; i < 16; i++) {
                    double a = Math.random() * Math.PI * 2, d = Math.sqrt(Math.random()) * r;
                    Location pt = c.clone().add(Math.cos(a) * d, 0.05, Math.sin(a) * d);
                    fx(pt, Particle.FLAME, 1, 0.05, 0.12, 0.05, 0.02);
                    if (i % 4 == 0) fx(pt, Particle.SMALL_FLAME, 1, 0.1, 0.3, 0.1, 0.02);
                }
                // donen kenar halkasi
                for (int i = 0; i < 28; i++) {
                    double a = i * Math.PI * 2 / 28 + t * 0.15;
                    Location pt = c.clone().add(Math.cos(a) * r, 0.1, Math.sin(a) * r);
                    fx(pt, Particle.FLAME, 1, 0.02, 0.15, 0.02, 0.01);
                    if (i % 3 == 0) dust(pt.clone().add(0, 0.3, 0), 1, 0.05, 0.2, 0.05, ORANGE);
                }
                // kor / duman
                fx(c.clone().add(0, 0.4, 0), Particle.LAVA, 1, r / 2, 0.2, r / 2, 0);
                if (t % 6 == 0) fx(c.clone().add(0, 0.8, 0), Particle.CAMPFIRE_COSY_SMOKE, 2, r / 3, 0.2, r / 3, 0.02);
                if (t % 20 == 0) w.playSound(c, Sound.BLOCK_FIRE_AMBIENT, 1.6f, 0.8f);

                if (t % 5 == 0) {
                    for (Entity en : w.getNearbyEntities(c, R, 2.5, R)) {
                        if (!(en instanceof LivingEntity le) || en instanceof ArmorStand) continue;
                        double dx = le.getLocation().getX() - c.getX(), dz = le.getLocation().getZ() - c.getZ();
                        if (dx * dx + dz * dz > R * R) continue;
                        if (le.equals(owner)) {
                            heal(owner, 1.5);
                            fireProof(owner);
                            if (t % 10 == 0) fx(owner.getLocation().add(0, 2.2, 0), Particle.HEART, 1, 0.3, 0.1, 0.3, 0);
                        } else if (t % 10 == 0) {
                            burn(owner, le, 2.0);
                        }
                    }
                }
                if (t >= 100) {
                    fx(c.clone().add(0, 0.3, 0), Particle.POOF, 20, r / 2, 0.2, r / 2, 0.03);
                    w.playSound(c, Sound.BLOCK_FIRE_EXTINGUISH, 1f, 1f);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    // ==================== BLAZE (Ates Duvari) ====================
    public void blaze(Player p) {
        int curve = left ? -1 : (p.isSneaking() ? 1 : 0); // +1 sag, -1 sol
        World w = p.getWorld();
        Vector h = p.getEyeLocation().getDirection().setY(0);
        if (h.lengthSquared() < 1e-4) h = new Vector(0, 0, 1);
        h.normalize();
        p.swingMainHand();
        w.playSound(p.getLocation(), Sound.ITEM_FIRECHARGE_USE, 1.3f, 0.7f);
        w.playSound(p.getLocation(), Sound.ENTITY_BLAZE_SHOOT, 1f, 0.6f);

        List<Location> pts = new ArrayList<>();
        Location cur = groundNear(p.getLocation().add(h.clone().multiply(1.5)), p.getLocation().getY());
        if (cur == null) cur = p.getLocation().clone().add(h.clone().multiply(1.5));
        Vector dir = h.clone();
        for (int i = 0; i < 24; i++) {
            if (curve != 0 && i >= 3) dir = rotY(dir, curve * Math.toRadians(5.0));
            Location nxt = cur.clone().add(dir.clone().multiply(0.5));
            Location g = groundNear(nxt, cur.getY());
            if (g == null) break;
            pts.add(g);
            cur = g;
        }
        if (pts.isEmpty()) {
            w.playSound(p.getLocation(), Sound.BLOCK_FIRE_EXTINGUISH, 1f, 1f);
            return;
        }
        runWall(p, pts);
    }

    private void runWall(Player owner, List<Location> pts) {
        World w = pts.get(0).getWorld();
        final int life = 170;
        new BukkitRunnable() {
            int t = 0;
            public void run() {
                t++;
                int shown = Math.min(pts.size(), (int) Math.ceil(t * 1.4));
                if (shown < pts.size()) { // buyume ucu
                    Location lead = pts.get(shown - 1).clone().add(0, 1, 0);
                    fx(lead, Particle.FLAME, 25, 0.25, 0.9, 0.25, 0.08);
                    fx(lead, Particle.LAVA, 2, 0.3, 0.6, 0.3, 0);
                    if (t % 3 == 0) w.playSound(lead, Sound.ITEM_FIRECHARGE_USE, 0.8f, 0.8f + 0.7f * shown / pts.size());
                }
                boolean fade = t > life - 25;
                if (t % 2 == 0) {
                    for (int i = 0; i < shown; i++) {
                        if (fade && (i + t / 2) % 2 == 0) continue;
                        Location b = pts.get(i);
                        Location mid = b.clone().add(0, 1.3, 0);
                        fx(mid, Particle.FLAME, fade ? 3 : 6, 0.18, 1.25, 0.18, 0.01);
                        if (i % 2 == 0) dust(b.clone().add(0, 1.5, 0), 2, 0.2, 1.2, 0.2, ORANGE);
                        if (Math.random() < 0.25) fx(b.clone().add(0, 2.8, 0), Particle.CAMPFIRE_COSY_SMOKE, 1, 0.1, 0.1, 0.1, 0.02);
                        if (Math.random() < 0.15) fx(mid, Particle.LAVA, 1, 0.2, 1.0, 0.2, 0);
                    }
                }
                if (t % 12 == 0) w.playSound(pts.get(shown / 2 >= pts.size() ? pts.size() - 1 : shown / 2), Sound.BLOCK_FIRE_AMBIENT, 1.6f, 0.8f);
                if (t % 5 == 0) wallEffects(owner, pts, shown, t);
                if (t >= life) {
                    Location m = pts.get(pts.size() / 2).clone().add(0, 1, 0);
                    fx(m, Particle.POOF, 30, 2, 1, 2, 0.03);
                    w.playSound(m, Sound.BLOCK_FIRE_EXTINGUISH, 1.2f, 0.9f);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void wallEffects(Player owner, List<Location> pts, int shown, int t) {
        Location c = pts.get(Math.min(pts.size() - 1, shown / 2));
        double rad = pts.size() * 0.3 + 3;
        for (Entity en : c.getWorld().getNearbyEntities(c, rad, 6, rad)) {
            if (!(en instanceof LivingEntity le) || en instanceof ArmorStand) continue;
            Location el = le.getLocation();
            boolean in = false;
            for (int i = 0; i < shown; i++) {
                Location b = pts.get(i);
                double dx = el.getX() - b.getX(), dz = el.getZ() - b.getZ();
                if (dx * dx + dz * dz <= 1.3 * 1.3 && el.getY() >= b.getY() - 1.8 && el.getY() <= b.getY() + 3) {
                    in = true;
                    break;
                }
            }
            if (!in) continue;
            if (le.equals(owner)) {
                heal(owner, 1.5);
                fireProof(owner);
                if (t % 20 == 0) fx(owner.getLocation().add(0, 2.2, 0), Particle.HEART, 1, 0.3, 0.1, 0.3, 0);
            } else if (t % 10 == 0) {
                burn(owner, le, 2.5);
            }
        }
    }

    // ==================== RUN IT BACK (Ulti) ====================
    public void ult(Player p) {
        if (ults.containsKey(p.getUniqueId())) {
            p.sendMessage("§cRun It Back zaten aktif!");
            return;
        }
        Location origin = p.getLocation().clone();
        World w = origin.getWorld();
        BossBar bar = Bukkit.createBossBar("§6§lRUN IT BACK", BarColor.YELLOW, BarStyle.SEGMENTED_10);
        bar.addPlayer(p);
        Ult u = new Ult();
        u.origin = origin;
        u.bar = bar;
        ults.put(p.getUniqueId(), u);

        p.swingMainHand();
        w.playSound(origin, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1.5f, 1.2f);
        w.playSound(origin, Sound.ITEM_TOTEM_USE, 0.6f, 1.6f);
        w.playSound(origin, Sound.ENTITY_BLAZE_SHOOT, 1.2f, 0.5f);
        fx(origin.clone().add(0, 1, 0), Particle.FLAME, 150, 0.5, 0.8, 0.5, 0.3);
        fx(origin.clone().add(0, 1, 0), Particle.LAVA, 40, 0.8, 0.8, 0.8, 0);
        sphereBurst(origin.clone().add(0, 1, 0), 3.5, 8, Particle.FLAME, ORANGE, 30);
        ringBurst(origin, 4.5, 8, Particle.FLAME);
        p.sendTitle("§6§lRUN IT BACK", "§e10 saniye sonra buraya donecegin", 5, 30, 10);

        u.task = new BukkitRunnable() {
            int t = 0;
            public void run() {
                if (!p.isOnline() || p.isDead()) {
                    cleanup(p);
                    return;
                }
                t++;
                int remain = ULT_TICKS - t;
                u.bar.setProgress(Math.max(0, Math.min(1, remain / (double) ULT_TICKS)));
                u.bar.setTitle("§6§lRUN IT BACK §e" + (int) Math.ceil(remain / 20.0) + "sn");

                // --- isaretli noktada alev sutunu + spiral ---
                double a = t * 0.35;
                for (int k = 0; k < 3; k++) {
                    double ang = a + k * Math.PI * 2 / 3;
                    double y = (t * 0.08 + k * 0.8) % 2.4;
                    Location sp = origin.clone().add(Math.cos(ang) * 0.9, y, Math.sin(ang) * 0.9);
                    fx(sp, Particle.FLAME, 1, 0.02, 0.02, 0.02, 0.005);
                    fx(sp, Particle.SOUL_FIRE_FLAME, 1, 0.02, 0.02, 0.02, 0.005);
                }
                for (int i = 0; i < 16; i++) { // zemin halkasi
                    double ang = i * Math.PI * 2 / 16 - t * 0.1;
                    dust(origin.clone().add(Math.cos(ang) * 1.1, 0.1, Math.sin(ang) * 1.1), 1, 0, 0, 0, ORANGE);
                }
                if (t % 2 == 0) {
                    fx(origin.clone().add(0, 1.2, 0), Particle.FLAME, 3, 0.1, 1.1, 0.1, 0.005);
                    dust(origin.clone().add(0, 1.2, 0), 6, 0.22, 0.6, 0.22, GOLD); // hayalet silueti
                }
                if (t % 20 == 0) w.playSound(origin, Sound.BLOCK_BEACON_AMBIENT, 1.2f, 1.6f);

                // --- oyuncunun izi ---
                if (t % 2 == 0) {
                    Location feet = p.getLocation().add(0, 0.1, 0);
                    fx(feet, Particle.FLAME, 3, 0.2, 0.05, 0.2, 0.01);
                    dust(feet, 3, 0.25, 0.1, 0.25, ORANGE);
                }
                // --- oyuncudan isaretli noktaya altin cizgi ---
                if (t % 4 == 0 && p.getWorld().equals(origin.getWorld())) {
                    Location from = p.getLocation().add(0, 1, 0), to = origin.clone().add(0, 1, 0);
                    double d = from.distance(to);
                    if (d > 2 && d < 40) {
                        Vector step = to.toVector().subtract(from.toVector()).normalize();
                        Location pt = from.clone();
                        for (double s = 0; s < d; s += 1.0) {
                            dust(pt, 1, 0.03, 0.03, 0.03, GOLD);
                            pt.add(step);
                        }
                    }
                }
                // --- son 3 saniye bip ---
                if (remain <= 60 && remain > 0 && remain % 20 == 0) {
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1.5f);
                }
                if (t >= ULT_TICKS) finish(p, false);
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void cleanup(Player p) {
        Ult u = ults.remove(p.getUniqueId());
        if (u == null) return;
        if (u.task != null) u.task.cancel();
        u.bar.removeAll();
    }

    private void finish(Player p, boolean byDeath) {
        Ult u = ults.remove(p.getUniqueId());
        if (u == null) return;
        if (u.task != null) u.task.cancel();
        u.bar.removeAll();

        Location from = p.getLocation().clone();
        World fw = from.getWorld();
        fx(from.clone().add(0, 1, 0), Particle.FLAME, 120, 0.4, 0.8, 0.4, 0.3);
        fx(from.clone().add(0, 1, 0), Particle.LAVA, 25, 0.5, 0.5, 0.5, 0);
        sphereBurst(from.clone().add(0, 1, 0), 2.5, 6, Particle.FLAME, null, 25);
        fw.playSound(from, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.7f);

        Location dest = u.origin.clone();
        p.teleport(dest);
        p.setFallDistance(0);
        p.setVelocity(new Vector(0, 0, 0));
        p.setFireTicks(0);
        if (byDeath) {
            p.setHealth(maxHp(p));
            p.setNoDamageTicks(30);
        }
        p.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 100, 0, false, false));

        World w = dest.getWorld();
        Location c = dest.clone().add(0, 1, 0);
        fx(c, Particle.FLAME, 200, 0.5, 0.9, 0.5, 0.35);
        fx(c, Particle.LAVA, 40, 0.8, 0.8, 0.8, 0);
        fx(c, Particle.END_ROD, 40, 0.4, 0.8, 0.4, 0.25);
        sphereBurst(c, 4.0, 10, Particle.FLAME, ORANGE, 40);
        ringBurst(dest, 5.0, 10, Particle.FLAME);
        w.playSound(dest, Sound.ENTITY_ENDERMAN_TELEPORT, 1.2f, 1.2f);
        w.playSound(dest, Sound.ITEM_TOTEM_USE, 0.7f, 1.4f);
        w.playSound(dest, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1.2f, 0.8f);
        p.sendTitle("§6§lRUN IT BACK", byDeath ? "§eOlumden geri dondun!" : "§eIsaretli yere geri dondun", 3, 25, 10);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (!ults.containsKey(p.getUniqueId())) return;
        if (p.getHealth() - e.getFinalDamage() > 0) return;
        e.setCancelled(true);
        finish(p, true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        cleanup(e.getPlayer());
    }
}
