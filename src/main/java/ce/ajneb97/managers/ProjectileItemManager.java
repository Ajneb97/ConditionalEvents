package ce.ajneb97.managers;

import ce.ajneb97.ConditionalEvents;
import ce.ajneb97.model.EventType;
import ce.ajneb97.utils.ServerVersion;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.PluginManager;
import org.bukkit.scheduler.BukkitTask;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Remembers the item a player used to launch a projectile, so player_attack events can read it
 * when the projectile hits something.
 *
 * This replaces Bukkit entity metadata: Bukkit never removes metadata when an entity is removed,
 * so one entry (with a full ItemStack copy) leaked for every projectile ever launched.
 * Entries here are removed when the projectile lands or leaves the world, with a periodic sweep
 * as a safety net. Main thread only.
 */
public class ProjectileItemManager {

    private static final long SWEEP_INTERVAL_TICKS = 1200L; // 60 seconds

    // Fired when an entity leaves the world for any reason. Registered by name so that no
    // compile-time or class-loading dependency exists on servers that lack them.
    private static final String[] REMOVE_EVENT_CLASSES = {
            "com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent", // Paper
            "org.bukkit.event.entity.EntityRemoveEvent" // Spigot 1.20.4+
    };

    // Projectile EntityType name -> Material names of the items that launch it. Names instead of
    // enum constants because both enums were renamed across the supported versions.
    private static final Map<String, Set<String>> LAUNCHER_MATERIALS = new HashMap<>();
    static {
        addLaunchers(new String[]{"ARROW", "SPECTRAL_ARROW", "TIPPED_ARROW"}, "BOW", "CROSSBOW");
        addLaunchers(new String[]{"TRIDENT"}, "TRIDENT");
        addLaunchers(new String[]{"SNOWBALL"}, "SNOWBALL", "SNOW_BALL");
        addLaunchers(new String[]{"EGG"}, "EGG", "BLUE_EGG", "BROWN_EGG");
        addLaunchers(new String[]{"ENDER_PEARL"}, "ENDER_PEARL");
        addLaunchers(new String[]{"SPLASH_POTION", "LINGERING_POTION", "POTION"},
                "SPLASH_POTION", "LINGERING_POTION", "POTION");
        addLaunchers(new String[]{"THROWN_EXP_BOTTLE", "EXPERIENCE_BOTTLE"}, "EXPERIENCE_BOTTLE", "EXP_BOTTLE");
        addLaunchers(new String[]{"FISHING_HOOK", "FISHING_BOBBER"}, "FISHING_ROD");
        addLaunchers(new String[]{"WIND_CHARGE"}, "WIND_CHARGE");
        addLaunchers(new String[]{"FIREWORK", "FIREWORK_ROCKET"}, "CROSSBOW", "FIREWORK_ROCKET", "FIREWORK");
    }

    private static void addLaunchers(String[] projectileTypes, String... materials){
        Set<String> materialSet = new HashSet<>(Arrays.asList(materials));
        for(String projectileType : projectileTypes){
            LAUNCHER_MATERIALS.put(projectileType, materialSet);
        }
    }

    private final ConditionalEvents plugin;
    private final Map<UUID, TrackedProjectile> trackedProjectiles = new HashMap<>();
    private final Listener removeListener = new Listener(){};
    private BukkitTask sweepTask;

    public ProjectileItemManager(ConditionalEvents plugin){
        this.plugin = plugin;
    }

    public void start(){
        if(sweepTask != null){
            sweepTask.cancel();
        }
        sweepTask = Bukkit.getScheduler().runTaskTimer(plugin, this::sweep, SWEEP_INTERVAL_TICKS, SWEEP_INTERVAL_TICKS);
    }

    public void stop(){
        if(sweepTask != null){
            sweepTask.cancel();
            sweepTask = null;
        }
        trackedProjectiles.clear();
    }

    public int size(){
        return trackedProjectiles.size();
    }

