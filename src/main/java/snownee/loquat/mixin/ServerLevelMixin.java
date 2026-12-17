package snownee.loquat.mixin;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import snownee.loquat.core.AreaManager;
import snownee.loquat.duck.AreaManagerContainer;

@Mixin(ServerLevel.class)
public class ServerLevelMixin implements AreaManagerContainer {
	@Unique
	@Nullable
	private AreaManager loquat$areaManager;
	@Unique
	private final Queue<Consumer<AreaManager>> loquat$pendingAreaWrites = new ConcurrentLinkedQueue<>();

	@Nullable
	@Override
	public AreaManager loquat$getAreaManager() {
		return loquat$areaManager;
	}

	@Override
	public void loquat$setAreaManager(@Nullable AreaManager areaManager) {
		loquat$areaManager = areaManager;
	}

	@Override
	public Queue<Consumer<AreaManager>> loquat$getPendingAreaWrites() {
		return loquat$pendingAreaWrites;
	}

	@Inject(at = @At("HEAD"), method = "close")
	private void loquat$onClose(CallbackInfo ci) {
		loquat$areaManager = null;
	}

	@Inject(at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/raid/Raids;tick(Lnet/minecraft/server/level/ServerLevel;)V"), method = "tick")
	private void loquat$tick(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
		// ensure area manager is initialized
		AreaManager.of((ServerLevel) (Object) this).tick();
	}

	@Inject(method = "addPlayer", at = @At("RETURN"))
	private void loquat$addPlayer(ServerPlayer player, CallbackInfo ci) {
		// ensure area manager is initialized
		AreaManager.of((ServerLevel) (Object) this).onPlayerAdded(player);
	}
}
