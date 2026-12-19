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
import net.minecraft.client.gui.screens.Screen;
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
import snownee.loquat.client.gui.AreaGuiPreview;
import snownee.loquat.client.gui.AreaGuiScreen;
import snownee.loquat.core.RestrictInstance;
import snownee.loquat.core.area.AABBArea;
import snownee.loquat.core.area.Area;
import snownee.loquat.core.select.PosSelection;
import snownee.loquat.core.select.SelectionManager;
import snownee.loquat.network.CEnableOutlineModePacket;
import snownee.loquat.network.CSelectAimedAreaPacket;
import snownee.loquat.util.Color;
import snownee.loquat.util.RenderUtil;

public class LoquatClient {

	private static final LoquatClient INSTANCE = new LoquatClient();
	private static final double AIM_DISTANCE = 128;
	private static final double BASE_INFLATE = 0.01;
	private static final float COLOR_TRANSITION_RATE = 10F;
	private static final float SELECTION_PULSE_DURATION = 0.2F;
	private static final float SELECTION_PULSE_AMPLITUDE = 0.12F;
	private static final float FORCEFIELD_FADE_RATE = 14F;
	private static final float FORCEFIELD_PULSE_GAIN = 0.8F;
	private static final float OUTLINE_ECHO_LIFETIME = 0.5F;
	private static final float OUTLINE_ECHO_INTERVAL = 1.5F;
	private static final float OUTLINE_ECHO_SPAWN_INTERVAL = 0.15F;
	private static final double OUTLINE_ECHO_DISTANCE = 0.5;
	private static final int OUTLINE_ECHO_COUNT = 3;
	public final Map<UUID, RenderDebugData> normalOutlines = Maps.newConcurrentMap();
	public final Map<UUID, RenderDebugData> highlightOutlines = Maps.newConcurrentMap();
	public final Map<Area.Type<?>, BiConsumer<RenderDebugContext, RenderDebugData>> renderers = Maps.newHashMap();
	private final RestrictInstance localRestriction = new RestrictInstance();
	private final RestrictInstance dummyRemoteRestriction = new RestrictInstance();
	private long lastNotifyRestrictionTime = Long.MIN_VALUE;
	private final List<String> recentZoneNames = Lists.newArrayList();
	private final Map<UUID, AimAnimation> aimAnimations = Maps.newHashMap();
	private final Map<UUID, OutlineAnimation> outlineAnimations = Maps.newHashMap();
	private final List<OutlineEchoAnimation> outlineEchoAnimations = Lists.newArrayList();
	private final Set<UUID> dragVisited = Sets.newHashSet();
	private final List<SelectedForcefield> selectedForcefields = Lists.newArrayList();
	@Nullable
	private ResourceKey<Level> lastDimension;
	private boolean outlineMode;
	private long outlineRequestAt;
	private boolean draggingAim;
	private boolean dragDeselecting;
	@Nullable
	private Area aimedArea;
	private long lastFrameTime = -1;
	private float animationSeconds;