    public void track(Projectile projectile){
        if(!(projectile.getShooter() instanceof Player)){
            return;
        }
        // The item is only read by player_attack events, so skip the work when none are enabled.
        if(plugin.getEventsManager().getValidEvents(EventType.PLAYER_ATTACK).isEmpty()){
            return;
        }

        ItemStack item = resolveLaunchItem((Player) projectile.getShooter(), projectile);
        if(item == null || item.getType() == Material.AIR){
            return;
        }
        trackedProjectiles.put(projectile.getUniqueId(), new TrackedProjectile(projectile, item.clone()));
    }

    public ItemStack getItem(Projectile projectile){
        if(trackedProjectiles.isEmpty()){
            return null;
        }
        TrackedProjectile trackedProjectile = trackedProjectiles.get(projectile.getUniqueId());
        return trackedProjectile != null ? trackedProjectile.item : null;
    }

    public void handleHit(ProjectileHitEvent event){
        if(trackedProjectiles.isEmpty()){
            return;
        }
        final Projectile projectile = event.getEntity();
        final UUID uuid = projectile.getUniqueId();
        if(!trackedProjectiles.containsKey(uuid)){
            return;
        }

        ServerVersion serverVersion = ConditionalEvents.serverVersion;
        final boolean hitBlock = serverVersion.serverVersionGreaterEqualThan(serverVersion, ServerVersion.v1_11_R1)
                && event.getHitBlock() != null;

        // When a projectile hits an entity, EntityDamageByEntityEvent fires after ProjectileHitEvent,
        // so remove one tick later. Projectiles still flying after an entity hit (piercing or
        // deflected arrows, bouncing tridents) stay tracked until they land or leave the world.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if(hitBlock || !projectile.isValid()){
                trackedProjectiles.remove(uuid);
            }
        });
    }

    public void registerRemoveListener(PluginManager pluginManager){
        EventExecutor executor = (listener, event) -> {
            if(trackedProjectiles.isEmpty() || !(event instanceof EntityEvent)){
                return;
            }
            Entity entity = ((EntityEvent) event).getEntity();
            if(entity instanceof Projectile){
                trackedProjectiles.remove(entity.getUniqueId());
            }
        };

        for(String className : REMOVE_EVENT_CLASSES){
            try{
                Class<? extends Event> eventClass = Class.forName(className).asSubclass(Event.class);
                pluginManager.registerEvent(eventClass, removeListener, EventPriority.MONITOR, executor, plugin);
                return;
            }catch(ClassNotFoundException | ClassCastException ignored){
                // Not available on this server, try the next one.
            }catch(Exception e){
                plugin.getLogger().warning("Could not register "+className+": "+e.getMessage());
            }
        }
        // Neither event exists (older versions): the hit handler and the periodic sweep clean up.
    }

    private void sweep(){
        Iterator<TrackedProjectile> iterator = trackedProjectiles.values().iterator();
        while(iterator.hasNext()){
            Projectile projectile = iterator.next().projectile.get();
            if(projectile == null || !projectile.isValid()){
                iterator.remove();
            }
        }
    }

    private ItemStack resolveLaunchItem(Player player, Projectile projectile){
        ServerVersion serverVersion = ConditionalEvents.serverVersion;
        if(!serverVersion.serverVersionGreaterEqualThan(serverVersion, ServerVersion.v1_9_R1)){
            return player.getItemInHand();
        }

        ItemStack mainHand = player.getInventory().getItemInMainHand();
        Set<String> launchers = LAUNCHER_MATERIALS.get(projectile.getType().name());
        if(launchers == null || isOneOf(mainHand, launchers)){
            return mainHand;
        }
        // Vanilla only uses the off hand when the main hand can't be used, so prefer the main hand.
        ItemStack offHand = player.getInventory().getItemInOffHand();
        if(isOneOf(offHand, launchers)){
            return offHand;
        }
        return mainHand;
    }

    private static boolean isOneOf(ItemStack item, Set<String> materials){
        return item != null && materials.contains(item.getType().name());
    }

    private static class TrackedProjectile {
        private final WeakReference<Projectile> projectile;
        private final ItemStack item;

        private TrackedProjectile(Projectile projectile, ItemStack item){
            this.projectile = new WeakReference<>(projectile);
            this.item = item;
        }
    }
}
