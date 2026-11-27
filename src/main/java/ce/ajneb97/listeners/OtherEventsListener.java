package ce.ajneb97.listeners;

import ce.ajneb97.ConditionalEvents;
import ce.ajneb97.api.ConditionalEventsCallEvent;
import ce.ajneb97.managers.EventsManager;
import ce.ajneb97.model.CEEvent;
import ce.ajneb97.model.EventType;
import ce.ajneb97.model.StoredVariable;
import ce.ajneb97.model.internal.ConditionEvent;
import ce.ajneb97.utils.FireworkUtils;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.server.ServerCommandEvent;

import java.util.ArrayList;

public class OtherEventsListener implements Listener {

    public ConditionalEvents plugin;
    public OtherEventsListener(ConditionalEvents plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onEntitySpawn(CreatureSpawnEvent event){
        Entity entity = event.getEntity();
        new ConditionEvent(plugin, null, event, EventType.ENTITY_SPAWN, null)
                .addVariables(
                        new StoredVariable("%reason%",event.getSpawnReason().name())
                )
                .setCommonEntityVariables(entity).checkEvent();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onConsoleCommand(ServerCommandEvent event) {
        String command = event.getCommand();
        String[] args = command.split(" ");

        ArrayList<StoredVariable> eventVariables = new ArrayList<StoredVariable>();
        for(int i=1;i<args.length;i++) {
            eventVariables.add(new StoredVariable("%arg_"+(i)+"%",args[i]));
        }

        new ConditionEvent(plugin, null, event, EventType.CONSOLE_COMMAND, null)
                .addVariables(
                        new StoredVariable("%command%",command),
                        new StoredVariable("%main_command%",args[0]),
                        new StoredVariable("%args_length%",(args.length-1)+"")
                ).addVariables(eventVariables)
                .checkEvent();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onConditionalEventsCallEvent(ConditionalEventsCallEvent event){
        Player player = event.getPlayer();
        String eventName = event.getEvent();

        EventsManager eventsManager = plugin.getEventsManager();
        CEEvent ceEvent = eventsManager.getEvent(eventName);
        if(!ceEvent.getEventType().equals(EventType.CALL)){
            return;
        }

        if(!ceEvent.isEnabled()){
            return;
        }

        ConditionEvent conditionEvent = new ConditionEvent(plugin, player, event, EventType.CALL, event.getTarget())
                .addVariables(event.getVariables());
        conditionEvent.setAdditionalEventStorage(event.getAdditionalEventStorage());
        eventsManager.checkSingularEvent(conditionEvent,ceEvent);
    }


    //Not for CE events. Remembers the item used to launch the projectile, for player_attack events.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onProjectileLaunch(ProjectileLaunchEvent event){
        plugin.getProjectileItemManager().track(event.getEntity());
    }

    //Not for CE events
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onProjectileHit(ProjectileHitEvent event){
        plugin.getProjectileItemManager().handleHit(event);
    }

    @EventHandler
    public void fireworkDamage(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if(event.getEntity() instanceof Player && damager.getType().name().contains("FIREWORK")) {
            if(FireworkUtils.isNoDamage(plugin, damager)) {
                event.setCancelled(true);
            }
        }
    }
}
