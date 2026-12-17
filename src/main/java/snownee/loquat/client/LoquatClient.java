package snownee.loquat.client;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import com.google.common.base.Joiner;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.math.LongMath;
import net.minecraft.util.Util;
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
import snownee.loquat.util.Color;
import snownee.loquat.util.RenderUtil;

public class LoquatClient {

	private static final LoquatClient INSTANCE = new LoquatClient();
	public final Map<UUID, RenderDebugData> normalOutlines = Maps.newConcurrentMap();
	public final Map<UUID, RenderDebugData> highlightOutlines = Maps.newConcurrentMap();
	public final Map<Area.Type<?>, BiConsumer<RenderDebugContext, RenderDebugData>> renderers = Maps.newHashMap();
	private final RestrictInstance localRestriction = new RestrictInstance();
	private final RestrictInstance dummyRemoteRestriction = new RestrictInstance();
	private long lastNotifyRestrictionTime = Long.MIN_VALUE;
	private final List<String> recentZoneNames = Lists.newArrayList();
	private ResourceKey<Level> lastDimension;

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
			if (area.getAabbs().size() == 1) {
				Gizmos.addGizmo(new DoubleSidedCuboidGizmo(area.getAabbs().get(0).inflate(0.01), style));
			} else {
				Gizmos.addGizmo(UnionShellGizmo.of(area, style));
			}
		});
	}

	public static LoquatClient get() {
		return INSTANCE;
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
		List<UUID> selectedAreas = SelectionManager.of(player).getSelectedAreas();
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
		List<PosSelection> selections = SelectionManager.of(player).getSelections();
		if (lastDimension != null && !lastDimension.equals(level.dimension())) {
			clearDebugAreas();
		}
		lastDimension = level.dimension();
		Map<UUID, RenderDebugData> outlines = highlightOutlines.isEmpty() ? normalOutlines : highlightOutlines;
		if (outlines.isEmpty() && selections.isEmpty()) {
			return;
		}
		long time = level.getGameTime();
		var context = new RenderDebugContext(time);
		if (!outlines.isEmpty()) {
			renderAreas(context, player, outlines);
		}
		if (!selections.isEmpty()) {
			renderSelections(selections);
		}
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
			Objects.requireNonNull(renderers.get(data.area.getType())).accept(context, data);
		}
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

}
