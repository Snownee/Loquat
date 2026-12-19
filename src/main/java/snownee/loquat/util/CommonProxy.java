package snownee.loquat.util;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import com.google.common.collect.Maps;

import net.minecraft.commands.synchronization.ArgumentTypeInfos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.MobSplitEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import snownee.kiwi.util.KEvent;
import snownee.loquat.AreaEventTypes;
import snownee.loquat.AreaTypes;
import snownee.loquat.Loquat;
import snownee.loquat.LoquatEvents;
import snownee.loquat.LoquatRegistries;
import snownee.loquat.PlaceProgramTypes;
import snownee.loquat.client.LoquatClient;
import snownee.loquat.command.LoquatCommand;
import snownee.loquat.command.argument.AreaArgument;
import snownee.loquat.core.AreaEvent;
import snownee.loquat.core.RestrictInstance;
import snownee.loquat.core.area.Area;
import snownee.loquat.core.command.AreaCommandRunner;
import snownee.loquat.core.select.SelectionManager;
import snownee.loquat.spawner.LycheeCompat;

@Mod(Loquat.ID)
public class CommonProxy {

	public static final KEvent<LoquatEvents.PlayerEnterArea> PLAYER_ENTER_AREA = KEvent.createArrayBacked(
			LoquatEvents.PlayerEnterArea.class,
			listeners -> (player, area) -> {
				for (LoquatEvents.PlayerEnterArea listener : listeners) {
					listener.enterArea(player, area);
				}
			});

	public static final KEvent<LoquatEvents.PlayerLeaveArea> PLAYER_LEAVE_AREA = KEvent.createArrayBacked(
			LoquatEvents.PlayerLeaveArea.class,
			listeners -> (player, area) -> {
				for (LoquatEvents.PlayerLeaveArea listener : listeners) {
					listener.leaveArea(player, area);
				}
			});

	public static final KEvent<LoquatEvents.AreaEventExpired> AREA_EVENT_EXPIRED = KEvent.createArrayBacked(
			LoquatEvents.AreaEventExpired.class,
			listeners -> (level, event) -> {
				for (LoquatEvents.AreaEventExpired listener : listeners) {
					listener.expired(level, event);
				}
			});

	private static final ConcurrentLinkedQueue<Consumer<Entity>> entityDeathListeners = new ConcurrentLinkedQueue<>();
	private static final ConcurrentLinkedQueue<BiConsumer<Entity, Entity>> entitySuccessiveSpawnListeners =
			new ConcurrentLinkedQueue<>();
	private static final Map<Identifier, PreparableReloadListener> pendingReloadListeners = Maps.newHashMap();

	public static void registerDeathListener(Consumer<Entity> listener) {
		entityDeathListeners.add(listener);
	}

	public static void unregisterDeathListener(Consumer<Entity> listener) {
		entityDeathListeners.remove(listener);
	}

	public static void registerSuccessiveSpawnListener(BiConsumer<Entity, Entity> listener) {
		entitySuccessiveSpawnListeners.add(listener);
	}

	public static void unregisterSuccessiveSpawnListener(BiConsumer<Entity, Entity> listener) {
		entitySuccessiveSpawnListeners.remove(listener);
	}

	public static void onSuccessiveSpawn(Entity entity, Entity newEntity) {
		entitySuccessiveSpawnListeners.forEach(consumer -> consumer.accept(entity, newEntity));
	}

	public static void postPlayerEnterArea(ServerPlayer player, Area area) {
		PLAYER_ENTER_AREA.invoker().enterArea(player, area);
	}

	public static void postPlayerLeaveArea(ServerPlayer player, Area area) {
		PLAYER_LEAVE_AREA.invoker().leaveArea(player, area);
	}

	public static void postAreaEventExpired(ServerLevel level, AreaEvent event) {
		AREA_EVENT_EXPIRED.invoker().expired(level, event);
	}

	public static void registerPlayerEnterAreaListener(LoquatEvents.PlayerEnterArea listener) {
		PLAYER_ENTER_AREA.register(listener);
	}

