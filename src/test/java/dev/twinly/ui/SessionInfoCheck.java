package dev.twinly.ui;

import com.google.gson.Gson;
import dev.twinly.SessionInfoField;
import dev.twinly.TwinlyConfig;
import dev.twinly.account.Account;
import dev.twinly.session.Session;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/** Offline regression checks. Does not initialize a client, open a connection or write the user's settings. */
public final class SessionInfoCheck {
	private static void check(boolean value, String context) {
		if (!value) throw new AssertionError(context);
	}

	public static void main(String[] args) throws Exception {
		check(SessionLabel.address("play.Example.net:25565").equals("play.Example.net"), "logical hostname, no DNS lookup");
		check(SessionLabel.address("127.0.0.1:25567").equals("127.0.0.1:25567"), "keep custom port");
		check(SessionLabel.address("[2001:db8::1]:25566").equals("[2001:db8::1]:25566"), "IPv6 with port stays unambiguous");
		check(SessionLabel.address("[2001:db8::1]:25565").equals("2001:db8::1"), "no decorative brackets");
		check(SessionLabel.address("2001:db8::1").equals("2001:db8::1"), "bare IPv6 stays intact");
		check(Gfx.pingLabel(-1).equals("—"), "unknown or expired RTT is not a latency value");
		for (int playWidth = 0; playWidth <= 72; playWidth++) {
			int column = HubSessionsTab.trailingWidth(playWidth);
			check(column >= Gfx.SIGNAL_WIDTH + 50, "reserve ping and bars");
			check(column >= 38 + (playWidth == 0 ? 18 : playWidth + 6), "reserve actions");
			check(column < Gfx.SIGNAL_WIDTH + 50 + 56, "share space, not adjacent columns");
		}
		Gson gson = new Gson();
		TwinlyConfig damaged = gson.fromJson("{\"switchModifier\":null,\"chatScalePercent\":81}", TwinlyConfig.class);
		damaged.normalizeSwitchModifier();
		check("ALT".equals(damaged.switchModifier) && damaged.chatScalePercent == 81, "null modifier resets only the shortcut");
		for (String key : java.util.List.of("ALT", "CTRL", "SHIFT", "OFF", "UNKNOWN")) {
			damaged.switchModifier = key;
			damaged.normalizeSwitchModifier();
			check((key.equals("UNKNOWN") ? "ALT" : key).equals(damaged.switchModifier), "modifier " + key);
		}
		TwinlyConfig old = gson.fromJson("{\"hubScalePercent\":125}", TwinlyConfig.class);
		check(old.hubScalePercent == 125, "earlier config");
		check(old.sessionTooltip.contains("CPU") && old.sessionDetails.contains("CHUNKS"), "default fields");
		check(old.sessionDetails != old.sessionTooltip, "independent sets");
		check(old.sessionDetails.containsAll(java.util.Set.of("ARMOR", "OFFHAND", "HOTBAR", "INVENTORY")), "new installs show the survival grid");
		TwinlyConfig prior = gson.fromJson("{\"sessionDetails\":[\"CPU\",\"HOTBAR\"]}", TwinlyConfig.class);
		check(prior.sessionDetails.equals(java.util.Set.of("CPU", "HOTBAR")), "existing field choices retained");
		old.sessionTooltip.clear();
		old.sessionTooltip.add("CHUNKS");
		old.sessionDetails.remove("CHUNKS");
		old.sessionDetails.add("INVENTORY");
		old.sessionDetails.add("FUTURE_FIELD");
		TwinlyConfig roundTrip = gson.fromJson(gson.toJson(old), TwinlyConfig.class);
		check(SessionInfoField.selected(roundTrip.sessionTooltip, false).equals(EnumSet.of(SessionInfoField.CHUNKS)), "first column only");
		check(!SessionInfoField.selected(roundTrip.sessionDetails, false).contains(SessionInfoField.CHUNKS), "details independent");
		var before = new HashSet<>(roundTrip.sessionDetails);
		check(SessionInfoField.selected(roundTrip.sessionDetails, true).equals(EnumSet.allOf(SessionInfoField.class)), "all overrides hidden");
		check(roundTrip.sessionDetails.equals(before), "full disclosure does not modify preferences");
		check(SessionInfoField.selected(java.util.Set.of(), false).isEmpty(), "all fields can be off");
		var ui = TwinlyConfig.get();
		var savedDetails = ui.sessionDetails;
		var savedSummary = ui.sessionTooltip;
		var savedPins = ui.sessionPins;
		try {
			// A 1.3 config may have one legacy pin but two different first-column selections.
			var setup = gson.fromJson("{\"sessionTooltip\":[\"CPU\",\"ALLOCATIONS\",\"ARMOR\",\"FUTURE_FIELD\"],"
				+ "\"sessionPins\":[\"CPU\"]}", TwinlyConfig.class);
			ui.sessionDetails = new HashSet<>();
			ui.sessionTooltip = setup.sessionTooltip;
			ui.sessionPins = setup.sessionPins;
			check(new SessionInfoView(236, true).height() > new SessionInfoView(236, false).height(), "compact scroll extent");
			check(SessionInfoField.pinned(ui.sessionTooltip).equals(EnumSet.of(SessionInfoField.CPU, SessionInfoField.ALLOCATIONS)),
				"preserve both selected metrics, skip slot grids and unknown keys");
			check(new SessionInfoView.Pins(236).height() == 11, "CPU and allocation rate fit on one narrow row");
			SessionInfoField.CPU.togglePin(ui.sessionTooltip);
			SessionInfoField.ALLOCATIONS.togglePin(ui.sessionTooltip);
			check(new SessionInfoView.Pins(236).height() == 0, "no blank row when all metrics are off");
			ui.sessionTooltip.clear();
			for (SessionInfoField field : SessionInfoField.values()) field.togglePin(ui.sessionTooltip);
			check(ui.sessionTooltip.size() == 15, "pin only numeric fields");
			check(new SessionInfoView.Pins(236).height() == 88, "many pins wrap in compact view");
			check(new SessionInfoView.Pins(484).height() < 88, "wide view reflows");
			check(ui.sessionDetails.isEmpty() && ui.sessionPins.equals(java.util.Set.of("CPU")), "details and legacy pins preserved");
			check(!ui.hudCpu && !ui.hudChunks && !ui.hudPackets, "pins do not change HUD");
			var restored = gson.fromJson(gson.toJson(ui), TwinlyConfig.class);
			check(SessionInfoField.pinned(restored.sessionTooltip).size() == 15, "save all numeric choices");
			SessionInfoField.BUFFER.togglePin(restored.sessionTooltip);
			check(!SessionInfoField.pinned(restored.sessionTooltip).contains(SessionInfoField.BUFFER), "unpin one numeric metric");
		} finally {
			ui.sessionDetails = savedDetails;
			ui.sessionTooltip = savedSummary;
			ui.sessionPins = savedPins;
		}
		Account account = new Account("local", Account.Type.OFFLINE, "Test", UUID.randomUUID());
		var ctor = Session.class.getDeclaredConstructors()[0];
		ctor.setAccessible(true);
		Session first = (Session) ctor.newInstance(account, null, null, null, true);
		Session second = (Session) ctor.newInstance(account, null, null, null, true);
		Session third = (Session) ctor.newInstance(account, null, null, null, true);
		check(first.loadMetrics().bufferedBlockBytes() == 0 && first.loadMetrics().chunkBytes() == 0, "empty queue sampling");
		check(first.loadMetrics().equals(first.loadMetrics()), "same measurement window");
		ArrayList<HubAccountsTab.Row> rows = new ArrayList<>();
		HubAccountsTab.addRows(rows, account, List.of());
		check(rows.size() == 1 && rows.getFirst().kind() == HubAccountsTab.Kind.SINGLE && rows.getFirst().session() == null, "offline row");
		rows.clear();
		HubAccountsTab.addRows(rows, account, List.of(first));
		check(rows.size() == 1 && rows.getFirst().kind() == HubAccountsTab.Kind.SINGLE && rows.getFirst().session() == first, "single connection");
		rows.clear();
		List<Session> ordered = List.of(second, first, third);
		check(SessionLabel.hasDuplicates(ordered) && SessionLabel.duplicate(first, ordered), "same account has a subtitle");
		check(!SessionLabel.hasDuplicates(List.of(first)), "one session has no subtitle");
		second.closed = true;
		check(!SessionLabel.duplicate(first, List.of(first, second)), "closing the twin removes the subtitle immediately");
		second.closed = false;
		HubAccountsTab.addRows(rows, account, ordered);
		check(rows.size() == 4 && rows.getFirst().kind() == HubAccountsTab.Kind.HEADER && rows.getFirst().session() == null, "dedicated nickname header");
		for (int i = 0; i < ordered.size(); i++) {
			HubAccountsTab.Row row = rows.get(i + 1);
			check(row.account() == account && row.kind() == HubAccountsTab.Kind.SERVER && row.session() == ordered.get(i), "exact connection " + i);
		}
		System.out.println("SESSION_FIELDS_GROUPS_PASS");
	}
}