	private LoquatClient() {
		renderers.put(AreaTypes.BOX, (ctx, data) -> {
			var area = (AABBArea) data.area;
			int rgb = data.colorRgb;
			int red = (rgb >> 16) & 0xFF;
			int green = (rgb >> 8) & 0xFF;
			int blue = rgb & 0xFF;
			float alpha = 1;
			if (ctx.time() + 10 > data.expire) {
				alpha *= (data.expire - ctx.time()) / 10F;
			}
			int stroke = ARGB.color((int) (alpha * 255), red, green, blue);
			int fill = ARGB.color((int) (alpha * 0.2F * 255), red, green, blue);
			var style = GizmoStyle.strokeAndFill(stroke, 1.0F, fill);
			emitBox(area, style, data.inflate);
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
		outlineRequestAt = 0L;
		if (!outlineMode) {
			aimedArea = null;
			endAimDrag();
		}
	}

	public void requestOutlineMode() {
		long now = Util.getMillis();
		if (outlineMode || now - outlineRequestAt < 500L) {
			return;
		}
		outlineRequestAt = now;
		CEnableOutlineModePacket.send();
	}

	@Nullable
	public Area getAimedArea() {
		return aimedArea;
	}

	public List<SelectedForcefield> getSelectedForcefields() {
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
		float realDt = lastFrameTime < 0 ? 1F / 60F : Math.max(0F, Math.min(0.1F, (now - lastFrameTime) / 1000F));
		lastFrameTime = now;
		float dt = realDt / LoquatClientConfig.animationSlowdownFactor();
		animationSeconds += dt;
		if (lastDimension != null && !lastDimension.equals(level.dimension())) {
			clearDebugAreas();
		}
		lastDimension = level.dimension();
		outlineEchoAnimations.removeIf(anim -> anim.update(dt));
		selectedForcefields.clear();
		SelectionManager selectionManager = SelectionManager.of(player);
		updateAim(player, selectionManager, time, dt);
		updateAimDrag(player);
		List<PosSelection> selections = selectionManager.getSelections();
		Map<UUID, RenderDebugData> outlines = highlightOutlines.isEmpty() ? normalOutlines : highlightOutlines;
		GuiPreviewRenderer.render();
		if (outlines.isEmpty() && selections.isEmpty() && aimAnimations.isEmpty() && outlineEchoAnimations.isEmpty()) {
			return;
		}
		var context = new RenderDebugContext(time);
		if (!outlines.isEmpty()) {
			renderAreas(context, player, outlines, dt);
		}
		if (!selections.isEmpty()) {
			renderSelections(selections);
		}
		if (!aimAnimations.isEmpty()) {
			renderAimAreas(animationSeconds);
		}
		if (!outlineEchoAnimations.isEmpty()) {
			renderOutlineEchoes();
		}
	}

	private void updateAimDrag(LocalPlayer player) {
		Minecraft minecraft = Minecraft.getInstance();
		boolean active = minecraft.options.keyUse.isDown()
				|| minecraft.screen instanceof AreaGuiScreen workbench && workbench.isSelecting();
		if (!draggingAim) {
			if (active && outlineMode && aimedArea != null && SelectionManager.isHoldingTool(player)) {
				beginAimDrag(player);
			}
			return;
		}
		if (!active || !outlineMode || !SelectionManager.isHoldingTool(player)) {
			endAimDrag();
			return;
		}
		if (aimedArea != null && dragVisited.add(aimedArea.getUuid())) {
			CSelectAimedAreaPacket.Action action = dragDeselecting ? CSelectAimedAreaPacket.Action.DESELECT : CSelectAimedAreaPacket.Action.SELECT;
			CSelectAimedAreaPacket.send(aimedArea.getUuid(), action);
		}
	}

	public void endAimDrag() {
		draggingAim = false;
		dragDeselecting = false;
		dragVisited.clear();
	}

	private void updateAim(LocalPlayer player, SelectionManager selectionManager, long time, float dt) {
		Area target = null;
		if (outlineMode && SelectionManager.isHoldingTool(player)) {
			Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
			Screen screen = Minecraft.getInstance().screen;
			if (screen instanceof AreaGuiScreen workbench) {
				Vec3 direction = workbench.hoverRayDirection(camera);
				if (direction != null) {
					target = findAimedArea(camera.position(), direction, time);
				}
			} else {
				Vector3fc forward = camera.forwardVector();
				target = findAimedArea(
						camera.position(),
						new Vec3(forward.x(), forward.y(), forward.z()),
						time);
			}
		}
		aimedArea = target;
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
	private Area findAimedArea(Vec3 from, Vec3 direction, long time) {
		Vec3 to = from.add(direction.scale(AIM_DISTANCE));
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

	private void renderAreas(RenderDebugContext context, LocalPlayer player, Map<UUID, RenderDebugData> outlines, float dt) {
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
			boolean selected = selectionManager.isSelected(data.area);
			if (data.type != DebugAreaType.HIGHLIGHT) {
				data.type = selected ? DebugAreaType.SELECTED : DebugAreaType.NORMAL;
			}
			OutlineAnimation outlineAnim = outlineAnimation(data.area, selected, dt);
			int unselectedRgb = outlineAnim.unselectedColor();
			int selectedRgb = outlineAnim.selectedColor();
			double inflate = BASE_INFLATE + outlineAnim.expansion();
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
				float alpha = expireAlpha(context.time(), data.expire);
				int stroke = ARGB.color((int) (alpha * 255), (selectedRgb >> 16) & 0xFF, (selectedRgb >> 8) & 0xFF, selectedRgb & 0xFF);
				emitBox(area, GizmoStyle.stroke(stroke, 1.0F), inflate);
				selectedForcefields.add(new SelectedForcefield(
						area,
						selectedRgb,
						inflate,
						outlineAnim.forcefieldOpacity(alpha)));
			} else {
				data.colorRgb = unselectedRgb;
				data.inflate = inflate;
				Objects.requireNonNull(renderers.get(data.area.getType())).accept(context, data);
				if (data.area instanceof AABBArea area) {
					float opacity = outlineAnim.forcefieldOpacity(expireAlpha(context.time(), data.expire));
					if (opacity > 0.001F) {
						selectedForcefields.add(new SelectedForcefield(area, selectedRgb, inflate, opacity));
					}
				}
			}
		}
	}

	private static float expireAlpha(long time, long expire) {
		return time + 10 > expire ? Math.max(0F, (expire - time) / 10F) : 1F;
	}

	private OutlineAnimation outlineAnimation(Area area, boolean selected, float dt) {
		UUID uuid = area.getUuid();
		OutlineAnimation anim = outlineAnimations.get(uuid);
		int unselected = AreaOutlineColors.unselected(area.getOutlineColor());
		int selectedRgb = AreaOutlineColors.selected(area.getOutlineColor());
		if (anim == null) {
			anim = new OutlineAnimation(unselected, selectedRgb, selected);
			outlineAnimations.put(uuid, anim);
		} else {
			anim.update(unselected, selectedRgb, selected, dt);
		}
		return anim;
	}

	private void renderAimAreas(float seconds) {
		for (AimAnimation anim : aimAnimations.values()) {
			OutlineAnimation outlineAnim = outlineAnimations.get(anim.area.getUuid());
			int unselectedRgb = outlineAnim != null ?
					outlineAnim.unselectedColor() :
					AreaOutlineColors.unselected(anim.area.getOutlineColor());
			int selectedRgb = outlineAnim != null ?
					outlineAnim.selectedColor() :
					AreaOutlineColors.selected(anim.area.getOutlineColor());
			double inflate = BASE_INFLATE + (outlineAnim != null ? outlineAnim.expansion() : 0);
			renderAimArea((AABBArea) anim.area, anim, seconds, unselectedRgb, selectedRgb, inflate);
		}
	}

	private static void renderAimArea(
			AABBArea area,
			AimAnimation anim,
			float seconds,
			int unselectedRgb,
			int selectedRgb,
			double inflate) {
		float env = smooth(anim.alpha);
		float selected = smooth(anim.selected);
		float pulse = 0.5F + 0.5F * (float) Math.sin(seconds * (5.0F - 0.6F * selected));
		int red = Math.round(((unselectedRgb >> 16) & 0xFF) + (((selectedRgb >> 16) & 0xFF) - ((unselectedRgb >> 16) & 0xFF)) * selected);
		int green = Math.round(((unselectedRgb >> 8) & 0xFF) + (((selectedRgb >> 8) & 0xFF) - ((unselectedRgb >> 8) & 0xFF)) * selected);
		int blue = Math.round((unselectedRgb & 0xFF) + ((selectedRgb & 0xFF) - (unselectedRgb & 0xFF)) * selected);
		float glowAlpha = env * (0.15F + 0.08F * pulse + 0.07F * selected);
		int glowColor = ARGB.color((int) (glowAlpha * 255), red, green, blue);
		emitBox(area, GizmoStyle.stroke(glowColor, 4.5F + 1.5F * pulse + 1.5F * selected), inflate);
		float strokeAlpha = env * (0.86F + 0.10F * pulse + 0.04F * selected);
		float fillAlpha = env * (0.07F + 0.03F * pulse + selected * (0.10F + 0.03F * pulse));
		int strokeColor = ARGB.color((int) (Math.min(1F, strokeAlpha) * 255), red, green, blue);
		int fillColor = ARGB.color((int) (Math.min(1F, fillAlpha) * 255), red, green, blue);
		float strokeWidth = 1.7F + 0.5F * pulse + 0.8F * selected;
		emitBox(area, GizmoStyle.strokeAndFill(strokeColor, strokeWidth, fillColor), inflate);
	}

	private static void emitBox(AABBArea area, GizmoStyle style) {
		emitBox(area, style, BASE_INFLATE);
	}

	private static void emitBox(AABBArea area, GizmoStyle style, double inflate) {
		if (area.getAabbs().size() == 1) {
			Gizmos.addGizmo(new DoubleSidedCuboidGizmo(area.getAabbs().get(0).inflate(inflate), style));
		} else if (inflate == BASE_INFLATE) {
			Gizmos.addGizmo(UnionShellGizmo.of(area, style));
		} else {
			UnionShell shell = UnionShell.build(area.getAabbs().stream().map(aabb -> aabb.inflate(inflate)).toList());
			Gizmos.addGizmo(new UnionShellGizmo(shell, style));
		}
	}

	public void playOutlineEcho(List<Area> areas, float duration) {
		for (Area area : areas) {
			outlineEchoAnimations.add(new OutlineEchoAnimation(area, duration));
		}
	}

	private void renderOutlineEchoes() {
		Vec3 cameraPos = Minecraft.getInstance().gameRenderer.getMainCamera().position();
		for (OutlineEchoAnimation anim : outlineEchoAnimations) {
			Area area = anim.area;
			if (area.distanceToSqr(cameraPos) > 128 * 128) {
				continue;
			}
			AABBArea boxArea = (AABBArea) area;
			int rgb = AreaOutlineColors.unselected(area.getOutlineColor());
			int red = (rgb >> 16) & 0xFF;
			int green = (rgb >> 8) & 0xFF;
			int blue = rgb & 0xFF;
			for (OutlineEchoBatch batch : anim.batches) {
				for (OutlineEchoWave wave : batch.waves) {
					float progress = wave.age / OUTLINE_ECHO_LIFETIME;
					float fade = (1F - progress) * (1F - progress);
					float width = wave.index == 0 ? 2.0F : 1.6F - wave.index * 0.08F;
					emitOutlineEcho(boxArea, red, green, blue, fade, width, echoInflate(progress));
				}
			}
		}
	}

	private static double echoInflate(float progress) {
		float easeOut = 1F - (1F - progress) * (1F - progress);
		return BASE_INFLATE + OUTLINE_ECHO_DISTANCE * easeOut;
	}

	private static void emitOutlineEcho(AABBArea area, int red, int green, int blue, float alpha, float width, double inflate) {
		int color = ARGB.color(Math.round(Math.max(0F, Math.min(1F, alpha)) * 255F), red, green, blue);
		emitBox(area, GizmoStyle.stroke(color, width), inflate);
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
		outlineAnimations.clear();
		outlineEchoAnimations.clear();
		AreaGuiPreview.reset();
		endAimDrag();
		aimedArea = null;
		lastFrameTime = -1;
		animationSeconds = 0F;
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
		public int colorRgb;
		public double inflate = BASE_INFLATE;

		public RenderDebugData(Area area, DebugAreaType type, long expire) {
			this.area = area;
			this.type = type;
			this.expire = expire;
			this.colorRgb = AreaOutlineColors.unselected(area.getOutlineColor());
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

	public record SelectedForcefield(AABBArea area, int color, double inflate, float opacity) {
	}

	private static final class OutlineAnimation {
		private float ur;
		private float ug;
		private float ub;
		private float sr;
		private float sg;
		private float sb;
		private boolean lastSelected;
		private float pulseTime = 1F;
		private float selection;

		private OutlineAnimation(int unselected, int selected, boolean selectedState) {
			ur = ((unselected >> 16) & 0xFF) / 255F;
			ug = ((unselected >> 8) & 0xFF) / 255F;
			ub = (unselected & 0xFF) / 255F;
			sr = ((selected >> 16) & 0xFF) / 255F;
			sg = ((selected >> 8) & 0xFF) / 255F;
			sb = (selected & 0xFF) / 255F;
			lastSelected = selectedState;
			selection = selectedState ? 1F : 0F;
		}

		private void update(int unselected, int selected, boolean selectedState, float dt) {
			if (selectedState != lastSelected) {
				lastSelected = selectedState;
				pulseTime = 0F;
			}
			if (pulseTime < 1F) {
				pulseTime = Math.min(1F, pulseTime + dt / SELECTION_PULSE_DURATION);
			}
			selection = approach(selection, selectedState ? 1F : 0F, FORCEFIELD_FADE_RATE, dt);
			ur = approach(ur, ((unselected >> 16) & 0xFF) / 255F, COLOR_TRANSITION_RATE, dt);
			ug = approach(ug, ((unselected >> 8) & 0xFF) / 255F, COLOR_TRANSITION_RATE, dt);
			ub = approach(ub, (unselected & 0xFF) / 255F, COLOR_TRANSITION_RATE, dt);
			sr = approach(sr, ((selected >> 16) & 0xFF) / 255F, COLOR_TRANSITION_RATE, dt);
			sg = approach(sg, ((selected >> 8) & 0xFF) / 255F, COLOR_TRANSITION_RATE, dt);
			sb = approach(sb, (selected & 0xFF) / 255F, COLOR_TRANSITION_RATE, dt);
		}

		private int unselectedColor() {
			return rgb(ur, ug, ub);
		}

		private int selectedColor() {
			return rgb(sr, sg, sb);
		}

		private float expansion() {
			return selectionPulse() * SELECTION_PULSE_AMPLITUDE;
		}

		private float selectionPulse() {
			return pulseTime >= 1F ? 0F : Math.max(0F, (float) Math.sin(pulseTime * Math.PI));
		}

		private float forcefieldOpacity(float expireAlpha) {
			return selection * expireAlpha * (1F + FORCEFIELD_PULSE_GAIN * selectionPulse());
		}

		private static int rgb(float r, float g, float b) {
			int red = Math.round(Math.max(0F, Math.min(1F, r)) * 255F);
			int green = Math.round(Math.max(0F, Math.min(1F, g)) * 255F);
			int blue = Math.round(Math.max(0F, Math.min(1F, b)) * 255F);
			return (red << 16) | (green << 8) | blue;
		}
	}

	private static final class OutlineEchoAnimation {
		private final Area area;
		private final List<OutlineEchoBatch> batches = Lists.newArrayList();
		private float playTimeLeft;
		private float nextBatchIn;

		private OutlineEchoAnimation(Area area, float duration) {
			this.area = area;
			this.playTimeLeft = duration;
		}

		private boolean update(float dt) {
			batches.removeIf(batch -> batch.update(dt));
			if (playTimeLeft > 0F) {
				while (nextBatchIn <= 0F) {
					batches.add(new OutlineEchoBatch());
					nextBatchIn += OUTLINE_ECHO_INTERVAL;
				}
				nextBatchIn -= dt;
				playTimeLeft -= dt;
			}
			return playTimeLeft <= 0F && batches.isEmpty();
		}
	}

	private static final class OutlineEchoBatch {
		private final List<OutlineEchoWave> waves = Lists.newArrayList();
		private int emitted;
		private float nextSpawnIn;

		private OutlineEchoBatch() {
			spawnWave();
			nextSpawnIn = OUTLINE_ECHO_SPAWN_INTERVAL;
		}

		private void spawnWave() {
			waves.add(new OutlineEchoWave(emitted++));
		}

		private boolean update(float dt) {
			waves.removeIf(wave -> (wave.age += dt) >= OUTLINE_ECHO_LIFETIME);
			if (emitted < OUTLINE_ECHO_COUNT) {
				nextSpawnIn -= dt;
				while (emitted < OUTLINE_ECHO_COUNT && nextSpawnIn <= 0F) {
					spawnWave();
					nextSpawnIn += OUTLINE_ECHO_SPAWN_INTERVAL;
				}
			}
			return emitted >= OUTLINE_ECHO_COUNT && waves.isEmpty();
		}
	}

	private static final class OutlineEchoWave {
		private final int index;
		private float age;

		private OutlineEchoWave(int index) {
			this.index = index;
		}
	}

}
