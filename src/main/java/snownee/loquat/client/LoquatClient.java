package snownee.loquat.client;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3fc;

import com.google.common.base.Joiner;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import com.google.common.math.LongMath;
import net.minecraft.util.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import snownee.loquat.AreaTypes;
import snownee.loquat.core.RestrictInstance;
import snownee.loquat.core.area.AABBArea;
import snownee.loquat.core.area.Area;
import snownee.loquat.core.select.PosSelection;
import snownee.loquat.core.select.SelectionManager;
import snownee.loquat.network.CSelectAimedAreaPacket;
import snownee.loquat.util.Color;
import snownee.loquat.util.RenderUtil;

public class LoquatClient {

	private static final LoquatClient INSTANCE = new LoquatClient();
	private static final double AIM_DISTANCE = 128;
	public final Map<UUID, RenderDebugData> normalOutlines = Maps.newConcurrentMap();
	public final Map<UUID, RenderDebugData> highlightOutlines = Maps.newConcurrentMap();
	public final Map<Area.Type<?>, BiConsumer<RenderDebugContext, RenderDebugData>> renderers = Maps.newHashMap();
	private final RestrictInstance localRestriction = new RestrictInstance();
	private final RestrictInstance dummyRemoteRestriction = new RestrictInstance();
	private long lastNotifyRestrictionTime = Long.MIN_VALUE;
	private final List<String> recentZoneNames = Lists.newArrayList();
	private final Map<UUID, AimAnimation> aimAnimations = Maps.newHashMap();
	private final Set<UUID> dragVisited = Sets.newHashSet();
	private final List<AABBArea> selectedForcefields = Lists.newArrayList();
	private ResourceKey<Level> lastDimension;
	private boolean outlineMode;
	private boolean draggingAim;
	private boolean dragDeselecting;
	@Nullable
	private Area aimedArea;
	private long lastFrameTime = -1;

	private LoquatClient() {
		renderers.put(AreaTypes.BOX, (ctx, data) -> {
			var area = (AABBArea) data.area;
			var color = data.type.color;
			float alpha = 1;
			if (ctx.time() + 10 > data.expire) {
				alpha *= (data.expire - ctx.time()) / 10F;
			}
			int stroke = ARGB.color((int) (alpha * 255), color.getRed(), color.getGreen(), color.getBlue());
			int fill = ARGB.color((int) (alpha * 0.2F * 255), color.getRed(), color.getGreen(), color.getBlue());
			var style = GizmoStyle.strokeAndFill(stroke, 1.0F, fill);
			emitBox(area, style);
		});
	}

	public static LoquatClient get() {
		return INSTANCE;
	}

	public boolean isOutlineMode() {
		return outlineMode;
	}

	public void setOutlineMode(boolean outlineMode) {
		this.outlineMode = outlineMode;
		if (!outlineMode) {
			aimedArea = null;
			endAimDrag();
		}
	}

	@Nullable
	public Area getAimedArea() {
		return aimedArea;
	}

	public List<AABBArea> getSelectedForcefields() {
		return selectedForcefields;
	}

	public boolean beginAimDrag(LocalPlayer player) {
		if (draggingAim) {
			return true;
		}
		if (!outlineMode || aimedArea == null) {
			return false;
		}
		draggingAim = true;
		dragDeselecting = SelectionManager.of(player).isSelected(aimedArea);
		dragVisited.clear();
		dragVisited.add(aimedArea.getUuid());
		CSelectAimedAreaPacket.send(
				aimedArea.getUuid(),
				dragDeselecting ? CSelectAimedAreaPacket.Action.DESELECT : CSelectAimedAreaPacket.Action.SELECT);
		return true;
	}

	public void suggestAddZone(Consumer<String> builder) {
		recentZoneNames.forEach(builder);
	}

	public void newZoneAdded(String newZone) {
		recentZoneNames.remove(newZone);
		recentZoneNames.add(0, newZone);
		if (recentZoneNames.size() > 10) {
			recentZoneNames.remove(recentZoneNames.size() - 1);
		}
	}

