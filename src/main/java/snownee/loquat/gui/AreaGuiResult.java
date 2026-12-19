package snownee.loquat.gui;

import java.util.List;

import net.minecraft.network.FriendlyByteBuf;

/**
 * Structured result of a workbench action. The message key is translated on the client so the GUI can show
 * the same wording as the command it replaces without depending on the server locale.
 */
public record AreaGuiResult(boolean success, int changed, String messageKey, List<String> args) {
	public static AreaGuiResult read(FriendlyByteBuf buf) {
		boolean success = buf.readBoolean();
		int changed = buf.readVarInt();
		String messageKey = AreaGuiCodecs.KEY_CODEC.decode(buf);
		List<String> args = List.copyOf(AreaGuiCodecs.decodeList(
				buf,
				AreaGuiCodecs.MAX_ARGS,
				AreaGuiCodecs.STRING_CODEC));
		return new AreaGuiResult(success, changed, messageKey, args);
	}

	public static void write(FriendlyByteBuf buf, AreaGuiResult result) {
		buf.writeBoolean(result.success());
		buf.writeVarInt(result.changed());
		AreaGuiCodecs.KEY_CODEC.encode(buf, result.messageKey());
		AreaGuiCodecs.encodeList(buf, result.args(), AreaGuiCodecs.MAX_ARGS, AreaGuiCodecs.STRING_CODEC);
	}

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
