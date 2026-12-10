package ce.ajneb97.utils;

import ce.ajneb97.ConditionalEvents;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;

/**
 * Marks fireworks spawned by the firework action so they don't damage players.
 */
public class FireworkUtils {

    private static final String METADATA_KEY = "conditionalevents";
    private static NamespacedKey noDamageKey;

    public static void markNoDamage(ConditionalEvents plugin, Firework firework){
        if(supportsPersistentData()){
            // Stored on the entity itself, so it goes away with it.
            firework.getPersistentDataContainer().set(getNoDamageKey(plugin), PersistentDataType.BYTE, (byte) 1);
            return;
        }

        // Before 1.14: Bukkit never removes entity metadata on its own, so remove it once the
        // firework is gone. Its explosion damage is dealt before it becomes invalid.
        firework.setMetadata(METADATA_KEY, new FixedMetadataValue(plugin, "no_damage"));
        new BukkitRunnable(){
            @Override
            public void run(){
                if(!firework.isValid()){
                    firework.removeMetadata(METADATA_KEY, plugin);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    public static boolean isNoDamage(ConditionalEvents plugin, Entity entity){
        if(supportsPersistentData()){
            return entity.getPersistentDataContainer().has(getNoDamageKey(plugin), PersistentDataType.BYTE);
        }
        return entity.hasMetadata(METADATA_KEY);
    }

    private static boolean supportsPersistentData(){
        ServerVersion serverVersion = ConditionalEvents.serverVersion;
        return serverVersion.serverVersionGreaterEqualThan(serverVersion, ServerVersion.v1_14_R1);
    }

    private static NamespacedKey getNoDamageKey(ConditionalEvents plugin){
        if(noDamageKey == null){
            noDamageKey = new NamespacedKey(plugin, "no_damage");
        }
        return noDamageKey;
    }
}