	public void suggestRemoveZone(Consumer<String> builder) {
		Player player = ClientHooks.getPlayer();
		if (player == null) {
			return;
		}
		Set<UUID> selectedAreas = SelectionManager.of(player).getSelectedAreas();
		if (selectedAreas.isEmpty()) {
			return;
		}
		selectedAreas.stream()
				.map(normalOutlines::get)
				.filter(data -> data != null && data.type == DebugAreaType.SELECTED)
				.flatMap(data -> data.area.getZones().keySet().stream())
				.distinct()
				.forEach(builder);
	}

	public void notifyRestriction(RestrictInstance.RestrictBehavior behavior) {
		if (!LoquatClientConfig.restrictNotification) {
			return;
		}
		long millis = Util.getMillis();
		if (LongMath.saturatedSubtract(millis, lastNotifyRestrictionTime) < 5000) {
			return;
		}
		lastNotifyRestrictionTime = millis;
		Minecraft.getInstance().getChatListener().handleSystemMessage(behavior.getNotificationMessage(), true);
	}

	public void render() {
		ClientLevel level = Minecraft.getInstance().level;
		LocalPlayer player = Minecraft.getInstance().player;
		if (level == null || player == null) {
			return;
		}
		long time = level.getGameTime();
		long now = Util.getMillis();
		if (lastDimension != null && !lastDimension.equals(level.dimension())) {
			clearDebugAreas();
		}
		lastDimension = level.dimension();
		selectedForcefields.clear();
		SelectionManager selectionManager = SelectionManager.of(player);
		updateAim(player, selectionManager, time, now);
		updateAimDrag(player);
		List<PosSelection> selections = selectionManager.getSelections();
		Map<UUID, RenderDebugData> outlines = highlightOutlines.isEmpty() ? normalOutlines : highlightOutlines;
		if (outlines.isEmpty() && selections.isEmpty() && aimAnimations.isEmpty()) {
			return;
		}
		var context = new RenderDebugContext(time);
		if (!outlines.isEmpty()) {
			renderAreas(context, player, outlines);
		}
		if (!selections.isEmpty()) {
			renderSelections(selections);
		}
		if (!aimAnimations.isEmpty()) {
			renderAimAreas(now);
		}
	}

	private void updateAimDrag(LocalPlayer player) {
		if (!draggingAim) {
			if (Minecraft.getInstance().options.keyUse.isDown() && outlineMode && aimedArea != null && SelectionManager.isHoldingTool(player)) {
				beginAimDrag(player);
			}
			return;
		}
		if (!Minecraft.getInstance().options.keyUse.isDown() || !outlineMode || !SelectionManager.isHoldingTool(player)) {
			endAimDrag();
			return;
		}
		if (aimedArea != null && dragVisited.add(aimedArea.getUuid())) {
			CSelectAimedAreaPacket.Action action = dragDeselecting ? CSelectAimedAreaPacket.Action.DESELECT : CSelectAimedAreaPacket.Action.SELECT;
			CSelectAimedAreaPacket.send(aimedArea.getUuid(), action);
		}
	}

	private void endAimDrag() {
		draggingAim = false;
		dragDeselecting = false;
		dragVisited.clear();
	}

