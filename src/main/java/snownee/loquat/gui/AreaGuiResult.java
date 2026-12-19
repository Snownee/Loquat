package snownee.loquat.gui;

import java.util.List;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * Structured result of a workbench action. The message key is translated on the client so the GUI can show
 * the same wording as the command it replaces without depending on the server locale.
 */
public record AreaGuiResult(boolean success, int changed, String messageKey, List<String> args) {
	public static final StreamCodec<RegistryFriendlyByteBuf, AreaGuiResult> STREAM_CODEC = new StreamCodec<>() {
		@Override
		public AreaGuiResult decode(RegistryFriendlyByteBuf buf) {
			boolean success = ByteBufCodecs.BOOL.decode(buf);
			int changed = ByteBufCodecs.VAR_INT.decode(buf);
			String messageKey = AreaGuiCodecs.KEY_CODEC.decode(buf);
			List<String> args = List.copyOf(AreaGuiCodecs.decodeList(
					buf,
					AreaGuiCodecs.MAX_ARGS,
					AreaGuiCodecs.STRING_CODEC));
			return new AreaGuiResult(success, changed, messageKey, args);
		}

		@Override
		public void encode(RegistryFriendlyByteBuf buf, AreaGuiResult result) {
			ByteBufCodecs.BOOL.encode(buf, result.success());
			ByteBufCodecs.VAR_INT.encode(buf, result.changed());
			AreaGuiCodecs.KEY_CODEC.encode(buf, result.messageKey());
			AreaGuiCodecs.encodeList(buf, result.args(), AreaGuiCodecs.MAX_ARGS, AreaGuiCodecs.STRING_CODEC);
		}
	};

	public static AreaGuiResult success(int changed, String messageKey, Object... args) {
		return new AreaGuiResult(true, changed, messageKey, stringify(args));
	}

	public static AreaGuiResult failure(String messageKey, Object... args) {
		return new AreaGuiResult(false, 0, messageKey, stringify(args));
	}

	private static List<String> stringify(Object... args) {
		if (args.length == 0) {
			return List.of();
		}
		String[] strings = new String[args.length];
		for (int i = 0; i < args.length; i++) {
			strings[i] = String.valueOf(args[i]);
		}
		return List.of(strings);
	}
}
