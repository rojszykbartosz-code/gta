package pl.gta6;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.*;

public class Gta6Plugin extends JavaPlugin implements Listener, TabExecutor {

    // ---------- katalog aut ----------
    record CarType(String id, String name, double speed, Material icon) {}
    static final CarType[] TYPES = {
        new CarType("porsche", "Porsche 911", 0.42, Material.MINECART),
        new CarType("gclass", "Mercedes G-Class", 0.30, Material.IRON_BLOCK),
        new CarType("urus", "Lamborghini Urus", 0.36, Material.YELLOW_CONCRETE),
        new CarType("ferrari", "Ferrari 488", 0.46, Material.RED_CONCRETE),
        new CarType("bugatti", "Bugatti Chiron", 0.52, Material.BLUE_CONCRETE),
        new CarType("mclaren", "McLaren 720S", 0.48, Material.ORANGE_CONCRETE),
        new CarType("mustang", "Ford Mustang", 0.38, Material.BLACK_CONCRETE),
        new CarType("bmw", "BMW M3", 0.38, Material.LIGHT_BLUE_CONCRETE),
        new CarType("supra", "Toyota Supra", 0.40, Material.WHITE_CONCRETE),
        new CarType("cybertruck", "Tesla Cybertruck", 0.34, Material.GRAY_CONCRETE),
        new CarType("sport", "Supercar", 0.50, Material.QUARTZ_BLOCK),
        new CarType("classic", "Kombi Classic", 0.30, Material.SMOOTH_STONE),
        new CarType("truck", "Ciezarowka", 0.24, Material.PISTON),
        new CarType("f16", "Mysliwiec F-16", 1.4, Material.ELYTRA),
        new CarType("heli", "Helikopter Kestrel", 0.7, Material.FEATHER)
    };
    static boolean flies(String id) { return id.equals("f16") || id.equals("heli"); }
    static boolean custom(String id) { return Set.of("sport", "classic", "mustang", "truck", "f16", "heli").contains(id); }
    static float scaleOf(String model) {
        return switch (model) {
            case "sport" -> 1.36f; case "classic" -> 1.29f; case "mustang" -> 1.43f; case "truck" -> 2.04f;
            case "f16" -> 3.4f; case "heli", "heli_rotor" -> 3.2f; default -> 1.6f;
        };
    }
    static final float ROTOR_Z = 2.03f / 16f * 3.2f;   // os wirnika wzgledem srodka kadluba
    record Paint(String name, int rgb, Material icon) {}
    static final Paint[] COLORS = {
        new Paint("Czerwony", 0xD01010, Material.RED_DYE), new Paint("Niebieski", 0x1040D0, Material.BLUE_DYE),
        new Paint("Czarny", 0x151515, Material.BLACK_DYE), new Paint("Bialy", 0xF2F2F2, Material.WHITE_DYE),
        new Paint("Zolty", 0xF0C800, Material.YELLOW_DYE), new Paint("Pomaranczowy", 0xF07010, Material.ORANGE_DYE),
        new Paint("Zielony", 0x10A030, Material.GREEN_DYE), new Paint("Rozowy", 0xF060B0, Material.PINK_DYE),
        new Paint("Fioletowy", 0x7020C0, Material.PURPLE_DYE), new Paint("Srebrny", 0xB0B0B8, Material.LIGHT_GRAY_DYE),
        new Paint("Turkusowy", 0x10B0C0, Material.CYAN_DYE), new Paint("Zloty", 0xD4AF37, Material.GOLD_INGOT)
    };
    static final Paint[] STRIPES = {
        new Paint("Biala", 0xF2F2F2, Material.WHITE_DYE), new Paint("Czarna", 0x151515, Material.BLACK_DYE),
        new Paint("Czerwona", 0xD01010, Material.RED_DYE), new Paint("Niebieska", 0x1040D0, Material.BLUE_DYE),
        new Paint("Zolta", 0xF0C800, Material.YELLOW_DYE)
    };
    static final String[] SPOILERS = {"Brak", "Maly spojler", "Duzy spojler (wing)", "Duzy spojler - carbon"};
    // radio: 0 = wylaczone
    static final String[] STATIONS = {"Radio off", "Flamingo FM", "Los Santos Rock", "Vice Wave", "Night Drive FM", "Chill Radio"};
    static final Sound[] DISCS = {null, Sound.MUSIC_DISC_CAT, Sound.MUSIC_DISC_PIGSTEP, Sound.MUSIC_DISC_BLOCKS, Sound.MUSIC_DISC_STAL, Sound.MUSIC_DISC_RELIC};

    // mode: 0 = auto gracza, 1 = ruch uliczny (NPC z kierowca), 2 = radiowoz policji, 3 = auto zaparkowane
    static class Car {
        Horse horse; final List<ItemDisplay> displays = new ArrayList<>();
        String type; int rgb; int mode; UUID owner;
        Location target, lastPos; int idle; long lastRam; int siren;
    }
    static class Heli { ItemDisplay body, rotor; Location pos; double ang; float rot; long lastShot; int tick; }
    static class GarageHolder implements InventoryHolder {
        Inventory inv;
        public Inventory getInventory() { return inv; }
    }

    private final Random rnd = new Random();
    private final Map<UUID, Integer> wanted = new HashMap<>();
    private final List<Car> allCars = new ArrayList<>();
    private final Map<UUID, Car> cars = new HashMap<>();             // auto gracza
    private final Map<UUID, Heli> helis = new HashMap<>();
    private final Map<UUID, List<UUID>> police = new HashMap<>();     // policjanci piesi
    private final Map<UUID, Integer> hidden = new HashMap<>();
    private final Map<UUID, Integer> radio = new HashMap<>();
    private final Map<UUID, Integer> robLeft = new HashMap<>();
    private final Map<UUID, Integer> picking = new HashMap<>();
    private final Map<UUID, Location> lastLoc = new HashMap<>();
    private final Map<World, Long> prevTime = new HashMap<>();
    private final Set<UUID> npcs = new HashSet<>();
    private final Map<UUID, Long> npcCooldown = new HashMap<>();
    private final Map<UUID, Long> switchCooldown = new HashMap<>();
    private final Map<String, Long> bankCooldown = new HashMap<>();
    private final Set<UUID> robbing = new HashSet<>();
    private double timeAcc = 0;
    private final Set<UUID> downed = new HashSet<>();               // gracze w stanie ZGON
    private final Map<UUID, Integer> throttle = new HashMap<>();    // gaz w samolocie / heli
    private float rotorAngle = 0;
    private int tickCount = 0;
    private static final String[] NAMES = {"Tony", "Maria", "Carlos", "Vice", "Dre", "Sofia", "Ray", "Nina", "Leo", "Tasha", "Marco", "Kenji"};

    private Component c(String s) { return LegacyComponentSerializer.legacyAmpersand().deserialize(s); }
    private void msg(CommandSender p, String s) { p.sendMessage(c("&d[GTA 6] &f" + s)); }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Bukkit.getPluginManager().registerEvents(this, this);
        getCommand("gta").setExecutor(this);
        getCommand("gta").setTabCompleter(this);