	private void updateAim(LocalPlayer player, SelectionManager selectionManager, long time, long now) {
		Area target = null;
		if (outlineMode && SelectionManager.isHoldingTool(player)) {
			target = findAimedArea(Minecraft.getInstance().gameRenderer.getMainCamera(), time);
		}
		aimedArea = target;
		float dt = lastFrameTime < 0 ? 1F / 60F : Math.max(0F, Math.min(0.1F, (now - lastFrameTime) / 1000F));
		lastFrameTime = now;
		if (target != null) {
			UUID uuid = target.getUuid();
			AimAnimation anim = aimAnimations.get(uuid);
			if (anim == null) {
				anim = new AimAnimation(target);
				anim.selected = selectionManager.isSelected(target) ? 1F : 0F;
				aimAnimations.put(uuid, anim);
			} else {
				anim.area = target;
			}
		}
		UUID targetId = target == null ? null : target.getUuid();
		Iterator<Map.Entry<UUID, AimAnimation>> iterator = aimAnimations.entrySet().iterator();
		while (iterator.hasNext()) {
			Map.Entry<UUID, AimAnimation> entry = iterator.next();
			AimAnimation anim = entry.getValue();
			boolean isTarget = entry.getKey().equals(targetId);
			anim.alpha = approach(anim.alpha, isTarget ? 1F : 0F, isTarget ? 14F : 9F, dt);
			anim.selected = approach(anim.selected, selectionManager.isSelected(anim.area) ? 1F : 0F, 12F, dt);
			if (!isTarget && anim.alpha <= 0.001F) {
				iterator.remove();
			}
		}
	}

	@Nullable
	private Area findAimedArea(Camera camera, long time) {
		Vec3 from = camera.position();
		Vector3fc forward = camera.forwardVector();
		Vec3 to = from.add(forward.x() * AIM_DISTANCE, forward.y() * AIM_DISTANCE, forward.z() * AIM_DISTANCE);
		Area nearest = null;
		double nearestDist = Double.MAX_VALUE;
		for (RenderDebugData data : normalOutlines.values()) {
			if (data.expire != Long.MAX_VALUE || data.area.distanceToSqr(from) > AIM_DISTANCE * AIM_DISTANCE) {
				continue;
			}
			Optional<Vec3> hit = data.area.clip(from, to);
			if (hit.isPresent()) {
				double dist = hit.get().distanceToSqr(from);
				if (dist < nearestDist) {
					nearest = data.area;
					nearestDist = dist;
				}
			}
		}
		return nearest;
	}

	private void renderAreas(RenderDebugContext context, LocalPlayer player, Map<UUID, RenderDebugData> outlines) {
		outlines.values().removeIf(data -> context.time >= data.expire);
		SelectionManager selectionManager = SelectionManager.of(player);
		Vec3 cameraPos = Minecraft.getInstance().gameRenderer.getMainCamera().position();
		for (var data : outlines.values()) {
			{
				if (data.area.distanceToSqr(cameraPos) > 128 * 128) {
					continue;
				}
				var center = data.area.getCenter();
				if (player.isShiftKeyDown() && !data.area.getTags().isEmpty()) {
					var tags = Joiner.on(", ").join(data.area.getTags());
					Gizmos.billboardText(
							tags,
							center,
							TextGizmo.Style.forColorAndCentered(0xFFFFFFFF).withScale(0.72F));
				}
			}
			if (data.type != DebugAreaType.HIGHLIGHT) {
				data.type = selectionManager.isSelected(data.area) ? DebugAreaType.SELECTED : DebugAreaType.NORMAL;
			}
			if (data.type == DebugAreaType.SELECTED) {
				data.area.getZones().forEach((name, zone) -> {
					float alpha = 1;
					if (context.time() + 10 > data.expire) {
						alpha *= (data.expire - context.time()) / 10F;
					}
					for (AABB aabb : zone.aabbs()) {
						var center = aabb.getCenter();
						if (aabb.getYsize() > 1) {
							aabb = aabb.inflate(0.02);
						} else {
							aabb = aabb.deflate(0.2, 0.5, 0.2).move(0, -0.48, 0);
						}
						RenderUtil.renderLineBox(aabb, 1, 0.6F, 0, alpha);
						Gizmos.billboardText(
								name,
								center,
								TextGizmo.Style.forColorAndCentered(0xFFFFFFFF).withScale(0.72F));
					}
				});
			}
			if (data.type == DebugAreaType.SELECTED) {
				AABBArea area = (AABBArea) data.area;
				selectedForcefields.add(area);
				float alpha = 1;
				if (context.time() + 10 > data.expire) {
					alpha *= (data.expire - context.time()) / 10F;
				}
				var color = DebugAreaType.SELECTED.color;
				int stroke = ARGB.color((int) (alpha * 255), color.getRed(), color.getGreen(), color.getBlue());
				emitBox(area, GizmoStyle.stroke(stroke, 1.0F));
			} else {
				Objects.requireNonNull(renderers.get(data.area.getType())).accept(context, data);
			}
		}
	}

