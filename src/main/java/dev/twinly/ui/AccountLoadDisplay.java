package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.session.Session;
import dev.twinly.session.SessionLoad.Sample;
import java.util.Locale;
import net.minecraft.client.Minecraft;

final class AccountLoadDisplay {
	private AccountLoadDisplay() {}

	static String summary(Session session, Minecraft client) {
		Sample sample = session.loadMetrics();
		return L10n.t("twinly.accounts.computer_short", cpu(sample), mebibytes(sample.chunkBytes()));
	}

	static String detail(Session session, Minecraft client) {
		Sample sample = session.loadMetrics();
		return L10n.t("twinly.accounts.computer_cpu", cpu(sample)) + "\n"
			+ L10n.t("twinly.accounts.computer_heap", mebibytes(sample.chunkBytes()), rate(sample.allocatedBytesPerSecond())) + "\n"
			+ L10n.t("twinly.accounts.computer_net", rate(sample.receivedBytesPerSecond()), rate(sample.sentBytesPerSecond())) + "\n"
			+ L10n.t("twinly.accounts.load_detail", decimal(session.tickMicros() / 1000.0, 2),
				session.isActive() ? client.getFps() : "—", session.packetsPerSecond(), session.deferredChunks(),
				decimal(sample.bufferedBlockBytes() / 1048576.0, 2))
			+ (session.level() == null ? "" : "\n" + L10n.t("twinly.info.chunks") + ": " + session.level().getChunkSource().getLoadedChunksCount());
	}

	static String cpu(Sample sample) {
		double cpu = sample.cpuPercent();
		return cpu < 0 ? "—" : decimal(cpu, 2) + "%";
	}

	static String mebibytes(long bytes) {
		return decimal(bytes / 1048576.0, 2);
	}

	static String rate(long bytesPerSecond) {
		if (bytesPerSecond < 0) return "—";
		if (bytesPerSecond == 0) return L10n.t("twinly.accounts.rate_bytes", 0);
		if (bytesPerSecond < 1024) return L10n.t("twinly.accounts.rate_bytes", bytesPerSecond);
		if (bytesPerSecond < 1048576) return L10n.t("twinly.accounts.rate_kib", decimal(bytesPerSecond / 1024.0, 1));
		return L10n.t("twinly.accounts.rate_mib", decimal(bytesPerSecond / 1048576.0, 2));
	}

	static String decimal(double value, int places) {
		return String.format(Locale.ROOT, "%." + places + "f", value);
	}
}