        for (World w : Bukkit.getWorlds())
            if (w.getEnvironment() == World.Environment.NORMAL) w.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);

        // pogoda
        long wt = getConfig().getInt("auto-weather-minutes", 5) * 60L * 20L;
        if (getConfig().getBoolean("auto-weather", true)) {
            new BukkitRunnable() { public void run() { for (World w : Bukkit.getWorlds()) randomWeather(w); } }
                .runTaskTimer(this, wt, wt);
        }
        // co tick: synchronizacja modeli aut + AI + smiglowce
        new BukkitRunnable() {
            public void run() {
                tickCount++;
                for (Car car : new ArrayList<>(allCars)) {
                    if (car.horse == null || !car.horse.isValid()) { killCar(car); continue; }
                    Location l = car.horse.getLocation(); l.setPitch(0);
                    for (ItemDisplay d : car.displays) d.teleport(l);
                    if (flies(car.type)) flyTick(car);
                    if (car.mode != 0 && car.mode != 3 && tickCount % 10 == 0) aiTick(car);
                }
                for (UUID id : new ArrayList<>(helis.keySet())) heliTick(id);
            }
        }.runTaskTimer(this, 1, 1);
        // co sekunde: ruch uliczny + policja
        new BukkitRunnable() { public void run() { trafficTick(); policeTick(); } }.runTaskTimer(this, 40, 20);
        // HUD
        new BukkitRunnable() { public void run() { hudTick(); } }.runTaskTimer(this, 10, 4);
        // cykl dnia
        new BukkitRunnable() { public void run() { dayTick(); } }.runTaskTimer(this, 2, 2);
        getLogger().info("GTA6 wlaczony!");
    }

    @Override
    public void onDisable() {
        for (UUID id : downed) { Player p = Bukkit.getPlayer(id); if (p != null) p.teleport(gtaSpawn()); }
        downed.clear();
        for (Car car : new ArrayList<>(allCars)) killCar(car);
        for (UUID id : new ArrayList<>(helis.keySet())) removeHeli(id);
        for (UUID id : npcs) { Entity e = Bukkit.getEntity(id); if (e != null) e.remove(); }
        for (List<UUID> l : police.values()) for (UUID id : l) { Entity e = Bukkit.getEntity(id); if (e != null) e.remove(); }
    }

    // ---------- pieniadze ----------
    private int money(Player p) { return getConfig().getInt("money." + p.getUniqueId(), 0); }
    private void addMoney(Player p, int amt) { getConfig().set("money." + p.getUniqueId(), money(p) + amt); saveConfig(); }

    // ---------- pogoda ----------
    private void setWeather(World w, String type) {
        switch (type) {
            case "clear" -> { w.setStorm(false); w.setThundering(false); w.setClearWeatherDuration(6000); }
            case "rain" -> { w.setStorm(true); w.setThundering(false); w.setWeatherDuration(6000); }
            case "storm" -> { w.setStorm(true); w.setThundering(true); w.setWeatherDuration(6000); w.setThunderDuration(6000); }
        }
    }
    private void randomWeather(World w) { setWeather(w, new String[]{"clear", "rain", "storm", "clear"}[rnd.nextInt(4)]); }

    // ---------- cykl dnia i nocy ----------
    private void dayTick() {
        double perTick = 24000.0 / (Math.max(1, getConfig().getDouble("day-length-minutes", 30)) * 1200.0);
        timeAcc += perTick * 2;
        long add = (long) timeAcc; timeAcc -= add;
        for (World w : Bukkit.getWorlds()) {
            if (w.getEnvironment() != World.Environment.NORMAL) continue;
            w.setFullTime(w.getFullTime() + add);
            long t = w.getTime(), prev = prevTime.getOrDefault(w, t);
            prevTime.put(w, t);
            if (prev < 12500 && t >= 12500) for (Player p : w.getPlayers()) p.sendTitle("§6Zmierzch", "§7Miasto zapala swiatla...", 10, 50, 20);
            if (prev > t && t < 1000) for (Player p : w.getPlayers()) p.sendTitle("§eSwit", "§7Nowy dzien w Vice City", 10, 50, 20);
        }
    }

    // ---------- HUD: zegar, predkosc, gwiazdki, radio ----------
    private void hudTick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            List<String> parts = new ArrayList<>();
            if (downed.contains(id)) { p.sendActionBar(c("&4&lZGON")); continue; }
            if (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) parts.add(healthBar(p));
            int mins = (int) ((6 * 60 + p.getWorld().getTime() * 0.06) % 1440);
            parts.add(String.format("&e%02d:%02d", mins / 60, mins % 60));
            Car pc = cars.get(id);
            boolean inCar = pc != null && pc.horse != null && p.getVehicle() == pc.horse;
            Location now = p.getLocation(), last = lastLoc.get(id);
            if (inCar && last != null && last.getWorld() == now.getWorld()) {
                double kmh = Math.hypot(now.getX() - last.getX(), now.getZ() - last.getZ()) * 5 * 3.6;
                parts.add("&a" + (int) kmh + " km/h");
            }
            lastLoc.put(id, now);
            int st = radio.getOrDefault(id, 0);
            if (!inCar && st > 0) { radio.put(id, 0); p.stopSound(SoundCategory.RECORDS); }
            if (inCar && flies(pc.type)) parts.add("&fGaz: " + throttle.getOrDefault(id, 0) * 50 + "% &7(F)");
            if (inCar && st > 0) parts.add("&b♫ " + STATIONS[st]);
            int w = wanted.getOrDefault(id, 0);
            if (w > 0) parts.add("&c" + "★".repeat(w) + "&7" + "★".repeat(5 - w));
            if (robLeft.containsKey(id)) parts.add("&cNapad: " + robLeft.get(id) + "s");
            if (picking.containsKey(id)) parts.add("&eForsowanie zamka...");
            p.sendActionBar(c(String.join("  &8|  ", parts)));
        }
    }

    private void nextStation(Player p) {
        int st = (radio.getOrDefault(p.getUniqueId(), 0) + 1) % STATIONS.length;
        radio.put(p.getUniqueId(), st);
        p.stopSound(SoundCategory.RECORDS);
        if (DISCS[st] != null) p.playSound(p, DISCS[st], SoundCategory.RECORDS, 1f, 1f);
    }

    // ---------- pomocnicze: teren ----------
    private Location groundAt(World w, double x, double z) {
        int y = w.getHighestBlockYAt((int) Math.floor(x), (int) Math.floor(z));
        Block b = w.getBlockAt((int) Math.floor(x), y, (int) Math.floor(z));
        if (b.isLiquid()) return null;
        return new Location(w, x, y + 1, z);
    }
    private Location randomRing(Location center, double min, double max) {
        double ang = rnd.nextDouble() * Math.PI * 2, d = min + rnd.nextDouble() * (max - min);
        return groundAt(center.getWorld(), center.getX() + Math.cos(ang) * d, center.getZ() + Math.sin(ang) * d);
    }

    // ---------- wanted / policja ----------
    private void setWanted(Player p, int lvl) {
        lvl = Math.max(0, Math.min(5, lvl));
        int old = wanted.getOrDefault(p.getUniqueId(), 0);
        wanted.put(p.getUniqueId(), lvl);
        hidden.put(p.getUniqueId(), 0);
        if (lvl == 0) clearPolice(p);
        else if (lvl > old) msg(p, "&cPoziom poszukiwania: " + "★".repeat(lvl));
    }

    private boolean hasPolice(Player p) {
        if (helis.containsKey(p.getUniqueId()) || !police.getOrDefault(p.getUniqueId(), List.of()).isEmpty()) return true;
        for (Car c : allCars) if (c.mode == 2 && p.getUniqueId().equals(c.owner)) return true;
        return false;
    }

    private void clearPolice(Player p) {
        UUID id = p.getUniqueId();
        for (UUID u : police.getOrDefault(id, List.of())) { Entity e = Bukkit.getEntity(u); if (e != null) e.remove(); }
        police.remove(id);
        for (Car c : new ArrayList<>(allCars)) if (c.mode == 2 && id.equals(c.owner)) killCar(c);
        removeHeli(id);
    }

    private void policeTick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            int w = wanted.getOrDefault(id, 0);
            if (w <= 0) { if (hasPolice(p)) clearPolice(p); continue; }
            if (p.getWorld().getEnvironment() != World.Environment.NORMAL) continue;

            // radiowozy
            int wantCars = w >= 5 ? 3 : w >= 3 ? 2 : w >= 2 ? 1 : 0;
            List<Car> mine = new ArrayList<>();
            for (Car c : allCars) if (c.mode == 2 && id.equals(c.owner)) mine.add(c);
            if (mine.size() < wantCars) {
                Location l = randomRing(p.getLocation(), 45, 60);
                if (l != null) { Car c = spawnCarEntity(l, "police", 0x1A2A60, 2, 0.42, null); c.owner = id; mine.add(c); msg(p, "&9Radiowoz w drodze!"); }
            }
            while (mine.size() > wantCars) killCar(mine.remove(mine.size() - 1));

            // policjanci piesi
            List<UUID> foot = police.computeIfAbsent(id, k -> new ArrayList<>());
            foot.removeIf(u -> { Entity e = Bukkit.getEntity(u); return e == null || !e.isValid(); });
            if (foot.size() < Math.min(3, w)) {
                Location l = randomRing(p.getLocation(), 20, 30);
                if (l != null) {
                    IronGolem g = p.getWorld().spawn(l, IronGolem.class, e -> {
                        e.customName(c("&9Policja")); e.setCustomNameVisible(true); e.setPlayerCreated(false);
                        var dmg = e.getAttribute(Attribute.ATTACK_DAMAGE); if (dmg != null) dmg.setBaseValue(4);
                    });
                    foot.add(g.getUniqueId());
                }
            }
            for (UUID u : foot) { Entity e = Bukkit.getEntity(u); if (e instanceof IronGolem g) g.setTarget(p); }

            // smiglowiec od 4 gwiazdek
            if (w >= 4 && getConfig().getBoolean("helicopters", true)) { if (!helis.containsKey(id)) spawnHeli(p); }
            else removeHeli(id);

            // zgubienie poscigu (20 s bez kontaktu = -1 gwiazdka)
            if (!robbing.contains(id)) {
                boolean seen = helis.containsKey(id);
                for (Car c : mine) if (c.horse.getWorld() == p.getWorld() && c.horse.getLocation().distanceSquared(p.getLocation()) < 35 * 35) seen = true;
                for (UUID u : foot) { Entity e = Bukkit.getEntity(u); if (e != null && e.getWorld() == p.getWorld() && e.getLocation().distanceSquared(p.getLocation()) < 35 * 35) seen = true; }
                if (seen) hidden.put(id, 0);
                else if (hidden.merge(id, 1, Integer::sum) >= 20) { hidden.put(id, 0); setWanted(p, w - 1); msg(p, "&aZgubiles poscig!"); }
            }
        }
    }

    // ---------- smiglowiec ----------
    private void spawnHeli(Player p) {
        Heli h = new Heli();
        h.pos = p.getLocation().add(30, 18, 0);
        h.body = mkDisplay(h.pos, "heli", 0xFFFFFF);
        h.rotor = mkDisplay(h.pos, "heli_rotor", 0xFFFFFF);
        h.rotor.setInterpolationDuration(2);
        helis.put(p.getUniqueId(), h);
        msg(p, "&9Smiglowiec policyjny nad toba!");
    }

    private void removeHeli(UUID id) {
        Heli h = helis.remove(id);
        if (h == null) return;
        h.body.remove(); h.rotor.remove();
    }

    private void heliTick(UUID id) {
        Heli h = helis.get(id);
        Player p = Bukkit.getPlayer(id);
        if (h == null) return;
        if (p == null || !p.isOnline() || p.isDead() || downed.contains(id) || p.getWorld() != h.pos.getWorld() || wanted.getOrDefault(id, 0) < 4) { removeHeli(id); return; }
        h.ang += 0.02;
        Location target = p.getLocation().add(Math.cos(h.ang) * 12, 16, Math.sin(h.ang) * 12);
        Vector dir = target.toVector().subtract(h.pos.toVector());
        double len = dir.length();
        if (len > 0.01) h.pos.add(dir.normalize().multiply(Math.min(len, 0.7)));
        Location face = h.pos.clone();
        face.setDirection(p.getLocation().toVector().subtract(h.pos.toVector()));
        h.pos.setYaw(face.getYaw()); h.pos.setPitch(0);
        h.body.teleport(h.pos); h.rotor.teleport(h.pos);
        h.tick++;
        if (h.tick % 2 == 0) {
            h.rot += (float) Math.toRadians(70);
            h.rotor.setInterpolationDelay(0);
            spin(h.rotor, h.rot);
        }
        if (h.tick % 8 == 0) h.pos.getWorld().playSound(h.pos, Sound.ENTITY_BEE_LOOP_AGGRESSIVE, 2f, 0.5f);
        if (h.tick % 4 == 0) {   // reflektor
            Vector to = p.getLocation().toVector().subtract(h.pos.toVector());
            double dist = to.length();
            to.normalize();
            for (double k = 2; k < dist; k += 2)
                h.pos.getWorld().spawnParticle(Particle.END_ROD, h.pos.clone().add(to.clone().multiply(k)), 1, 0, 0, 0, 0);
        }
        long now = System.currentTimeMillis();
        if (now - h.lastShot > 2500) {   // strzaly
            h.lastShot = now;
            Vector d = p.getEyeLocation().toVector().subtract(h.pos.toVector()).normalize();
            Arrow ar = h.pos.getWorld().spawnArrow(h.pos.clone(), d, 2.2f, 8f);
            ar.setDamage(1.5);
            ar.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        }
    }

    // ---------- postacie (Lucia / Jason) - klawisz F ----------
    private String curChar(Player p) { return getConfig().getString("chars." + p.getUniqueId() + ".current", "lucia"); }

    private void applyChar(Player p, String who, boolean announce) {
        var speed = p.getAttribute(Attribute.MOVEMENT_SPEED);
        var dmg = p.getAttribute(Attribute.ATTACK_DAMAGE);
        if (who.equals("lucia")) {
            p.displayName(c("&d[Lucia] &f" + p.getName())); p.playerListName(c("&d[Lucia] &f" + p.getName()));
            if (speed != null) speed.setBaseValue(0.125);
            if (dmg != null) dmg.setBaseValue(1.0);
            if (announce) p.sendTitle("§dLUCIA", "§7Szybsza, zwinna", 5, 40, 10);
        } else {
            p.displayName(c("&b[Jason] &f" + p.getName())); p.playerListName(c("&b[Jason] &f" + p.getName()));
            if (speed != null) speed.setBaseValue(0.1);
            if (dmg != null) dmg.setBaseValue(3.0);
            if (announce) p.sendTitle("§bJASON", "§7Silniejszy w walce", 5, 40, 10);
        }
    }

    private void saveState(Player p, String who) {
        String path = "chars." + p.getUniqueId() + "." + who;
        getConfig().set(path + ".inv", p.getInventory().getContents());
        getConfig().set(path + ".loc", p.getLocation());
        getConfig().set(path + ".hp", p.getHealth());
        getConfig().set(path + ".food", p.getFoodLevel());
    }

    private void loadState(Player p, String who) {
        String path = "chars." + p.getUniqueId() + "." + who;
        double max = p.getAttribute(Attribute.MAX_HEALTH) != null ? p.getAttribute(Attribute.MAX_HEALTH).getValue() : 20;
        if (!getConfig().contains(path + ".loc")) {
            p.getInventory().clear();
            p.teleport(gtaSpawn());
            p.setHealth(max); p.setFoodLevel(20);
            return;
        }
        List<?> inv = getConfig().getList(path + ".inv");
        ItemStack[] arr = new ItemStack[p.getInventory().getContents().length];
        if (inv != null) for (int i = 0; i < Math.min(arr.length, inv.size()); i++) if (inv.get(i) instanceof ItemStack is) arr[i] = is;
        p.getInventory().setContents(arr);
        Location l = getConfig().getLocation(path + ".loc");
        if (l != null) p.teleport(l);
        p.setHealth(Math.max(1, Math.min(max, getConfig().getDouble(path + ".hp", max))));
        p.setFoodLevel(getConfig().getInt(path + ".food", 20));
    }

    private void switchTo(Player p, String target) {
        String cur = curChar(p);
        if (cur.equals(target)) { msg(p, "Juz grasz jako " + target + "."); return; }
        if (p.getVehicle() != null) { msg(p, "Najpierw wysiadz z auta."); return; }
        long now = System.currentTimeMillis();
        if (switchCooldown.getOrDefault(p.getUniqueId(), 0L) > now) return;
        switchCooldown.put(p.getUniqueId(), now + 3000);
        saveState(p, cur);
        getConfig().set("chars." + p.getUniqueId() + ".current", target);
        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 20, 0, false, false, false));
        loadState(p, target);
        applyChar(p, target, true);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        saveConfig();
    }

    // klawisz F: w aucie = nastepna stacja radiowa, pieszo = zmiana postaci
    @EventHandler
    public void onF(PlayerSwapHandItemsEvent e) {
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (downed.contains(p.getUniqueId())) return;
        Car pc = cars.get(p.getUniqueId());
        if (pc != null && p.getVehicle() == pc.horse && flies(pc.type)) { throttle.merge(p.getUniqueId(), 1, (a, b) -> (a + b) % 3); return; }
        if (pc != null && p.getVehicle() == pc.horse) { nextStation(p); return; }
        switchTo(p, curChar(p).equals("lucia") ? "jason" : "lucia");
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        applyChar(p, curChar(p), false);
        String url = getConfig().getString("resource-pack-url", "");
        if (!url.isEmpty()) p.setResourcePack(url);
    }

    // ---------- samochody ----------
    private CarType findType(String id) {
        for (CarType t : TYPES) if (t.id().equals(id)) return t;
        return TYPES[0];
    }

    private ItemDisplay mkDisplay(Location loc, String model, int rgb) {
        ItemStack it = new ItemStack(Material.PAPER);
        ItemMeta m = it.getItemMeta();
        m.setItemModel(new NamespacedKey("gta6", model));
        CustomModelDataComponent cmd = m.getCustomModelDataComponent();
        cmd.setColors(List.of(Color.fromRGB(rgb)));
        m.setCustomModelDataComponent(cmd);
        it.setItemMeta(m);
        return loc.getWorld().spawn(loc, ItemDisplay.class, e -> {
            e.setItemStack(it);
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            float sc = scaleOf(model);
            float z = model.equals("heli_rotor") ? ROTOR_Z : 0;
            e.setTransformation(new Transformation(new Vector3f(0, sc / 2, z), new AxisAngle4f(), new Vector3f(sc), new AxisAngle4f()));
            e.setTeleportDuration(2);
            e.setPersistent(false);
        });
    }

    // owner != null -> auto gracza (osiodlane, wlasnosc); owner == null -> AI (ruch uliczny / policja)
    private Car spawnCarEntity(Location loc, String type, int rgb, int mode, double speed, Player owner) {
        Car car = new Car();
        car.type = type; car.rgb = rgb; car.mode = mode;
        car.owner = owner != null ? owner.getUniqueId() : null;
        Horse h = loc.getWorld().spawn(loc, Horse.class, e -> {
            e.setAdult();
            e.setInvisible(true); e.setSilent(true); e.setInvulnerable(true);
            e.setRemoveWhenFarAway(false); e.setPersistent(false);
            if (owner != null) { e.setTamed(true); e.setOwner(owner); e.getInventory().setSaddle(new ItemStack(Material.SADDLE)); }
            var a = e.getAttribute(Attribute.MOVEMENT_SPEED); if (a != null) a.setBaseValue(speed);
            var j = e.getAttribute(Attribute.JUMP_STRENGTH); if (j != null) j.setBaseValue(0.4);
            var f = e.getAttribute(Attribute.FOLLOW_RANGE); if (f != null) f.setBaseValue(48);
        });
        if (owner == null || flies(type)) Bukkit.getMobGoals().removeAllGoals(h);
        if (flies(type)) { h.setGravity(false); h.getInventory().setSaddle(null); }   // bez siodla steruje serwer
        car.horse = h;
        car.lastPos = loc.clone();
        car.displays.add(mkDisplay(loc, type, rgb));
        if (type.equals("heli")) { ItemDisplay rotor = mkDisplay(loc, "heli_rotor", 0xFFFFFF); rotor.setInterpolationDuration(2); car.displays.add(rotor); }
        allCars.add(car);
        return car;
    }

    private void killCar(Car c) {
        allCars.remove(c);
        if (c.owner != null && cars.get(c.owner) == c) cars.remove(c.owner);
        if (c.horse != null) c.horse.remove();
        for (ItemDisplay d : c.displays) d.remove();
    }

    private void removeCar(UUID owner) {
        Car car = cars.get(owner);
        if (car != null) killCar(car);
        cars.remove(owner);
    }

    private void buildCar(Player p, Location loc, boolean mount) {
        removeCar(p.getUniqueId());
        String base = "garage." + p.getUniqueId();
        CarType ct = findType(getConfig().getString(base + ".type", "porsche"));
        int col = Math.max(0, Math.min(COLORS.length - 1, getConfig().getInt(base + ".color", 0)));
        int sp = custom(ct.id()) ? 0 : getConfig().getInt(base + ".spoiler", 0);
        int st = custom(ct.id()) ? -1 : getConfig().getInt(base + ".stripe", -1);
        Car car = spawnCarEntity(loc, ct.id(), COLORS[col].rgb(), 0, ct.speed(), p);
        if (st >= 0 && st < STRIPES.length) car.displays.add(mkDisplay(loc, ct.id() + "_stripe", STRIPES[st].rgb()));
        if (sp == 1) car.displays.add(mkDisplay(loc, ct.id() + "_spoiler_s", COLORS[col].rgb()));
        if (sp == 2) car.displays.add(mkDisplay(loc, ct.id() + "_spoiler_w", COLORS[col].rgb()));
        if (sp == 3) car.displays.add(mkDisplay(loc, ct.id() + "_spoiler_w", 0x151515));
        cars.put(p.getUniqueId(), car);
        if (mount) { car.horse.addPassenger(p); msg(p, "Wsiadasz do: &e" + ct.name() + " &7(F = radio)"); }
    }

    // ---------- AI aut: ruch uliczny i policja ----------
    private void aiTick(Car car) {
        Location l = car.horse.getLocation();
        if (car.mode == 2) {
            Player t = car.owner != null ? Bukkit.getPlayer(car.owner) : null;
            if (t == null || !t.isOnline() || t.getWorld() != l.getWorld()) { killCar(car); return; }
            Location tl = t.getLocation();
            double d = l.distance(tl);
            Location go = tl;
            if (d > 22) {   // pathfinding ma ograniczony zasieg: jedz etapami
                Vector v = tl.toVector().subtract(l.toVector()).normalize().multiply(20);
                Location g = groundAt(l.getWorld(), l.getX() + v.getX(), l.getZ() + v.getZ());
                if (g != null) go = g;
            }
            car.horse.getPathfinder().moveTo(go, 1.3);
            long now = System.currentTimeMillis();
            if (d < 3.5 && now - car.lastRam > 2000) {      // taranowanie
                car.lastRam = now;
                t.damage(3);
                t.setVelocity(tl.toVector().subtract(l.toVector()).normalize().multiply(0.6).setY(0.3));
                l.getWorld().playSound(l, Sound.ENTITY_IRON_GOLEM_HURT, 1.5f, 0.6f);
            }
            car.siren++;
            l.getWorld().playSound(l, Sound.BLOCK_NOTE_BLOCK_PLING, 1.5f, car.siren % 2 == 0 ? 1.3f : 1.8f);
            return;
        }
        // ruch uliczny
        if (l.distanceSquared(car.lastPos) < 1) car.idle++; else car.idle = 0;
        car.lastPos = l.clone();
        if (car.target == null || l.distanceSquared(car.target) < 16 || car.idle >= 3) {
            for (int i = 0; i < 6; i++) {
                double yaw = Math.toRadians(l.getYaw() + rnd.nextInt(101) - 50 + (car.idle >= 6 ? 180 : 0));
                double dist = 14 + rnd.nextInt(12);
                Location g = groundAt(l.getWorld(), l.getX() - Math.sin(yaw) * dist, l.getZ() + Math.cos(yaw) * dist);
                if (g != null) { car.target = g; car.idle = 0; break; }
            }
        }
        if (car.target != null) car.horse.getPathfinder().moveTo(car.target, 1.0);
    }

    private void trafficTick() {
        if (!getConfig().getBoolean("traffic.enabled", true)) return;
        int base = getConfig().getInt("traffic.per-player", 4);
        for (Car c : new ArrayList<>(allCars)) {
            if (c.mode != 1 && c.mode != 3) continue;
            boolean near = false;
            for (Player p : Bukkit.getOnlinePlayers())
                if (p.getWorld() == c.horse.getWorld() && p.getLocation().distanceSquared(c.horse.getLocation()) < 130 * 130) { near = true; break; }
            if (!near) killCar(c);
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getWorld().getEnvironment() != World.Environment.NORMAL) continue;
            long t = p.getWorld().getTime();
            int want = (t > 13000 && t < 23000) ? Math.max(1, base / 2) : base;   // noca mniej aut
            int have = 0;
            for (Car c : allCars)
                if (c.mode == 1 && c.horse.getWorld() == p.getWorld() && c.horse.getLocation().distanceSquared(p.getLocation()) < 100 * 100) have++;
            if (have < want) {
                Location l = randomRing(p.getLocation(), 40, 70);
                if (l != null) spawnCarEntity(l, randomGround(), COLORS[rnd.nextInt(COLORS.length)].rgb(), 1, 0.22, null);
            }
            // zaparkowane auta
            int parkedWant = getConfig().getInt("traffic.parked-per-player", 3), parked = 0;
            for (Car c : allCars)
                if (c.mode == 3 && c.horse.getWorld() == p.getWorld() && c.horse.getLocation().distanceSquared(p.getLocation()) < 100 * 100) parked++;
            if (parked < parkedWant) {
                Location l = randomRing(p.getLocation(), 25, 60);
                if (l != null) {
                    l.setYaw(rnd.nextInt(4) * 90f);
                    spawnCarEntity(l, randomGround(), COLORS[rnd.nextInt(COLORS.length)].rgb(), 3, 0.2, null);
                }
            }
        }
    }

    // kradziez auta NPC
    private void stealCar(Player p, Car car, boolean driver) {
        removeCar(p.getUniqueId());
        Horse h = car.horse;
        Location at = h.getLocation();
        car.mode = 0; car.owner = p.getUniqueId(); car.target = null;
        cars.put(p.getUniqueId(), car);
        h.setTamed(true); h.setOwner(p);
        h.getInventory().setSaddle(new ItemStack(Material.SADDLE));
        var a = h.getAttribute(Attribute.MOVEMENT_SPEED); if (a != null) a.setBaseValue(findType(car.type).speed());
        h.getPathfinder().stopPathfinding();
        if (driver) ejectDriver(p, at);
        h.addPassenger(p);
        if (driver) {
            setWanted(p, wanted.getOrDefault(p.getUniqueId(), 0) + 2);
            p.sendTitle("§cUKRADZIONE!", "§7Uciekaj zanim zjawi sie policja", 5, 40, 10);
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_HURT, 1f, 0.7f);
        }
    }

    private void ejectDriver(Player p, Location at) {
        {
        Villager v = at.getWorld().spawn(at.clone().add(1.5, 0.5, 0), Villager.class, e -> {
            e.customName(c("&7Kierowca")); e.setCustomNameVisible(true); e.setRemoveWhenFarAway(false);
        });
        npcs.add(v.getUniqueId());
        v.setVelocity(new Vector(rnd.nextDouble() - 0.5, 0.4, rnd.nextDouble() - 0.5));
        at.getWorld().playSound(at, Sound.ENTITY_VILLAGER_HURT, 1.2f, 0.8f);
        }
    }

    // forsowanie zamka zaparkowanego auta (2 s) + alarm jak w GTA 5
    private void lockpick(Player p, Car car) {
        UUID id = p.getUniqueId();
        if (picking.containsKey(id)) return;
        picking.put(id, 1);
        msg(p, "&eForsujesz zamek... (zostan przy aucie)");
        new BukkitRunnable() {
            int t = 0;
            public void run() {
                if (!p.isOnline() || p.isDead() || downed.contains(id) || !car.horse.isValid() || car.mode != 3 || p.getWorld() != car.horse.getWorld()
                        || p.getLocation().distanceSquared(car.horse.getLocation()) > 25) {
                    picking.remove(id);
                    if (p.isOnline()) msg(p, "&cPrzerwano.");
                    cancel(); return;
                }
                t += 5;
                Location l = car.horse.getLocation();
                p.swingMainHand();
                l.getWorld().playSound(l, (t / 5) % 2 == 0 ? Sound.BLOCK_CHAIN_PLACE : Sound.UI_BUTTON_CLICK, 1f, 1.6f);
                if (t >= 40) {
                    picking.remove(id);
                    cancel();
                    stealCar(p, car, false);
                    l.getWorld().playSound(l, Sound.BLOCK_IRON_DOOR_OPEN, 1f, 1.5f);
                    p.sendTitle("§aOTWARTE", "§cAlarm!", 3, 25, 10);
                    alarm(car);
                    setWanted(p, wanted.getOrDefault(id, 0) + 1);
                }
            }
        }.runTaskTimer(this, 5, 5);
    }

    private void alarm(Car car) {
        new BukkitRunnable() {
            int t = 0;
            public void run() {
                if (!car.horse.isValid() || t >= 60) { cancel(); return; }
                Location l = car.horse.getLocation();
                boolean hi = t % 2 == 0;
                l.getWorld().playSound(l, Sound.BLOCK_NOTE_BLOCK_BIT, 3f, hi ? 0.7f : 1.0f);
                l.getWorld().playSound(l, Sound.BLOCK_NOTE_BLOCK_BASS, 3f, hi ? 0.8f : 1.2f);
                l.getWorld().spawnParticle(Particle.END_ROD, l.clone().add(0, 1, 0), 8, 1.2, 0.3, 0.8, 0.02);
                t++;
            }
        }.runTaskTimer(this, 0, 4);   // ok. 12 sekund
    }

    // ---------- garaz (GUI) ----------
    private void openGarage(Player p) {
        GarageHolder holder = new GarageHolder();
        Inventory inv = Bukkit.createInventory(holder, 54, c("&8Garaz GTA 6"));
        holder.inv = inv;
        String base = "garage." + p.getUniqueId();
        String type = getConfig().getString(base + ".type", "porsche");
        int col = getConfig().getInt(base + ".color", 0), sp = getConfig().getInt(base + ".spoiler", 0), st = getConfig().getInt(base + ".stripe", -1);
        for (int i = 0; i < TYPES.length; i++)
            inv.setItem(i, item(TYPES[i].icon(), "&e" + TYPES[i].name(), TYPES[i].id().equals(type) ? "&aWybrane" : "&7Kliknij aby wybrac"));
        inv.setItem(17, item(Material.NAME_TAG, "&b-- MODELE --", ""));
        inv.setItem(18, item(Material.PAINTING, "&b-- LAKIER --", ""));
        for (int i = 0; i < COLORS.length; i++)
            inv.setItem(19 + i, item(COLORS[i].icon(), "&f" + COLORS[i].name(), i == col ? "&aWybrane" : "&7Kliknij aby polakierowac"));
        inv.setItem(36, item(Material.ANVIL, "&b-- SPOJLER --", ""));
        for (int i = 0; i < SPOILERS.length; i++)
            inv.setItem(37 + i, item(Material.IRON_BARS, "&f" + SPOILERS[i], i == sp ? "&aWybrane" : "&7Kliknij"));
        inv.setItem(45, item(Material.PAPER, "&b-- NAKLEJKI (pasy) --", ""));
        inv.setItem(46, item(Material.BARRIER, "&fBrak", st < 0 ? "&aWybrane" : "&7Kliknij"));
        for (int i = 0; i < STRIPES.length; i++)
            inv.setItem(47 + i, item(STRIPES[i].icon(), "&fPas: " + STRIPES[i].name(), i == st ? "&aWybrane" : "&7Kliknij"));
        inv.setItem(53, item(Material.EMERALD, "&aWYJEZDZAJ AUTEM", "&7Przywoluje auto"));
        p.openInventory(inv);
    }

    private ItemStack item(Material m, String name, String lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(c(name));
        if (!lore.isEmpty()) meta.lore(List.of(c(lore)));
        it.setItemMeta(meta);
        return it;
    }

    @EventHandler
    public void onGarageClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof GarageHolder)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() == null || e.getClickedInventory() != e.getInventory()) return;
        int s = e.getSlot();
        String base = "garage." + p.getUniqueId();
        boolean changed = true;
        if (s >= 0 && s < TYPES.length) getConfig().set(base + ".type", TYPES[s].id());
        else if (s >= 19 && s < 19 + COLORS.length) getConfig().set(base + ".color", s - 19);
        else if (s >= 37 && s < 37 + SPOILERS.length) getConfig().set(base + ".spoiler", s - 37);
        else if (s == 46) getConfig().set(base + ".stripe", -1);
        else if (s >= 47 && s < 47 + STRIPES.length) getConfig().set(base + ".stripe", s - 47);
        else if (s == 53) { saveConfig(); p.closeInventory(); buildCar(p, p.getLocation(), true); return; }
        else changed = false;
        if (changed) {
            saveConfig();
            Car old = cars.get(p.getUniqueId());
            if (old != null && old.horse != null && old.horse.isValid()) {
                boolean riding = old.horse.getPassengers().contains(p);
                buildCar(p, old.horse.getLocation(), false);
                if (riding) cars.get(p.getUniqueId()).horse.addPassenger(p);
            }
            openGarage(p);
        }
    }

    // ---------- NPC piesi ----------
    private void spawnNpcs(Player p, int n) {
        for (int i = 0; i < n; i++) {
            Location l = p.getLocation().add(rnd.nextInt(21) - 10, 0, rnd.nextInt(21) - 10);
            l.setY(p.getWorld().getHighestBlockYAt(l) + 1);
            Villager v = p.getWorld().spawn(l, Villager.class, e -> {
                e.customName(c("&7" + NAMES[rnd.nextInt(NAMES.length)])); e.setCustomNameVisible(true);
                e.setProfession(Villager.Profession.NONE);
                e.setRemoveWhenFarAway(false);
            });
            npcs.add(v.getUniqueId());
        }
    }

    @EventHandler
    public void onNpcHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p)) return;
        if (npcs.contains(e.getEntity().getUniqueId())) {
            setWanted(p, wanted.getOrDefault(p.getUniqueId(), 0) + 1);
            msg(p, "&cAtakujesz cywila!");
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEntityEvent e) {
        Player p = e.getPlayer();
        Entity t = e.getRightClicked();
        if (downed.contains(p.getUniqueId())) { e.setCancelled(true); return; }
        for (Car car : allCars) {
            if (!t.equals(car.horse)) continue;
            if (car.mode == 1) { e.setCancelled(true); stealCar(p, car, true); return; }        // wyrzuc kierowce
            if (car.mode == 3) { e.setCancelled(true); lockpick(p, car); return; }              // zaparkowane: forsuj zamek
            if (car.mode == 2) { e.setCancelled(true); msg(p, "&cNie wsiadziesz do radiowozu."); return; }
            if (car.mode == 0 && !p.getUniqueId().equals(car.owner)) { e.setCancelled(true); msg(p, "&cTo nie twoje auto."); return; }
            return;
        }
        if (!p.isSneaking() || !npcs.contains(t.getUniqueId())) return;
        e.setCancelled(true);
        long now = System.currentTimeMillis();
        if (npcCooldown.getOrDefault(t.getUniqueId(), 0L) > now) { msg(p, "Ten NPC jest juz pusty."); return; }
        npcCooldown.put(t.getUniqueId(), now + 120_000);
        int loot = 20 + rnd.nextInt(180);
        addMoney(p, loot);
        setWanted(p, wanted.getOrDefault(p.getUniqueId(), 0) + 1);
        msg(p, "&aOkradles NPC na &e$" + loot + "&a! Masz $" + money(p));
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_HURT, 1f, 1f);
    }

    // ---------- napad na bank ----------
    private String nearestBank(Location l, double radius) {
        ConfigurationSection s = getConfig().getConfigurationSection("banks");
        if (s == null) return null;
        String best = null; double bd = radius;
        for (String k : s.getKeys(false)) {
            Location b = s.getLocation(k);
            if (b == null || !Objects.equals(b.getWorld(), l.getWorld())) continue;
            double d = b.distance(l);
            if (d <= bd) { bd = d; best = k; }
        }
        return best;
    }

    private void startRobbery(Player p) {
        double radius = getConfig().getDouble("rob-radius", 10);
        String bank = nearestBank(p.getLocation(), radius);
        if (bank == null) { msg(p, "&cNie jestes w poblizu banku (/gta bank set <nazwa>)."); return; }
        if (robbing.contains(p.getUniqueId())) { msg(p, "Juz napadasz!"); return; }
        long now = System.currentTimeMillis();
        if (bankCooldown.getOrDefault(bank, 0L) > now) { msg(p, "&cTen bank byl niedawno okradziony."); return; }
        Location center = getConfig().getLocation("banks." + bank);
        int total = getConfig().getInt("rob-seconds", 45);
        robbing.add(p.getUniqueId());
        setWanted(p, 5);
        Bukkit.broadcast(c("&c&lALARM! &fNapad na bank &e" + bank + "&f! Sprawca: " + p.getName()));
        new BukkitRunnable() {
            int left = total;
            public void run() {
                if (!p.isOnline() || p.isDead() || downed.contains(p.getUniqueId()) || p.getLocation().getWorld() != center.getWorld()
                        || p.getLocation().distance(center) > radius) {
                    robbing.remove(p.getUniqueId()); robLeft.remove(p.getUniqueId());
                    if (p.isOnline()) msg(p, "&cNapad nieudany!");
                    cancel(); return;
                }
                left--;
                robLeft.put(p.getUniqueId(), left);
                if (left % 2 == 0) p.getWorld().playSound(center, Sound.BLOCK_BELL_USE, 2f, 0.6f);
                if (left <= 0) {
                    int min = getConfig().getInt("rob-reward-min", 5000), max = getConfig().getInt("rob-reward-max", 15000);
                    int loot = min + rnd.nextInt(Math.max(1, max - min));
                    addMoney(p, loot);
                    bankCooldown.put(bank, System.currentTimeMillis() + getConfig().getInt("rob-cooldown-minutes", 10) * 60_000L);
                    robbing.remove(p.getUniqueId()); robLeft.remove(p.getUniqueId());
                    msg(p, "&aNapad udany! Lup: &e$" + loot + "&a. Uciekaj przed policja!");
                    p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
                    cancel();
                }
            }
        }.runTaskTimer(this, 20, 20);
    }

    @EventHandler public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity(); robbing.remove(p.getUniqueId()); robLeft.remove(p.getUniqueId());
        clearPolice(p); wanted.remove(p.getUniqueId());
    }
    @EventHandler public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer(); robbing.remove(p.getUniqueId()); robLeft.remove(p.getUniqueId());
        if (downed.remove(p.getUniqueId())) p.teleport(gtaSpawn());
        throttle.remove(p.getUniqueId());
        clearPolice(p); removeCar(p.getUniqueId()); radio.remove(p.getUniqueId());
    }

    // ---------- pasek zycia ----------
    private String healthBar(Player p) {
        var attr = p.getAttribute(Attribute.MAX_HEALTH);
        double max = attr != null ? attr.getValue() : 20, hp = p.getHealth(), ratio = Math.min(1, hp / max);
        String color = ratio > 0.6 ? "&a" : ratio > 0.3 ? "&6" : "&c";   // zielony / pomaranczowy / czerwony
        int full = (int) Math.ceil(ratio * 20);
        return color + "\u2764 " + "|".repeat(full) + "&8" + "|".repeat(20 - full) + " " + color + (int) Math.ceil(hp) + "/" + (int) max;
    }

    // ---------- ZGON ----------
    private Location gtaSpawn() {
        Location l = getConfig().getLocation("spawn");
        return l != null && l.getWorld() != null ? l : Bukkit.getWorlds().get(0).getSpawnLocation();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLethal(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (downed.contains(p.getUniqueId())) { e.setCancelled(true); return; }
        if (e.getFinalDamage() < p.getHealth()) return;
        if (p.getInventory().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || p.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING) return;
        e.setCancelled(true);   // bez ekranu smierci, ekwipunek zostaje
        zgon(p, e.getCause() == EntityDamageEvent.DamageCause.VOID);
    }

    private void zgon(Player p, boolean inVoid) {
        UUID id = p.getUniqueId();
        downed.add(id);
        p.leaveVehicle();
        for (PotionEffect ef : p.getActivePotionEffects()) p.removePotionEffect(ef.getType());
        var attr = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(attr != null ? attr.getValue() : 20);
        p.setFoodLevel(20); p.setFireTicks(0); p.setFallDistance(0); p.setVelocity(new Vector());
        robbing.remove(id); robLeft.remove(id); clearPolice(p); wanted.remove(id);
        if (inVoid) p.teleport(gtaSpawn());
        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 160, 0, false, false, false));
        p.sendTitle("\u00a74\u00a7lZGON", "", 0, 150, 10);
        p.playSound(p.getLocation(), Sound.ENTITY_WITHER_DEATH, 0.5f, 0.7f);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!downed.remove(id) || !p.isOnline()) return;
            p.teleport(gtaSpawn());
            p.setFallDistance(0);
            p.removePotionEffect(PotionEffectType.BLINDNESS);
        }, 160L);   // 8 sekund
    }

    @EventHandler
    public void onDownedMove(PlayerMoveEvent e) {
        if (!downed.contains(e.getPlayer().getUniqueId()) || !e.hasChangedPosition()) return;
        Location l = e.getFrom().clone();
        l.setYaw(e.getTo().getYaw()); l.setPitch(e.getTo().getPitch());
        e.setTo(l);
    }

    // ---------- samolot i helikopter ----------
    private String randomGround() {
        CarType t;
        do { t = TYPES[rnd.nextInt(TYPES.length)]; } while (flies(t.id()));
        return t.id();
    }

    private void spin(ItemDisplay rotor, float angle) {
        float sc = scaleOf("heli_rotor");
        rotor.setInterpolationDelay(0);
        rotor.setTransformation(new Transformation(new Vector3f(0, sc / 2, ROTOR_Z), new AxisAngle4f(angle, 0, 1, 0), new Vector3f(sc), new AxisAngle4f()));
    }

    private void flyTick(Car car) {
        Horse h = car.horse;
        Player driver = h.getPassengers().isEmpty() || !(h.getPassengers().get(0) instanceof Player pl) ? null : pl;
        int gas = driver == null ? 0 : throttle.getOrDefault(driver.getUniqueId(), 0);
        if (driver == null) {
            if (car.owner != null) throttle.remove(car.owner);
            h.setVelocity(new Vector(0, h.isOnGround() ? 0 : -0.25, 0));
        } else {
            Location eye = driver.getEyeLocation();
            h.setRotation(eye.getYaw(), 0);
            h.setVelocity(eye.getDirection().multiply(findType(car.type).speed() * gas / 2.0));
            driver.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 200, 0, false, false, false));
        }
        h.setFallDistance(0);
        if (car.type.equals("heli") && car.displays.size() > 1 && tickCount % 2 == 0 && (driver != null || !h.isOnGround())) {
            rotorAngle += (float) Math.toRadians(70);
            spin(car.displays.get(1), rotorAngle);
        }
    }

    // ---------- komendy ----------
    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (!(s instanceof Player p)) { s.sendMessage("Tylko dla graczy."); return true; }
        if (downed.contains(p.getUniqueId())) return true;
        if (a.length == 0 || a[0].equalsIgnoreCase("help")) {
            msg(p, "&eKomendy:");
            p.sendMessage(c("&7Klawisz F &f- pieszo: zmiana Lucia <-> Jason, w aucie: radio"));
            p.sendMessage(c("&7/gta garage &f- model, lakier, spojler, naklejki"));
            p.sendMessage(c("&7/gta car [model|remove] &f- przywolaj auto: &f" + String.join(", ", Arrays.stream(TYPES).map(CarType::id).toList())));
            p.sendMessage(c("&7Kradziez: &fPPM na jadace auto NPC &7(+2 gwiazdki!)"));
            p.sendMessage(c("&7/gta traffic [ilosc|clear] &f- ruch uliczny  &7/gta npc [ilosc|clear]"));
            p.sendMessage(c("&7/gta weather <clear|rain|storm|random>  &7/gta time <godzina 0-23>"));
            p.sendMessage(c("&7/gta bank set|del|list <nazwa> &f(admin)  &7/gta rob  /gta money"));
            p.sendMessage(c("&7/gta wanted [0-5 - admin ustawia]"));
            p.sendMessage(c("&7/gta spawn ustaw|usun &f(admin) - gdzie wracasz po ZGONIE"));
            return true;
        }
        switch (a[0].toLowerCase()) {
            case "char" -> {
                if (a.length < 2 || !(a[1].equalsIgnoreCase("lucia") || a[1].equalsIgnoreCase("jason"))) { msg(p, "Uzyj: /gta char lucia|jason (lub klawisz F)"); return true; }
                switchTo(p, a[1].toLowerCase());
            }
            case "garage", "garaz" -> openGarage(p);
            case "car" -> {
                if (a.length > 1 && a[1].equalsIgnoreCase("remove")) { removeCar(p.getUniqueId()); msg(p, "Auto usuniete."); return true; }
                if (a.length > 1) {
                    CarType found = null;
                    for (CarType t : TYPES) if (t.id().equalsIgnoreCase(a[1])) found = t;
                    if (found == null) { msg(p, "&cNie ma takiego modelu. /gta help"); return true; }
                    getConfig().set("garage." + p.getUniqueId() + ".type", found.id()); saveConfig();
                }
                buildCar(p, p.getLocation(), true);
            }
            case "traffic" -> {
                if (a.length > 1 && a[1].equalsIgnoreCase("clear")) {
                    for (Car car : new ArrayList<>(allCars)) if (car.mode == 1) killCar(car);
                    msg(p, "Ruch uliczny wyczyszczony."); return true;
                }
                int n = 3;
                try { if (a.length > 1) n = Math.min(15, Integer.parseInt(a[1])); } catch (NumberFormatException ignored) {}
                for (int i = 0; i < n; i++) {
                    Location l = randomRing(p.getLocation(), 15, 35);
                    if (l != null) spawnCarEntity(l, randomGround(), COLORS[rnd.nextInt(COLORS.length)].rgb(), 1, 0.22, null);
                }
                msg(p, "Dodano auta NPC. Podejdz i kliknij PPM zeby ukrasc!");
            }
            case "npc" -> {
                if (a.length > 1 && a[1].equalsIgnoreCase("clear")) {
                    for (UUID id : npcs) { Entity e = Bukkit.getEntity(id); if (e != null) e.remove(); }
                    npcs.clear(); msg(p, "NPC usunieci."); return true;
                }
                int n = 5;
                try { if (a.length > 1) n = Math.min(30, Integer.parseInt(a[1])); } catch (NumberFormatException ignored) {}
                spawnNpcs(p, n); msg(p, "Stworzono NPC: " + n);
            }
            case "weather" -> {
                if (!p.hasPermission("gta.admin")) { msg(p, "&cBrak uprawnien."); return true; }
                String t = a.length > 1 ? a[1].toLowerCase() : "random";
                if (t.equals("random")) randomWeather(p.getWorld()); else setWeather(p.getWorld(), t);
                msg(p, "Pogoda zmieniona: " + t);
            }
            case "time" -> {
                if (!p.hasPermission("gta.admin")) { msg(p, "&cBrak uprawnien."); return true; }
                try {
                    int h = Integer.parseInt(a[1]);
                    p.getWorld().setTime(((h - 6 + 24) % 24) * 1000L);
                    msg(p, "Ustawiono godzine " + h + ":00");
                } catch (Exception ex) { msg(p, "Uzyj: /gta time <0-23>"); }
            }
            case "bank" -> {
                if (!p.hasPermission("gta.admin")) { msg(p, "&cBrak uprawnien."); return true; }
                if (a.length >= 3 && a[1].equalsIgnoreCase("set")) { getConfig().set("banks." + a[2], p.getLocation()); saveConfig(); msg(p, "Bank '" + a[2] + "' ustawiony."); }
                else if (a.length >= 3 && a[1].equalsIgnoreCase("del")) { getConfig().set("banks." + a[2], null); saveConfig(); msg(p, "Bank usuniety."); }
                else if (a.length >= 2 && a[1].equalsIgnoreCase("list")) {
                    ConfigurationSection sec = getConfig().getConfigurationSection("banks");
                    msg(p, "Banki: " + (sec == null ? "brak" : String.join(", ", sec.getKeys(false))));
                } else msg(p, "Uzyj: /gta bank set|del|list <nazwa>");
            }
            case "rob" -> startRobbery(p);
            case "spawn" -> {
                if (!p.hasPermission("gta.admin")) { msg(p, "&cBrak uprawnien."); return true; }
                if (a.length > 1 && a[1].equalsIgnoreCase("ustaw")) { getConfig().set("spawn", p.getLocation()); saveConfig(); msg(p, "&aSpawn ustawiony tutaj."); }
                else if (a.length > 1 && a[1].equalsIgnoreCase("usun")) { getConfig().set("spawn", null); saveConfig(); msg(p, "&eSpawn usuniety (wracasz na spawn swiata)."); }
                else msg(p, "Uzyj: /gta spawn ustaw|usun");
            }
            case "money" -> msg(p, "Masz &e$" + money(p));
            case "wanted" -> {
                if (a.length > 1 && p.hasPermission("gta.admin")) {
                    try { setWanted(p, Integer.parseInt(a[1])); } catch (NumberFormatException ex) { msg(p, "Uzyj: /gta wanted 0-5"); }
                } else msg(p, "Poziom poszukiwania: &c" + wanted.getOrDefault(p.getUniqueId(), 0) + "/5");
            }
            default -> msg(p, "Nieznana komenda. /gta help");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String l, String[] a) {
        if (a.length == 1) return List.of("help", "garage", "char", "car", "traffic", "npc", "weather", "time", "bank", "rob", "money", "wanted", "spawn");
        if (a.length == 2) switch (a[0].toLowerCase()) {
            case "char": return List.of("lucia", "jason");
            case "car": { List<String> r = new ArrayList<>(Arrays.stream(TYPES).map(CarType::id).toList()); r.add("remove"); return r; }
            case "traffic": return List.of("3", "8", "clear");
            case "npc": return List.of("5", "10", "clear");
            case "weather": return List.of("clear", "rain", "storm", "random");
            case "bank": return List.of("set", "del", "list");
            case "spawn": return List.of("ustaw", "usun");
            case "wanted": return List.of("0", "1", "2", "3", "4", "5");
        }
        return List.of();
    }
}
