package dev.twinly.account;

import com.google.gson.JsonObject;
import dev.twinly.L10n;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import org.jspecify.annotations.Nullable;

/** An account supplied by the launcher or saved by Twinly. */
public final class Account {
	public enum Type { MICROSOFT, OFFLINE, LAUNCHER }


	public final String id;
	public final Type type;
	public String name;
	public UUID uuid;
	/** Serialized MinecraftAuth state (MICROSOFT only). */
	public @Nullable JsonObject auth;
	public long addedAt;
	public long lastUsedAt;

	public Account(String id, Type type, String name, UUID uuid) {
		this.id = id;
		this.type = type;
		this.name = name;
		this.uuid = uuid;
		this.addedAt = System.currentTimeMillis();
	}

	public boolean isOffline() {
		return type == Type.OFFLINE || (type == Type.LAUNCHER && uuid.equals(UUIDUtil.createOfflinePlayerUUID(name)));
	}

	public String typeLabel() {
		return switch (type) {
			case MICROSOFT -> "Microsoft";
			case OFFLINE -> L10n.t("twinly.account.offline");
			case LAUNCHER -> L10n.t("twinly.account.launcher");
		};
	}
}
