package com.valo;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.*;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.function.Consumer;

public class ValoAgents extends JavaPlugin implements Listener, TabExecutor {

    record Ability(String id, String name, Material icon, int cooldown, Consumer<Player> run) {}

    private final Map<String, List<Ability>> agents = new LinkedHashMap<>();
    private final Map<String, Ability> byId = new HashMap<>();
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
    private final Map<UUID, String> selected = new HashMap<>();
    private NamespacedKey key;
    private Phoenix phoenix;

    @Override
    public void onEnable() {
        key = new NamespacedKey(this, "ability");
        phoenix = new Phoenix(this);
        getServer().getPluginManager().registerEvents(phoenix, this);
        registerAgents();
        getServer().getPluginManager().registerEvents(this, this);
        getCommand("ajan").setExecutor(this);
        getCommand("ajan").setTabCompleter(this);
        getLogger().info("ValoAgents aktif!");
    }

    @Override
    public void onDisable() {
        if (phoenix != null) phoenix.shutdown();
    }

    // ---------- Yardimcilar ----------
    private Location target(Player p, double range) {
        Location eye = p.getEyeLocation();
        RayTraceResult r = p.getWorld().rayTraceBlocks(eye, eye.getDirection(), range);
        if (r != null) return r.getHitPosition().toLocation(p.getWorld());
        return eye.clone().add(eye.getDirection().multiply(range));
    }

    private Collection<LivingEntity> near(Player self, Location l, double r) {
        List<LivingEntity> list = new ArrayList<>();
        for (Entity en : l.getWorld().getNearbyEntities(l, r, r, r)) {
            if (en instanceof LivingEntity le && !en.equals(self) && !(en instanceof ArmorStand)) list.add(le);
        }
        return list;
    }

    private void zone(Location c, int seconds, double radius, Particle particle, Consumer<LivingEntity> effect, Player owner) {
        new BukkitRunnable() {
            int t = 0;
            public void run() {
                if (t >= seconds * 4) { cancel(); return; }
                c.getWorld().spawnParticle(particle, c, 30, radius / 2, radius / 3, radius / 2, 0.01);
                if (effect != null && t % 4 == 0) {
                    for (LivingEntity e : near(owner, c, radius)) effect.accept(e);
                }
                t++;
            }
        }.runTaskTimer(this, 0L, 5L);
    }

    private void pot(LivingEntity e, PotionEffectType t, int ticks, int amp) {
        e.addPotionEffect(new PotionEffect(t, ticks, amp, false, true));
    }

    // ---------- Ajanlar ----------
    private void add(String agent, Ability... abilities) {
        agents.put(agent, List.of(abilities));
        for (Ability a : abilities) byId.put(a.id(), a);
    }

