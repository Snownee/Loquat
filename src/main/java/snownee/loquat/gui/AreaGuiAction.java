package snownee.loquat.gui;

import java.util.List;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

/**
 * Explicit client-to-server operations. Rules of thumb:
 * <ul>
 *     <li>Every target UUID must still be selected by the sender when the action arrives.</li>
 *     <li>{@code SetColor} uses {@code -1} for "reset to default".</li>
 *     <li>{@code SetRestrictions} replaces the four restriction bits for {@code player}; {@code "*"} targets the
 *     global fallback, any other value targets that scoreboard name. A cleared player bit falls back to global.</li>
 *     <li>{@code Spawn} only accepts one area.</li>
 * </ul>
 */
public sealed interface AreaGuiAction {
	record SetColor(List<UUID> targets, int color) implements AreaGuiAction {
	}

	record AddTag(List<UUID> targets, String tag) implements AreaGuiAction {
	}

	record RemoveTag(List<UUID> targets, String tag) implements AreaGuiAction {
	}

	record Unselect(List<UUID> targets) implements AreaGuiAction {
	}

	record SetOutlineMode(boolean enabled) implements AreaGuiAction {
	}

	record Delete(List<UUID> targets) implements AreaGuiAction {
	}

	record Empty(List<UUID> targets) implements AreaGuiAction {
	}

	record Place(List<UUID> targets, Identifier program) implements AreaGuiAction {
	}

	record ClearEvents(List<UUID> targets) implements AreaGuiAction {
	}

	record ClearRestrictions(List<UUID> targets) implements AreaGuiAction {
	}

	record SetRestrictions(List<UUID> targets, String player, int flags) implements AreaGuiAction {
	}

	record Spawn(UUID target, Identifier spawner, @Nullable Identifier difficulty) implements AreaGuiAction {
	}

	StreamCodec<RegistryFriendlyByteBuf, AreaGuiAction> STREAM_CODEC = new StreamCodec<>() {
		@Override
		public AreaGuiAction decode(RegistryFriendlyByteBuf buf) {
			int type = ByteBufCodecs.VAR_INT.decode(buf);
			return switch (type) {
				case AreaGuiCodecs.ACTION_SET_COLOR -> new SetColor(
						AreaGuiCodecs.readTargets(buf),
						ByteBufCodecs.VAR_INT.decode(buf));
				case AreaGuiCodecs.ACTION_ADD_TAG -> new AddTag(
						AreaGuiCodecs.readTargets(buf),
						AreaGuiCodecs.STRING_CODEC.decode(buf));
				case AreaGuiCodecs.ACTION_REMOVE_TAG -> new RemoveTag(
						AreaGuiCodecs.readTargets(buf),
						AreaGuiCodecs.STRING_CODEC.decode(buf));
				case AreaGuiCodecs.ACTION_UNSELECT -> new Unselect(AreaGuiCodecs.readTargets(buf));
				case AreaGuiCodecs.ACTION_SET_OUTLINE_MODE -> new SetOutlineMode(ByteBufCodecs.BOOL.decode(buf));
				case AreaGuiCodecs.ACTION_DELETE -> new Delete(AreaGuiCodecs.readTargets(buf));
				case AreaGuiCodecs.ACTION_EMPTY -> new Empty(AreaGuiCodecs.readTargets(buf));
				case AreaGuiCodecs.ACTION_PLACE -> new Place(
						AreaGuiCodecs.readTargets(buf),
						AreaGuiCodecs.IDENTIFIER_CODEC.decode(buf));
				case AreaGuiCodecs.ACTION_CLEAR_EVENTS -> new ClearEvents(AreaGuiCodecs.readTargets(buf));
				case AreaGuiCodecs.ACTION_CLEAR_RESTRICTIONS -> new ClearRestrictions(AreaGuiCodecs.readTargets(buf));
				case AreaGuiCodecs.ACTION_SET_RESTRICTIONS -> new SetRestrictions(
						AreaGuiCodecs.readTargets(buf),
						AreaGuiCodecs.STRING_CODEC.decode(buf),
						ByteBufCodecs.VAR_INT.decode(buf));
				case AreaGuiCodecs.ACTION_SPAWN -> {
					UUID target = AreaGuiCodecs.UUID_CODEC.decode(buf);
					Identifier spawner = AreaGuiCodecs.IDENTIFIER_CODEC.decode(buf);
					Identifier difficulty = ByteBufCodecs.BOOL.decode(buf) ? AreaGuiCodecs.IDENTIFIER_CODEC.decode(
							buf) : null;
					yield new Spawn(target, spawner, difficulty);
				}
				default -> throw new DecoderException("Unknown Area GUI action type: " + type);
			};
		}

		@Override
		public void encode(RegistryFriendlyByteBuf buf, AreaGuiAction action) {
			switch (action) {
				case SetColor a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_SET_COLOR);
					AreaGuiCodecs.writeTargets(buf, a.targets());
					ByteBufCodecs.VAR_INT.encode(buf, a.color());
				}
				case AddTag a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_ADD_TAG);
					AreaGuiCodecs.writeTargets(buf, a.targets());
					AreaGuiCodecs.STRING_CODEC.encode(buf, a.tag());
				}
				case RemoveTag a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_REMOVE_TAG);
					AreaGuiCodecs.writeTargets(buf, a.targets());
					AreaGuiCodecs.STRING_CODEC.encode(buf, a.tag());
				}
				case Unselect a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_UNSELECT);
					AreaGuiCodecs.writeTargets(buf, a.targets());
				}
				case SetOutlineMode a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_SET_OUTLINE_MODE);
					ByteBufCodecs.BOOL.encode(buf, a.enabled());
				}
				case Delete a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_DELETE);
					AreaGuiCodecs.writeTargets(buf, a.targets());
				}
				case Empty a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_EMPTY);
					AreaGuiCodecs.writeTargets(buf, a.targets());
				}
				case Place a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_PLACE);
					AreaGuiCodecs.writeTargets(buf, a.targets());
					AreaGuiCodecs.IDENTIFIER_CODEC.encode(buf, a.program());
				}
				case ClearEvents a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_CLEAR_EVENTS);
					AreaGuiCodecs.writeTargets(buf, a.targets());
				}
				case ClearRestrictions a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_CLEAR_RESTRICTIONS);
					AreaGuiCodecs.writeTargets(buf, a.targets());
				}
				case SetRestrictions a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_SET_RESTRICTIONS);
					AreaGuiCodecs.writeTargets(buf, a.targets());
					AreaGuiCodecs.STRING_CODEC.encode(buf, a.player());
					ByteBufCodecs.VAR_INT.encode(buf, a.flags());
				}
				case Spawn a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_SPAWN);
					AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
					AreaGuiCodecs.IDENTIFIER_CODEC.encode(buf, a.spawner());
					boolean hasDifficulty = a.difficulty() != null;
					ByteBufCodecs.BOOL.encode(buf, hasDifficulty);
					if (hasDifficulty) {
						AreaGuiCodecs.IDENTIFIER_CODEC.encode(buf, a.difficulty());
					}
				}
			}
		}
	};
}