	public static void registerPlayerLeaveAreaListener(LoquatEvents.PlayerLeaveArea listener) {
		PLAYER_LEAVE_AREA.register(listener);
	}

	public static void registerAreaEventExpiredListener(LoquatEvents.AreaEventExpired listener) {
		AREA_EVENT_EXPIRED.register(listener);
	}

	public static void notifyRestriction(Player entity, RestrictInstance.RestrictBehavior value) {
		if (entity.isLocalPlayer()) {
			LoquatClient.get().notifyRestriction(value);
		}
	}

	public CommonProxy(IEventBus modEventBus) {
		Loquat.init();
		AreaCommandRunner.register();
		if (Loquat.hasLychee) {
			LycheeCompat.init(modEventBus);
		}
		modEventBus.addListener(LoquatRegistries::init);
		modEventBus.addListener(CommonProxy::register);

		NeoForge.EVENT_BUS.addListener(CommonProxy::registerReloadListeners);
		NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> {
			LoquatCommand.register(event.getDispatcher());
		});
		NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.RightClickItem event) -> {
			Player player = event.getEntity();
			InteractionHand hand = event.getHand();
			Level world = event.getLevel();
		if (!world.isClientSide() && hand == InteractionHand.MAIN_HAND &&
					SelectionManager.of(player).rightClickItem(
							(ServerLevel) world,
							player.pick(5, 0, false),
							(ServerPlayer) player)) {
			event.setCancellationResult(InteractionResult.CONSUME);
				event.setCanceled(true);
			}
		});
		NeoForge.EVENT_BUS.addListener((LivingDeathEvent event) -> {
			Entity entity = event.getEntity();
			entityDeathListeners.forEach(consumer -> consumer.accept(entity));
		});
		NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, MobSplitEvent.class, event -> {
			if (event.isCanceled()) {
				return;
			}
			for (Mob child : event.getChildren()) {
				onSuccessiveSpawn(event.getParent(), child);
			}
		});
		NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.LeftClickBlock event) -> {
			Player player = event.getEntity();
			BlockPos pos = event.getPos();
			if (RestrictInstance.of(player).isRestricted(pos, RestrictInstance.RestrictBehavior.DESTROY)) {
				CommonProxy.notifyRestriction(player, RestrictInstance.RestrictBehavior.DESTROY);
				event.setCanceled(true);
			}
		});
		NeoForge.EVENT_BUS.addListener((PlayerEvent.BreakSpeed event) -> {
			Player player = event.getEntity();
			Optional<BlockPos> pos = event.getPosition();
			if (pos.isEmpty()) {
				return;
			}
			if (RestrictInstance.of(player).isRestricted(pos.get(), RestrictInstance.RestrictBehavior.DESTROY)) {
				CommonProxy.notifyRestriction(player, RestrictInstance.RestrictBehavior.DESTROY);
				event.setCanceled(true);
			}
		});
	}

	private static void register(RegisterEvent event) {
		event.register(LoquatRegistries.AREA.key(), $ -> AreaTypes.init());
		event.register(LoquatRegistries.AREA_EVENT.key(), $ -> AreaEventTypes.init());
		event.register(LoquatRegistries.PLACE_PROGRAM.key(), $ -> PlaceProgramTypes.init());
		event.register(Registries.TICKET_TYPE, registry -> registry.register(Loquat.id("placements"), snownee.loquat.placement.LoquatPlacements.TICKET_TYPE));
		event.register(Registries.COMMAND_ARGUMENT_TYPE, registry -> {
			var info = ArgumentTypeInfos.registerByClass(AreaArgument.class, new AreaArgument.Info());
			registry.register(Loquat.id("area"), info);
		});
	}

	private static void registerReloadListeners(AddServerReloadListenersEvent event) {
		pendingReloadListeners.forEach(event::addListener);
	}

	public static void registerReloadListener(Identifier id, PreparableReloadListener instance) {
		pendingReloadListeners.put(id, instance);
	}
}