    private void registerAgents() {
        // JETT
        add("jett",
            new Ability("jett_tail", "§bTailwind (Atilma)", Material.FEATHER, 10, p -> {
                Vector v = p.getLocation().getDirection().setY(0.15).normalize().multiply(2.2);
                p.setVelocity(v);
                p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation(), 30, 0.3, 0.3, 0.3, 0.05);
                p.playSound(p.getLocation(), Sound.ENTITY_PHANTOM_FLAP, 1f, 1.5f);
            }),
            new Ability("jett_up", "§bUpdraft (Yukari Ucus)", Material.ELYTRA, 12, p -> {
                p.setVelocity(new Vector(0, 1.3, 0));
                p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation(), 40, 0.4, 0.1, 0.4, 0.1);
                p.playSound(p.getLocation(), Sound.ENTITY_BREEZE_JUMP, 1f, 1f);
            }),
            new Ability("jett_smoke", "§bCloudburst (Sis)", Material.WHITE_WOOL, 20, p -> {
                Location l = target(p, 25);
                p.getWorld().playSound(l, Sound.BLOCK_FIRE_EXTINGUISH, 1f, 1f);
                zone(l.add(0, 1, 0), 6, 3, Particle.CLOUD, null, p);
            })
        );

        // PHOENIX (detayli surum -> Phoenix.java)
        add("phoenix",
            new Ability("phx_blaze", "§6§lBlaze §7(Ates Duvari)", Material.BLAZE_ROD, 20, phoenix::blaze),
            new Ability("phx_flash", "§6§lCurveball §7(Flas)", Material.GLOWSTONE_DUST, 12, phoenix::flash),
            new Ability("phx_hot", "§6§lHot Hands §7(Ates Topu)", Material.FIRE_CHARGE, 15, phoenix::hot),
            new Ability("phx_ult", "§6§lRun It Back §7(Ulti)", Material.NETHER_STAR, 90, phoenix::ult)
        );

        // SAGE
        add("sage",
            new Ability("sage_heal", "§aHealing Orb (Iyilestirme)", Material.GLISTERING_MELON_SLICE, 25, p -> {
                Location l = p.getLocation();
                Player best = p;
                for (Entity en : l.getWorld().getNearbyEntities(l, 10, 10, 10)) {
                    if (en instanceof Player o && o.getHealth() < best.getHealth()) best = o;
                }
                pot(best, PotionEffectType.INSTANT_HEALTH, 1, 1);
                pot(best, PotionEffectType.REGENERATION, 100, 1);
                best.getWorld().spawnParticle(Particle.HEART, best.getLocation().add(0, 2, 0), 10, 0.4, 0.3, 0.4);
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.5f);
            }),
            new Ability("sage_slow", "§aSlow Orb (Yavaslatma)", Material.SNOWBALL, 20, p -> {
                Location l = target(p, 20).add(0, 0.5, 0);
                l.getWorld().playSound(l, Sound.BLOCK_GLASS_BREAK, 1f, 0.8f);
                zone(l, 7, 4, Particle.SNOWFLAKE, e -> pot(e, PotionEffectType.SLOWNESS, 40, 2), p);
            }),
            new Ability("sage_wall", "§aBarrier Orb (Buz Duvari)", Material.PACKED_ICE, 35, p -> {
                Location l = target(p, 8);
                Vector dir = p.getLocation().getDirection().setY(0).normalize();
                Vector side = new Vector(-dir.getZ(), 0, dir.getX());
                List<Location> placed = new ArrayList<>();
                for (int s = -2; s <= 2; s++) for (int h = 0; h < 3; h++) {
                    Location b = l.clone().add(side.clone().multiply(s)).add(0, h, 0);
                    if (b.getBlock().getType().isAir()) {
                        b.getBlock().setType(Material.PACKED_ICE);
                        placed.add(b);
                    }
                }
                l.getWorld().playSound(l, Sound.BLOCK_GLASS_PLACE, 1f, 0.7f);
                Bukkit.getScheduler().runTaskLater(this, () -> {
                    for (Location b : placed) if (b.getBlock().getType() == Material.PACKED_ICE) b.getBlock().setType(Material.AIR);
                }, 20L * 12);
            })
        );

        // OMEN
        add("omen",
            new Ability("omen_tp", "§5Shrouded Step (Isinlan)", Material.ENDER_PEARL, 12, p -> {
                Location t = target(p, 12);
                t.setDirection(p.getLocation().getDirection());
                Location safe = t.clone().subtract(p.getLocation().getDirection().multiply(0.5));
                safe.setY(Math.floor(safe.getY()));
                p.getWorld().spawnParticle(Particle.PORTAL, p.getLocation(), 60, 0.5, 1, 0.5, 0.5);
                p.teleport(safe);
                p.getWorld().spawnParticle(Particle.PORTAL, safe, 60, 0.5, 1, 0.5, 0.5);
                p.playSound(safe, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
            }),
            new Ability("omen_para", "§5Paranoia (Korku)", Material.ENDER_EYE, 25, p -> {
                Location eye = p.getEyeLocation();
                p.playSound(eye, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.6f, 1.6f);
                for (int i = 1; i <= 20; i++) {
                    Location pt = eye.clone().add(eye.getDirection().multiply(i));
                    pt.getWorld().spawnParticle(Particle.SQUID_INK, pt, 5, 0.3, 0.3, 0.3, 0.01);
                    for (LivingEntity e : near(p, pt, 1.8)) {
                        pot(e, PotionEffectType.BLINDNESS, 80, 0);
                        pot(e, PotionEffectType.SLOWNESS, 60, 1);
                    }
                }
            }),
            new Ability("omen_smoke", "§5Dark Cover (Golge Sisi)", Material.BLACK_WOOL, 25, p -> {
                Location l = target(p, 30).add(0, 1, 0);
                l.getWorld().playSound(l, Sound.ENTITY_ENDERMAN_STARE, 0.6f, 0.5f);
                zone(l, 7, 3.5, Particle.LARGE_SMOKE, null, p);
            })
        );

        // SOVA
        add("sova",
            new Ability("sova_recon", "§9Recon Bolt (Kesif Oku)", Material.SPECTRAL_ARROW, 20, p -> {
                Location l = target(p, 40);
                l.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, l, 80, 1, 1, 1, 0.5);
                l.getWorld().playSound(l, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.5f);
                for (LivingEntity e : near(p, l, 20)) pot(e, PotionEffectType.GLOWING, 100, 0);
            }),
            new Ability("sova_shock", "§9Shock Dart (Sok Oku)", Material.ARROW, 14, p -> {
                Location l = target(p, 40);
                l.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, l, 60, 1, 1, 1, 0.4);
                l.getWorld().playSound(l, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.8f, 1.5f);
                for (LivingEntity e : near(p, l, 4)) e.damage(6, p);
            }),
            new Ability("sova_ult", "§9Hunter's Fury (Ulti)", Material.BOW, 60, p -> {
                Location eye = p.getEyeLocation();
                p.playSound(eye, Sound.ENTITY_WARDEN_SONIC_BOOM, 1f, 1f);
                for (int i = 1; i <= 40; i++) {
                    Location pt = eye.clone().add(eye.getDirection().multiply(i));
                    pt.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, pt, 4, 0.1, 0.1, 0.1, 0.1);
                    for (LivingEntity e : near(p, pt, 1.5)) e.damage(10, p);
                }
            })
        );

        // REYNA
        add("reyna",
            new Ability("rey_devour", "§dDevour (Yut)", Material.ENDER_EYE, 15, p -> {
                p.setHealth(Math.min(p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue(), p.getHealth() + 8));
                pot(p, PotionEffectType.ABSORPTION, 100, 1);
                p.getWorld().spawnParticle(Particle.HEART, p.getLocation().add(0, 2, 0), 8, 0.4, 0.3, 0.4);
                p.playSound(p.getLocation(), Sound.ENTITY_GENERIC_EAT, 1f, 0.6f);
            }),
            new Ability("rey_dismiss", "§dDismiss (Kaybol)", Material.PHANTOM_MEMBRANE, 25, p -> {
                pot(p, PotionEffectType.INVISIBILITY, 60, 0);
                pot(p, PotionEffectType.SPEED, 60, 2);
                p.getWorld().spawnParticle(Particle.WITCH, p.getLocation().add(0, 1, 0), 40, 0.4, 0.8, 0.4, 0.1);
            }),
            new Ability("rey_leer", "§dLeer (Goz)", Material.FERMENTED_SPIDER_EYE, 18, p -> {
                Location l = target(p, 25).add(0, 1, 0);
                l.getWorld().spawnParticle(Particle.WITCH, l, 60, 1, 1, 1, 0.05);
                l.getWorld().playSound(l, Sound.ENTITY_ELDER_GUARDIAN_CURSE, 0.5f, 1.5f);
                for (LivingEntity e : near(p, l, 5)) pot(e, PotionEffectType.BLINDNESS, 80, 0);
            })
        );

        // BRIMSTONE
        add("brimstone",
            new Ability("brim_stim", "§cStim Beacon (Hiz Isareti)", Material.REDSTONE_TORCH, 30, p -> {
                Location l = p.getLocation();
                zone(l.clone().add(0, 0.2, 0), 8, 5, Particle.HAPPY_VILLAGER, e -> {
                    if (e instanceof Player) {
                        pot(e, PotionEffectType.SPEED, 40, 1);
                        pot(e, PotionEffectType.HASTE, 40, 1);
                    }
                }, p);
                // oyuncunun kendisi de etkilenir (near() sahibi haric tutuyor)
                for (int i = 0; i < 8; i++) {
                    Bukkit.getScheduler().runTaskLater(this, () -> {
                        if (p.getLocation().distance(l) <= 5) { pot(p, PotionEffectType.SPEED, 40, 1); pot(p, PotionEffectType.HASTE, 40, 1); }
                    }, 20L * i);
                }
            }),
            new Ability("brim_fire", "§cIncendiary (Yangin)", Material.FIRE_CHARGE, 20, p -> {
                Location l = target(p, 30);
                zone(l, 7, 3.5, Particle.FLAME, e -> { e.setFireTicks(40); e.damage(2, p); }, p);
                l.getWorld().playSound(l, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.4f);
            }),
            new Ability("brim_smoke", "§cSky Smoke (Gokyuzu Sisi)", Material.GRAY_WOOL, 22, p -> {
                Location l = target(p, 50).add(0, 1, 0);
                zone(l, 8, 4, Particle.CAMPFIRE_COSY_SMOKE, null, p);
                l.getWorld().playSound(l, Sound.BLOCK_FIRE_EXTINGUISH, 1f, 0.8f);
            })
        );
    }

    // ---------- Esya / secim ----------
    private ItemStack makeItem(Ability a) {
        ItemStack it = new ItemStack(a.icon());
        ItemMeta m = it.getItemMeta();
        m.setDisplayName(a.name());
        List<String> lore = new ArrayList<>();
        if (a.id().startsWith("phx_")) lore.addAll(Phoenix.lore(a.id()));
        else lore.add("§7Sag tik: kullan");
        lore.add("§7Bekleme: §f" + a.cooldown() + "sn");
        m.setLore(lore);
        m.getPersistentDataContainer().set(key, PersistentDataType.STRING, a.id());
        it.setItemMeta(m);
        return it;
    }

    private void clearAbilityItems(Player p) {
        for (int i = 0; i < p.getInventory().getSize(); i++) {
            ItemStack it = p.getInventory().getItem(i);
            if (it != null && it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.STRING)) {
                p.getInventory().setItem(i, null);
            }
        }
    }

    private void giveAgent(Player p, String agent) {
        clearAbilityItems(p);
        List<Ability> list = agents.get(agent);
        for (int i = 0; i < list.size(); i++) p.getInventory().setItem(i, makeItem(list.get(i)));
        selected.put(p.getUniqueId(), agent);
        p.sendMessage("§aAjan secildi: §e" + agent.toUpperCase() + " §7(1-3. slotlardaki esyalara sag tikla)");
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Action ac = e.getAction();
        boolean leftClick = ac == Action.LEFT_CLICK_AIR || ac == Action.LEFT_CLICK_BLOCK;
        boolean rightClick = ac == Action.RIGHT_CLICK_AIR || ac == Action.RIGHT_CLICK_BLOCK;
        if (!leftClick && !rightClick) return;
        ItemStack it = e.getItem();
        if (it == null || !it.hasItemMeta()) return;
        String id = it.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (id == null) return;
        Ability a = byId.get(id);
        if (a == null) return;
        if (leftClick && !id.startsWith("phx_")) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        Map<String, Long> cd = cooldowns.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
        long now = System.currentTimeMillis();
        long until = cd.getOrDefault(id, 0L);
        if (now < until) {
            double leftSec = (until - now) / 1000.0;
            p.spigot().sendMessage(net.md_5.bungee.api.ChatMessageType.ACTION_BAR, new net.md_5.bungee.api.chat.TextComponent("§cBekleme: " + String.format("%.1f", leftSec) + "sn"));
            return;
        }
        cd.put(id, now + a.cooldown() * 1000L);
        Phoenix.left = leftClick;
        a.run().accept(p);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        ItemStack it = e.getItemDrop().getItemStack();
        if (it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.STRING)) e.setCancelled(true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        e.getDrops().removeIf(it -> it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.STRING));
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        String agent = selected.get(e.getPlayer().getUniqueId());
        if (agent != null) Bukkit.getScheduler().runTaskLater(this, () -> giveAgent(e.getPlayer(), agent), 5L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        cooldowns.remove(e.getPlayer().getUniqueId());
    }

    // ---------- Komut ----------
    @Override
    public boolean onCommand(CommandSender s, Command c, String l, String[] a) {
        if (!(s instanceof Player p)) { s.sendMessage("Sadece oyuncular."); return true; }
        if (a.length == 0 || a[0].equalsIgnoreCase("liste")) {
            p.sendMessage("§eAjanlar: §f" + String.join(", ", agents.keySet()));
            p.sendMessage("§7Kullanim: /ajan <isim> | /ajan birak");
            return true;
        }
        if (a[0].equalsIgnoreCase("birak")) {
            clearAbilityItems(p); selected.remove(p.getUniqueId());
            p.sendMessage("§cAjan birakildi."); return true;
        }
        String name = a[0].toLowerCase();
        if (!agents.containsKey(name)) { p.sendMessage("§cBoyle bir ajan yok. /ajan liste"); return true; }
        giveAgent(p, name);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        if (a.length != 1) return List.of();
        List<String> out = new ArrayList<>(agents.keySet());
        out.add("liste"); out.add("birak");
        out.removeIf(x -> !x.startsWith(a[0].toLowerCase()));
        return out;
    }
}