	private void renderAimAreas(long now) {
		float seconds = now / 1000F;
		for (AimAnimation anim : aimAnimations.values()) {
			renderAimArea((AABBArea) anim.area, anim, seconds);
		}
	}

	private static void renderAimArea(AABBArea area, AimAnimation anim, float seconds) {
		float env = smooth(anim.alpha);
		float selected = smooth(anim.selected);
		float pulse = 0.5F + 0.5F * (float) Math.sin(seconds * (5.0F - 0.6F * selected));
		int red = Math.round(255 + (96 - 255) * selected);
		int green = Math.round(188 + (255 - 188) * selected);
		int blue = Math.round(72 + (176 - 72) * selected);
		float glowAlpha = env * (0.15F + 0.08F * pulse + 0.07F * selected);
		int glowColor = ARGB.color((int) (glowAlpha * 255), red, green, blue);
		emitBox(area, GizmoStyle.stroke(glowColor, 4.5F + 1.5F * pulse + 1.5F * selected));
		float strokeAlpha = env * (0.86F + 0.10F * pulse + 0.04F * selected);
		float fillAlpha = env * (0.07F + 0.03F * pulse + selected * (0.10F + 0.03F * pulse));
		int strokeColor = ARGB.color((int) (Math.min(1F, strokeAlpha) * 255), red, green, blue);
		int fillColor = ARGB.color((int) (Math.min(1F, fillAlpha) * 255), red, green, blue);
		float strokeWidth = 1.7F + 0.5F * pulse + 0.8F * selected;
		emitBox(area, GizmoStyle.strokeAndFill(strokeColor, strokeWidth, fillColor));
	}

	private static void emitBox(AABBArea area, GizmoStyle style) {
		if (area.getAabbs().size() == 1) {
			Gizmos.addGizmo(new DoubleSidedCuboidGizmo(area.getAabbs().get(0).inflate(0.01), style));
		} else {
			Gizmos.addGizmo(UnionShellGizmo.of(area, style));
		}
	}

	private static float smooth(float t) {
		return t * t * (3F - 2F * t);
	}

	private static float approach(float current, float target, float rate, float dt) {
		float next = current + (target - current) * (1F - (float) Math.exp(-rate * dt));
		return Math.abs(target - next) < 0.001F ? target : next;
	}

	private void renderSelections(List<PosSelection> selections) {
		for (PosSelection selection : selections) {
			AABB aabb = selection.toAABB().inflate(0.01);
			RenderUtil.renderLineBox(aabb, 0.4F, 0.4F, 1, 1);
		}
	}

	public void clearDebugAreas() {
		normalOutlines.clear();
		highlightOutlines.clear();
		aimAnimations.clear();
		endAimDrag();
		aimedArea = null;
		lastFrameTime = -1;
	}

	public RestrictInstance restrictionOf(Player player) {
		return Minecraft.getInstance().player != player ? dummyRemoteRestriction : localRestriction;
	}

	public enum DebugAreaType {
		NORMAL(Color.rgb(255, 255, 255)), HIGHLIGHT(Color.rgb(255, 255, 255)), SELECTED(Color.rgb(180, 255, 180));

		private final Color color;

		DebugAreaType(Color color) {
			this.color = color;
		}
	}

	public static class RenderDebugData {
		public final Area area;
		public DebugAreaType type;
		public long expire;

		public RenderDebugData(Area area, DebugAreaType type, long expire) {
			this.area = area;
			this.type = type;
			this.expire = expire;
		}
	}

	public record RenderDebugContext(long time) {
	}

	private static final class AimAnimation {
		public Area area;
		public float alpha;
		public float selected;

		private AimAnimation(Area area) {
			this.area = area;
		}
	}

}
